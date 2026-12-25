package dev.arnold.editorvideo;

import java.util.ArrayList;
import java.util.List;

/**
 * Lógica pura (testeable en JVM) para agrupar líneas OCR consecutivas similares en
 * bloques Srt.Cue con marcas de tiempo limpias y combinar subtítulos bilingües.
 */
final class OcrCueMerger {
    private OcrCueMerger() {}

    static final class Sample {
        final long timeMs;
        final String text;

        Sample(long timeMs, String text) {
            this.timeMs = Math.max(0L, timeMs);
            this.text = normalize(text);
        }
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        String cleaned = raw.replace("\r", "").trim();
        String[] lines = cleaned.split("\n");
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            String t = l.trim().replaceAll("\\s+", " ");
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(t);
        }
        return sb.toString();
    }

    static int levenshtein(String a, String b) {
        if (a == null) a = "";
        if (b == null) b = "";
        int n = a.length(), m = b.length();
        if (n == 0) return m;
        if (m == 0) return n;
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev; prev = cur; cur = tmp;
        }
        return prev[m];
    }

    static float similarity(String a, String b) {
        String na = normalize(a).toLowerCase();
        String nb = normalize(b).toLowerCase();
        if (na.isEmpty() && nb.isEmpty()) return 1f;
        if (na.isEmpty() || nb.isEmpty()) return 0f;
        int maxLen = Math.max(na.length(), nb.length());
        int dist = levenshtein(na, nb);
        return Math.max(0f, 1f - ((float) dist / maxLen));
    }

    static List<Srt.Cue> mergeSamples(List<Sample> samples, long stepMs, float similarityThreshold) {
        ArrayList<Srt.Cue> out = new ArrayList<>();
        if (samples == null || samples.isEmpty()) return out;
        long pad = Math.max(300L, stepMs);

        Srt.Cue active = null;
        for (Sample s : samples) {
            if (s.text.isEmpty()) {
                if (active != null) {
                    out.add(active);
                    active = null;
                }
                continue;
            }
            if (active == null) {
                active = new Srt.Cue(s.timeMs, s.timeMs + pad, s.text);
            } else if (similarity(active.text, s.text) >= similarityThreshold) {
                active.end = Math.max(active.end, s.timeMs + pad);
                if (s.text.length() > active.text.length() && s.text.length() <= active.text.length() + 12) {
                    active.text = s.text;
                }
            } else {
                active.end = Math.min(active.end, Math.max(active.start + 200L, s.timeMs));
                out.add(active);
                active = new Srt.Cue(s.timeMs, s.timeMs + pad, s.text);
            }
        }
        if (active != null) out.add(active);
        return out;
    }

    static List<Srt.Cue> mergeBilingual(List<Srt.Cue> originals, List<String> translated, boolean bilingual) {
        ArrayList<Srt.Cue> out = new ArrayList<>();
        if (originals == null) return out;
        for (int i = 0; i < originals.size(); i++) {
            Srt.Cue orig = originals.get(i);
            String tr = (translated != null && i < translated.size() && translated.get(i) != null)
                    ? translated.get(i).trim() : orig.text;
            String finalText;
            if (bilingual && !tr.equalsIgnoreCase(orig.text.trim())) {
                finalText = orig.text.trim() + "\n" + tr;
            } else {
                finalText = tr.isEmpty() ? orig.text : tr;
            }
            out.add(new Srt.Cue(orig.start, orig.end, finalText));
        }
        return out;
    }
}
