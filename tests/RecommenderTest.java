import com.relay.pacompanion.core.Recommender;
import com.relay.pacompanion.core.Recommender.*;
import java.util.*;

/** Plain assertions (no JUnit), run by tests/run_core.sh. */
public class RecommenderTest {
    static int failed = 0;
    static final long DAY = 86_400_000L;
    static final long NOW = 1_800_000_000_000L;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "  ok   " : "  FAIL ") + name);
        if (!ok) failed++;
    }

    static Event ev(String id, String title, String artist, String genre, String verb, double w, double daysAgo) {
        return new Event(id, title, artist, genre, verb, w, NOW - (long) (daysAgo * DAY));
    }

    static Candidate cand(String id, String title, String artist, String genre) {
        Candidate c = new Candidate();
        c.id = id; c.title = title; c.artist = artist; c.genre = genre;
        return c;
    }

    static List<String> ids(List<Scored> l) {
        List<String> out = new ArrayList<>();
        for (Scored s : l) out.add(s.candidate.id);
        return out;
    }

    public static void main(String[] a) {
        // --- profile: affinity, decay, exclusions ---
        List<Event> events = new ArrayList<>();
        events.add(ev("s1", "Song One", "Artist A", "Pop", "saved", 3.0, 1));
        events.add(ev("s2", "Song Two", "Artist A", "Pop", "played", 1.0, 2));
        events.add(ev("s3", "Song Three", "Artist B", "Rock", "played", 1.0, 2));
        events.add(ev("old", "Ancient", "Artist C", "Jazz", "saved", 3.0, 200)); // 200 days ago: nearly forgotten
        events.add(ev("bad", "Awful", "Artist D", "Metal", "played", 1.0, 3));
        events.add(ev("bad", "Awful", "Artist D", "Metal", "disliked", -5.0, 3));
        Profile p = Recommender.profile(events, NOW, Recommender.HALF_LIFE_DAYS);

        check("favourite artist has the highest affinity", p.artistAffinity("Artist A") > p.artistAffinity("Artist B"));
        check("affinity is within -1..1", p.artistAffinity("Artist A") <= 1.0 && p.artistAffinity("Artist D") >= -1.0);
        check("old events fade (200 days)", p.artistAffinity("Artist C") < 0.01);
        check("a rejected artist goes negative", p.artistAffinity("Artist D") < 0);
        check("unknown artist is neutral", p.artistAffinity("Nobody") == 0.0);
        check("matching is case/punctuation-insensitive", p.artistAffinity("ARTIST a!") == p.artistAffinity("Artist A"));
        check("top artists, best first", p.topArtists(2).get(0).equals("Artist A"));
        check("top genre", p.topGenres(1).get(0).equals("Pop"));

        // --- seeds: one per artist, best first ---
        List<Event> seeds = Recommender.pickSeeds(events, NOW, 3);
        check("seeds: best song first (the saved one)", seeds.get(0).songId.equals("s1"));
        check("seeds: one per artist", seeds.size() == 2 || seeds.get(1).artist.equals("Artist B"));
        check("seeds: never a rejected song", !ids2(seeds).contains("bad"));
        check("seeds: keep the verb for the explanation", seeds.get(0).verb.equals("saved"));

        // --- ranking ---
        List<Candidate> cs = new ArrayList<>();
        Candidate fav = cand("c1", "New by A", "Artist A", "Pop");
        Candidate stranger = cand("c2", "New by Z", "Artist Z", "Pop");
        Candidate related = cand("c3", "By related", "Artist R", "Rock"); related.relatedRank = 0; related.relatedTo = "Artist B";
        Candidate mixed = cand("c4", "In many mixes", "Artist M", "Pop"); mixed.mixSeeds = 3; mixed.mixPosition = 0.1; mixed.seedTitle = "Song One"; mixed.seedVerb = "saved";
        Candidate played = cand("s2", "Song Two", "Artist A", "Pop");              // already played
        Candidate dupe = cand("dupe", "Song Three", "Artist B", "Rock");          // same song, other video id
        Candidate blocked = cand("bad", "Awful", "Artist D", "Metal");
        Candidate hated = cand("c9", "Other D song", "Artist D", "Metal");        // artist you keep rejecting
        Candidate queued = cand("q1", "Queued", "Artist Q", "Pop");
        cs.addAll(Arrays.asList(stranger, fav, related, mixed, played, dupe, blocked, hated, queued));
        Set<String> exclude = new HashSet<>(Collections.singleton("q1"));
        List<Scored> r = Recommender.rank(p, cs, exclude, 10, 2, 42);
        List<String> got = ids(r);

        check("excludes already-played songs", !got.contains("s2"));
        check("excludes the same song under another id", !got.contains("dupe"));
        check("excludes rejected songs", !got.contains("bad"));
        check("excludes artists you keep skipping", !got.contains("c9"));
        check("excludes Up Next / saved ids", !got.contains("q1"));
        check("favourite artist beats a stranger", got.indexOf("c1") < got.indexOf("c2"));
        check("songs in several of your mixes rank high", got.indexOf("c4") < got.indexOf("c2"));
        check("related artists beat strangers", got.indexOf("c3") < got.indexOf("c2"));
        check("deterministic for the same seed", ids(Recommender.rank(p, cs, exclude, 10, 2, 42)).equals(got));

        for (Scored s : r) {
            if (s.candidate.id.equals("c1")) check("reason: favourite artist", s.reason.equals("More from Artist A"));
            if (s.candidate.id.equals("c4")) check("reason: fits several songs", s.reason.equals("Fits 3 songs you like"));
            if (s.candidate.id.equals("c3")) check("reason: related artist", s.reason.equals("Similar to Artist B"));
        }

        // --- variety: cap per artist ---
        List<Candidate> many = new ArrayList<>();
        for (int i = 0; i < 6; i++) many.add(cand("a" + i, "A song " + i, "Artist A", "Pop"));
        for (int i = 0; i < 3; i++) many.add(cand("x" + i, "X song " + i, "Artist X" + i, "Pop"));
        List<Scored> varied = Recommender.rank(p, many, new HashSet<String>(), 6, 2, 7);
        int fromA = 0;
        for (Scored s : varied) if (s.candidate.artist.equals("Artist A")) fromA++;
        check("at most 2 per artist", fromA <= 2);
        check("still fills the list from other artists", varied.size() == 5); // 2 from A + 3 others

        // --- cold start ---
        Profile empty = Recommender.profile(new ArrayList<Event>(), NOW, 21);
        check("cold start: no crash, mix-only candidates still rank",
            !Recommender.rank(empty, Arrays.asList(mixed, stranger), new HashSet<String>(), 5, 2, 1).isEmpty());
        check("cold start: seeds empty", Recommender.pickSeeds(new ArrayList<Event>(), NOW, 3).isEmpty());

        System.out.println(failed == 0 ? "ALL RECOMMENDER TESTS PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }

    static List<String> ids2(List<Event> l) {
        List<String> out = new ArrayList<>();
        for (Event e : l) out.add(e.songId);
        return out;
    }
}
