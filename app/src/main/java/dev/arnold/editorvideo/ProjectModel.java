package dev.arnold.editorvideo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Modelo de datos puro (sin dependencias Android UI) para proyectos, borradores,
 * curvas de velocidad, lona, recortes, filtros y textos.
 */
final class ProjectModel {
    private ProjectModel() {}

    static final long MIN_CLIP_MS = 200L;
    static final long DEFAULT_IMAGE_DURATION_MS = 3000L;
    static final long DEFAULT_FREEZE_DURATION_MS = 2000L;

    enum CanvasAspect {
        ORIGINAL("Original", 0, 0),
        IG_4_5("4:5 IG", 4, 5),
        REELS_9_16("9:16 Reels", 9, 16),
        YT_16_9("16:9 YouTube", 16, 9),
        R_3_4("3:4", 3, 4),
        R_4_3("4:3", 4, 3),
        R_2_3("2:3", 2, 3);

        final String label;
        final int ratioW;
        final int ratioH;

        CanvasAspect(String label, int rw, int rh) {
            this.label = label;
            this.ratioW = rw;
            this.ratioH = rh;
        }

        static CanvasAspect fromName(String name) {
            if (name == null) return ORIGINAL;
            for (CanvasAspect a : values()) {
                if (a.name().equals(name)) return a;
            }
            return ORIGINAL;
        }

        /** Calcula el tamaño de salida par (w%2==0, h%2==0) respetando maxDim (p.ej. 720, 1080 o 0=Original). */
        int[] computeOutputSize(int srcW, int srcH, int maxShortSide) {
            int sw = Math.max(2, srcW);
            int sh = Math.max(2, srcH);
            float targetRatio = (ratioW > 0 && ratioH > 0)
                    ? ((float) ratioW / (float) ratioH)
                    : ((float) sw / (float) sh);

            int baseShort;
            if (maxShortSide > 0) {
                baseShort = maxShortSide;
            } else {
                baseShort = Math.min(sw, sh);
                if (baseShort > 1080) baseShort = 1080;
                if (baseShort < 360) baseShort = 360;
            }

            int outW, outH;
            if (targetRatio >= 1f) {
                outH = baseShort;
                outW = Math.round(outH * targetRatio);
            } else {
                outW = baseShort;
                outH = Math.round(outW / targetRatio);
            }
            // Limitar lado largo a 1920 para seguridad de RAM en Galaxy S20 FE
            int maxLong = maxShortSide > 0 ? Math.max(1920, maxShortSide * 2) : 1920;
            if (outW > maxLong) {
                outH = Math.round(outH * ((float) maxLong / outW));
                outW = maxLong;
            }
            if (outH > maxLong) {
                outW = Math.round(outW * ((float) maxLong / outH));
                outH = maxLong;
            }
            outW = Math.max(16, (outW / 2) * 2);
            outH = Math.max(16, (outH / 2) * 2);
            return new int[]{outW, outH};
        }
    }

    enum BgStyle {
        BLACK("Negro", 0xFF000000),
        WHITE("Blanco", 0xFFFFFFFF),
        GRAY("Gris", 0xFF424242),
        BLUE("Azul", 0xFF1565C0),
        RED("Rojo", 0xFFC62828),
        GREEN("Verde", 0xFF2E7D32),
        GRADIENT("Degradado", 0xFF1E1B4B),
        BLUR("Difuminado", 0xFF121212);

        final String label;
        final int color;

        BgStyle(String label, int color) {
            this.label = label;
            this.color = color;
        }

        static BgStyle fromName(String name) {
            if (name == null) return BLACK;
            for (BgStyle b : values()) {
                if (b.name().equals(name)) return b;
            }
            return BLACK;
        }
    }

    enum FilterPreset {
        ORIGINAL("Original"),
        BW("B&N"),
        WARM("Cálido"),
        COOL("Frío"),
        CONTRAST("Contraste"),
        BRIGHT("Brillo+"),
        SATURATE("Saturación+"),
        VIVID("Vívido"),
        VINTAGE("Vintage");

        final String label;

        FilterPreset(String label) {
            this.label = label;
        }

        static FilterPreset fromName(String name) {
            if (name == null) return ORIGINAL;
            for (FilterPreset f : values()) {
                if (f.name().equals(name)) return f;
            }
            return ORIGINAL;
        }
    }

    /**
     * Genera matriz 4x4 en orden column-major (OpenGL / Media3 RgbMatrix) combinando
     * filtro + intensidad (0..1) + opacidad (0..1) mezclada hacia el color de fondo.
     */
    static float[] buildColorMatrix4x4(FilterPreset preset, float intensity, float opacity, int bgColor) {
        float k = clamp(intensity, 0f, 1f);
        float op = clamp(opacity, 0f, 1f);

        // Matriz base (row-major 3x3 + offset 3) para el filtro al 100%
        float[] m = {
                1, 0, 0, 0,
                0, 1, 0, 0,
                0, 0, 1, 0
        };

        if (preset == FilterPreset.BW) {
            m = new float[]{
                    0.299f, 0.587f, 0.114f, 0f,
                    0.299f, 0.587f, 0.114f, 0f,
                    0.299f, 0.587f, 0.114f, 0f
            };
        } else if (preset == FilterPreset.WARM) {
            m = new float[]{
                    1.14f, 0f, 0f, 0.03f,
                    0f, 1.03f, 0f, 0.01f,
                    0f, 0f, 0.86f, -0.02f
            };
        } else if (preset == FilterPreset.COOL) {
            m = new float[]{
                    0.88f, 0f, 0f, -0.02f,
                    0f, 1.02f, 0f, 0.01f,
                    0f, 0f, 1.18f, 0.03f
            };
        } else if (preset == FilterPreset.CONTRAST) {
            float c = 1.35f;
            float t = 0.5f * (1f - c);
            m = new float[]{
                    c, 0, 0, t,
                    0, c, 0, t,
                    0, 0, c, t
            };
        } else if (preset == FilterPreset.BRIGHT) {
            m = new float[]{
                    1.12f, 0, 0, 0.10f,
                    0, 1.12f, 0, 0.10f,
                    0, 0, 1.12f, 0.10f
            };
        } else if (preset == FilterPreset.SATURATE) {
            m = saturationMatrix(1.6f, 0f);
        } else if (preset == FilterPreset.VIVID) {
            float[] sat = saturationMatrix(1.45f, 0f);
            float c = 1.15f;
            float t = 0.5f * (1f - c);
            m = new float[]{
                    sat[0] * c, sat[1] * c, sat[2] * c, t,
                    sat[4] * c, sat[5] * c, sat[6] * c, t,
                    sat[8] * c, sat[9] * c, sat[10] * c, t
            };
        } else if (preset == FilterPreset.VINTAGE) {
            m = new float[]{
                    0.95f, 0.25f, 0.08f, 0.03f,
                    0.12f, 0.88f, 0.08f, 0.02f,
                    0.06f, 0.15f, 0.68f, 0.04f
            };
        }

        // Interpolar identidad -> m según intensidad k
        float[] id = {
                1, 0, 0, 0,
                0, 1, 0, 0,
                0, 0, 1, 0
        };
        float[] blended = new float[12];
        for (int i = 0; i < 12; i++) {
            blended[i] = id[i] + (m[i] - id[i]) * k;
        }

        // Aplicar opacidad mezclando hacia el color de fondo: out = blended(rgb) * op + bg * (1 - op)
        float bgR = ((bgColor >> 16) & 0xFF) / 255f;
        float bgG = ((bgColor >> 8) & 0xFF) / 255f;
        float bgB = (bgColor & 0xFF) / 255f;

        float r0 = blended[0] * op, r1 = blended[1] * op, r2 = blended[2] * op, r3 = blended[3] * op + bgR * (1f - op);
        float g0 = blended[4] * op, g1 = blended[5] * op, g2 = blended[6] * op, g3 = blended[7] * op + bgG * (1f - op);
        float b0 = blended[8] * op, b1 = blended[9] * op, b2 = blended[10] * op, b3 = blended[11] * op + bgB * (1f - op);

        // Column-major 4x4 para OpenGL / Media3 RgbMatrix
        return new float[]{
                r0, g0, b0, 0f,
                r1, g1, b1, 0f,
                r2, g2, b2, 0f,
                r3, g3, b3, 1f
        };
    }

    private static float[] saturationMatrix(float s, float offset) {
        float inv = 1f - s;
        float r = 0.299f * inv;
        float g = 0.587f * inv;
        float b = 0.114f * inv;
        return new float[]{
                r + s, g, b, offset,
                r, g + s, b, offset,
                r, g, b + s, offset
        };
    }

    static final class CropRect {
        float left = 0f;
        float top = 0f;
        float right = 1f;
        float bottom = 1f;

        CropRect() {}

        CropRect(float l, float t, float r, float b) {
            set(l, t, r, b);
        }

        void set(float l, float t, float r, float b) {
            left = clamp(l, 0f, 0.9f);
            top = clamp(t, 0f, 0.9f);
            right = clamp(r, left + 0.1f, 1f);
            bottom = clamp(b, top + 0.1f, 1f);
        }

        boolean isFull() {
            return left <= 0.001f && top <= 0.001f && right >= 0.999f && bottom >= 0.999f;
        }

        /** Convierte (0..1) con top=0 arriba a NDC Media3 (-1..1) [left, right, bottom, top]. */
        float[] toMedia3Ndc() {
            float ndcLeft = left * 2f - 1f;
            float ndcRight = right * 2f - 1f;
            float ndcTop = 1f - top * 2f;
            float ndcBottom = 1f - bottom * 2f;
            return new float[]{ndcLeft, ndcRight, ndcBottom, ndcTop};
        }

        CropRect copy() {
            return new CropRect(left, top, right, bottom);
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("l", left);
            o.put("t", top);
            o.put("r", right);
            o.put("b", bottom);
            return o;
        }

        static CropRect fromJson(JSONObject o) {
            if (o == null) return new CropRect();
            return new CropRect(
                    (float) o.optDouble("l", 0.0),
                    (float) o.optDouble("t", 0.0),
                    (float) o.optDouble("r", 1.0),
                    (float) o.optDouble("b", 1.0)
            );
        }
    }

    static final class SpeedCurve {
        static final String PRESET_NORMAL = "Normal";
        static final String PRESET_MONTAJE = "Montaje";
        static final String PRESET_BALA = "Bala";
        static final String PRESET_SALTO = "Salto";
        static final String PRESET_CUSTOM = "Personalizada";

        boolean enabled = false;
        String presetName = PRESET_NORMAL;
        final float[] points = new float[]{1f, 1f, 1f, 1f, 1f};

        SpeedCurve() {}

        void applyPreset(String name) {
            presetName = name;
            if (PRESET_MONTAJE.equals(name)) {
                setPoints(new float[]{1.0f, 3.0f, 0.5f, 2.5f, 1.0f});
                enabled = true;
            } else if (PRESET_BALA.equals(name)) {
                setPoints(new float[]{1.0f, 4.0f, 0.35f, 4.0f, 1.0f});
                enabled = true;
            } else if (PRESET_SALTO.equals(name)) {
                setPoints(new float[]{0.6f, 2.5f, 0.6f, 2.5f, 0.6f});
                enabled = true;
            } else {
                setPoints(new float[]{1.0f, 1.0f, 1.0f, 1.0f, 1.0f});
                enabled = false;
                presetName = PRESET_NORMAL;
            }
        }

        void setPoints(float[] pts) {
            for (int i = 0; i < 5 && pts != null && i < pts.length; i++) {
                points[i] = clamp(pts[i], 0.2f, 10f);
            }
        }

        float speedAt(float tNorm) {
            float t = clamp(tNorm, 0f, 1f);
            float scaled = t * (points.length - 1);
            int idx = Math.min(points.length - 2, (int) scaled);
            float frac = scaled - idx;
            return clamp(points[idx] + (points[idx + 1] - points[idx]) * frac, 0.2f, 10f);
        }

        /** Integra la duración resultante de un segmento de sourceMs aplicando la curva de velocidad. */
        long computeEffectiveDurationMs(long sourceMs) {
            if (sourceMs <= 0) return 0;
            if (!enabled) return sourceMs;
            int steps = 32;
            double stepSrc = (double) sourceMs / steps;
            double totalOut = 0.0;
            for (int i = 0; i < steps; i++) {
                float tMid = (i + 0.5f) / steps;
                float spd = speedAt(tMid);
                totalOut += stepSrc / spd;
            }
            return Math.max(100L, Math.round(totalOut));
        }

        SpeedCurve copy() {
            SpeedCurve c = new SpeedCurve();
            c.enabled = enabled;
            c.presetName = presetName;
            System.arraycopy(points, 0, c.points, 0, 5);
            return c;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("enabled", enabled);
            o.put("preset", presetName);
            JSONArray a = new JSONArray();
            for (float p : points) a.put(p);
            o.put("pts", a);
            return o;
        }

        static SpeedCurve fromJson(JSONObject o) {
            SpeedCurve c = new SpeedCurve();
            if (o == null) return c;
            c.enabled = o.optBoolean("enabled", false);
            c.presetName = o.optString("preset", PRESET_NORMAL);
            JSONArray a = o.optJSONArray("pts");
            if (a != null) {
                for (int i = 0; i < 5 && i < a.length(); i++) {
                    c.points[i] = clamp((float) a.optDouble(i, 1.0), 0.2f, 10f);
                }
            }
            return c;
        }
    }

    static final class TextItem {
        String id = UUID.randomUUID().toString();
        String text = "";
        long startMs = 0L;
        long endMs = 3000L;
        float xNorm = 0.5f;   // 0..1
        float yNorm = 0.80f;  // 0..1 (0.80 cerca de la parte inferior)
        float sizeSp = 28f;
        int color = 0xFFFFFFFF;
        boolean bgPill = true;
        boolean bold = true;

        TextItem copy() {
            TextItem t = new TextItem();
            t.id = id;
            t.text = text;
            t.startMs = startMs;
            t.endMs = endMs;
            t.xNorm = xNorm;
            t.yNorm = yNorm;
            t.sizeSp = sizeSp;
            t.color = color;
            t.bgPill = bgPill;
            t.bold = bold;
            return t;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("text", text);
            o.put("startMs", startMs);
            o.put("endMs", endMs);
            o.put("xNorm", xNorm);
            o.put("yNorm", yNorm);
            o.put("sizeSp", sizeSp);
            o.put("color", color);
            o.put("bgPill", bgPill);
            o.put("bold", bold);
            return o;
        }

        static TextItem fromJson(JSONObject o) {
            TextItem t = new TextItem();
            if (o == null) return t;
            t.id = o.optString("id", UUID.randomUUID().toString());
            t.text = o.optString("text", "");
            t.startMs = Math.max(0L, o.optLong("startMs", 0L));
            t.endMs = Math.max(t.startMs + 200L, o.optLong("endMs", 3000L));
            t.xNorm = clamp((float) o.optDouble("xNorm", 0.5), 0.05f, 0.95f);
            t.yNorm = clamp((float) o.optDouble("yNorm", 0.8), 0.05f, 0.95f);
            t.sizeSp = clamp((float) o.optDouble("sizeSp", 28.0), 12f, 72f);
            t.color = o.optInt("color", 0xFFFFFFFF);
            t.bgPill = o.optBoolean("bgPill", true);
            t.bold = o.optBoolean("bold", true);
            return t;
        }
    }

    static final class ClipItem {
        String id = UUID.randomUUID().toString();
        String uriString = "";
        String displayName = "Clip";
        boolean isImage = false;
        long sourceDurationMs = DEFAULT_IMAGE_DURATION_MS;
        int width = 1280;
        int height = 720;
        int sourceRotation = 0;

        long startMs = 0L;
        long endMs = DEFAULT_IMAGE_DURATION_MS;

        float speed = 1f;
        boolean smoothAudio = true;
        SpeedCurve speedCurve = new SpeedCurve();

        float volume = 1f; // 0..2
        boolean muted = false;
        float opacity = 1f; // 0..1

        int rotationDeg = 0; // 0, 90, 180, 270
        boolean flipH = false;
        float zoom = 1f; // 0.5..4.0
        float panX = 0f; // -1..1
        float panY = 0f; // -1..1

        CropRect crop = new CropRect();
        FilterPreset filter = FilterPreset.ORIGINAL;
        float filterIntensity = 1f;
        BgStyle bgStyle = BgStyle.BLACK;

        int displayW() {
            int totalRot = ((sourceRotation + rotationDeg) % 360 + 360) % 360;
            return totalRot % 180 == 0 ? width : height;
        }

        int displayH() {
            int totalRot = ((sourceRotation + rotationDeg) % 360 + 360) % 360;
            return totalRot % 180 == 0 ? height : width;
        }

        long trimmedSourceMs() {
            return Math.max(MIN_CLIP_MS, endMs - startMs);
        }

        long effectiveDurationMs() {
            long trimmed = trimmedSourceMs();
            if (isImage) return trimmed;
            if (speedCurve != null && speedCurve.enabled) {
                return speedCurve.computeEffectiveDurationMs(trimmed);
            }
            float spd = clamp(speed, 0.2f, 10f);
            return Math.max(100L, Math.round(trimmed / spd));
        }

        ClipItem copy() {
            ClipItem c = new ClipItem();
            c.id = id;
            c.uriString = uriString;
            c.displayName = displayName;
            c.isImage = isImage;
            c.sourceDurationMs = sourceDurationMs;
            c.width = width;
            c.height = height;
            c.sourceRotation = sourceRotation;
            c.startMs = startMs;
            c.endMs = endMs;
            c.speed = speed;
            c.smoothAudio = smoothAudio;
            c.speedCurve = speedCurve.copy();
            c.volume = volume;
            c.muted = muted;
            c.opacity = opacity;
            c.rotationDeg = rotationDeg;
            c.flipH = flipH;
            c.zoom = zoom;
            c.panX = panX;
            c.panY = panY;
            c.crop = crop.copy();
            c.filter = filter;
            c.filterIntensity = filterIntensity;
            c.bgStyle = bgStyle;
            return c;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("uri", uriString);
            o.put("name", displayName);
            o.put("isImage", isImage);
            o.put("sourceDurationMs", sourceDurationMs);
            o.put("width", width);
            o.put("height", height);
            o.put("sourceRotation", sourceRotation);
            o.put("startMs", startMs);
            o.put("endMs", endMs);
            o.put("speed", speed);
            o.put("smoothAudio", smoothAudio);
            o.put("speedCurve", speedCurve.toJson());
            o.put("volume", volume);
            o.put("muted", muted);
            o.put("opacity", opacity);
            o.put("rotationDeg", rotationDeg);
            o.put("flipH", flipH);
            o.put("zoom", zoom);
            o.put("panX", panX);
            o.put("panY", panY);
            o.put("crop", crop.toJson());
            o.put("filter", filter.name());
            o.put("filterIntensity", filterIntensity);
            o.put("bgStyle", bgStyle.name());
            return o;
        }

        static ClipItem fromJson(JSONObject o) {
            ClipItem c = new ClipItem();
            if (o == null) return c;
            c.id = o.optString("id", UUID.randomUUID().toString());
            c.uriString = o.optString("uri", "");
            c.displayName = o.optString("name", "Clip");
            c.isImage = o.optBoolean("isImage", false);
            c.sourceDurationMs = Math.max(MIN_CLIP_MS, o.optLong("sourceDurationMs", DEFAULT_IMAGE_DURATION_MS));
            c.width = Math.max(16, o.optInt("width", 1280));
            c.height = Math.max(16, o.optInt("height", 720));
            c.sourceRotation = o.optInt("sourceRotation", 0);
            c.startMs = Math.max(0L, o.optLong("startMs", 0L));
            c.endMs = Math.max(c.startMs + MIN_CLIP_MS, Math.min(c.sourceDurationMs, o.optLong("endMs", c.sourceDurationMs)));
            c.speed = clamp((float) o.optDouble("speed", 1.0), 0.2f, 10f);
            c.smoothAudio = o.optBoolean("smoothAudio", true);
            c.speedCurve = SpeedCurve.fromJson(o.optJSONObject("speedCurve"));
            c.volume = clamp((float) o.optDouble("volume", 1.0), 0f, 2f);
            c.muted = o.optBoolean("muted", false);
            c.opacity = clamp((float) o.optDouble("opacity", 1.0), 0f, 1f);
            c.rotationDeg = ((o.optInt("rotationDeg", 0) % 360) + 360) % 360;
            c.flipH = o.optBoolean("flipH", false);
            c.zoom = clamp((float) o.optDouble("zoom", 1.0), 0.5f, 4.0f);
            c.panX = clamp((float) o.optDouble("panX", 0.0), -1f, 1f);
            c.panY = clamp((float) o.optDouble("panY", 0.0), -1f, 1f);
            c.crop = CropRect.fromJson(o.optJSONObject("crop"));
            c.filter = FilterPreset.fromName(o.optString("filter", FilterPreset.ORIGINAL.name()));
            c.filterIntensity = clamp((float) o.optDouble("filterIntensity", 1.0), 0f, 1f);
            c.bgStyle = BgStyle.fromName(o.optString("bgStyle", BgStyle.BLACK.name()));
            return c;
        }
    }

    static final class ProjectData {
        String id = UUID.randomUUID().toString();
        String name = "Proyecto";
        long updatedAtMs = System.currentTimeMillis();
        CanvasAspect canvasAspect = CanvasAspect.ORIGINAL;

        String musicUriString = "";
        String musicName = "";
        float musicVolume = 0.8f;
        long musicOffsetMs = 0L;
        boolean musicLoop = true;
        boolean musicFadeOut = true;

        final ArrayList<ClipItem> clips = new ArrayList<>();
        final ArrayList<TextItem> texts = new ArrayList<>();

        long totalDurationMs() {
            long sum = 0L;
            for (ClipItem c : clips) sum += c.effectiveDurationMs();
            return sum;
        }

        long clipStartOnTimelineMs(int index) {
            long sum = 0L;
            for (int i = 0; i < index && i < clips.size(); i++) {
                sum += clips.get(i).effectiveDurationMs();
            }
            return sum;
        }

        /** Divide el clip en el índice dado en el tiempo local sourceMs (relativo al inicio del video fuente). */
        boolean splitClip(int index, long splitSourceMs) {
            if (index < 0 || index >= clips.size()) return false;
            ClipItem cur = clips.get(index);
            if (splitSourceMs - cur.startMs < MIN_CLIP_MS || cur.endMs - splitSourceMs < MIN_CLIP_MS) {
                return false;
            }
            ClipItem second = cur.copy();
            second.id = UUID.randomUUID().toString();
            cur.endMs = splitSourceMs;
            second.startMs = splitSourceMs;
            clips.add(index + 1, second);
            return true;
        }

        /** Duplica el clip justo después de su posición actual. */
        boolean duplicateClip(int index) {
            if (index < 0 || index >= clips.size()) return false;
            ClipItem dup = clips.get(index).copy();
            dup.id = UUID.randomUUID().toString();
            clips.add(index + 1, dup);
            return true;
        }

        /** Paso de un fotograma según fps (por defecto 30fps -> 33 ms). */
        static long frameStepMs(float fps) {
            if (fps <= 0f) return 33L;
            return Math.max(10L, Math.round(1000f / fps));
        }

        ProjectData copy() {
            ProjectData p = new ProjectData();
            p.id = id;
            p.name = name;
            p.updatedAtMs = updatedAtMs;
            p.canvasAspect = canvasAspect;
            p.musicUriString = musicUriString;
            p.musicName = musicName;
            p.musicVolume = musicVolume;
            p.musicOffsetMs = musicOffsetMs;
            p.musicLoop = musicLoop;
            p.musicFadeOut = musicFadeOut;
            for (ClipItem c : clips) p.clips.add(c.copy());
            for (TextItem t : texts) p.texts.add(t.copy());
            return p;
        }

        String toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("version", 1);
            o.put("id", id);
            o.put("name", name);
            o.put("updatedAtMs", updatedAtMs);
            o.put("canvasAspect", canvasAspect.name());
            o.put("musicUri", musicUriString);
            o.put("musicName", musicName);
            o.put("musicVolume", musicVolume);
            o.put("musicOffsetMs", musicOffsetMs);
            o.put("musicLoop", musicLoop);
            o.put("musicFadeOut", musicFadeOut);

            JSONArray ca = new JSONArray();
            for (ClipItem c : clips) ca.put(c.toJson());
            o.put("clips", ca);

            JSONArray ta = new JSONArray();
            for (TextItem t : texts) ta.put(t.toJson());
            o.put("texts", ta);

            return o.toString();
        }

        static ProjectData fromJson(String json) throws JSONException {
            JSONObject o = new JSONObject(json);
            ProjectData p = new ProjectData();
            p.id = o.optString("id", UUID.randomUUID().toString());
            p.name = o.optString("name", "Proyecto");
            p.updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis());
            p.canvasAspect = CanvasAspect.fromName(o.optString("canvasAspect", CanvasAspect.ORIGINAL.name()));
            p.musicUriString = o.optString("musicUri", "");
            p.musicName = o.optString("musicName", "");
            p.musicVolume = clamp((float) o.optDouble("musicVolume", 0.8), 0f, 1.5f);
            p.musicOffsetMs = Math.max(0L, o.optLong("musicOffsetMs", 0L));
            p.musicLoop = o.optBoolean("musicLoop", true);
            p.musicFadeOut = o.optBoolean("musicFadeOut", true);

            JSONArray ca = o.optJSONArray("clips");
            if (ca != null) {
                for (int i = 0; i < ca.length(); i++) {
                    p.clips.add(ClipItem.fromJson(ca.optJSONObject(i)));
                }
            }
            JSONArray ta = o.optJSONArray("texts");
            if (ta != null) {
                for (int i = 0; i < ta.length(); i++) {
                    p.texts.add(TextItem.fromJson(ta.optJSONObject(i)));
                }
            }
            return p;
        }
    }

    static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
