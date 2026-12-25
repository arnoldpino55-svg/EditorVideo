package dev.arnold.editorvideo;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class EditorVideoUnitTest {

    @Test
    public void testDraftJsonRoundTrip() throws Exception {
        ProjectModel.ProjectData p = new ProjectModel.ProjectData();
        p.id = "draft-123";
        p.name = "Mi Video InShot";
        p.canvasAspect = ProjectModel.CanvasAspect.REELS_9_16;
        p.musicUriString = "content://media/external/audio/media/42";
        p.musicName = "beat.mp3";
        p.musicVolume = 0.75f;
        p.musicOffsetMs = 1500L;
        p.musicLoop = true;
        p.musicFadeOut = true;

        ProjectModel.ClipItem c = new ProjectModel.ClipItem();
        c.uriString = "content://media/external/video/media/99";
        c.displayName = "clip1.mp4";
        c.sourceDurationMs = 12000L;
        c.startMs = 1000L;
        c.endMs = 9000L;
        c.speed = 2.0f;
        c.smoothAudio = true;
        c.speedCurve.applyPreset(ProjectModel.SpeedCurve.PRESET_MONTAJE);
        c.volume = 1.4f;
        c.muted = false;
        c.opacity = 0.85f;
        c.rotationDeg = 90;
        c.flipH = true;
        c.zoom = 1.5f;
        c.panX = 0.2f;
        c.panY = -0.15f;
        c.crop.set(0.1f, 0.2f, 0.9f, 0.8f);
        c.filter = ProjectModel.FilterPreset.VINTAGE;
        c.filterIntensity = 0.7f;
        c.bgStyle = ProjectModel.BgStyle.BLUR;
        p.clips.add(c);

        ProjectModel.TextItem t = new ProjectModel.TextItem();
        t.text = "Hola Rancagua";
        t.startMs = 500L;
        t.endMs = 3500L;
        t.xNorm = 0.5f;
        t.yNorm = 0.82f;
        t.sizeSp = 32f;
        t.color = 0xFFFFFF00;
        t.bgPill = true;
        t.bold = true;
        p.texts.add(t);

        String json = p.toJson();
        ProjectModel.ProjectData r = ProjectModel.ProjectData.fromJson(json);

        assertEquals("draft-123", r.id);
        assertEquals("Mi Video InShot", r.name);
        assertEquals(ProjectModel.CanvasAspect.REELS_9_16, r.canvasAspect);
        assertEquals("beat.mp3", r.musicName);
        assertEquals(0.75f, r.musicVolume, 0.001f);
        assertEquals(1, r.clips.size());
        ProjectModel.ClipItem rc = r.clips.get(0);
        assertEquals(1000L, rc.startMs);
        assertEquals(9000L, rc.endMs);
        assertTrue(rc.speedCurve.enabled);
        assertEquals(ProjectModel.SpeedCurve.PRESET_MONTAJE, rc.speedCurve.presetName);
        assertEquals(90, rc.rotationDeg);
        assertTrue(rc.flipH);
        assertEquals(0.85f, rc.opacity, 0.001f);
        assertEquals(ProjectModel.FilterPreset.VINTAGE, rc.filter);
        assertEquals(ProjectModel.BgStyle.BLUR, rc.bgStyle);
        assertEquals(0.1f, rc.crop.left, 0.001f);
        assertEquals(0.8f, rc.crop.bottom, 0.001f);
        assertEquals(1, r.texts.size());
        assertEquals("Hola Rancagua", r.texts.get(0).text);
    }

    @Test
    public void testSplitDuplicateAndFrameStep() {
        ProjectModel.ProjectData p = new ProjectModel.ProjectData();
        ProjectModel.ClipItem c = new ProjectModel.ClipItem();
        c.sourceDurationMs = 10000L;
        c.startMs = 1000L;
        c.endMs = 9000L;
        p.clips.add(c);

        // Dividir demasiado cerca del borde debe fallar
        assertFalse(p.splitClip(0, 1050L));
        assertFalse(p.splitClip(0, 8950L));

        // Dividir en el medio debe crear 2 clips contiguos
        assertTrue(p.splitClip(0, 5000L));
        assertEquals(2, p.clips.size());
        assertEquals(1000L, p.clips.get(0).startMs);
        assertEquals(5000L, p.clips.get(0).endMs);
        assertEquals(5000L, p.clips.get(1).startMs);
        assertEquals(9000L, p.clips.get(1).endMs);
        assertNotEquals(p.clips.get(0).id, p.clips.get(1).id);

        // Duplicar clip 0
        assertTrue(p.duplicateClip(0));
        assertEquals(3, p.clips.size());
        assertEquals(4000L, p.clips.get(1).trimmedSourceMs());
        assertNotEquals(p.clips.get(0).id, p.clips.get(1).id);

        // Paso de fotograma a 30fps ≈ 33 ms, 60fps ≈ 17 ms
        assertEquals(33L, ProjectModel.ProjectData.frameStepMs(30f));
        assertEquals(17L, ProjectModel.ProjectData.frameStepMs(60f));
    }

    @Test
    public void testSpeedCurveAndDurationIntegration() {
        ProjectModel.ClipItem c = new ProjectModel.ClipItem();
        c.sourceDurationMs = 8000L;
        c.startMs = 0L;
        c.endMs = 8000L;

        // Velocidad estándar 2x -> 4000 ms
        c.speed = 2f;
        assertEquals(4000L, c.effectiveDurationMs());

        // Velocidad estándar 0.5x -> 16000 ms
        c.speed = 0.5f;
        assertEquals(16000L, c.effectiveDurationMs());

        // Curva Montaje (promedio rápido -> duración menor a 8000 ms)
        c.speedCurve.applyPreset(ProjectModel.SpeedCurve.PRESET_MONTAJE);
        long montageMs = c.effectiveDurationMs();
        assertTrue("Montaje debe acortar el clip: " + montageMs, montageMs > 2000L && montageMs < 8000L);

        // Curva Normal desactiva la curva
        c.speedCurve.applyPreset(ProjectModel.SpeedCurve.PRESET_NORMAL);
        assertFalse(c.speedCurve.enabled);
    }

    @Test
    public void testCanvasAspectEvenDimensionsAndCropNdc() {
        for (ProjectModel.CanvasAspect asp : ProjectModel.CanvasAspect.values()) {
            int[] s720 = asp.computeOutputSize(1920, 1080, 720);
            int[] s1080 = asp.computeOutputSize(1080, 1920, 1080);
            assertEquals("Ancho debe ser par para " + asp, 0, s720[0] % 2);
            assertEquals("Alto debe ser par para " + asp, 0, s720[1] % 2);
            assertEquals("Ancho debe ser par para " + asp, 0, s1080[0] % 2);
            assertEquals("Alto debe ser par para " + asp, 0, s1080[1] % 2);
        }

        int[] reels = ProjectModel.CanvasAspect.REELS_9_16.computeOutputSize(1920, 1080, 720);
        assertEquals(720, reels[0]);
        assertEquals(1280, reels[1]);

        int[] yt = ProjectModel.CanvasAspect.YT_16_9.computeOutputSize(1080, 1920, 720);
        assertEquals(1280, yt[0]);
        assertEquals(720, yt[1]);

        // Crop 0..1 -> NDC -1..1: [left, right, bottom, top]
        ProjectModel.CropRect full = new ProjectModel.CropRect(0f, 0f, 1f, 1f);
        assertTrue(full.isFull());
        float[] fullNdc = full.toMedia3Ndc();
        assertArrayEquals(new float[]{-1f, 1f, -1f, 1f}, fullNdc, 0.001f);

        ProjectModel.CropRect center = new ProjectModel.CropRect(0.25f, 0.25f, 0.75f, 0.75f);
        assertFalse(center.isFull());
        float[] cNdc = center.toMedia3Ndc();
        assertArrayEquals(new float[]{-0.5f, 0.5f, -0.5f, 0.5f}, cNdc, 0.001f);
    }

    @Test
    public void testColorMatrixFilterAndOpacity() {
        float[] id = ProjectModel.buildColorMatrix4x4(ProjectModel.FilterPreset.ORIGINAL, 1f, 1f, 0xFF000000);
        assertEquals(16, id.length);
        assertEquals(1f, id[0], 0.001f);
        assertEquals(1f, id[5], 0.001f);
        assertEquals(1f, id[10], 0.001f);
        assertEquals(1f, id[15], 0.001f);

        // Opacidad 0% sobre blanco -> offsets RGB = 1, escala = 0
        float[] zeroOnWhite = ProjectModel.buildColorMatrix4x4(ProjectModel.FilterPreset.ORIGINAL, 1f, 0f, 0xFFFFFFFF);
        assertEquals(0f, zeroOnWhite[0], 0.001f);
        assertEquals(1f, zeroOnWhite[12], 0.001f);
        assertEquals(1f, zeroOnWhite[13], 0.001f);
        assertEquals(1f, zeroOnWhite[14], 0.001f);
    }

    @Test
    public void testSrtAndOcrCueMerger() {
        List<OcrCueMerger.Sample> samples = Arrays.asList(
                new OcrCueMerger.Sample(1000L, "こんにちは"),
                new OcrCueMerger.Sample(2000L, "こんにちは"),
                new OcrCueMerger.Sample(3000L, ""),
                new OcrCueMerger.Sample(4000L, "Hello world"),
                new OcrCueMerger.Sample(5000L, "Hello world!")
        );
        List<Srt.Cue> cues = OcrCueMerger.mergeSamples(samples, 1000L, 0.72f);
        assertEquals(2, cues.size());
        assertEquals(1000L, cues.get(0).start);
        assertEquals(3000L, cues.get(0).end);
        assertEquals("こんにちは", cues.get(0).text);
        assertEquals(4000L, cues.get(1).start);
        assertEquals(6000L, cues.get(1).end);

        // Merge bilingüe preservando timestamps
        List<Srt.Cue> bi = OcrCueMerger.mergeBilingual(cues, Arrays.asList("Hola", "Hola mundo"), true);
        assertEquals("こんにちは\nHola", bi.get(0).text);
        assertEquals(1000L, bi.get(0).start);
        assertEquals(3000L, bi.get(0).end);

        // Round-trip SRT
        String srt = Srt.format(bi);
        List<Srt.Cue> parsed = Srt.parse(srt);
        assertEquals(2, parsed.size());
        assertEquals("こんにちは\nHola", parsed.get(0).text);
        assertEquals(4000L, parsed.get(1).start);
    }

    @Test
    public void testStabilizerSixTiersAndGaussianSmoother() {
        float prevCrop = -1f;
        float prevScale = 0f;
        for (int t = 0; t <= 6; t++) {
            Stabilizer.Config cfg = Stabilizer.Config.fromTier(t);
            assertTrue("Crop debe crecer estrictamente en nivel " + t, cfg.cropFrac > prevCrop);
            assertTrue("Scale debe crecer estrictamente en nivel " + t, cfg.scale >= prevScale);
            assertTrue("Crop seguro <= 35%", cfg.cropFrac <= 0.351f);
            prevCrop = cfg.cropFrac;
            prevScale = cfg.scale;
        }
        assertEquals(0, Stabilizer.Config.fromTier(0).cropPercent());
        assertEquals(8, Stabilizer.Config.fromTier(1).cropPercent());
        assertEquals(35, Stabilizer.Config.fromTier(6).cropPercent());

        // Slider fino 0..100 monotónico
        float lastCrop = -1f;
        for (int f = 0; f <= 100; f += 5) {
            Stabilizer.Config c = Stabilizer.Config.fromFineIntensity(f);
            assertTrue(c.cropFrac >= lastCrop - 0.0001f);
            lastCrop = c.cropFrac;
        }

        // Suavizado gaussiano reduce varianza de jitter y limpia NaN/Infinity
        int n = 60;
        double[] raw = new double[n];
        for (int i = 0; i < n; i++) {
            raw[i] = (i % 2 == 0 ? 10.0 : -10.0) + i * 0.2;
        }
        raw[15] = Double.NaN;
        raw[30] = Double.POSITIVE_INFINITY;
        double[] sm = Stabilizer.smoothGaussian(raw, 8, 2);
        assertEquals(n, sm.length);
        double rawVar = 0, smVar = 0;
        for (int i = 1; i < n; i++) {
            assertFalse(Double.isNaN(sm[i]));
            assertFalse(Double.isInfinite(sm[i]));
            double rPrev = Stabilizer.sanitize(raw[i - 1]);
            double rCur = Stabilizer.sanitize(raw[i]);
            rawVar += Math.abs(rCur - rPrev);
            smVar += Math.abs(sm[i] - sm[i - 1]);
        }
        assertTrue("Suavizado gaussiano debe reducir jitter drásticamente", smVar < rawVar * 0.35);
    }

    @Test
    public void testStabilizerReferenceLockOnVsSmooth() {
        int n = 40;
        double[] X = new double[n], Y = new double[n], A = new double[n];
        for (int i = 0; i < n; i++) {
            // Deriva constante + temblor
            X[i] = i * 1.5 + (i % 2 == 0 ? 2.0 : -2.0);
            Y[i] = (i % 2 == 0 ? 0.3 : -0.3); // < 0.75 px deadband
            A[i] = 0.01 * Math.sin(i);
        }
        Stabilizer.Config cfg = Stabilizer.Config.fromTier(4);
        float lim = (1f - 1f / cfg.scale) * 0.90f;

        float[][] lock = Stabilizer.computeCompensation(X, Y, A, 480f, 270f, cfg,
                Stabilizer.Mode.REFERENCIA, Stabilizer.RefSubMode.LOCK_ON);
        float[][] smooth = Stabilizer.computeCompensation(X, Y, A, 480f, 270f, cfg,
                Stabilizer.Mode.REFERENCIA, Stabilizer.RefSubMode.SMOOTH);

        for (int i = 0; i < n; i++) {
            assertFalse(Float.isNaN(lock[0][i]));
            assertFalse(Float.isNaN(smooth[0][i]));
            assertTrue("Lock tx dentro de límite seguro", Math.abs(lock[0][i]) <= lim + 0.0001f);
            assertTrue("Smooth tx dentro de límite seguro", Math.abs(smooth[0][i]) <= lim + 0.0001f);
        }
        // En el último cuadro, Clavar fijo aplica una corrección mucho mayor hacia X[0] que Suave
        assertTrue("Clavar fijo debe contrarrestar la deriva más fuerte que Suave",
                Math.abs(lock[0][n - 1]) > Math.abs(smooth[0][n - 1]));
        // Deadband en Y (<0.75px) mantiene ty en 0
        assertEquals(0f, lock[1][n / 2], 0.0001f);
    }

    @Test
    public void testTrackingAreaExpansion150Percent() {
        // Caja centrada 0.4..0.6 (ancho 0.2) expandida 150% -> 0.35..0.65 (ancho 0.3)
        float[] exp = BoxSelectView.expandNormalizedRect(0.4f, 0.4f, 0.6f, 0.6f, 1.5f);
        assertEquals(0.35f, exp[0], 0.001f);
        assertEquals(0.35f, exp[1], 0.001f);
        assertEquals(0.65f, exp[2], 0.001f);
        assertEquals(0.65f, exp[3], 0.001f);

        // Cerca del borde debe quedar estrictamente dentro de [0, 1]
        float[] edge = BoxSelectView.expandNormalizedRect(0.02f, 0.85f, 0.22f, 0.99f, 1.5f);
        assertTrue(edge[0] >= 0f && edge[1] >= 0f);
        assertTrue(edge[2] <= 1f && edge[3] <= 1f);
        assertTrue(edge[2] > edge[0] && edge[3] > edge[1]);
    }

    @Test
    public void testCombinedStabilizerAndZoomClamping() {
        // Combinar estabilizador 3 Estable (scale ~1.205) + seguimiento con zoom 2.0x y paneo extremo
        float[] c = Stabilizer.combineSafeTransform(1.205f, 0.35f, -0.35f, 0.25f, 2.0f, 0.95f, -0.95f);
        float s = c[0];
        float maxSafe = (1f - 1f / s) * 0.92f;
        assertEquals(2.0f, s, 0.001f);
        assertTrue("tx combinado nunca debe fugarse fuera del marco", Math.abs(c[1]) <= maxSafe + 0.0001f);
        assertTrue("ty combinado nunca debe fugarse fuera del marco", Math.abs(c[2]) <= maxSafe + 0.0001f);
        assertTrue("rotación segura <= 0.08 rad", Math.abs(c[3]) <= 0.0801f);
    }

    @Test
    public void testSanitizeMilInitRectSafeBounds() {
        int[][] sizes = {{270, 480}, {480, 270}, {400, 400}, {32, 48}};
        int[][] boxes = {
                {0, 0, 10, 10},
                {0, 0, 240, 430},
                {-20, -10, 500, 700},
                {250, 460, 40, 40},
                {100, 100, 2, 2},
                {20, 30, 360, 200}
        };
        for (int[] sz : sizes) {
            int imgW = sz[0], imgH = sz[1];
            int margin = Math.max(8, Math.round(Math.min(imgW, imgH) * 0.04f));
            int cap = Math.max(0, Math.min((imgW - 2) / 4, (imgH - 2) / 4));
            if (margin > cap) margin = cap;
            for (int[] b : boxes) {
                int[] r = ZoomTracker.sanitizeMilInitRect(b[0], b[1], b[2], b[3], imgW, imgH);
                assertTrue("w > 0", r[2] > 0);
                assertTrue("h > 0", r[3] > 0);
                assertTrue("x >= 0", r[0] >= 0);
                assertTrue("y >= 0", r[1] >= 0);
                assertTrue("inside right", r[0] + r[2] <= imgW);
                assertTrue("inside bottom", r[1] + r[3] <= imgH);
                assertTrue("max width 65%", r[2] <= Math.round(imgW * 0.65f) + 1);
                assertTrue("max height 65%", r[3] <= Math.round(imgH * 0.65f) + 1);
                if (imgW - 2 * margin >= 16 && imgH - 2 * margin >= 16) {
                    assertTrue("left margin " + r[0] + " >= " + margin, r[0] >= margin);
                    assertTrue("top margin", r[1] >= margin);
                    assertTrue("right margin", r[0] + r[2] <= imgW - margin);
                    assertTrue("bottom margin", r[1] + r[3] <= imgH - margin);
                    assertTrue("min size", r[2] >= Math.min(16, Math.round(imgW * 0.65f)));
                    assertTrue("min size h", r[3] >= Math.min(16, Math.round(imgH * 0.65f)));
                }
            }
        }
        // Caja expandida 150% que toca bordes también debe quedar segura al sanitizar el objetivo original
        float[] exp = BoxSelectView.expandNormalizedRect(0.02f, 0.02f, 0.40f, 0.50f, 1.5f);
        int W = 270, H = 480;
        int[] safe = ZoomTracker.sanitizeMilInitRect(
                Math.round(exp[0] * W), Math.round(exp[1] * H),
                Math.round((exp[2] - exp[0]) * W), Math.round((exp[3] - exp[1]) * H), W, H);
        assertTrue(safe[2] > 0 && safe[3] > 0);
        assertTrue(safe[0] >= 0 && safe[1] >= 0);
        assertTrue(safe[0] + safe[2] <= W && safe[1] + safe[3] <= H);
    }
}
