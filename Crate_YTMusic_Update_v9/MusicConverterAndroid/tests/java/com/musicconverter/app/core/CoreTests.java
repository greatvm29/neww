package com.musicconverter.app.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Unit tests for the Java core. Run: java -cp out com.musicconverter.app.core.CoreTests */
public class CoreTests {

    static int passed = 0;
    static int failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL: " + name); }
    }

    static void eq(String name, Object expected, Object actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) { passed++; } else {
            failed++;
            System.out.println("FAIL: " + name + "\n   expected: [" + expected + "]\n   actual:   [" + actual + "]");
        }
    }

    public static void main(String[] args) throws Exception {
        lrcTests();
        cleanTitleTests();
        guessTests();
        normTests();
        evaluateTests();
        fileNameTests();
        lyricsChooserTests();
        id3Tests();
        ytErrorTests();
        progressTests();
        dspTests();
        id3ReaderTests();
        m3uTests();
        System.out.println("\n" + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ LRC
    static void lrcTests() {
        List<Lrc.Line> l = Lrc.parse("[00:12.34]Hello\n[00:15.5]World");
        eq("lrc basic count", 2, l.size());
        eq("lrc basic t0", 12340L, l.get(0).timeMs);
        eq("lrc 1-digit fraction", 15500L, l.get(1).timeMs);
        eq("lrc text", "Hello", l.get(0).text);

        l = Lrc.parse("[00:10.00][00:20.00]Chorus\n[00:15.00]Verse");
        eq("lrc multi-stamp count", 3, l.size());
        eq("lrc multi-stamp sorted 0", "Chorus", l.get(0).text);
        eq("lrc multi-stamp sorted 1", "Verse", l.get(1).text);
        eq("lrc multi-stamp sorted 2", 20000L, l.get(2).timeMs);

        l = Lrc.parse("[ar:Artist]\n[ti:Title]\n[al:Album]\n[length:03:20]\n[00:01.00]A");
        eq("lrc headers ignored", 1, l.size());

        l = Lrc.parse("[offset:+500]\n[00:10.00]X");
        eq("lrc positive offset = earlier", 9500L, l.get(0).timeMs);
        l = Lrc.parse("[offset:-500]\n[00:10.00]X");
        eq("lrc negative offset = later", 10500L, l.get(0).timeMs);
        l = Lrc.parse("[offset:+5000]\n[00:01.00]X");
        eq("lrc offset clamps at 0", 0L, l.get(0).timeMs);

        eq("lrc 3-digit ms", 62345L, Lrc.parse("[01:02.345]x").get(0).timeMs);
        eq("lrc no fraction", 5000L, Lrc.parse("[00:05]x").get(0).timeMs);
        eq("lrc colon fraction", 5500L, Lrc.parse("[00:05:50]x").get(0).timeMs);
        eq("lrc minutes over 59", 3600000L, Lrc.parse("[60:00.00]x").get(0).timeMs);

        l = Lrc.parse("[00:20.00]B\n[00:10.00]A\n[00:30.00]C");
        eq("lrc unsorted input sorted", "A", l.get(0).text);

        l = Lrc.parse("[00:01.00]A\r\n[00:02.00]B\r\n");
        eq("lrc CRLF", 2, l.size());
        eq("lrc CRLF text has no CR", "A", l.get(0).text);

        l = Lrc.parse("[00:10.00]<00:10.00>Hel<00:10.50>lo");
        eq("lrc enhanced word tags stripped", "Hello", l.get(0).text);

        l = Lrc.parse("[00:30.00]");
        eq("lrc blank line kept", 1, l.size());
        eq("lrc blank text", "", l.get(0).text);

        eq("lrc null", 0, Lrc.parse(null).size());
        eq("lrc empty", 0, Lrc.parse("").size());
        eq("lrc plain text has no stamps", 0, Lrc.parse("just words\nmore words").size());
        eq("lrc unicode text", "مرحبا بالعالم", Lrc.parse("[00:01.00]مرحبا بالعالم").get(0).text);

        String out = Lrc.toLrcText(Lrc.parse("[01:02.345]Hello\n[00:05]Hi"));
        eq("lrc format", "[00:05.00]Hi\n[01:02.34]Hello", out);
        eq("lrc round trip count", 2, Lrc.parse(out).size());
        eq("lrc format hours-long minutes", "[100:00.00]x", Lrc.toLrcText(Lrc.parse("[100:00.00]x")));

        eq("lrc plain collapses blanks",
                "Line one\n\nLine two",
                Lrc.toPlain(Lrc.parse("[00:01.00]\n[00:02.00]Line one\n[00:03.00]\n[00:04.00]\n[00:05.00]Line two")));

        check("lrc looksSynced true", Lrc.looksSynced("[00:01.00]a\n[00:02.00]b\n[00:03.00]c"));
        check("lrc looksSynced false for 2 lines", !Lrc.looksSynced("[00:01.00]a\n[00:02.00]b"));
        check("lrc looksSynced false for plain", !Lrc.looksSynced("hello\nworld\nagain"));
    }

    // ------------------------------------------------------------ cleaning
    static void cleanTitleTests() {
        eq("clean official video", "Coldplay - Yellow", TextMatch.cleanTitle("Coldplay - Yellow (Official Video)"));
        eq("clean official music video", "Adele - Hello", TextMatch.cleanTitle("Adele - Hello (Official Music Video)"));
        eq("clean bracket audio", "Song Name", TextMatch.cleanTitle("Song Name [Official Audio]"));
        eq("clean lyrics + label", "Artist - Song", TextMatch.cleanTitle("Artist - Song (Lyrics) | Label Name"));
        eq("clean dash official", "Artist - Song", TextMatch.cleanTitle("Artist - Song - Official Video"));
        eq("clean keeps feat", "Song (feat. X)", TextMatch.cleanTitle("Song (feat. X) [Official HD Video]"));
        eq("clean plain title", "Believer", TextMatch.cleanTitle("Believer"));
        eq("clean noise-only falls back", "(Official Video)", TextMatch.cleanTitle("(Official Video)"));
        eq("clean live bracket", "Song", TextMatch.cleanTitle("Song (Live at Wembley)"));
        eq("clean arabic untouched", "حبيبي يا نور العين", TextMatch.cleanTitle("حبيبي يا نور العين"));
        eq("clean fullwidth bar", "Artist - Song", TextMatch.cleanTitle("Artist - Song \uFF5C Official"));
        eq("clean keeps remix", "Song (Remix)", TextMatch.cleanTitle("Song (Remix)"));
        eq("clean null", "", TextMatch.cleanTitle(null));
        eq("channel topic", "Coldplay", TextMatch.cleanChannel("Coldplay - Topic"));
        eq("channel vevo", "Adele", TextMatch.cleanChannel("AdeleVEVO"));
        eq("channel official", "Taylor Swift", TextMatch.cleanChannel("Taylor Swift Official"));
        eq("channel null", "", TextMatch.cleanChannel(null));
    }

    static void guessTests() {
        String[] g = TextMatch.guessArtistTitle("Coldplay - Yellow (Official Video)", "Coldplay VEVO");
        eq("guess split artist", "Coldplay", g[0]);
        eq("guess split title", "Yellow", g[1]);
        g = TextMatch.guessArtistTitle("Yellow", "Coldplay - Topic");
        eq("guess channel artist", "Coldplay", g[0]);
        eq("guess channel title", "Yellow", g[1]);
        g = TextMatch.guessArtistTitle("Some Artist \u2013 Some Song", null);
        eq("guess en-dash", "Some Artist", g[0]);
        g = TextMatch.guessArtistTitle("Believer", null);
        eq("guess no artist", "", g[0]);
        g = TextMatch.guessArtistTitle("Song - Part - Two", null);
        eq("guess splits only at first dash", "Part - Two", g[1]);
        g = TextMatch.guessArtistTitle(" - Song", "Chan");
        eq("guess empty left falls back to channel", "Chan", g[0]);
    }

    static void normTests() {
        eq("norm punctuation", "hello world", TextMatch.norm("Hello, World!"));
        eq("norm feat removed", "song", TextMatch.norm("Song (feat. X)"));
        eq("norm accents kept", "caf\u00e9", TextMatch.norm("Caf\u00e9"));
        eq("norm arabic kept", "أغنية جميلة", TextMatch.norm("أغنية، جميلة!"));
        eq("norm chinese kept", "你好 世界", TextMatch.norm("你好，世界"));
        eq("norm empty", "", TextMatch.norm(null));
        eq("sim equal", 1.0, TextMatch.sim("abc", "abc"));
        eq("sim empty", 0.0, TextMatch.sim("", "abc"));
        check("sim typo high", TextMatch.sim("yellow", "yelow") > 0.8);
        check("sim unrelated low", TextMatch.sim("yellow", "clocks") < 0.5);
    }

    static TextMatch.Score ev(String gt, String ga, int gs, String ct, String ca, int cs) {
        return TextMatch.evaluate(gt, ga, gs, ct, ca, cs);
    }

    static void evaluateTests() {
        check("ev exact", ev("Yellow", "Coldplay", 269, "Yellow", "Coldplay", 269).accepted);
        check("ev case-insens", ev("yellow", "coldplay", 0, "Yellow", "Coldplay", 0).accepted);
        check("ev uploader channel but exact length -> accepted",
                ev("Yellow", "Some Uploader", 269, "Yellow", "Coldplay", 270).accepted);
        check("ev uploader channel and length far -> rejected",
                !ev("Yellow", "Some Uploader", 269, "Yellow", "Coldplay", 310).accepted);
        check("ev unknown artist + unknown length -> rejected",
                !ev("Yellow", "Unknown", 0, "Yellow", "Coldplay", 269).accepted);
        check("ev live version rejected", !ev("Yellow", "Coldplay", 269, "Yellow (Live)", "Coldplay", 269).accepted);
        check("ev remix rejected", !ev("Yellow", "Coldplay", 269, "Yellow (Remix)", "Coldplay", 269).accepted);
        check("ev karaoke rejected", !ev("Yellow", "Coldplay", 269, "Yellow (Karaoke Version)", "Coldplay", 269).accepted);
        check("ev instrumental rejected",
                !ev("Yellow", "Coldplay", 269, "Yellow - Instrumental", "Coldplay", 269).accepted);
        check("ev remix wanted and found", ev("Yellow (Remix)", "Coldplay", 269, "Yellow (Remix)", "Coldplay", 269).accepted);
        check("ev remastered accepted",
                ev("Yellow", "Coldplay", 269, "Yellow (Remastered 2011)", "Coldplay", 269).accepted);
        check("ev deluxe/year noise accepted",
                ev("Yellow", "Coldplay", 0, "Yellow - 2011 Deluxe Edition", "Coldplay", 0).accepted);
        check("ev swapped title/artist order", ev("Coldplay", "Yellow", 269, "Yellow", "Coldplay", 269).accepted);
        check("ev one shared word title rejected",
                !ev("Love", "X", 200, "Love Me Like You Do", "Ellie Goulding", 250).accepted);
        check("ev different song same artist rejected", !ev("Yellow", "Coldplay", 269, "Clocks", "Coldplay", 307).accepted);
        check("ev same title different artist different length rejected",
                !ev("Home", "Edward Sharpe", 300, "Home", "Michael Buble", 190).accepted);
        check("ev arabic accepted", ev("حبيبي", "عمرو دياب", 250, "حبيبي", "عمرو دياب", 251).accepted);
        check("ev collab artist vs main artist", ev("Song", "A & B", 200, "Song", "A", 200).accepted);
        check("ev prefix artist", ev("Song", "Ed", 200, "Song", "Ed Sheeran", 200).accepted);
        check("ev feat in title ignored",
                ev("Song (feat. Guest)", "Main", 200, "Song", "Main", 200).accepted);
        check("ev punctuation differences",
                ev("Don't Stop Believin'", "Journey", 250, "Dont Stop Believin", "Journey", 251).accepted);
        check("ev score ranks exact above partial",
                ev("Yellow", "Coldplay", 269, "Yellow", "Coldplay", 269).score
                        > ev("Yellow", "Coldplay", 269, "Yellow Submarine", "Coldplay", 269).score);
        eq("ev duration diff known", 5, ev("a", "b", 100, "a", "b", 105).durationDiff);
        eq("ev duration diff unknown", Integer.MAX_VALUE, ev("a", "b", 0, "a", "b", 105).durationDiff);
    }

    // ----------------------------------------------------------- file names
    static void fileNameTests() {
        eq("fn basic", "Coldplay - Yellow.mp3", FileNames.fileName("Yellow", "Coldplay"));
        eq("fn illegal chars", "XY - ABC.mp3", FileNames.fileName("A/B:C?", "X*Y"));
        eq("fn unknown artist", "Yellow.mp3", FileNames.fileName("Yellow", "Unknown"));
        eq("fn unknown artist case", "Yellow.mp3", FileNames.fileName("Yellow", "UNKNOWN"));
        eq("fn null artist", "Yellow.mp3", FileNames.fileName("Yellow", null));
        eq("fn empty everything", "song.mp3", FileNames.fileName("", ""));
        eq("fn only artist", "Coldplay.mp3", FileNames.fileName("", "Coldplay"));
        eq("fn trailing dots", "A - B.mp3", FileNames.fileName("B...", "A"));
        eq("fn control chars", "AB - CD.mp3", FileNames.fileName("C\nD", "A\tB"));
        eq("fn unicode kept", "عمرو دياب - حبيبي.mp3", FileNames.fileName("حبيبي", "عمرو دياب"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 300; i++) sb.append('x');
        check("fn long truncated", FileNames.fileName(sb.toString(), "A").length() <= 124);
        check("fn ends with mp3", FileNames.fileName("t", "a").endsWith(".mp3"));
        check("fn no slash survives", !FileNames.fileName("a/b\\c", "d").contains("/"));
    }

    // -------------------------------------------------------- lyrics chooser
    static LyricsChooser.Record rec(String track, String artist, double dur, String plain, String synced) {
        LyricsChooser.Record r = new LyricsChooser.Record();
        r.track = track; r.artist = artist; r.durationSeconds = dur; r.plain = plain; r.synced = synced;
        return r;
    }

    static final String SYNCED = "[00:12.00]Look at the stars\n[00:17.50]Look how they shine\n[00:23.00]For you";
    static final String PLAIN = "Look at the stars\nLook how they shine\nFor you";

    static void lyricsChooserTests() {
        List<LyricsChooser.Record> one = new ArrayList<LyricsChooser.Record>();
        one.add(rec("Yellow", "Coldplay", 269, PLAIN, SYNCED));

        LyricsChooser.Choice c = LyricsChooser.pick("Yellow", "Coldplay", 269.4, one);
        check("lc synced chosen when length fits", c != null && c.synced);
        check("lc synced text has stamps", c != null && c.text.startsWith("[00:12.00]Look at the stars"));

        c = LyricsChooser.pick("Yellow", "Coldplay", 285.0, one);
        check("lc plain when length differs", c != null && !c.synced);
        eq("lc plain text", PLAIN, c == null ? null : c.text);

        c = LyricsChooser.pick("Yellow", "Coldplay", 272.5, one);
        check("lc 3.5s off -> plain", c != null && !c.synced);
        c = LyricsChooser.pick("Yellow", "Coldplay", 271.9, one);
        check("lc 2.9s off -> still synced", c != null && c.synced);

        c = LyricsChooser.pick("Yellow", "Coldplay", 0, one);
        check("lc unknown audio length -> never synced", c != null && !c.synced);

        List<LyricsChooser.Record> plainOnly = new ArrayList<LyricsChooser.Record>();
        plainOnly.add(rec("Yellow", "Coldplay", 269, PLAIN, ""));
        c = LyricsChooser.pick("Yellow", "Coldplay", 269, plainOnly);
        check("lc plain-only record", c != null && !c.synced && c.text.equals(PLAIN));

        List<LyricsChooser.Record> syncedOnly = new ArrayList<LyricsChooser.Record>();
        syncedOnly.add(rec("Yellow", "Coldplay", 269, "", SYNCED));
        c = LyricsChooser.pick("Yellow", "Coldplay", 300, syncedOnly);
        check("lc synced-only, length off -> derived plain without stamps",
                c != null && !c.synced && !c.text.contains("[0") && c.text.startsWith("Look at the stars"));

        List<LyricsChooser.Record> instr = new ArrayList<LyricsChooser.Record>();
        LyricsChooser.Record ri = rec("Yellow", "Coldplay", 269, "", "");
        ri.instrumental = true;
        instr.add(ri);
        check("lc instrumental -> null", LyricsChooser.pick("Yellow", "Coldplay", 269, instr) == null);

        check("lc title mismatch -> null",
                LyricsChooser.pick("Clocks", "Coldplay", 269, one) == null);
        check("lc artist mismatch -> null",
                LyricsChooser.pick("Yellow", "Someone Else", 269, one) == null);
        check("lc unknown artist still matches by title",
                LyricsChooser.pick("Yellow", "Unknown", 269, one) != null);
        check("lc null list", LyricsChooser.pick("Yellow", "Coldplay", 269, null) == null);
        check("lc empty list", LyricsChooser.pick("Yellow", "Coldplay", 269, new ArrayList<LyricsChooser.Record>()) == null);
        check("lc live version of song rejected",
                LyricsChooser.pick("Yellow", "Coldplay", 269,
                        Arrays.asList(rec("Yellow (Live)", "Coldplay", 269, PLAIN, SYNCED))) == null);

        List<LyricsChooser.Record> two = new ArrayList<LyricsChooser.Record>();
        two.add(rec("Yellow", "Coldplay", 300, PLAIN, "[00:01.00]wrong a\n[00:02.00]wrong b\n[00:03.00]wrong c"));
        two.add(rec("Yellow", "Coldplay", 269, PLAIN, SYNCED));
        c = LyricsChooser.pick("Yellow", "Coldplay", 269.2, two);
        check("lc prefers record whose length fits", c != null && c.synced && c.text.contains("Look at the stars"));

        List<LyricsChooser.Record> shortSynced = new ArrayList<LyricsChooser.Record>();
        shortSynced.add(rec("Yellow", "Coldplay", 269, PLAIN, "[00:01.00]a\n[00:02.00]b"));
        c = LyricsChooser.pick("Yellow", "Coldplay", 269, shortSynced);
        check("lc <3 synced lines treated as plain", c != null && !c.synced && c.text.equals(PLAIN));
    }

    // ------------------------------------------------------------------ ID3
    static int be32(byte[] d, int p) {
        return ((d[p] & 0xFF) << 24) | ((d[p + 1] & 0xFF) << 16) | ((d[p + 2] & 0xFF) << 8) | (d[p + 3] & 0xFF);
    }

    static String utf16(byte[] d, int from, int to) {
        // expects BOM FF FE
        if ((d[from] & 0xFF) != 0xFF || (d[from + 1] & 0xFF) != 0xFE) return "<<no BOM>>";
        return new String(d, from + 2, to - from - 2, StandardCharsets.UTF_16LE);
    }

    /** Independent re-parse of the tag bytes, following the ID3v2.3 spec. */
    static Map<String, byte[]> parseFrames(byte[] tag) {
        Map<String, byte[]> frames = new HashMap<String, byte[]>();
        check("id3 header ID3", tag[0] == 'I' && tag[1] == 'D' && tag[2] == '3');
        eq("id3 version 2.3", 3, (int) tag[3]);
        eq("id3 revision 0", 0, (int) tag[4]);
        eq("id3 flags 0", 0, (int) tag[5]);
        for (int i = 6; i < 10; i++) check("id3 size byte is syncsafe", (tag[i] & 0x80) == 0);
        int size = ((tag[6] & 0x7F) << 21) | ((tag[7] & 0x7F) << 14) | ((tag[8] & 0x7F) << 7) | (tag[9] & 0x7F);
        eq("id3 size covers frames exactly", tag.length - 10, size);
        int p = 10;
        while (p < tag.length) {
            String id = new String(tag, p, 4, StandardCharsets.ISO_8859_1);
            int n = be32(tag, p + 4);
            check("id3 frame flags zero " + id, tag[p + 8] == 0 && tag[p + 9] == 0);
            check("id3 frame fits " + id, n >= 0 && p + 10 + n <= tag.length);
            byte[] payload = new byte[n];
            System.arraycopy(tag, p + 10, payload, 0, n);
            frames.put(id, payload);
            p += 10 + n;
        }
        eq("id3 frames end at tag end", tag.length, p);
        return frames;
    }

    static void id3Tests() {
        Id3Writer.Tags t = new Id3Writer.Tags();
        t.title = "Yellow";
        t.artist = "Coldplay";
        t.albumArtist = "Coldplay";
        t.album = "Parachutes";
        t.genre = "Rock";
        t.lyrics = "[00:12.00]Look at the stars\n[00:17.50]Look how they shine";
        byte[] cover = new byte[300];
        for (int i = 0; i < cover.length; i++) cover[i] = (byte) (i * 7);
        cover[0] = (byte) 0xFF; cover[1] = (byte) 0xD8;
        t.coverJpeg = cover;

        Map<String, byte[]> f = parseFrames(Id3Writer.buildTag(t));
        eq("id3 frame set", "[APIC, TALB, TCON, TIT2, TPE1, TPE2, USLT]", new java.util.TreeSet<String>(f.keySet()).toString());

        byte[] title = f.get("TIT2");
        eq("TIT2 encoding byte", 1, (int) title[0]);
        eq("TIT2 text", "Yellow", utf16(title, 1, title.length));
        byte[] artist = f.get("TPE1");
        eq("TPE1 text", "Coldplay", utf16(artist, 1, artist.length));
        byte[] aa = f.get("TPE2");
        eq("TPE2 text", "Coldplay", utf16(aa, 1, aa.length));
        byte[] album = f.get("TALB");
        eq("TALB text", "Parachutes", utf16(album, 1, album.length));
        byte[] genre = f.get("TCON");
        eq("TCON text", "Rock", utf16(genre, 1, genre.length));

        byte[] us = f.get("USLT");
        eq("USLT encoding", 1, (int) us[0]);
        eq("USLT language", "eng", new String(us, 1, 3, StandardCharsets.ISO_8859_1));
        check("USLT descriptor is BOM + terminator",
                (us[4] & 0xFF) == 0xFF && (us[5] & 0xFF) == 0xFE && us[6] == 0 && us[7] == 0);
        eq("USLT text", t.lyrics, utf16(us, 8, us.length));

        byte[] pic = f.get("APIC");
        eq("APIC encoding", 0, (int) pic[0]);
        eq("APIC mime", "image/jpeg", new String(pic, 1, 10, StandardCharsets.ISO_8859_1));
        eq("APIC mime terminator", 0, (int) pic[11]);
        eq("APIC type front cover", 3, (int) pic[12]);
        eq("APIC empty description terminator", 0, (int) pic[13]);
        byte[] img = new byte[pic.length - 14];
        System.arraycopy(pic, 14, img, 0, img.length);
        check("APIC image bytes intact", Arrays.equals(cover, img));

        // blanks produce no frames
        Id3Writer.Tags empty = new Id3Writer.Tags();
        empty.title = "Only Title";
        Map<String, byte[]> f2 = parseFrames(Id3Writer.buildTag(empty));
        eq("blank fields omitted", "[TIT2]", f2.keySet().toString());
        Id3Writer.Tags none = new Id3Writer.Tags();
        eq("empty tag is bare header", 10, Id3Writer.buildTag(none).length);

        // unicode: Arabic, Chinese, emoji (surrogate pair), accents
        Id3Writer.Tags u = new Id3Writer.Tags();
        u.title = "حبيبي يا نور العين";
        u.artist = "عمرو دياب";
        u.album = "你好，世界 \uD83C\uDFB5 Café";
        u.lyrics = "[00:01.00]سطر أول\n[00:02.00]第二行 \uD83C\uDFB6";
        Map<String, byte[]> f3 = parseFrames(Id3Writer.buildTag(u));
        eq("unicode title", u.title, utf16(f3.get("TIT2"), 1, f3.get("TIT2").length));
        eq("unicode artist", u.artist, utf16(f3.get("TPE1"), 1, f3.get("TPE1").length));
        eq("unicode album w/ emoji", u.album, utf16(f3.get("TALB"), 1, f3.get("TALB").length));
        eq("unicode lyrics", u.lyrics, utf16(f3.get("USLT"), 8, f3.get("USLT").length));

        // bad language code falls back to eng
        Id3Writer.Tags lg = new Id3Writer.Tags();
        lg.lyrics = "x"; lg.lyricsLanguage = "English";
        eq("bad language -> eng", "eng", new String(parseFrames(Id3Writer.buildTag(lg)).get("USLT"), 1, 3, StandardCharsets.ISO_8859_1));
        lg.lyricsLanguage = "ARA";
        eq("language lowercased", "ara", new String(parseFrames(Id3Writer.buildTag(lg)).get("USLT"), 1, 3, StandardCharsets.ISO_8859_1));

        // CRLF in lyrics normalised
        Id3Writer.Tags crlf = new Id3Writer.Tags();
        crlf.lyrics = "a\r\nb\rc";
        byte[] cu = parseFrames(Id3Writer.buildTag(crlf)).get("USLT");
        eq("lyrics CRLF normalised", "a\nb\nc", utf16(cu, 8, cu.length));

        // existing tag detection / stripping
        eq("existingTagLength none", 0, Id3Writer.existingTagLength(new byte[] {(byte) 0xFF, (byte) 0xFB, 0, 0, 0, 0, 0, 0, 0, 0, 0}));
        eq("existingTagLength short", 0, Id3Writer.existingTagLength(new byte[3]));
        eq("existingTagLength null", 0, Id3Writer.existingTagLength(null));
        byte[] old = new byte[10 + 1000 + 50];
        old[0] = 'I'; old[1] = 'D'; old[2] = '3'; old[3] = 4; old[5] = 0;
        old[8] = (byte) (1000 >> 7); old[9] = (byte) (1000 & 0x7F);
        eq("existingTagLength with padding", 1010, Id3Writer.existingTagLength(old));
        old[5] = 0x10; // footer present
        eq("existingTagLength with footer", 1020, Id3Writer.existingTagLength(old));
        byte[] lying = new byte[20];
        lying[0] = 'I'; lying[1] = 'D'; lying[2] = '3'; lying[8] = 0x7F; lying[9] = 0x7F;
        eq("existingTagLength capped at file size", 20, Id3Writer.existingTagLength(lying));

        byte[] audio = new byte[500];
        for (int i = 0; i < audio.length; i++) audio[i] = (byte) (i % 251 + 1);
        byte[] oldTagged = new byte[1010 + audio.length];
        oldTagged[0] = 'I'; oldTagged[1] = 'D'; oldTagged[2] = '3'; oldTagged[3] = 4;
        oldTagged[8] = (byte) (1000 >> 7); oldTagged[9] = (byte) (1000 & 0x7F);
        System.arraycopy(audio, 0, oldTagged, 1010, audio.length);
        Id3Writer.Tags rt = new Id3Writer.Tags();
        rt.title = "New"; rt.artist = "A";
        byte[] retagged = Id3Writer.retag(oldTagged, rt);
        byte[] newTag = Id3Writer.buildTag(rt);
        eq("retag length", newTag.length + audio.length, retagged.length);
        byte[] tail = new byte[audio.length];
        System.arraycopy(retagged, newTag.length, tail, 0, audio.length);
        check("retag audio bytes untouched", Arrays.equals(audio, tail));
        byte[] noTag = Id3Writer.retag(audio, rt);
        check("retag of untagged file keeps all audio",
                noTag.length == newTag.length + audio.length && noTag[newTag.length] == audio[0]);
    }

    // ------------------------------------------------------------ yt-dlp errors
    static void ytErrorTests() {
        String noFormat = "[youtube] abc123: Requested format is not available. Use --list-formats for a list of available formats";
        check("yt retry: no formats", YtErrors.retryable(noFormat));
        check("yt retry: 403", YtErrors.retryable("unable to download video data: HTTP Error 403: Forbidden"));
        check("yt retry: bot check", YtErrors.retryable("[youtube] x: Sign in to confirm you\u2019re not a bot"));
        check("yt retry: unknown error", YtErrors.retryable("something strange happened"));
        check("yt retry: empty/null", YtErrors.retryable(null) && YtErrors.retryable(""));

        check("yt no retry: private", !YtErrors.retryable("[youtube] x: Private video. Sign in if you've been granted access"));
        check("yt no retry: unavailable", !YtErrors.retryable("[youtube] x: Video unavailable"));
        check("yt no retry: removed", !YtErrors.retryable("This video has been removed by the uploader"));
        check("yt no retry: copyright", !YtErrors.retryable("Video unavailable. This video contains content from X, who has blocked it on copyright grounds"));
        check("yt no retry: age", !YtErrors.retryable("Sign in to confirm your age. This video may be inappropriate for some users."));
        check("yt no retry: country", !YtErrors.retryable("The uploader has not made this video available in your country"));
        check("yt no retry: members", !YtErrors.retryable("This video is available to this channel's members only. Join this channel to get access"));
        check("yt no retry: network", !YtErrors.retryable("Unable to download webpage: <urlopen error [Errno -2] Name or service not known>"));
        check("yt no retry: timeout", !YtErrors.retryable("Read timed out."));

        eq("yt friendly private", "Private video", YtErrors.friendly("Private video. Sign in if you've been granted access"));
        check("yt friendly age beats bot-check wording",
                YtErrors.friendly("Sign in to confirm your age").startsWith("Age-restricted"));
        check("yt friendly bot", YtErrors.friendly("Sign in to confirm you're not a bot").startsWith("YouTube asked for a bot check"));
        check("yt friendly no formats", YtErrors.friendly(noFormat).startsWith("YouTube offered no downloadable audio"));
        check("yt friendly 403", YtErrors.friendly("HTTP Error 403: Forbidden").contains("403"));
        check("yt friendly 429", YtErrors.friendly("HTTP Error 429: Too Many Requests").contains("too many requests"));
        check("yt friendly country", YtErrors.friendly("not made this video available in your country").equals("Not available in your country"));
        check("yt friendly removed", YtErrors.friendly("Video unavailable").equals("Video unavailable or removed"));
        check("yt friendly network", YtErrors.friendly("Name or service not known").startsWith("Network problem"));
        eq("yt friendly empty", "Download failed", YtErrors.friendly(""));
        eq("yt friendly null", "Download failed", YtErrors.friendly(null));
        eq("yt friendly unknown passes through", "weird thing", YtErrors.friendly("weird thing"));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 400; i++) sb.append('z');
        eq("yt friendly long text truncated", 160, YtErrors.friendly(sb.toString()).length());
    }

    // ------------------------------------------------------------------ progress
    static void progressTests() {
        eq("progress none done", 0.0f, Progress.overall(0, 10, null));
        eq("progress half", 0.5f, Progress.overall(5, 10, new float[0]));
        eq("progress partials add up", 0.5f, Progress.overall(4, 10, new float[] {50f, 50f}));
        eq("progress three lanes", 0.3f, Progress.overall(0, 10, new float[] {100f, 100f, 100f}));
        eq("progress clamps partials over 100", 0.1f, Progress.overall(0, 10, new float[] {250f}));
        eq("progress clamps negative partials", 0.0f, Progress.overall(0, 10, new float[] {-40f}));
        eq("progress caps at 1", 1.0f, Progress.overall(12, 10, new float[] {100f}));
        eq("progress zero total", 0.0f, Progress.overall(3, 0, null));
        eq("progress negative done", 0.0f, Progress.overall(-2, 10, null));

        eq("eta unknown before any work", -1L, Progress.etaSeconds(5000, 0.2, 10));
        eq("eta unknown with no elapsed", -1L, Progress.etaSeconds(0, 5, 10));
        eq("eta simple", 60L, Progress.etaSeconds(60000, 5, 10));
        eq("eta with partial units", 30L, Progress.etaSeconds(30000, 2.5, 5));
        eq("eta nothing left", 0L, Progress.etaSeconds(60000, 10, 10));
        eq("eta over-complete", 0L, Progress.etaSeconds(60000, 12, 10));
        eq("eta zero total", -1L, Progress.etaSeconds(1000, 1, 0));

        eq("fmt unknown", "", Progress.formatEta(-1));
        eq("fmt zero seconds shows 1 s", "1 s", Progress.formatEta(0));
        eq("fmt seconds", "45 s", Progress.formatEta(45));
        eq("fmt rounds to minutes", "3 min", Progress.formatEta(170));
        eq("fmt one minute", "1 min", Progress.formatEta(60));
        eq("fmt hour", "1 h 05 min", Progress.formatEta(3900));
        eq("fmt exact hour", "2 h 00 min", Progress.formatEta(7200));
    }

    // ------------------------------------------------------------------ DSP chain
    /** Plays a sine through the chain and returns the output/input RMS ratio in dB (settled part only). */
    static double gainDb(DspChain.Params p, double hz, int channels, int channel, double amp) {
        int fs = 48000, frames = fs; // 1 second
        DspChain chain = new DspChain(fs, channels);
        chain.configure(p);
        short[] x = new short[frames * channels];
        for (int i = 0; i < frames; i++) {
            short v = (short) Math.round(Math.sin(2 * Math.PI * hz * i / fs) * amp * 32767);
            for (int c = 0; c < channels; c++) x[i * channels + c] = v;
        }
        short[] y = x.clone();
        int chunk = 1024;
        for (int f = 0; f < frames; f += chunk) chain.process(y, f * channels, Math.min(chunk, frames - f));
        double si = 0, so = 0;
        for (int i = frames / 2; i < frames; i++) {
            double a = x[i * channels + channel], b = y[i * channels + channel];
            si += a * a; so += b * b;
        }
        if (so <= 0) return -200;
        return 10 * Math.log10(so / si);
    }

    static DspChain.Params flat() {
        DspChain.Params p = new DspChain.Params();
        p.limiter = false;
        return p;
    }

    static void dspTests() {
        DspChain.Params p = flat();
        DspChain c = new DspChain(44100, 2);
        c.configure(p);
        check("dsp flat is bypass", c.isBypass());
        short[] buf = {1000, -1000, 5, -5, 32767, -32768};
        short[] copy = buf.clone();
        c.process(buf, 0, 3);
        check("dsp bypass leaves samples untouched", Arrays.equals(buf, copy));

        p = flat(); p.enabled = false; p.preampDb = 12f;
        c.configure(p);
        check("dsp disabled is bypass even with preamp", c.isBypass());

        p = flat(); p.preampDb = 6f;
        double g = gainDb(p, 1000, 2, 0, 0.2);
        check("dsp preamp +6 dB (" + g + ")", Math.abs(g - 6.0) < 0.1);
        p = flat(); p.preampDb = -12f;
        g = gainDb(p, 1000, 2, 1, 0.5);
        check("dsp preamp -12 dB (" + g + ")", Math.abs(g + 12.0) < 0.1);

        p = flat(); p.parametric = new DspChain.Band[] {new DspChain.Band(1000f, 6f, 1.0f)};
        g = gainDb(p, 1000, 2, 0, 0.2);
        check("dsp parametric +6 dB at centre (" + g + ")", Math.abs(g - 6.0) < 0.3);
        g = gainDb(p, 100, 2, 0, 0.2);
        check("dsp parametric leaves 100 Hz alone (" + g + ")", Math.abs(g) < 0.5);
        g = gainDb(p, 10000, 2, 0, 0.2);
        check("dsp parametric leaves 10 kHz alone (" + g + ")", Math.abs(g) < 0.5);

        p = flat(); p.parametric = new DspChain.Band[] {new DspChain.Band(2000f, -9f, 2.0f)};
        g = gainDb(p, 2000, 2, 0, 0.5);
        check("dsp parametric cut -9 dB (" + g + ")", Math.abs(g + 9.0) < 0.3);

        p = flat(); p.parametric = new DspChain.Band[] {new DspChain.Band(1000f, 6f, 1.0f)};
        p.parametric[0].enabled = false;
        c.configure(p);
        check("dsp disabled band is bypass", c.isBypass());
        p.parametricEnabled = false; p.parametric[0].enabled = true;
        c.configure(p);
        check("dsp parametric section off is bypass", c.isBypass());

        p = flat(); p.graphicHz = DspChain.GRAPHIC_10; p.graphicGainDb = new float[10]; p.graphicGainDb[5] = 9f;
        g = gainDb(p, 1000, 2, 0, 0.2);
        check("dsp graphic 10-band +9 dB at 1 kHz (" + g + ")", Math.abs(g - 9.0) < 0.4);
        g = gainDb(p, 62, 2, 0, 0.2);
        check("dsp graphic band does not leak to 62 Hz (" + g + ")", Math.abs(g) < 0.6);

        p = flat(); p.graphicHz = DspChain.GRAPHIC_5; p.graphicGainDb = new float[] {6f, 0f, 0f, 0f, 0f};
        g = gainDb(p, 60, 2, 0, 0.2);
        check("dsp graphic 5-band +6 dB at 60 Hz (" + g + ")", Math.abs(g - 6.0) < 0.5);

        p = flat(); p.graphicHz = DspChain.GRAPHIC_15; p.graphicGainDb = new float[15];
        for (int i = 0; i < 15; i++) p.graphicGainDb[i] = 4f;
        g = gainDb(p, 1000, 2, 0, 0.1);
        check("dsp graphic 15-band all +4 stays near +4 (" + g + ")", g > 3.0 && g < 5.5);

        p = flat(); p.bassDb = 6f;
        g = gainDb(p, 40, 2, 0, 0.2);
        check("dsp bass shelf +6 dB at 40 Hz (" + g + ")", Math.abs(g - 6.0) < 1.0);
        g = gainDb(p, 4000, 2, 0, 0.2);
        check("dsp bass shelf leaves 4 kHz (" + g + ")", Math.abs(g) < 0.5);

        p = flat(); p.trebleDb = 6f;
        g = gainDb(p, 15000, 2, 0, 0.2);
        check("dsp treble shelf +6 dB at 15 kHz (" + g + ")", Math.abs(g - 6.0) < 1.3);
        g = gainDb(p, 200, 2, 0, 0.2);
        check("dsp treble shelf leaves 200 Hz (" + g + ")", Math.abs(g) < 0.5);

        p = flat(); p.balance = 1f;
        check("dsp balance full right mutes left", gainDb(p, 1000, 2, 0, 0.3) < -100);
        check("dsp balance full right keeps right", Math.abs(gainDb(p, 1000, 2, 1, 0.3)) < 0.05);
        p.balance = -0.5f;
        g = gainDb(p, 1000, 2, 1, 0.3);
        check("dsp balance -0.5 halves right (" + g + ")", Math.abs(g + 6.02) < 0.1);

        p = flat(); p.limiter = true; p.limiterCeilingDb = -3f; p.preampDb = 12f;
        DspChain lim = new DspChain(48000, 2);
        lim.configure(p);
        short[] loud = new short[48000 * 2];
        for (int i = 0; i < 48000; i++) {
            short v = (short) Math.round(Math.sin(2 * Math.PI * 440 * i / 48000.0) * 0.95 * 32767);
            loud[2 * i] = v; loud[2 * i + 1] = v;
        }
        for (int f = 0; f < 48000; f += 1000) lim.process(loud, f * 2, Math.min(1000, 48000 - f));
        int max = 0;
        for (short v : loud) max = Math.max(max, Math.abs((int) v));
        double ceil = 32768 * Math.pow(10, -3 / 20.0);
        check("dsp limiter holds ceiling (peak " + max + " vs " + (int) ceil + ")", max <= ceil + 2);
        check("dsp limiter still passes signal", max > ceil * 0.9);

        p = flat(); p.limiter = false; p.preampDb = 24f;
        DspChain hard = new DspChain(48000, 1);
        hard.configure(p);
        short[] hot = {30000, -30000, 20000};
        hard.process(hot, 0, 3);
        check("dsp no-limiter hard clamps without wraparound", hot[0] == 32767 && hot[1] == -32768 && hot[2] == 32767);

        p = flat(); p.parametric = new DspChain.Band[] {new DspChain.Band(1000f, 6f, 1f)};
        DspChain curve = new DspChain(48000, 2);
        curve.configure(p);
        check("dsp responseDb at centre", Math.abs(curve.responseDb(1000) - 6.0) < 0.2);
        check("dsp responseDb far away", Math.abs(curve.responseDb(40)) < 0.6);

        p = flat(); p.preampDb = 3f;
        DspChain mono = new DspChain(44100, 1);
        mono.configure(p);
        short[] m = {1000, 2000, 3000};
        mono.process(m, 0, 3);
        check("dsp mono channel layout", m[0] > 1000 && m[2] > 3000);
        DspChain six = new DspChain(44100, 6);
        six.configure(p);
        short[] s6 = new short[12];
        Arrays.fill(s6, (short) 1000);
        six.process(s6, 0, 2);
        check("dsp 6-channel frames", s6[0] > 1000 && s6[11] > 1000);
    }

    // ------------------------------------------------------------------ ID3 reader
    static void id3ReaderTests() {
        Id3Writer.Tags t = new Id3Writer.Tags();
        t.title = "Caf\u00e9 \u2013 \u65e5\u672c\u8a9e";
        t.artist = "Bj\u00f6rk";
        t.albumArtist = "Various";
        t.album = "Greatest";
        t.genre = "Electronic";
        t.lyrics = "[00:01.00]Hello\n[00:05.50]W\u00f6rld \u2665";
        t.coverJpeg = new byte[] {(byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFF, (byte) 0xD9};
        byte[] tag = Id3Writer.buildTag(t);
        Id3Reader.Info i = Id3Reader.read(tag);
        eq("id3r title", t.title, i.title);
        eq("id3r artist", t.artist, i.artist);
        eq("id3r album", t.album, i.album);
        eq("id3r album artist", t.albumArtist, i.albumArtist);
        eq("id3r genre", t.genre, i.genre);
        eq("id3r lyrics roundtrip", t.lyrics, i.lyrics);
        check("id3r cover seen", i.hasCover);
        eq("id3r version", 3, i.versionMajor);
        List<Lrc.Line> lines = Lrc.parse(i.lyrics);
        eq("id3r lyrics parse as LRC", 2, lines.size());
        eq("id3r lyrics time", 5500L, lines.get(1).timeMs);

        Id3Writer.Tags plain = new Id3Writer.Tags();
        plain.title = "Only title";
        i = Id3Reader.read(Id3Writer.buildTag(plain));
        eq("id3r missing lyrics empty", "", i.lyrics);
        eq("id3r missing artist empty", "", i.artist);
        check("id3r no cover", !i.hasCover);

        byte[] mp3 = Id3Writer.retag(new byte[400], t);
        eq("id3r headLength", Id3Writer.existingTagLength(mp3), Id3Reader.headLength(Arrays.copyOf(mp3, 10)));
        eq("id3r reads through retag", t.title, Id3Reader.read(mp3).title);

        // ID3v2.4, UTF-8 text, syncsafe frame sizes, plus padding
        byte[] title = "T\u00edtulo".getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[title.length + 1];
        body[0] = 3; System.arraycopy(title, 0, body, 1, title.length);
        byte[] frame = new byte[10 + body.length];
        System.arraycopy("TIT2".getBytes(StandardCharsets.ISO_8859_1), 0, frame, 0, 4);
        frame[4] = 0; frame[5] = 0; frame[6] = 0; frame[7] = (byte) body.length;
        System.arraycopy(body, 0, frame, 10, body.length);
        byte[] v24 = new byte[10 + frame.length + 20];
        v24[0] = 'I'; v24[1] = 'D'; v24[2] = '3'; v24[3] = 4;
        int sz = frame.length + 20;
        v24[6] = (byte) ((sz >> 21) & 0x7F); v24[7] = (byte) ((sz >> 14) & 0x7F);
        v24[8] = (byte) ((sz >> 7) & 0x7F); v24[9] = (byte) (sz & 0x7F);
        System.arraycopy(frame, 0, v24, 10, frame.length);
        i = Id3Reader.read(v24);
        eq("id3r v2.4 utf-8 title", "T\u00edtulo", i.title);

        // ID3v2.3 ISO-8859-1 USLT with a descriptor
        byte[] lyr = new byte[] {0, 'e', 'n', 'g', 'd', 0, 'L', 'a', ' ', 'l', 'a'};
        byte[] f2 = new byte[10 + lyr.length];
        System.arraycopy("USLT".getBytes(StandardCharsets.ISO_8859_1), 0, f2, 0, 4);
        f2[7] = (byte) lyr.length;
        System.arraycopy(lyr, 0, f2, 10, lyr.length);
        byte[] v23 = new byte[10 + f2.length];
        v23[0] = 'I'; v23[1] = 'D'; v23[2] = '3'; v23[3] = 3;
        v23[9] = (byte) f2.length;
        System.arraycopy(f2, 0, v23, 10, f2.length);
        eq("id3r latin-1 uslt with descriptor", "La la", Id3Reader.read(v23).lyrics);

        eq("id3r null input", "", Id3Reader.read(null).title);
        eq("id3r not a tag", "", Id3Reader.read(new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}).title);
        eq("id3r headLength of non-tag", 0, Id3Reader.headLength(new byte[10]));
        boolean threw = false;
        try {
            for (int n = 0; n < tag.length; n += 3) Id3Reader.read(Arrays.copyOf(tag, n));
            byte[] junk = tag.clone();
            for (int k = 10; k < junk.length; k += 7) junk[k] = (byte) (junk[k] ^ 0x5A);
            Id3Reader.read(junk);
        } catch (Throwable e) {
            threw = true;
        }
        check("id3r never throws on truncated or corrupt data", !threw);
    }

    // ------------------------------------------------------------------ M3U
    static void m3uTests() {
        String text = "\uFEFF#EXTM3U\r\n#EXTINF:215,Daft Punk - One More Time\r\n/storage/emulated/0/Music/One More Time.mp3\r\n"
            + "\r\n#EXTINF:-1,No Artist Title\r\nMusic\\Sub\\track two.flac\r\nplain.mp3\n#EXTVLCOPT:foo\nhttp://x/y.mp3";
        List<M3u.Entry> e = M3u.parse(text);
        eq("m3u count", 4, e.size());
        eq("m3u artist", "Daft Punk", e.get(0).artist);
        eq("m3u title", "One More Time", e.get(0).title);
        eq("m3u duration", 215L, e.get(0).durationSec);
        eq("m3u base name", "One More Time", e.get(0).baseName());
        eq("m3u windows path base name", "track two", e.get(1).baseName());
        eq("m3u title without artist", "No Artist Title", e.get(1).title);
        eq("m3u unknown duration", -1L, e.get(2).durationSec);
        eq("m3u no EXTINF title", "", e.get(2).title);
        eq("m3u url kept", "http://x/y.mp3", e.get(3).path);
        eq("m3u null", 0, M3u.parse(null).size());

        List<String> paths = Arrays.asList("Music/a.mp3", "Music/b.mp3");
        String out = M3u.write(paths, Arrays.asList("A", ""), Arrays.asList("One", "Two"), Arrays.asList(60L, -1L));
        check("m3u header", out.startsWith("#EXTM3U\n"));
        List<M3u.Entry> back = M3u.parse(out);
        eq("m3u roundtrip count", 2, back.size());
        eq("m3u roundtrip artist", "A", back.get(0).artist);
        eq("m3u roundtrip title2", "Two", back.get(1).title);
        eq("m3u roundtrip path", "Music/b.mp3", back.get(1).path);
    }
}
