package dev.arnold.editorvideo;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;

/** Extrae el audio del video como PCM mono float a 16 kHz (lo que necesita whisper). */
final class AudioExtractor {
    private float[] out = new float[16000 * 60];
    private int outLen = 0;
    private long inCount = 0, curOut = 0;
    private double sum = 0;
    private int cnt = 0;
    private int sr = 44100;

    private void emit(float v) {
        if (outLen == out.length) {
            float[] n = new float[out.length * 2];
            System.arraycopy(out, 0, n, 0, outLen);
            out = n;
        }
        out[outLen++] = v;
    }

    private void push(float v) {
        long o = inCount * 16000L / sr;
        if (o != curOut) {
            float avg = cnt > 0 ? (float) (sum / cnt) : 0f;
            emit(avg);
            for (long k = curOut + 1; k < o; k++) emit(avg);
            curOut = o;
            sum = 0;
            cnt = 0;
        }
        sum += v;
        cnt++;
        inCount++;
    }

    static float[] extract16k(Context c, Uri uri, FrameReader.Progress pr) throws Exception {
        return new AudioExtractor().run(c, uri, pr);
    }

    private float[] run(Context c, Uri uri, FrameReader.Progress pr) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(c, uri, null);
            int track = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { track = i; fmt = f; break; }
            }
            if (track < 0) throw new Exception("El video no tiene audio");
            ex.selectTrack(track);
            long dur = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
            sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int enc = AudioFormat.ENCODING_PCM_16BIT;
            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            dec.configure(fmt, null, null, 0);
            dec.start();
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            boolean inEos = false, done = false, started = false;
            int lastPct = -1;
            while (!done) {
                if (!inEos) {
                    int ii = dec.dequeueInputBuffer(5000);
                    if (ii >= 0) {
                        ByteBuffer b = dec.getInputBuffer(ii);
                        int sz = ex.readSampleData(b, 0);
                        if (sz < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inEos = true;
                        } else {
                            dec.queueInputBuffer(ii, 0, sz, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = dec.dequeueOutputBuffer(bi, 5000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    if (!started && of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) enc = of.getInteger(MediaFormat.KEY_PCM_ENCODING);
                } else if (oi >= 0) {
                    if (bi.size > 0) {
                        started = true;
                        ByteBuffer ob = dec.getOutputBuffer(oi);
                        ob.position(bi.offset);
                        ob.limit(bi.offset + bi.size);
                        ByteBuffer le = ob.slice().order(ByteOrder.LITTLE_ENDIAN);
                        int chn = Math.max(1, ch);
                        if (enc == AudioFormat.ENCODING_PCM_FLOAT) {
                            FloatBuffer fb = le.asFloatBuffer();
                            int frames = fb.remaining() / chn;
                            for (int f = 0; f < frames; f++) {
                                float s = 0;
                                for (int k = 0; k < chn; k++) s += fb.get();
                                push(s / chn);
                            }
                        } else {
                            ShortBuffer sb = le.asShortBuffer();
                            int frames = sb.remaining() / chn;
                            for (int f = 0; f < frames; f++) {
                                float s = 0;
                                for (int k = 0; k < chn; k++) s += sb.get() / 32768f;
                                push(s / chn);
                            }
                        }
                        if (dur > 0 && pr != null) {
                            int p = (int) Math.max(0, Math.min(100, bi.presentationTimeUs * 100 / dur));
                            if (p != lastPct) { lastPct = p; pr.onProgress(p); }
                        }
                    }
                    dec.releaseOutputBuffer(oi, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) done = true;
                }
            }
            if (cnt > 0) emit((float) (sum / cnt));
            float[] r = new float[outLen];
            System.arraycopy(out, 0, r, 0, outLen);
            out = null;
            return r;
        } finally {
            if (dec != null) {
                try { dec.stop(); } catch (Exception ignored) {}
                dec.release();
            }
            ex.release();
        }
    }
}
