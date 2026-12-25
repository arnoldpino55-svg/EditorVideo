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
}
