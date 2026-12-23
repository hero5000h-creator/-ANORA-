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
 *   E 0|1 words  the page's words due next (tab separated), 1 = the page went back (a word said wrong); after them,
 *                when the page sends it, \u0003 and how each must sound (for the harakat judge)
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
        StringBuffer ev = new StringBuffer();          // (FH_ASYNC: the look's thread writes here too)
        // FH_HARAKAT=path: each phrase's vowels heard too (the phone's vowel check), sent as "P seq" then "V seq sym\tprob ..."
        String hp = System.getenv("FH_HARAKAT");
        app.anora.quran.HarakatAsr hk = hp == null || hp.isEmpty() ? null : new app.anora.quran.HarakatAsr(hp, 2);
        int[] seq = {0};
        // FH_ENGINE=old: the older engine (QuranListen), to compare; else the walk engine (QuranTrack)
        final boolean walk = !"old".equals(System.getenv("FH_ENGINE"));
        if (walk) { app.anora.quran.QuranTrack.DEBUG = QuranListen.DEBUG; app.anora.quran.QuranTrack.SIM_MS = QuranListen.SIM_MS; }
        QuranListen.Out sink = new QuranListen.Out() {
            public void heard(String t, boolean fin) {
                ev.append("H " + (fin ? 1 : 0) + ' ' + t + '\n');
            }

            public void phrase(float[] w, int n) {
                if (walk) return;                 // the walk engine weighs the harakat itself, word by word
                if (hk == null && asr.fc && System.getenv("FH_VOWELS") != null) {
                    // the larger model hears the vowels itself (QasrService does the same on the phone)
                    int s = ++seq[0];
                    ev.append("P ").append(s).append('\n');
                    try {
                        QuranAsr.Full r = asr.full(w.clone(), n);
                        ev.append("U ").append(s);
                        if (r != null) for (int i = 0; i < r.text.length(); i++) ev.append(i == 0 ? ' ' : '\t').append(r.text.charAt(i)).append('\u0001').append(Math.round(r.prob[i] * 100) / 100.0);
                        ev.append('\n');
                    } catch (Exception e) {
                        System.err.println("vowels " + e);
                    }
                    return;
                }
                if (hk == null) return;
                int s = ++seq[0];
                ev.append("P ").append(s).append('\n');
                try {
                    app.anora.quran.HarakatAsr.Heard r = hk.hear(w.clone(), n);
                    ev.append("V ").append(s);
                    for (int i = 0; i < r.sym.length; i++) ev.append(i == 0 ? ' ' : '\t').append(r.sym[i]).append('\u0001').append(Math.round(r.prob[i] * 100) / 100.0);
                    ev.append('\n');
                } catch (Exception e) {
                    System.err.println("vowels " + e);
                }
            }
        };
        // FH_SOUNDS=1 (with MU_NET): the walk goes by what a streaming model of sounds writes. The harakat judge's model
        // stands in for it here: the same kind of model, though it writes only every 520 ms
        final app.anora.quran.Sounds snd = walk && System.getenv("FH_SOUNDS") != null ? new app.anora.quran.Sounds() : null;
        QuranListen l = walk ? null : new QuranListen(asr, sink);
        app.anora.quran.QuranTrack w = walk ? (snd == null ? new app.anora.quran.QuranTrack(asr, sink) : new app.anora.quran.QuranTrack(snd, sink)) : null;
        if (w != null) w.vowels = System.getenv("FH_VOWELS") != null;
        // MU_NET="python tests/follow/muaalem_net.py <model dir>": the harakat judge too, its model run by that command
        String mu = System.getenv("MU_NET");
        app.anora.quran.Muaalem jd = null;
        if (walk && w.vowels && mu != null && !mu.isEmpty()) {
            jd = new app.anora.quran.Muaalem(new Net(mu), (id, p, said, sure) -> w.wrongVowel(id, p, said, sure));
            jd.debug = QuranListen.DEBUG;
            if (snd != null) jd.rows = new StandIn(snd);
            final app.anora.quran.Muaalem j = jd;
            if (snd == null) w.judge = q -> { try { synchronized (j) { j.ask(q); } } catch (Exception e) { throw new RuntimeException(e); } };
        }
        long at = 0;
        // FH_ASYNC=1: as on the phone, looks run on their own thread and the audio comes in at the speed it was said
        final boolean live = w != null && System.getenv("FH_ASYNC") != null;
        if (live) { w.async(); app.anora.quran.QuranTrack.SIM_MS = -1; app.anora.quran.QuranTrack.SLOW_MS = System.getenv("FH_DECODE_MS") == null ? 0 : QuranListen.SIM_MS; }
        long clock = System.nanoTime();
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
                    if (jd != null) synchronized (jd) { jd.feed(x, k, at); }
                    at += k;
                    if (walk) w.feed(x, k); else l.feed(x, k);
                    dec += System.nanoTime() - t0;
                    pos += k;
                    n -= k;
                    if (live) { clock += k * 1000000000L / 16000; long ms = (clock - System.nanoTime()) / 1000000; if (ms > 0) Thread.sleep(ms); else if (ms < -500) clock = System.nanoTime(); }
                }
                if (eof) {
                    // the recording is over: a second of quiet lets the last phrase end as it would on the phone
                    java.util.Arrays.fill(x, 0f);
                    if (jd != null) synchronized (jd) { jd.feed(x, x.length, at); }
                    at += x.length;
                    if (walk) w.feed(x, x.length); else l.feed(x, x.length);
                }
                synchronized (ev) { out.print(ev); ev.setLength(0); }
                out.println(eof ? "EOF" : ".");
            } else if (c == 'E') {
                boolean back = line.charAt(2) == '1';
                String rest = line.length() > 4 ? line.substring(4) : "";
                String[] sounds = null;
                int cut = rest.indexOf('\u0003');
                if (cut >= 0) {
                    sounds = rest.substring(cut + 1).split("\t", -1);
                    rest = rest.substring(0, cut);
                }
                String[] ws = rest.isEmpty() ? new String[0] : rest.split("\t");
                if (walk) w.expect(ws, sounds, back); else l.expect(ws, back);
                out.println(".");
            } else if (c == 'R') {
                if (walk) w.reset(); else l.reset();
                out.println(".");
            } else if (c == 'S') {
                out.printf("S cpu_ms=%d aligned=%d suspects=%d slips=%d unsure=%d judged=%d cleared=%d byExpect=%d%n", dec / 1000000,
                    walk ? w.aligned : l.aligned, walk ? w.suspects : l.suspects, walk ? w.slips : l.slips, walk ? w.unsure : l.unsure, walk ? w.judged : l.judged, walk ? w.cleared : l.cleared, walk ? w.byExpect : l.byExpect);
                if (jd != null) System.err.printf("judge: %d words, %d marked, %d not lined up, %d steps, %d ms a step%n", jd.judged, jd.marked, jd.unlined, jd.steps, jd.netNs / 1000000 / Math.max(1, jd.steps));
                out.println(".");
            }
        }
    }

    /** The judge's rows as rows of sounds. It writes a doubled or held letter again and again; a model of sounds once. */
    static final class StandIn implements app.anora.quran.Muaalem.Rows {
        private final app.anora.quran.Sounds to;
        private int held = -1;

        StandIn(app.anora.quran.Sounds to) { this.to = to; }

        public void row(float[] p, long at) {
            double[] s = new double[app.anora.quran.Sounds.N];
            for (int k = 0; k < p.length; k++) {
                char c = app.anora.quran.Muaalem.symbolOf(k);
                int t = c == 0 ? 0 : app.anora.quran.Sounds.column(c);
                s[Math.max(0, t)] += Math.exp(p[k]);
            }
            int b = 0;
            for (int k = 1; k < s.length; k++) if (s[k] > s[b]) b = k;
            boolean vowel = b >= app.anora.quran.Sounds.A && b <= app.anora.quran.Sounds.U;
            if (b != 0 && b == held && !vowel) { s[0] += s[b]; s[b] = 0; }
            else if (b != 0) held = b;
            float[] r = new float[s.length];
            for (int k = 0; k < r.length; k++) r[k] = (float) Math.max(-30, Math.log(s[k]));
            to.add(r, null, at);
        }
    }

    /** The judge's model in another process (muaalem_net.py): a letter for what is asked, then the numbers. */
    static final class Net implements app.anora.quran.Muaalem.Net {
        private final java.io.DataOutputStream to;
        private final java.io.DataInputStream from;

        Net(String cmd) throws Exception {
            Process p = new ProcessBuilder(cmd.split(" ")).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            Runtime.getRuntime().addShutdownHook(new Thread(p::destroy));
            to = new java.io.DataOutputStream(new java.io.BufferedOutputStream(p.getOutputStream(), 1 << 16));
            from = new java.io.DataInputStream(new java.io.BufferedInputStream(p.getInputStream(), 1 << 16));
        }

        private void run(char c, float[] in, float[] out) throws java.io.IOException {
            ByteBuffer b = ByteBuffer.allocate(in.length * 4).order(ByteOrder.LITTLE_ENDIAN);
            b.asFloatBuffer().put(in);
            to.write(c);
            to.write(b.array());
            to.flush();
            byte[] r = new byte[out.length * 4];
            from.readFully(r);
            ByteBuffer.wrap(r).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out);
        }

        public void mel(float[] pcm, float[] mel) throws java.io.IOException { run('M', pcm, mel); }

        public void step(float[] mel, float[] logits) throws java.io.IOException { run('S', mel, logits); }

        public void reset() throws java.io.IOException { to.write('R'); }
    }
}
