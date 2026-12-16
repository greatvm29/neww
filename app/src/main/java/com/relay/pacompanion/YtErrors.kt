package com.relay.pacompanion

/** Understands yt-dlp error text: which failures are worth retrying, and a short human reason. */
object YtErrors {
    private val PERMANENT = listOf(
        "private video", "video unavailable", "this video is unavailable", "this video is not available",
        "has been removed", "terminated", "copyright", "members-only", "members only", "join this channel",
        "confirm your age", "age-restricted", "age restricted", "inappropriate for some users",
        "available in your country", "blocked it in your country", "who has blocked it", "premium members",
        "live event", "unsupported url"
    )
    private val NETWORK = listOf(
        "timed out", "name or service not known", "network is unreachable", "no address associated",
        "unable to resolve", "temporary failure in name resolution", "connection refused",
        "connection reset", "no route to host", "unknownhostexception"
    )

    fun retryable(raw: String): Boolean {
        val l = raw.lowercase()
        return PERMANENT.none { l.contains(it) } && NETWORK.none { l.contains(it) }
    }

    fun friendly(raw: String): String {
        val l = raw.lowercase()
        return when {
            l.contains("private video") -> "Private video"
            l.contains("confirm your age") || l.contains("age-restricted") || l.contains("age restricted") ||
                l.contains("inappropriate for some users") -> "Age-restricted video (YouTube wants a sign-in)"
            l.contains("available in your country") || l.contains("blocked it in your country") ||
                l.contains("who has blocked it") -> "Not available in your country"
            l.contains("members-only") || l.contains("members only") || l.contains("premium members") ->
                "Members-only video"
            l.contains("live event") -> "Live event that hasn't started or has ended"
            l.contains("video unavailable") || l.contains("this video is unavailable") ||
                l.contains("this video is not available") || l.contains("has been removed") ||
                l.contains("copyright") || l.contains("terminated") -> "Video unavailable or removed"
            NETWORK.any { l.contains(it) } -> "Network problem - check your connection"
            l.contains("too many requests") || l.contains("http error 429") ->
                "YouTube says too many requests - wait a few minutes"
            l.contains("not a bot") || l.contains("sign in to confirm") ->
                "YouTube asked for a bot check. Try mobile data or retry later"
            l.contains("requested format is not available") ->
                "YouTube offered no audio for this video. Retry later or update yt-dlp (Setup tab)"
            l.contains("http error 403") || l.contains("forbidden") ->
                "YouTube blocked the request (403). Retry later or update yt-dlp (Setup tab)"
            raw.isBlank() -> "Could not load this song"
            else -> raw.trim().take(160)
        }
    }

    /** Boils a long yt-dlp error down to the one line that matters. */
    fun summarize(e: Throwable): String {
        val text = e.message ?: e.toString()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val line = lines.lastOrNull { it.startsWith("ERROR") } ?: lines.lastOrNull() ?: e.javaClass.simpleName
        return line.removePrefix("ERROR:").trim().take(220)
    }
}
