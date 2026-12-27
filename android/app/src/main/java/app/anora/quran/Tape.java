package app.anora.quran;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * «تسجيلاتي» (Mn 2026-12-27, from Ilmify): a recording on the phone (audio, or the sound of a video) decoded by the
 * phone's own decoders to mono samples at the recogniser's rate. Used by QasrService.TRANSCRIBE.
 */
final class Tape {
    interface Stop { boolean now(); }
    interface Progress { void at(int percent); }

    private Tape() {}

    /** Up to 90 minutes; null when the file holds no sound the phone can decode. */
    static float[] decode(String path, int rate, Stop stop, Progress prog) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(path);
            int track = -1;
            MediaFormat f = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat t = ex.getTrackFormat(i);
                String mime = t.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { track = i; f = t; break; }
            }
            if (track < 0) return null;
            ex.selectTrack(track);
            long durUs = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) : 0;
            dec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME));
            dec.configure(f, null, null, 0);
            dec.start();
            int srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE), ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int max = rate * 60 * 90;
            float[] out = new float[(int) Math.min(max, durUs > 0 ? durUs * rate / 1000000 + rate : rate * 60 * 10)];
            int n = 0;
            double pos = 0, step = (double) srcRate / rate;   // where the next output sample falls, in source samples
            long srcN = 0;                                   // source samples (per channel) read so far
            float last = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            int lastPc = -1;
            while (!outDone) {
                if (stop.now()) return null;
                if (!inDone) {
                    int ii = dec.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = dec.getInputBuffer(ii);
                        int sz = b == null ? -1 : ex.readSampleData(b, 0);
                        if (sz < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true; }
                        else { dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0); ex.advance(); }
                    }
                }
                int oi = dec.dequeueOutputBuffer(info, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    step = (double) srcRate / rate;
                } else if (oi >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                    ByteBuffer b = dec.getOutputBuffer(oi);
                    if (b != null && info.size > 0) {
                        b.position(info.offset);
                        b.limit(info.offset + info.size);
                        java.nio.ShortBuffer s = b.order(ByteOrder.nativeOrder()).asShortBuffer();
                        int frames = s.remaining() / Math.max(1, ch);
                        for (int i = 0; i < frames; i++) {
                            float v = 0;
                            for (int c = 0; c < ch; c++) v += s.get(i * ch + c);
                            v /= ch * 32768f;
                            // linear resampling: every output sample that falls between the last source sample and this one
                            while (pos <= srcN && n < out.length) {
                                double t = 1 - (srcN - pos);
                                out[n++] = (float) (last + (v - last) * Math.max(0, Math.min(1, t)));
                                pos += step;
                            }
                            last = v;
                            srcN++;
                        }
                        if (n >= out.length) {
                            if (out.length >= max) outDone = true;
                            else out = java.util.Arrays.copyOf(out, Math.min(max, out.length * 2));
                        }
                    }
                    dec.releaseOutputBuffer(oi, false);
                    if (durUs > 0) {
                        int pc = (int) Math.min(100, info.presentationTimeUs * 100 / durUs);
                        if (pc != lastPc) { lastPc = pc; prog.at(pc); }
                    }
                }
            }
            return java.util.Arrays.copyOf(out, n);
        } finally {
            if (dec != null) { try { dec.stop(); } catch (Throwable ignored) {} try { dec.release(); } catch (Throwable ignored) {} }
            ex.release();
        }
    }
}
