package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Extrae subtítulos quemados en pantalla (OCR japonés o inglés/latino) muestreando fotogramas
 * en el rango y zona inferior configurados, y deduplicando con OcrCueMerger.
 */
final class VideoOcrExtractor {
    private VideoOcrExtractor() {}

    interface Callback {
        void onProgress(int pct, String status);
    }

    static List<Srt.Cue> extract(Context ctx, VideoInfo video, long startMs, long endMs,
                                 long stepMs, boolean bottomZoneOnly, boolean japaneseScript,
                                 Callback cb) throws Exception {
        long s = Math.max(0L, startMs);
        long e = (endMs <= 0 || endMs > video.durationMs) ? video.durationMs : endMs;
        if (e <= s) throw new Exception("Rango de tiempo inválido");
        long step = Math.max(300L, stepMs);

        TextRecognizer recognizer = japaneseScript
                ? TextRecognition.getClient(new JapaneseTextRecognizerOptions.Builder().build())
                : TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        ArrayList<OcrCueMerger.Sample> samples = new ArrayList<>();
        try {
            retriever.setDataSource(ctx, video.uri);
            long totalSteps = Math.max(1L, (e - s) / step + 1L);
            long idx = 0L;

            for (long t = s; t <= e; t += step) {
                Bitmap full = retriever.getFrameAtTime(t * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (full != null) {
                    Bitmap work = cropForSubtitles(full, bottomZoneOnly);
                    if (work != full) full.recycle();
                    try {
                        InputImage img = InputImage.fromBitmap(work, 0);
                        Text res = Tasks.await(recognizer.process(img), 20, TimeUnit.SECONDS);
                        String txt = res != null ? res.getText() : "";
                        samples.add(new OcrCueMerger.Sample(t, txt));
                    } catch (Exception ignored) {
                        samples.add(new OcrCueMerger.Sample(t, ""));
                    } finally {
                        if (!work.isRecycled()) work.recycle();
                    }
                }
                idx++;
                if (cb != null) {
                    int pct = (int) Math.min(100, (idx * 100L) / totalSteps);
                    cb.onProgress(pct, "Leyendo subtítulos en pantalla… " + pct + "% (" + Ui.time(t) + ")");
                }
            }
        } finally {
            try { retriever.release(); } catch (Exception ignored) {}
            try { recognizer.close(); } catch (Exception ignored) {}
        }
        return OcrCueMerger.mergeSamples(samples, step, 0.72f);
    }

    private static Bitmap cropForSubtitles(Bitmap src, boolean bottomZoneOnly) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (!bottomZoneOnly || h < 120) return src;
        int top = (int) (h * 0.66f); // Zona inferior (~34% inferior donde suelen aparecer los subtítulos)
        int cropH = Math.max(40, h - top);
        return Bitmap.createBitmap(src, 0, top, w, cropH);
    }
}
