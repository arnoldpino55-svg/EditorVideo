package dev.arnold.editorvideo;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.languageid.LanguageIdentification;
import com.google.mlkit.nl.languageid.LanguageIdentifier;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Traductor offline en el celular usando Google ML Kit On-Device Translation (JP / EN / Auto -> ES).
 * Descarga el diccionario (~30 MB) una sola vez por idioma; luego funciona 100% sin internet.
 */
final class SubtitleTranslator {
    private SubtitleTranslator() {}

    interface ProgressCallback {
        void onStatus(String message);
        void onProgress(int pct);
    }

    /**
     * Traduce una lista de Srt.Cue a español preservando exactamente sus marcas de tiempo.
     * @param sourceCode "auto", "ja", "en", "pt", "fr", "it", "de", "ko", "zh", "ru"
     */
    static List<Srt.Cue> translateToSpanish(List<Srt.Cue> cues, String sourceCode,
                                            boolean bilingual, ProgressCallback cb) throws Exception {
        if (cues == null || cues.isEmpty()) return new ArrayList<>();

        String resolvedSource = resolveSourceLanguage(cues, sourceCode);
        if (TranslateLanguage.SPANISH.equals(resolvedSource)) {
            if (cb != null) cb.onStatus("Los subtítulos ya están en español.");
            return new ArrayList<>(cues);
        }

        String langName = humanLangName(resolvedSource);
        if (cb != null) {
            cb.onStatus("Preparando diccionario " + langName + " → español (solo se descarga la primera vez)…");
            cb.onProgress(5);
        }

        TranslatorOptions opts = new TranslatorOptions.Builder()
                .setSourceLanguage(resolvedSource)
                .setTargetLanguage(TranslateLanguage.SPANISH)
                .build();
        Translator translator = Translation.getClient(opts);
        try {
            DownloadConditions cond = new DownloadConditions.Builder().build();
            Tasks.await(translator.downloadModelIfNeeded(cond), 180, TimeUnit.SECONDS);

            ArrayList<String> translated = new ArrayList<>(cues.size());
            int total = cues.size();
            for (int i = 0; i < total; i++) {
                String orig = cues.get(i).text == null ? "" : cues.get(i).text.trim();
                if (orig.isEmpty()) {
                    translated.add("");
                } else {
                    String tr = Tasks.await(translator.translate(orig), 30, TimeUnit.SECONDS);
                    translated.add(tr != null ? tr.trim() : orig);
                }
                if (cb != null) {
                    int pct = 10 + (int) (((i + 1) * 90L) / total);
                    cb.onProgress(pct);
                    cb.onStatus("Traduciendo (" + langName + " → español): " + (i + 1) + " / " + total);
                }
            }
            return OcrCueMerger.mergeBilingual(cues, translated, bilingual);
        } finally {
            try { translator.close(); } catch (Exception ignored) {}
        }
    }

    private static String resolveSourceLanguage(List<Srt.Cue> cues, String code) {
        if (code != null && !code.isEmpty() && !"auto".equals(code)) {
            String mapped = TranslateLanguage.fromLanguageTag(code);
            if (mapped != null) return mapped;
        }
        // Detectar automáticamente combinando muestra de los primeros cues
        StringBuilder sample = new StringBuilder();
        for (int i = 0; i < Math.min(8, cues.size()); i++) {
            sample.append(cues.get(i).text).append(' ');
            if (sample.length() > 300) break;
        }
        String sampleStr = sample.toString().trim();
        // Heurística rápida para caracteres japoneses (hiragana/katakana)
        for (int i = 0; i < sampleStr.length(); i++) {
            char ch = sampleStr.charAt(i);
            if ((ch >= 0x3040 && ch <= 0x309F) || (ch >= 0x30A0 && ch <= 0x30FF)) {
                return TranslateLanguage.JAPANESE;
            }
        }
        LanguageIdentifier idClient = LanguageIdentification.getClient();
        try {
            String detected = Tasks.await(idClient.identifyLanguage(sampleStr), 10, TimeUnit.SECONDS);
            if (detected != null && !"und".equals(detected)) {
                String mapped = TranslateLanguage.fromLanguageTag(detected);
                if (mapped != null) return mapped;
            }
        } catch (Exception ignored) {
        } finally {
            try { idClient.close(); } catch (Exception ignored) {}
        }
        return TranslateLanguage.ENGLISH;
    }

    private static String humanLangName(String code) {
        if (TranslateLanguage.JAPANESE.equals(code)) return "japonés";
        if (TranslateLanguage.ENGLISH.equals(code)) return "inglés";
        if (TranslateLanguage.PORTUGUESE.equals(code)) return "portugués";
        if (TranslateLanguage.FRENCH.equals(code)) return "francés";
        if (TranslateLanguage.ITALIAN.equals(code)) return "italiano";
        if (TranslateLanguage.GERMAN.equals(code)) return "alemán";
        if (TranslateLanguage.KOREAN.equals(code)) return "coreano";
        if (TranslateLanguage.CHINESE.equals(code)) return "chino";
        if (TranslateLanguage.RUSSIAN.equals(code)) return "ruso";
        return code;
    }
}
