package com.musicconverter.app.core;

import java.util.Locale;

/** Progress and time-remaining maths for converting several songs at the same time. Pure Java. */
public final class Progress {

    private Progress() {}

    /**
     * Overall progress 0..1: finished songs plus the partial progress of the ones in flight.
     *
     * @param done            songs fully finished (converted, skipped or failed)
     * @param total           songs in the playlist
     * @param activePercents  0..100 progress of each song currently being converted (may be null)
     */
    public static float overall(int done, int total, float[] activePercents) {
        if (total <= 0) return 0f;
        double units = Math.max(0, done);
        if (activePercents != null) {
            for (float p : activePercents) {
                double clamped = Math.max(0.0, Math.min(100.0, p));
                units += clamped / 100.0;
            }
        }
        double fraction = units / total;
        if (fraction < 0) return 0f;
        if (fraction > 1) return 1f;
        return (float) fraction;
    }

    /**
     * Estimated seconds left, from the time spent so far and how much work is done.
     * Returns -1 while there is too little information to say (less than half a song's worth).
     */
    public static long etaSeconds(long elapsedMs, double completedUnits, int total) {
        if (total <= 0 || elapsedMs <= 0 || completedUnits < 0.5) return -1;
        double remainingUnits = Math.max(0.0, total - completedUnits);
        double msPerUnit = elapsedMs / completedUnits;
        return Math.round(msPerUnit * remainingUnits / 1000.0);
    }

    /** "45 s", "3 min", "1 h 05 min" - or "" when unknown (negative). */
    public static String formatEta(long seconds) {
        if (seconds < 0) return "";
        if (seconds < 60) return Math.max(seconds, 1) + " s";
        long minutes = (seconds + 30) / 60;
        if (minutes < 60) return minutes + " min";
        long hours = minutes / 60;
        long rest = minutes % 60;
        return String.format(Locale.ROOT, "%d h %02d min", hours, rest);
    }
}
