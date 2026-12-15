package com.musicconverter.app.core;

import java.util.ArrayList;
import java.util.List;

/** Reads and writes M3U / M3U8 playlists. Pure Java. */
public final class M3u {

    private M3u() {}

    public static final class Entry {
        public final String path;      // as written in the file (may be a path, relative path or URL)
        public final String title;     // from #EXTINF, may be empty
        public final String artist;    // from #EXTINF "Artist - Title", may be empty
        public final long durationSec; // from #EXTINF, -1 when unknown

        public Entry(String path, String artist, String title, long durationSec) {
            this.path = path; this.artist = artist; this.title = title; this.durationSec = durationSec;
        }

        /** The file name part of [path] without folders or extension. */
        public String baseName() {
            String p = path.replace('\\', '/');
            int slash = p.lastIndexOf('/');
            String name = slash >= 0 ? p.substring(slash + 1) : p;
            int dot = name.lastIndexOf('.');
            return dot > 0 ? name.substring(0, dot) : name;
        }
    }

    public static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<Entry>();
        if (text == null) return out;
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String artist = "", title = "";
        long dur = -1;
        for (String raw : text.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#")) {
                if (line.regionMatches(true, 0, "#EXTINF:", 0, 8)) {
                    String rest = line.substring(8);
                    int comma = rest.indexOf(',');
                    String head = comma >= 0 ? rest.substring(0, comma) : rest;
                    String name = comma >= 0 ? rest.substring(comma + 1).trim() : "";
                    try {
                        String num = head.trim().split("\\s+")[0];
                        dur = (long) Double.parseDouble(num);
                    } catch (Exception e) {
                        dur = -1;
                    }
                    int dash = name.indexOf(" - ");
                    if (dash > 0) { artist = name.substring(0, dash).trim(); title = name.substring(dash + 3).trim(); }
                    else { artist = ""; title = name; }
                }
                continue;
            }
            out.add(new Entry(line, artist, title, dur));
            artist = ""; title = ""; dur = -1;
        }
        return out;
    }

    /** Builds an extended M3U8 (UTF-8) playlist. Parallel lists must be the same length. */
    public static String write(List<String> paths, List<String> artists, List<String> titles, List<Long> durationsSec) {
        StringBuilder sb = new StringBuilder("#EXTM3U\n");
        for (int i = 0; i < paths.size(); i++) {
            String a = artists.get(i) == null ? "" : artists.get(i).replace('\n', ' ');
            String t = titles.get(i) == null ? "" : titles.get(i).replace('\n', ' ');
            long d = durationsSec.get(i) == null ? -1 : durationsSec.get(i);
            String name = a.isEmpty() ? t : a + " - " + t;
            sb.append("#EXTINF:").append(d).append(',').append(name).append('\n');
            sb.append(paths.get(i)).append('\n');
        }
        return sb.toString();
    }
}
