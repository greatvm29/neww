package com.musicconverter.app.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/** Test helper: exposes the core to shell scripts. */
public class Cli {
    static String arg(String[] a, int i) { return a[i].equals("-") ? "" : a[i]; }

    public static void main(String[] a) throws Exception {
        if (a[0].equals("duration")) {
            System.out.printf(java.util.Locale.ROOT, "%.3f%n", Mp3Info.durationSeconds(Files.readAllBytes(Paths.get(a[1]))));
        } else if (a[0].equals("tag")) {
            // tag in out title artist albumArtist album genre lyricsFile coverFile
            Id3Writer.Tags t = new Id3Writer.Tags();
            t.title = arg(a, 3); t.artist = arg(a, 4); t.albumArtist = arg(a, 5);
            t.album = arg(a, 6); t.genre = arg(a, 7);
            if (!a[8].equals("-")) t.lyrics = new String(Files.readAllBytes(Paths.get(a[8])), StandardCharsets.UTF_8);
            if (!a[9].equals("-")) t.coverJpeg = Files.readAllBytes(Paths.get(a[9]));
            Files.write(Paths.get(a[2]), Id3Writer.retag(Files.readAllBytes(Paths.get(a[1])), t));
        } else if (a[0].equals("pipeline")) {
            // pipeline in out title artist recTitle recArtist recDuration plainFile syncedFile
            byte[] mp3 = Files.readAllBytes(Paths.get(a[1]));
            double audio = Mp3Info.durationSeconds(mp3);
            LyricsChooser.Record r = new LyricsChooser.Record();
            r.track = a[5]; r.artist = a[6]; r.durationSeconds = Double.parseDouble(a[7]);
            r.plain = new String(Files.readAllBytes(Paths.get(a[8])), StandardCharsets.UTF_8);
            r.synced = new String(Files.readAllBytes(Paths.get(a[9])), StandardCharsets.UTF_8);
            LyricsChooser.Choice c = LyricsChooser.pick(a[3], a[4], audio, java.util.Collections.singletonList(r));
            Id3Writer.Tags t = new Id3Writer.Tags();
            t.title = a[3]; t.artist = a[4]; t.albumArtist = a[4];
            if (c != null) t.lyrics = c.text;
            Files.write(Paths.get(a[2]), Id3Writer.retag(mp3, t));
            System.out.printf(java.util.Locale.ROOT, "audio=%.2fs choice=%s%n", audio, c == null ? "none" : (c.synced ? "synced" : "plain"));
        } else if (a[0].equals("readtags")) {
            // Reads tags the way the player does: only the tag bytes at the head of the file.
            byte[] all = Files.readAllBytes(Paths.get(a[1]));
            int n = Id3Reader.headLength(java.util.Arrays.copyOf(all, 10));
            Id3Reader.Info i = Id3Reader.read(java.util.Arrays.copyOf(all, Math.min(n, all.length)));
            System.out.println("v=" + i.versionMajor + "|title=" + i.title + "|artist=" + i.artist + "|album=" + i.album
                + "|lyricLines=" + Lrc.parse(i.lyrics).size() + "|lyricsHasArabic=" + i.lyrics.contains("\u062d\u0628\u064a\u0628\u064a")
                + "|cover=" + i.hasCover);
        } else if (a[0].equals("filename")) {
            System.out.println(FileNames.fileName(a[1], a[2]));
        }
    }
}
