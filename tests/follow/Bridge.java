import app.anora.quran.QuranAsr;
import app.anora.quran.QuranListen;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Follow-along replay (tests/follow): the app's own QuranListen fed from a recording, in lockstep with the page.
 * java Bridge model.onnx audio.s16 [threads]   (audio: raw 16 kHz mono signed 16-bit little-endian)
 * stdin, one command a line:
 *   F n          feed the next n samples; every event the recogniser gives out is printed "H 0|1 text", then "."
 *                ("EOF" instead of "." once the recording is over)
 *   E 0|1 words  the page's words due next (tab separated), 1 = the page went back (a word said wrong)
 *   R            the reader starts over somewhere else (a tap)
 *   S            counters
 */
public class Bridge {
    public static void main(String[] a) throws Exception {
        PrintStream out = new PrintStream(System.out, true, "UTF-8");
        // FH_DEBUG=1: the recogniser's own trace goes to stderr (stdout carries the protocol)
        if (System.getenv("FH_DEBUG") != null) {
            System.setOut(new PrintStream(System.err, true, "UTF-8"));
            QuranListen.DEBUG = true;
        }
        // a decode takes as long as on a mid-range phone, whatever this computer is doing (FH_DECODE_MS, default 150)
        QuranListen.SIM_MS = Long.parseLong(System.getenv().getOrDefault("FH_DECODE_MS", "150"));
        QuranAsr asr = new QuranAsr(a[0], a.length > 2 ? Integer.parseInt(a[2]) : 2);
        byte[] raw = Files.readAllBytes(Paths.get(a[1]));
        short[] pcm = new short[raw.length / 2];
        ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
        StringBuilder ev = new StringBuilder();
        QuranListen l = new QuranListen(asr, (t, fin) -> ev.append("H ").append(fin ? 1 : 0).append(' ').append(t).append('\n'));
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, "UTF-8"));
        int pos = 0;
        long dec = 0, decN = 0;
        float[] x = new float[16000];
        String line;
        while ((line = in.readLine()) != null) {
            if (line.isEmpty()) continue;
            char c = line.charAt(0);
            if (c == 'F') {
                int n = Integer.parseInt(line.substring(2).trim());
                boolean eof = false;
                while (n > 0) {
                    int k = Math.min(Math.min(n, x.length), pcm.length - pos);
                    if (k <= 0) { eof = true; break; }
                    for (int i = 0; i < k; i++) x[i] = pcm[pos + i] / 32768f;
                    long t0 = System.nanoTime();
                    l.feed(x, k);
                    dec += System.nanoTime() - t0;
                    pos += k;
                    n -= k;
                }
                if (eof) {
                    // the recording is over: a second of quiet lets the last phrase end as it would on the phone
                    java.util.Arrays.fill(x, 0f);
                    l.feed(x, x.length);
                }
                out.print(ev);
                ev.setLength(0);
                out.println(eof ? "EOF" : ".");
            } else if (c == 'E') {
                boolean back = line.charAt(2) == '1';
                String rest = line.length() > 4 ? line.substring(4) : "";
                l.expect(rest.isEmpty() ? new String[0] : rest.split("\t"), back);
                out.println(".");
            } else if (c == 'R') {
                l.reset();
                out.println(".");
            } else if (c == 'S') {
                out.printf("S cpu_ms=%d aligned=%d suspects=%d slips=%d unsure=%d judged=%d cleared=%d byExpect=%d%n", dec / 1000000,
                    l.aligned, l.suspects, l.slips, l.unsure, l.judged, l.cleared, l.byExpect);
                out.println(".");
            }
        }
    }
}
