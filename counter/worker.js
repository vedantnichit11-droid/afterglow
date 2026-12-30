/*
 * Counts how many people have Afterglow's music box showing. The app calls /ping while the box is on the screen, at
 * most once in ten minutes. A ping says which version it is and whether it is the first one of the day, nothing else,
 * and only totals are kept. The numbers themselves are behind a key: KEY_HASH holds its SHA-256.
 */
import { DurableObject } from "cloudflare:workers";
import PAGE from "./page.html";

const MINUTE = 60_000, DAY = 1440, LIVE = 10, DAYS_SHOWN = 30;

export class Counter extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    ctx.blockConcurrencyWhile(async () => {
      this.sql.exec("CREATE TABLE IF NOT EXISTS minutes (minute INTEGER PRIMARY KEY, pings INTEGER NOT NULL)");
      this.sql.exec("CREATE TABLE IF NOT EXISTS days (day INTEGER NOT NULL, version TEXT NOT NULL, "
        + "people INTEGER NOT NULL, PRIMARY KEY (day, version)) WITHOUT ROWID");
    });
  }

  ping(version, first, now = Date.now()) {
    const minute = Math.floor(now / MINUTE);
    this.sql.exec("INSERT INTO minutes VALUES (?, 1) ON CONFLICT DO UPDATE SET pings = pings + 1", minute);
    this.sql.exec("DELETE FROM minutes WHERE minute < ?", minute - DAY - LIVE);
    if (first) {
      this.sql.exec("INSERT INTO days VALUES (?, ?, 1) ON CONFLICT DO UPDATE SET people = people + 1",
        Math.floor(minute / DAY), version);
    }
  }

  totals(now = Date.now()) {
    const minute = Math.floor(now / MINUTE), today = Math.floor(minute / DAY);
    // Nobody pings twice within ten minutes, so the pings of any ten minutes are as many people.
    const pings = new Map(this.sql.exec("SELECT minute, pings FROM minutes").toArray().map(r => [r.minute, r.pings]));
    const around = m => { let n = 0; for (let i = 0; i < LIVE; i++) n += pings.get(m - i) ?? 0; return n; };
    let most = 0;
    for (let m = today * DAY; m <= minute; m++) most = Math.max(most, around(m));
    const counted = new Map(this.sql.exec("SELECT day, SUM(people) AS people FROM days WHERE day > ? GROUP BY day",
      today - DAYS_SHOWN).toArray().map(r => [r.day, r.people]));
    const days = [];
    for (let d = today - DAYS_SHOWN + 1; d <= today; d++) days.push({ start: d * DAY * MINUTE, people: counted.get(d) ?? 0 });
    const versions = this.sql.exec("SELECT version, people FROM days WHERE day = ? ORDER BY people DESC LIMIT 8", today).toArray();
    return { now: around(minute), most, today: counted.get(today) ?? 0, days, versions };
  }
}

const HEADERS = { "Cache-Control": "no-store", "X-Robots-Tag": "noindex", "X-Content-Type-Options": "nosniff" };
const say = (status, text = null) => new Response(text, { status, headers: HEADERS });

async function ping(request, env) {
  if (Number(request.headers.get("Content-Length") ?? 999) > 60) return say(400);
  const said = /^version=(\d{1,2}(?:\.\d{1,3}){1,2})&first=([01])$/.exec(await request.text());
  if (!said) return say(400);
  // The address is only looked at here, so one computer can't pretend to be a crowd. It isn't stored.
  const { success } = await env.LIMIT.limit({ key: request.headers.get("CF-Connecting-IP") ?? "" });
  if (!success) return say(429);
  await env.COUNTER.getByName("all").ping(said[1], said[2] === "1");
  return say(204);
}

async function allowed(request, env) {
  const key = /^Bearer (.+)$/.exec(request.headers.get("Authorization") ?? "")?.[1];
  if (!key || !env.KEY_HASH) return false;
  const got = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(key)));
  const hash = Uint8Array.from(env.KEY_HASH.match(/../g), h => parseInt(h, 16));
  return got.length === hash.length && crypto.subtle.timingSafeEqual(got, hash);
}

export default {
  async fetch(request, env) {
    switch (request.method + " " + new URL(request.url).pathname) {
      case "POST /ping": return ping(request, env);
      case "GET /totals":
        if (!await allowed(request, env)) return say(403);
        return Response.json(await env.COUNTER.getByName("all").totals(), { headers: HEADERS });
      case "GET /":
        return new Response(PAGE, { headers: { ...HEADERS, "Content-Type": "text/html; charset=utf-8",
          "Referrer-Policy": "no-referrer", "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; "
            + "script-src 'unsafe-inline'; connect-src 'self'; img-src data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'" } });
      default: return say(404, "Nothing here");
    }
  },
};
