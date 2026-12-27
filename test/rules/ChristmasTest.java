package app.musicbox;

/** Which songs bring the snow. */
final class ChristmasTest {
    private static int wrong;

    private static void check(boolean wanted, String title, String album) {
        if (Christmas.is(title, album) == wanted) return;
        wrong++;
        System.out.println("wrong: " + title + " / " + album);
    }

    public static void main(String[] a) {
        String[] yes = {"All I Want for Christmas Is You", "Last Christmas - Remastered", "Wonderful Christmastime", "Jingle Bell Rock", "Jingle Bells",
                "Rockin' Around The Christmas Tree", "It's the Most Wonderful Time of the Year", "Let It Snow! Let It Snow! Let It Snow!", "Santa Tell Me",
                "Santa Baby", "Here Comes Santa Claus", "Feliz Navidad", "Silent Night", "O Holy Night", "Mistletoe", "Underneath the Tree", "Sleigh Ride",
                "Rudolph the Red-Nosed Reindeer", "Frosty the Snowman", "Winter Wonderland", "The First No\u00ebl", "Petit Papa No\u00ebl", "Stille Nacht",
                "Carol of the Bells", "Merry Xmas Everybody", "Baby, It\u2019s Cold Outside", "A Holly Jolly Christmas", "Little Saint Nick", "WHITE CHRISTMAS", "Merry X-Mas"};
        for (String t : yes) check(true, t, null);
        check(true, "Holly", "Christmas (Deluxe)"); // an album full of them
        String[] no = {"Heartless", "Blinding Lights", "Santa Monica Dream", "Santa Fe", "Santana", "Smooth", "Snow (Hey Oh)", "Silent", "Joy", "Winter",
                "Holy", "Holiday", "Chris", "Night Changes", "Bells", "Sleigh", "Rudolph", "Hallelujah", "Kesariya", "Natalie", "Jingle", "Mary", "Noelle", "", null};
        for (String t : no) check(false, t, "Graduation");
        check(false, null, null);
        System.out.println(wrong == 0 ? "ChristmasTest: all right" : wrong + " wrong");
        if (wrong > 0) System.exit(1);
    }
}
