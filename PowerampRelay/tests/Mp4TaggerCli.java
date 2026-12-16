import com.relay.pacompanion.core.Mp4Tagger;
import java.nio.file.*;

/** usage: Mp4TaggerCli in.m4a out.m4a cover.jpg  -> writes the tagged file a streaming proxy would serve */
public class Mp4TaggerCli {
    public static void main(String[] a) throws Exception {
        byte[] file = Files.readAllBytes(Paths.get(a[0]));
        Mp4Tagger.Tags t = new Mp4Tagger.Tags();
        t.title = "Test Title \u00e9\u4e2d"; t.artist = "Test Artist"; t.albumArtist = "Test Artist";
        t.album = "Test Album"; t.genre = "Pop";
        t.lyrics = "[00:01.00]first line\n[00:05.50]second line";
        t.coverJpeg = Files.readAllBytes(Paths.get(a[2]));
        int headLen = Math.min(file.length, 256 * 1024);
        Mp4Tagger.Plan plan = Mp4Tagger.plan(file, headLen, t);
        if (plan == null) { System.out.println("PLAN NULL"); System.exit(2); }
        byte[] out = new byte[(int) (file.length + plan.delta)];
        System.arraycopy(plan.header, 0, out, 0, plan.header.length);
        System.arraycopy(file, (int) plan.originalEnd, out, plan.header.length, (int) (file.length - plan.originalEnd));
        Files.write(Paths.get(a[1]), out);
        System.out.println("ok delta=" + plan.delta + " originalEnd=" + plan.originalEnd + " size=" + out.length);
    }
}
