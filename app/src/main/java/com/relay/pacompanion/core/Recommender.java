package com.relay.pacompanion.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * On-device recommendations. No network, no Android: it only scores what it is given.
 *
 *  1. profile():   turns the listening history (plays, queues, saves, finishes, skips, "not for me")
 *                  into per-artist and per-genre affinity, newest events counting more
 *                  (exponential decay, half-life 21 days).
 *  2. pickSeeds(): the few songs that best represent the current taste, one per artist.
 *  3. rank():      scores candidates and picks a varied top list.
 *
 * A candidate scores well when its artist/genre match what you like, when YouTube's mixes for several of
 * your seed songs all contain it, and when its artist is "related" (Deezer) to your top artists. New
 * artists get a small discovery bonus. Songs you already know, saved, queued or rejected are left out.
 */
public final class Recommender {
    private Recommender() {}

    public static final double HALF_LIFE_DAYS = 21.0;
    private static final double DAY_MS = 86_400_000.0;

    // ---- input types -------------------------------------------------------------------------

    public static final class Event {
        public String songId = "", title = "", artist = "", genre = "", verb = "played";
        public double weight;
        public long timeMs;

        public Event() {}

        public Event(String songId, String title, String artist, String genre, String verb, double weight, long timeMs) {
            this.songId = songId; this.title = title; this.artist = artist; this.genre = genre;
            this.verb = verb; this.weight = weight; this.timeMs = timeMs;
        }
    }

    public static final class Candidate {
        public String id = "", title = "", artist = "", genre = "";
        /** How many of your seed songs' YouTube mixes contain this song. */
        public int mixSeeds;
        /** Earliest position in any mix as a fraction (0 = first, 1 = last). */
        public double mixPosition = 1.0;
        /** Rank of its artist among artists related to your top artists (0 = closest), -1 if not related. */
        public int relatedRank = -1;
        /** For the explanation: the seed song, its verb ("saved"), and which of your artists it is related to. */
        public String seedTitle = "", seedVerb = "played", relatedTo = "";
    }

    public static final class Scored {
        public final Candidate candidate;
        public final double score;
        public final String reason;

        Scored(Candidate c, double score, String reason) {
            this.candidate = c; this.score = score; this.reason = reason;
        }
    }

    // ---- profile -----------------------------------------------------------------------------

    public static final class Profile {
        final Map<String, Double> artists = new HashMap<>();
        final Map<String, Double> genres = new HashMap<>();
        final Map<String, String> display = new HashMap<>();
        final Set<String> playedIds = new HashSet<>();
        final Set<String> blockedIds = new HashSet<>();
        final Set<String> knownKeys = new HashSet<>();
        double maxArtist, maxGenre;
        public int events;

        /** -1 (you keep skipping it) .. 0 (unknown) .. 1 (your favourite). */
        public double artistAffinity(String artist) { return scale(artists.get(norm(artist)), maxArtist); }

        public double genreAffinity(String genre) { return scale(genres.get(norm(genre)), maxGenre); }

        /** Display names of the artists you like most, best first. */
        public List<String> topArtists(int n) { return top(artists, n); }

        public List<String> topGenres(int n) { return top(genres, n); }

        private List<String> top(Map<String, Double> m, int n) {
            List<Map.Entry<String, Double>> list = new ArrayList<>(m.entrySet());
            Collections.sort(list, new Comparator<Map.Entry<String, Double>>() {
                @Override public int compare(Map.Entry<String, Double> a, Map.Entry<String, Double> b) {
                    return Double.compare(b.getValue(), a.getValue());
                }
            });
            List<String> out = new ArrayList<>();
            for (Map.Entry<String, Double> e : list) {
                if (e.getValue() <= 0 || out.size() >= n) break;
                String d = display.get(e.getKey());
                out.add(d != null ? d : e.getKey());
            }
            return out;
        }

        private static double scale(Double v, double max) {
            if (v == null || max <= 0) return 0;
            return Math.max(-1.0, Math.min(1.0, v / max));
        }
    }

    public static Profile profile(List<Event> events, long now, double halfLifeDays) {
        Profile p = new Profile();
        p.events = events.size();
        for (Event e : events) {
            double ageDays = Math.max(0, (now - e.timeMs) / DAY_MS);
            double w = e.weight * Math.pow(0.5, ageDays / halfLifeDays);
            String a = norm(e.artist);
            String g = norm(e.genre);
            if (!a.isEmpty() && !a.equals("unknown")) {
                add(p.artists, a, w);
                if (!p.display.containsKey(a)) p.display.put(a, e.artist.trim());
            }
            if (!g.isEmpty()) {
                add(p.genres, g, w);
                if (!p.display.containsKey(g)) p.display.put(g, e.genre.trim());
            }
            if (e.weight > 0) {
                if (!e.songId.isEmpty() && ageDays <= 30) p.playedIds.add(e.songId);
                if (!a.isEmpty()) p.knownKeys.add(a + "|" + norm(e.title));
            }
            if (e.weight <= -4.0 && !e.songId.isEmpty()) p.blockedIds.add(e.songId); // "not for me"
        }
        for (double v : p.artists.values()) p.maxArtist = Math.max(p.maxArtist, v);
        for (double v : p.genres.values()) p.maxGenre = Math.max(p.maxGenre, v);
        return p;
    }

    private static void add(Map<String, Double> m, String k, double w) {
        Double old = m.get(k);
        m.put(k, (old == null ? 0.0 : old) + w);
    }

    // ---- seeds -------------------------------------------------------------------------------

    /** The songs that best represent your current taste: highest recent weight, one per artist. */
    public static List<Event> pickSeeds(List<Event> events, long now, int n) {
        Map<String, Double> total = new HashMap<>();
        Map<String, Event> best = new HashMap<>();
        for (Event e : events) {
            if (e.songId.isEmpty()) continue;
            double w = e.weight * Math.pow(0.5, Math.max(0, (now - e.timeMs) / DAY_MS) / HALF_LIFE_DAYS);
            add(total, e.songId, w);
            Event cur = best.get(e.songId);
            if (cur == null || e.weight > cur.weight) best.put(e.songId, e);
        }
        List<Map.Entry<String, Double>> ranked = new ArrayList<>(total.entrySet());
        Collections.sort(ranked, new Comparator<Map.Entry<String, Double>>() {
            @Override public int compare(Map.Entry<String, Double> a, Map.Entry<String, Double> b) {
                return Double.compare(b.getValue(), a.getValue());
            }
        });
        List<Event> out = new ArrayList<>();
        Set<String> artists = new HashSet<>();
        for (Map.Entry<String, Double> r : ranked) {
            if (r.getValue() <= 0 || out.size() >= n) break;
            Event e = best.get(r.getKey());
            if (artists.add(norm(e.artist))) out.add(e);
        }
        return out;
    }

    // ---- ranking -----------------------------------------------------------------------------

    /**
     * @param exclude  ids to leave out (already in Up Next or saved)
     * @param maxPerArtist  at most this many songs by one artist in the result
     * @param seed  makes the small random shuffle repeatable (tests); use the time for variety
     */
    public static List<Scored> rank(Profile p, List<Candidate> cands, Set<String> exclude, int limit, int maxPerArtist, long seed) {
        List<Scored> pool = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Candidate c : cands) {
            if (c.id.isEmpty() || !seen.add(c.id)) continue;
            if (exclude.contains(c.id) || p.playedIds.contains(c.id) || p.blockedIds.contains(c.id)) continue;
            String key = norm(c.artist) + "|" + norm(c.title);
            if (p.knownKeys.contains(key)) continue; // a song you already know, under another video id
            double aff = p.artistAffinity(c.artist);
            if (aff <= -0.6) continue; // an artist you keep skipping
            pool.add(new Scored(c, base(p, c, aff, seed), reasonFor(c, aff)));
        }

        List<Scored> out = new ArrayList<>();
        Map<String, Integer> perArtist = new HashMap<>();
        Map<String, Integer> perGenre = new HashMap<>();
        while (out.size() < limit && !pool.isEmpty()) {
            Scored pick = null;
            double pickAdj = -1e9;
            for (Scored s : pool) {
                String a = norm(s.candidate.artist);
                String g = norm(s.candidate.genre);
                int na = perArtist.containsKey(a) ? perArtist.get(a) : 0;
                if (na >= maxPerArtist) continue;
                int ng = perGenre.containsKey(g) ? perGenre.get(g) : 0;
                double adj = s.score - 0.6 * na - (ng >= 2 ? 0.2 * (ng - 1) : 0.0); // variety
                if (adj > pickAdj) { pickAdj = adj; pick = s; }
            }
            if (pick == null) break;
            pool.remove(pick);
            out.add(pick);
            String a = norm(pick.candidate.artist), g = norm(pick.candidate.genre);
            perArtist.put(a, (perArtist.containsKey(a) ? perArtist.get(a) : 0) + 1);
            perGenre.put(g, (perGenre.containsKey(g) ? perGenre.get(g) : 0) + 1);
        }
        return out;
    }

    private static double base(Profile p, Candidate c, double artistAff, long seed) {
        double genreAff = p.genreAffinity(c.genre);
        double mix = 0;
        if (c.mixSeeds > 0) {
            // several of your songs' mixes contain it = strong signal; earlier in a mix = better
            mix = Math.min(1.0, 0.4 + 0.35 * (c.mixSeeds - 1)) * (1.0 - 0.5 * c.mixPosition);
        }
        double related = c.relatedRank >= 0 ? 1.0 / (1.0 + 0.25 * c.relatedRank) : 0;
        double novelty = (artistAff <= 0.05 && artistAff > -0.3) ? 0.25 : 0; // a little discovery
        double jitter = (new Random(seed ^ c.id.hashCode()).nextDouble() - 0.5) * 0.1;
        return 1.6 * artistAff + 1.0 * genreAff + 0.9 * mix + 0.7 * related + novelty + jitter;
    }

    private static String reasonFor(Candidate c, double artistAff) {
        if (artistAff >= 0.5) return "More from " + c.artist;
        if (c.mixSeeds > 1 && !c.seedTitle.isEmpty()) return "Fits " + c.mixSeeds + " songs you like";
        if (c.relatedRank >= 0 && !c.relatedTo.isEmpty()) return "Similar to " + c.relatedTo;
        if (c.mixSeeds > 0 && !c.seedTitle.isEmpty()) return "Because you " + c.seedVerb + " " + c.seedTitle;
        if (!c.genre.isEmpty()) return "Popular in " + c.genre;
        return "Recommended for you";
    }

    // ---- helpers -----------------------------------------------------------------------------

    /** Lower-case letters and digits only, so "Beyoncé - Halo (feat. X)" style differences don't split a key. */
    public static String norm(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        boolean space = false;
        for (char ch : s.toLowerCase(Locale.ROOT).toCharArray()) {
            if (Character.isLetterOrDigit(ch)) { b.append(ch); space = false; }
            else if (!space && b.length() > 0) { b.append(' '); space = true; }
        }
        return b.toString().trim();
    }
}
