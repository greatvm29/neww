package com.musicconverter.app.core;

import java.util.Locale;

/**
 * Understands yt-dlp error messages: which failures are worth retrying with another YouTube
 * client, and a short human-readable reason to show under a failed song. Pure Java.
 */
public final class YtErrors {

    private YtErrors() {}

    /** A different YouTube client can never fix these: the video itself is off limits. */
    private static final String[] PERMANENT = {
        "private video", "video unavailable", "this video is unavailable", "this video is not available",
        "has been removed", "account associated with this video has been terminated", "copyright",
        "members-only", "members only", "join this channel", "confirm your age", "age-restricted",
        "age restricted", "inappropriate for some users", "available in your country",
        "blocked it in your country", "who has blocked it", "premium members", "live event will begin",
        "this live event", "is not a valid url", "unsupported url"
    };

    /** Network is down or unreachable: retrying immediately will not help. */
    private static final String[] NETWORK = {
        "timed out", "name or service not known", "network is unreachable", "no address associated",
        "unable to resolve", "temporary failure in name resolution", "connection refused",
        "connection reset", "no route to host", "unknownhostexception"
    };

    private static boolean has(String lower, String[] needles) {
        for (String n : needles) if (lower.contains(n)) return true;
        return false;
    }

    private static String lower(String raw) {
        return raw == null ? "" : raw.toLowerCase(Locale.ROOT);
    }

    /** True if trying again with a different YouTube client might succeed. */
    public static boolean retryable(String raw) {
        String l = lower(raw);
        return !has(l, PERMANENT) && !has(l, NETWORK);
    }

    /** Short explanation of a failure, in plain words. */
    public static String friendly(String raw) {
        String l = lower(raw);
        if (l.contains("private video")) return "Private video";
        if (l.contains("confirm your age") || l.contains("age-restricted") || l.contains("age restricted")
                || l.contains("inappropriate for some users")) {
            return "Age-restricted video (YouTube requires sign-in)";
        }
        if (l.contains("available in your country") || l.contains("blocked it in your country")
                || l.contains("who has blocked it")) {
            return "Not available in your country";
        }
        if (l.contains("members-only") || l.contains("members only") || l.contains("join this channel")
                || l.contains("premium members")) {
            return "Members-only / Premium-only video";
        }
        if (l.contains("live event") ) return "Live event that has not started or ended";
        if (l.contains("video unavailable") || l.contains("this video is unavailable")
                || l.contains("this video is not available") || l.contains("has been removed")
                || l.contains("copyright") || l.contains("terminated")) {
            return "Video unavailable or removed";
        }
        if (has(l, NETWORK)) return "Network problem - check your connection";
        if (l.contains("too many requests") || l.contains("http error 429")) {
            return "YouTube says too many requests - wait a few minutes";
        }
        if (l.contains("not a bot") || l.contains("sign in to confirm")) {
            return "YouTube asked for a bot check. Try mobile data or retry later";
        }
        if (l.contains("requested format is not available")) {
            return "YouTube offered no downloadable audio for this video. Retry later or tap Update yt-dlp";
        }
        if (l.contains("http error 403") || l.contains("forbidden")) {
            return "YouTube blocked the download (403). Retry later or tap Update yt-dlp";
        }
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) return "Download failed";
        return text.length() > 160 ? text.substring(0, 160) : text;
    }
}
