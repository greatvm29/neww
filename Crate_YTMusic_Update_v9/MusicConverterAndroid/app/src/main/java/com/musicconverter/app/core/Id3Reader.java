package com.musicconverter.app.core;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * Reads the text tags and lyrics out of an ID3v2.2 / 2.3 / 2.4 tag at the start of an MP3
 * (what the converter writes, and what most MP3s carry). Pure Java, never throws on bad data.
 */
public final class Id3Reader {

    private Id3Reader() {}

    public static final class Info {
        public String title = "";
        public String artist = "";
        public String album = "";
        public String albumArtist = "";
        public String genre = "";
        public String composer = "";
        public String year = "";
        /** Raw lyrics text from USLT: plain, or LRC text when it carries [mm:ss.xx] stamps. */
        public String lyrics = "";
        public boolean hasCover = false;
        public int versionMajor = 0;
    }

    /** Reads at most [d].length bytes (callers pass just the head of the file, see {@link #headLength}). */
    public static Info read(byte[] d) {
        Info info = new Info();
        if (d == null || d.length < 10 || d[0] != 'I' || d[1] != 'D' || d[2] != '3') return info;
        int major = d[3] & 0xFF;
        info.versionMajor = major;
        if (major < 2 || major > 4) return info;
        int flags = d[5] & 0xFF;
        long size = ((d[6] & 0x7F) << 21) | ((d[7] & 0x7F) << 14) | ((d[8] & 0x7F) << 7) | (d[9] & 0x7F);
        int end = (int) Math.min((long) d.length, 10L + size);
        int pos = 10;
        if ((flags & 0x40) != 0 && major >= 3 && pos + 4 <= end) { // extended header
            int ext = major == 4 ? syncSafe(d, pos) : be32(d, pos) + 4;
            if (ext > 0 && pos + ext <= end) pos += ext;
        }
        boolean unsync = (flags & 0x80) != 0;
        int idLen = major == 2 ? 3 : 4;
        int hdr = major == 2 ? 6 : 10;
        while (pos + hdr <= end) {
            if (d[pos] == 0) break; // padding
            String id = new String(d, pos, idLen, StandardCharsets.ISO_8859_1);
            int len;
            if (major == 2) len = ((d[pos + 3] & 0xFF) << 16) | ((d[pos + 4] & 0xFF) << 8) | (d[pos + 5] & 0xFF);
            else if (major == 3) len = be32(d, pos + 4);
            else len = syncSafe(d, pos + 4);
            int bodyStart = pos + hdr;
            if (len < 0 || bodyStart + len > end) break;
            int fflags = major == 2 ? 0 : (d[pos + 8] & 0xFF) << 8 | (d[pos + 9] & 0xFF);
            byte[] body = new byte[len];
            System.arraycopy(d, bodyStart, body, 0, len);
            if (unsync || (major == 4 && (fflags & 0x0002) != 0)) body = removeUnsync(body);
            apply(info, id, body);
            pos = bodyStart + len;
        }
        return info;
    }

    /** How many bytes from the start of the file hold the tag (header + body), capped at [cap]. */
    public static int headLength(byte[] first10) {
        if (first10 == null || first10.length < 10 || first10[0] != 'I' || first10[1] != 'D' || first10[2] != '3') return 0;
        long size = ((first10[6] & 0x7F) << 21) | ((first10[7] & 0x7F) << 14) | ((first10[8] & 0x7F) << 7) | (first10[9] & 0x7F);
        return (int) Math.min(Integer.MAX_VALUE - 16, 10L + size);
    }

    private static void apply(Info info, String id, byte[] body) {
        if (id.equals("TIT2") || id.equals("TT2")) info.title = text(body);
        else if (id.equals("TPE1") || id.equals("TP1")) info.artist = text(body);
        else if (id.equals("TALB") || id.equals("TAL")) info.album = text(body);
        else if (id.equals("TPE2") || id.equals("TP2")) info.albumArtist = text(body);
        else if (id.equals("TCON") || id.equals("TCO")) info.genre = cleanGenre(text(body));
        else if (id.equals("TCOM") || id.equals("TCM")) info.composer = text(body);
        else if (id.equals("TYER") || id.equals("TYE") || id.equals("TDRC")) { if (info.year.isEmpty()) info.year = text(body); }
        else if (id.equals("USLT") || id.equals("ULT")) { if (info.lyrics.isEmpty()) info.lyrics = lyricsText(body); }
        else if (id.equals("APIC") || id.equals("PIC")) info.hasCover = true;
    }

    private static String cleanGenre(String g) {
        String s = g.trim();
        if (s.startsWith("(") && s.indexOf(')') > 0) {
            String rest = s.substring(s.indexOf(')') + 1).trim();
            return rest; // numeric ID3v1 genre codes are not mapped; show nothing rather than a number
        }
        return s;
    }

    /** Text frame: encoding byte + text. Returns the first value when several are NUL-separated. */
    static String text(byte[] b) {
        if (b.length < 2) return "";
        int enc = b[0] & 0xFF;
        String s = decode(b, 1, b.length - 1, enc);
        int nul = s.indexOf('\u0000');
        if (nul >= 0) s = s.substring(0, nul);
        return s.trim();
    }

    /** USLT body: encoding, 3-byte language, descriptor (terminated), then the lyrics text. */
    static String lyricsText(byte[] b) {
        if (b.length < 5) return "";
        int enc = b[0] & 0xFF;
        int pos = 4; // skip encoding + language
        boolean wide = enc == 1 || enc == 2;
        // skip the content descriptor up to its terminator
        if (wide) {
            while (pos + 1 < b.length && !(b[pos] == 0 && b[pos + 1] == 0)) pos += 2;
            pos += 2;
        } else {
            while (pos < b.length && b[pos] != 0) pos++;
            pos += 1;
        }
        if (pos >= b.length) return "";
        // The descriptor of a UTF-16 frame carries its own BOM; the body's BOM follows the terminator.
        String s = decode(b, pos, b.length - pos, enc);
        return s.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private static String decode(byte[] b, int off, int len, int enc) {
        if (len <= 0) return "";
        Charset cs;
        switch (enc) {
            case 1: {
                if (len >= 2 && (b[off] & 0xFF) == 0xFE && (b[off + 1] & 0xFF) == 0xFF) {
                    return new String(b, off + 2, len - 2, StandardCharsets.UTF_16BE);
                }
                if (len >= 2 && (b[off] & 0xFF) == 0xFF && (b[off + 1] & 0xFF) == 0xFE) {
                    return new String(b, off + 2, len - 2, StandardCharsets.UTF_16LE);
                }
                cs = StandardCharsets.UTF_16LE;
                break;
            }
            case 2: cs = StandardCharsets.UTF_16BE; break;
            case 3: cs = StandardCharsets.UTF_8; break;
            default: cs = StandardCharsets.ISO_8859_1; break;
        }
        return new String(b, off, len, cs);
    }

    private static int be32(byte[] d, int p) {
        return ((d[p] & 0xFF) << 24) | ((d[p + 1] & 0xFF) << 16) | ((d[p + 2] & 0xFF) << 8) | (d[p + 3] & 0xFF);
    }

    private static int syncSafe(byte[] d, int p) {
        return ((d[p] & 0x7F) << 21) | ((d[p + 1] & 0x7F) << 14) | ((d[p + 2] & 0x7F) << 7) | (d[p + 3] & 0x7F);
    }

    private static byte[] removeUnsync(byte[] in) {
        byte[] out = new byte[in.length];
        int n = 0;
        for (int i = 0; i < in.length; i++) {
            out[n++] = in[i];
            if ((in[i] & 0xFF) == 0xFF && i + 1 < in.length && in[i + 1] == 0) i++;
        }
        return java.util.Arrays.copyOf(out, n);
    }
}
