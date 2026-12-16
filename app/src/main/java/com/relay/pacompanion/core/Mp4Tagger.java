package com.relay.pacompanion.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Adds iTunes-style tags (title, artist, album, genre, lyrics, cover) to a fragmented MP4/M4A
 * (what YouTube serves as audio) WITHOUT touching the audio: only the small "moov" header box is
 * rebuilt, so a streaming proxy can present "tagged file = new header + original bytes shifted by delta".
 *
 * Only fragmented files are handled (they have an "mvex" box). In those, fragment offsets are relative
 * to each fragment, so inserting bytes into moov does not break anything. Anything else returns null
 * and the caller streams the file untouched.
 */
public final class Mp4Tagger {
    private Mp4Tagger() {}

    public static final class Tags {
        public String title = "", artist = "", albumArtist = "", album = "", genre = "", lyrics = "";
        public byte[] coverJpeg;
    }

    /** The tagged file is: [header] + original bytes from [originalEnd] onwards. */
    public static final class Plan {
        public final byte[] header;
        public final long originalEnd;
        public final long delta;

        Plan(byte[] header, long originalEnd) {
            this.header = header;
            this.originalEnd = originalEnd;
            this.delta = header.length - originalEnd;
        }
    }

    /**
     * @param head the first bytes of the file; must reach past the end of the moov box
     * @return the plan, or null when the file can't be tagged this way (not fragmented, moov too far in, ...)
     */
    public static Plan plan(byte[] head, int len, Tags tags) {
        int moovStart = -1, moovEnd = -1;
        long pos = 0;
        while (pos + 8 <= len) {
            int p = (int) pos;
            long size = u32(head, p);
            String type = fourcc(head, p + 4);
            if (size < 8) return null; // 0 = "to end of file", 1 = 64-bit size: not handled
            if (type.equals("mdat")) return null; // media before moov: not a streaming layout
            if (type.equals("moov")) {
                if (pos + size > len) return null;
                moovStart = p;
                moovEnd = (int) (pos + size);
                break;
            }
            pos += size;
        }
        if (moovStart < 0) return null;

        ByteArrayOutputStream kids = new ByteArrayOutputStream();
        boolean fragmented = false;
        int c = moovStart + 8;
        while (c + 8 <= moovEnd) {
            long csize = u32(head, c);
            String ctype = fourcc(head, c + 4);
            if (csize < 8 || c + csize > moovEnd) return null;
            if (ctype.equals("mvex")) fragmented = true;
            if (!ctype.equals("udta")) kids.write(head, c, (int) csize); // our own udta replaces any old one
            c += (int) csize;
        }
        if (!fragmented) return null;

        byte[] udta = buildUdta(tags);
        kids.write(udta, 0, udta.length);
        byte[] moov = box("moov", kids.toByteArray());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(head, 0, moovStart); // ftyp (and anything else before moov) unchanged
        out.write(moov, 0, moov.length);
        return new Plan(out.toByteArray(), moovEnd);
    }

    // ---- tag boxes ---------------------------------------------------------------------------

    static byte[] buildUdta(Tags t) {
        ByteArrayOutputStream ilst = new ByteArrayOutputStream();
        text(ilst, new byte[]{(byte) 0xA9, 'n', 'a', 'm'}, t.title);
        text(ilst, new byte[]{(byte) 0xA9, 'A', 'R', 'T'}, t.artist);
        text(ilst, new byte[]{'a', 'A', 'R', 'T'}, t.albumArtist);
        text(ilst, new byte[]{(byte) 0xA9, 'a', 'l', 'b'}, t.album);
        text(ilst, new byte[]{(byte) 0xA9, 'g', 'e', 'n'}, t.genre);
        text(ilst, new byte[]{(byte) 0xA9, 'l', 'y', 'r'}, t.lyrics);
        if (t.coverJpeg != null && t.coverJpeg.length > 0) {
            byte[] data = box("data", join(u32(13), u32(0), t.coverJpeg)); // 13 = JPEG
            byte[] covr = box(new byte[]{'c', 'o', 'v', 'r'}, data);
            ilst.write(covr, 0, covr.length);
        }
        byte[] hdlr = box("hdlr", join(
            new byte[4], new byte[4], ascii("mdir"), ascii("appl"), new byte[8], new byte[]{0}));
        byte[] meta = box("meta", join(new byte[4], hdlr, box("ilst", ilst.toByteArray())));
        return box("udta", meta);
    }

    private static void text(ByteArrayOutputStream out, byte[] type, String value) {
        if (value == null || value.trim().isEmpty()) return;
        byte[] data = box("data", join(u32(1), u32(0), value.getBytes(StandardCharsets.UTF_8))); // 1 = UTF-8
        byte[] item = box(type, data);
        out.write(item, 0, item.length);
    }

    // ---- byte helpers ------------------------------------------------------------------------

    private static byte[] box(String type, byte[] payload) { return box(ascii(type), payload); }

    private static byte[] box(byte[] type, byte[] payload) {
        return join(u32(payload.length + 8), type, payload);
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }

    private static byte[] u32(long v) {
        return new byte[]{(byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v};
    }

    private static byte[] join(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    private static long u32(byte[] d, int at) {
        return ((d[at] & 0xFFL) << 24) | ((d[at + 1] & 0xFFL) << 16) | ((d[at + 2] & 0xFFL) << 8) | (d[at + 3] & 0xFFL);
    }

    private static String fourcc(byte[] d, int at) {
        return new String(d, at, 4, StandardCharsets.ISO_8859_1);
    }
}
