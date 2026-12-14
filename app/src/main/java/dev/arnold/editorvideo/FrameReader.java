package dev.arnold.editorvideo;

import android.content.Context;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.nio.ByteBuffer;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

/** Decodifica el video y entrega cada cuadro en escala de grises, reducido y en orientación de pantalla. */
final class FrameReader {
    interface Callback { boolean onFrame(Mat gray, long ptsUs, int index) throws Exception; }
    interface Progress { void onProgress(int pct); }

    static int read(Context ctx, Uri uri, int rotation, int maxSide, Callback cb, Progress pr) throws Exception {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try {
            ex.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("video/")) { track = i; fmt = f; break; }
            }
            if (track < 0) throw new Exception("El archivo no tiene video");
            ex.selectTrack(track);
            long dur = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            dec.configure(fmt, null, null, 0);
            dec.start();
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            boolean inEos = false, done = false;
            int idx = 0, lastPct = -1;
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
                if (oi >= 0) {
                    boolean eos = (bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    if (bi.size > 0) {
                        Image img = dec.getOutputImage(oi);
                        if (img != null) {
                            Mat g;
                            try { g = toGray(img, rotation, maxSide); } finally { img.close(); }
                            boolean cont;
                            try { cont = cb.onFrame(g, bi.presentationTimeUs, idx++); } finally { g.release(); }
                            if (!cont) done = true;
                            if (dur > 0 && pr != null) {
                                int p = (int) Math.max(0, Math.min(100, bi.presentationTimeUs * 100 / dur));
                                if (p != lastPct) { lastPct = p; pr.onProgress(p); }
                            }
                        }
                    }
                    dec.releaseOutputBuffer(oi, false);
                    if (eos) done = true;
                }
            }
            return idx;
        } finally {
            if (dec != null) {
                try { dec.stop(); } catch (Exception ignored) {}
                dec.release();
            }
            ex.release();
        }
    }

    static Mat toGray(Image img, int rotation, int maxSide) {
        android.graphics.Rect crop = img.getCropRect();
        int w = crop.width(), h = crop.height();
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer b = p.getBuffer();
        int rs = p.getRowStride(), ps = p.getPixelStride();
        byte[] data = new byte[w * h];
        if (ps == 1) {
            for (int y = 0; y < h; y++) {
                b.position((crop.top + y) * rs + crop.left);
                b.get(data, y * w, w);
            }
        } else {
            for (int y = 0; y < h; y++) {
                int base = (crop.top + y) * rs + crop.left * ps;
                for (int x = 0; x < w; x++) data[y * w + x] = b.get(base + x * ps);
            }
        }
        Mat full = new Mat(h, w, CvType.CV_8UC1);
        full.put(0, 0, data);
        double s = (double) maxSide / Math.max(w, h);
        Mat small;
        if (s < 1) {
            small = new Mat();
            Imgproc.resize(full, small, new Size(Math.max(2, Math.round(w * s)), Math.max(2, Math.round(h * s))), 0, 0, Imgproc.INTER_AREA);
            full.release();
        } else {
            small = full;
        }
        if (rotation % 360 == 0) return small;
        Mat r = new Mat();
        int code = rotation == 90 ? Core.ROTATE_90_CLOCKWISE : rotation == 180 ? Core.ROTATE_180 : Core.ROTATE_90_COUNTERCLOCKWISE;
        Core.rotate(small, r, code);
        small.release();
        return r;
    }
}
