<p align="center"><img src="docs/icon.png" width="112" alt=""></p>

<h1 align="center">Afterglow</h1>

<p align="center"><b>Your music, on a black screen, when your phone goes to sleep.</b><br>Play a song, press the power button, and the album cover, a clock and the controls stay softly lit.</p>

<p align="center">
<a href="https://github.com/vedantnichit11-droid/afterglow/releases/latest"><img src="https://img.shields.io/github/v/release/vedantnichit11-droid/afterglow?label=download&color=f2486b" alt="Latest release"></a>
<img src="https://img.shields.io/badge/Android-13%20or%20newer-ff7a59" alt="Android 13 or newer">
<img src="https://img.shields.io/badge/size-under%20300%20KB-ffc46b" alt="Under 300 KB">
</p>

<p align="center"><img src="docs/afterglow.png" alt="Four screenshots of Afterglow: a teal filled box with the Stacked clock, two big album covers in red and purple with the Half words and Elegant clocks, and a blue outlined box with the Neon clock"></p>

<p align="center"><sub>Real screenshots. Album covers belong to their artists and labels, who have no connection to this app.</sub></p>

It works with music apps that show the usual Android media controls. There are no ads, no account and no tracking.

## Features

- **Colours from the cover.** The controls and the soft glow behind them follow each song.
- **Three styles.** Filled, Outlined, or one big Cover.
- **Six covers.** Rounded, Soft scallop, Colour shadow, Glass edge, CD, or CD case. Most of them can move with your music: a CD spins, light passes over glass with each new song, and a case gets a new disc.
- **Nine progress bars, in three sizes.** Wave, Simple, Dot, Outline, Material, Glass, Colours of the cover, a Waveform that is made up for each song, or a small Sun that travels along the horizon.
- **Eight themes** for the app itself: the colours of your wallpaper, Sky, Violet, Rose, Sunset, Gold, Forest or Mono.
- **Three kinds of buttons.** Pills, Just icons, or Scallop. The settings say when a style might use more battery, or less.
- **Seven clocks,** in 12-hour or 24-hour time, white or in the cover's colour.
- **Lyrics.** In Cover style, tap the cover to turn it over. Off until you turn it on.
- **Lift to show.** Pick up your phone and your music is there. Off until you turn it on.
- **Gestures.** Swipe the cover to skip, or hold it to open your music app. Slide up or down on the left for brightness, on the right for volume. Pull down with two fingers to shut its eyes: the screen goes black until you touch it.
- **Message icons.** Small icons for new messages, never what they say. Off until you turn them on.
- **Quick button.** Turn Afterglow on and off next to Wi-Fi and the torch.
- **Updates in the app.** Afterglow tells you when there is a new version and what is in it.

<p align="center"><img src="docs/clocks.png" alt="Six of the clocks: Stacked, Elegant, Half words, Tower, Numerals and Neon"></p>

## Install

**[Download Afterglow.apk](https://github.com/vedantnichit11-droid/afterglow/releases/latest/download/Afterglow.apk)**, then open it on your phone.

Afterglow isn't on Google Play. It needs access to notifications to see what is playing, and Play Protect often blocks apps from outside the store that ask for that. If it blocks Afterglow and you trust this app:

1. Open the **Play Store** and tap your **profile picture**.
2. Tap **Play Protect**, then the **settings icon**.
3. Turn off app scanning.
4. Install the APK.
5. **Turn Play Protect back on straight away.** It protects your phone from harmful apps.

Then open Afterglow. It shows you the first two permissions, the ones it needs:

| Permission | What for |
|---|---|
| Notification access | To see which song is playing and control it |
| Appear on top (display over other apps) | To open by itself when the screen turns off |
| Install unknown apps | Only if you update from inside the app. It asks the first time |

If Android says the notification setting is restricted, open **Settings → Apps → Afterglow**, tap **⋮** and choose **Allow restricted settings**.

## Update

From 3.11 on, open Afterglow and tap **See** when a new version is there. You can also look for one under **Settings → Check for updates**. Your settings stay as they are.

On 3.10 or older, download the APK above once more and install it over the old one.

## Use

Play a song and press the power button. Your music shows on a black screen.

| Do this | What happens |
|---|---|
| Tap any black part | You get to your lock screen |
| Swipe the cover left or right | Another song |
| Hold the cover | Your music app opens |
| Slide up or down on the left | Brightness |
| Slide up or down on the right | Volume |
| Pull down with two fingers | The screen goes black. Touch it to bring your music back |
| Tap the cover | Lyrics, in Cover style with Lyrics turned on |

### Make it yours

Open Afterglow. It has four tabs, and most changes show in the preview at the top.

- **Look:** the style, one of six covers, the glow (**Halo**) and **Lyrics**. **Animation** turns moving covers on or off:
  - **Soft scallop** and **CD** turn slowly while music plays.
  - **Glass edge** shines once for each new song.
  - **CD case** stays where it is when you swipe. Only the disc slides out, and the next one slides in.
- **Clock:** seven clocks or none, and the message icons.
- **Controls:** the progress bar and its size (Slim, Normal or Bold), the song times (Time left, Full length or Hidden), and the buttons.
- **Settings:** brightness, battery, the app's theme, Lift to show, and updates.

The gestures are also in the app, under **Settings → How it works**.

## Battery

The lit screen is what uses power. These come from short test runs with music playing, on one phone, a Samsung Galaxy F16:

| | Battery use an hour |
|---|---|
| Music only, screen off | about 1.5% |
| Afterglow, **Auto off** on "Each song, 20 s" | about 2% |
| Afterglow always showing | about 4 to 5% |

To save the most, set **Settings → Auto off** to **Each song, 20 s**. It shows each new song for a moment, then goes dark.

## Privacy

- Afterglow goes online for two things only:
  - **Lyrics,** only while they are showing. It then sends the song's title, artist, album and length to [lrclib.net](https://lrclib.net).
  - **Updates,** at most once a day by itself, when you open its settings. It asks GitHub for the newest version and sends nothing about you or your music.
- It never reads what your notifications say, and it doesn't collect anything about you.

## Build it yourself

Afterglow is plain Java with no Gradle and no libraries to download. `build.ps1` calls the Android tools directly, on Windows with PowerShell 7. It looks for them in `android-toolchain` in your user folder:

| Folder | Contents |
|---|---|
| `jdk\<any name>` | A JDK, 17 or newer |
| `build-tools\android-16` | Android SDK Build Tools 36 |
| `platform\android-36` | Android SDK Platform 36 |

```powershell
.\build.ps1            # builds build\afterglow.apk
.\build.ps1 -Install   # also installs it on a phone connected by USB
```

The first build makes a debug key for you. A copy you build yourself installs next to the released one, as a separate app.

## Credits

- [Google Sans Flex](https://github.com/googlefonts/googlesans-flex), [Instrument Serif](https://github.com/Instrument/instrument-serif), [Anton](https://github.com/googlefonts/AntonFont), Monoton and [Imbue](https://github.com/Etcetera-Type-Co/Imbue), under the SIL Open Font License. The last four are changed: cut down to the characters the clocks use.
- [Material Color Utilities](https://github.com/material-foundation/material-color-utilities) by Google, under the Apache License 2.0 (`src/hct`, `src/palettes`, `src/utils`).
- Lyrics from [LRCLIB](https://lrclib.net).

The licence texts are in [`assets`](assets) and in the app under **Settings → Open source licences**.

© 2026 vedantnichit11-droid. The code is here to read and to build for yourself. Please ask before publishing or reusing it.
