package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import androidx.media3.common.C;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.SonicAudioProcessor;
import androidx.media3.common.audio.SpeedChangingAudioProcessor;
import androidx.media3.common.audio.SpeedProvider;
import androidx.media3.effect.Crop;
import androidx.media3.effect.MatrixTransformation;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.ScaleAndRotateTransformation;
import androidx.media3.effect.SpeedChangeEffect;
import androidx.media3.effect.TextureOverlay;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;
import java.util.ArrayList;
import java.util.List;

/** Construye la Composition de Media3 1.4.1 a partir de ProjectModel.ProjectData. */
final class ProjectExporter {
    private ProjectExporter() {}

    static final int RES_720 = 720;
    static final int RES_1080 = 1080;
    static final int RES_ORIGINAL = 0;

    static int[] resolveOutputSize(ProjectModel.ProjectData project, int maxShortSide) {
        int refW = 1280, refH = 720;
        if (!project.clips.isEmpty()) {
            ProjectModel.ClipItem first = project.clips.get(0);
            refW = first.displayW();
            refH = first.displayH();
        }
        return project.canvasAspect.computeOutputSize(refW, refH, maxShortSide);
    }

    static Composition buildComposition(Context ctx, ProjectModel.ProjectData project, int maxShortSide) {
        int[] outSize = resolveOutputSize(project, maxShortSide);
        int outW = outSize[0];
        int outH = outSize[1];

        ArrayList<EditedMediaItem> videoItems = new ArrayList<>();
        long timelineCursorMs = 0L;

        for (ProjectModel.ClipItem clip : project.clips) {
            long clipEffMs = clip.effectiveDurationMs();
            List<ProjectModel.TextItem> clipTexts = sliceTextsForClip(project.texts, timelineCursorMs, clipEffMs);
            videoItems.add(buildClipItem(ctx, clip, outW, outH, clipTexts));
            timelineCursorMs += clipEffMs;
        }

        EditedMediaItemSequence videoSeq = new EditedMediaItemSequence(videoItems);
        ArrayList<EditedMediaItemSequence> sequences = new ArrayList<>();
        sequences.add(videoSeq);

        // Pista opcional de música de fondo
        if (project.musicUriString != null && !project.musicUriString.isEmpty()) {
            EditedMediaItemSequence musicSeq = buildMusicSequence(ctx, project, timelineCursorMs);
            if (musicSeq != null) sequences.add(musicSeq);
        }

        return new Composition.Builder(sequences).build();
    }

    private static EditedMediaItem buildClipItem(Context ctx, ProjectModel.ClipItem clip,
                                                 int outW, int outH,
                                                 List<ProjectModel.TextItem> clipTexts) {
        Uri uri = Uri.parse(clip.uriString);
        ArrayList<Effect> vfx = new ArrayList<>();
        ArrayList<AudioProcessor> afx = new ArrayList<>();

        MediaItem.Builder mb = new MediaItem.Builder().setUri(uri);
        long trimmedMs = clip.trimmedSourceMs();
        if (clip.isImage) {
            mb.setImageDurationMs(trimmedMs);
        } else {
            mb.setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clip.startMs)
                    .setEndPositionMs(clip.endMs)
                    .build());
        }

        // 1. Recorte de imagen (Crop) en NDC -1..1
        if (clip.crop != null && !clip.crop.isFull()) {
            float[] ndc = clip.crop.toMedia3Ndc();
            vfx.add(new Crop(ndc[0], ndc[1], ndc[2], ndc[3]));
        }

        // 2. Rotación y espejo horizontal
        if (clip.rotationDeg != 0 || clip.flipH) {
            ScaleAndRotateTransformation.Builder sr = new ScaleAndRotateTransformation.Builder();
            if (clip.rotationDeg != 0) {
                // Media3 rota antihorario para grados positivos; invertimos para sentido horario natural
                sr.setRotationDegrees((360 - clip.rotationDeg) % 360);
            }
            if (clip.flipH) {
                sr.setScale(-1f, 1f);
            }
            vfx.add(sr.build());
        }

        // 3. Zoom y Paneo en la Lona
        if (Math.abs(clip.zoom - 1f) > 0.005f || Math.abs(clip.panX) > 0.005f || Math.abs(clip.panY) > 0.005f) {
            final float z = clip.zoom;
            final float tx = clip.panX * 2f;
            final float ty = -clip.panY * 2f;
            vfx.add((MatrixTransformation) presentationTimeUs -> {
                Matrix m = new Matrix();
                m.postScale(z, z);
                m.postTranslate(tx, ty);
                return m;
            });
        }

        // 4. Filtro de color + Opacidad (mezclada hacia el color de fondo)
        boolean needsColor = (clip.filter != ProjectModel.FilterPreset.ORIGINAL && clip.filterIntensity > 0.01f)
                || clip.opacity < 0.99f;
        if (needsColor) {
            vfx.add(new ColorFilterEffect(clip.filter, clip.filterIntensity, clip.opacity, clip.bgStyle.color));
        }

        // 5. Ajuste a la Lona (resolución de salida par)
        vfx.add(Presentation.createForWidthAndHeight(outW, outH, Presentation.LAYOUT_SCALE_TO_FIT));

        // 6. Overlays: Fondo (si difiere del negro y hay letterbox) + Textos
        ArrayList<TextureOverlay> overlays = new ArrayList<>();
        if (clip.bgStyle != ProjectModel.BgStyle.BLACK) {
            int cw = clip.displayW();
            int ch = clip.displayH();
            if (clip.crop != null && !clip.crop.isFull()) {
                cw = Math.max(16, Math.round(cw * (clip.crop.right - clip.crop.left)));
                ch = Math.max(16, Math.round(ch * (clip.crop.bottom - clip.crop.top)));
            }
            float clipRatio = (float) cw / Math.max(1, ch);
            float outRatio = (float) outW / Math.max(1, outH);
            if (Math.abs(clipRatio - outRatio) > 0.02f || clip.zoom < 0.99f) {
                Bitmap sample = null;
                if (clip.bgStyle == ProjectModel.BgStyle.BLUR) {
                    sample = extractSampleFrame(ctx, uri, clip.isImage, clip.startMs);
                }
                overlays.add(new BackdropOverlay(outW, outH, cw, ch, clip.bgStyle, sample));
                if (sample != null && !sample.isRecycled()) sample.recycle();
            }
        }
        if (!clipTexts.isEmpty()) {
            overlays.add(new TextOverlay(clipTexts, outW, outH));
        }
        if (!overlays.isEmpty()) {
            vfx.add(new OverlayEffect(ImmutableList.copyOf(overlays)));
        }

        // 7. Velocidad (estándar o curva) + Audio (volumen/silenciar)
        boolean removeAudio = clip.isImage || clip.muted || clip.volume <= 0.005f;
        if (!clip.isImage) {
            if (clip.speedCurve != null && clip.speedCurve.enabled) {
                SpeedProvider sp = createPiecewiseSpeedProvider(clip.speedCurve, trimmedMs * 1000L);
                vfx.add(new SpeedChangeEffect(sp));
                if (!removeAudio) {
                    afx.add(new SpeedChangingAudioProcessor(sp));
                }
            } else if (Math.abs(clip.speed - 1f) > 0.01f) {
                vfx.add(new SpeedChangeEffect(clip.speed));
                if (!removeAudio) {
                    SonicAudioProcessor sonic = new SonicAudioProcessor();
                    sonic.setSpeed(clip.speed);
                    if (!clip.smoothAudio) {
                        sonic.setPitch(clip.speed);
                    }
                    afx.add(sonic);
                }
            }
            if (!removeAudio && Math.abs(clip.volume - 1f) > 0.01f) {
                afx.add(new MusicGainProcessor(clip.volume, false, false, clip.effectiveDurationMs() * 1000L, 0));
            }
        }

        EditedMediaItem.Builder eb = new EditedMediaItem.Builder(mb.build())
                .setRemoveAudio(removeAudio)
                .setEffects(new Effects(afx, vfx));
        if (clip.isImage) {
            eb.setDurationUs(trimmedMs * 1000L);
            eb.setFrameRate(30);
        }
        return eb.build();
    }

    private static SpeedProvider createPiecewiseSpeedProvider(ProjectModel.SpeedCurve curve, long durationUs) {
        final int segments = 16;
        final long dur = Math.max(100_000L, durationUs);
        final long segUs = Math.max(1L, dur / segments);
        final float[] speeds = new float[segments];
        for (int i = 0; i < segments; i++) {
            speeds[i] = curve.speedAt((i + 0.5f) / segments);
        }
        return new SpeedProvider() {
            @Override
            public float getSpeed(long timeUs) {
                int idx = (int) Math.max(0, Math.min(segments - 1, timeUs / segUs));
                return speeds[idx];
            }

            @Override
            public long getNextSpeedChangeTimeUs(long timeUs) {
                int idx = (int) Math.max(0, Math.min(segments - 1, timeUs / segUs));
                if (idx >= segments - 1) return C.TIME_UNSET;
                long next = (idx + 1L) * segUs;
                return next > timeUs ? next : C.TIME_UNSET;
            }
        };
    }

    private static List<ProjectModel.TextItem> sliceTextsForClip(List<ProjectModel.TextItem> all,
                                                                 long clipStartOnTimelineMs,
                                                                 long clipDurationMs) {
        ArrayList<ProjectModel.TextItem> out = new ArrayList<>();
        if (all == null) return out;
        long clipEnd = clipStartOnTimelineMs + clipDurationMs;
        for (ProjectModel.TextItem t : all) {
            if (t.endMs <= clipStartOnTimelineMs || t.startMs >= clipEnd) continue;
            ProjectModel.TextItem local = t.copy();
            local.startMs = Math.max(0L, t.startMs - clipStartOnTimelineMs);
            local.endMs = Math.min(clipDurationMs, t.endMs - clipStartOnTimelineMs);
            if (local.endMs > local.startMs) out.add(local);
        }
        return out;
    }

    private static EditedMediaItemSequence buildMusicSequence(Context ctx, ProjectModel.ProjectData project, long totalVideoMs) {
        if (totalVideoMs <= 0) return null;
        try {
            Uri uri = Uri.parse(project.musicUriString);
            MusicComposer.AudioInfo ai = MusicComposer.loadAudio(ctx, uri);
            if (ai == null || ai.durationMs <= 100) return null;
            long start = Math.max(0L, Math.min(project.musicOffsetMs, ai.durationMs - 100L));
            long availMs = ai.durationMs - start;
            MediaItem.Builder mb = new MediaItem.Builder().setUri(uri);
            if (start > 0) mb.setClipStartPositionMs(start);
            boolean clipEnd = availMs > totalVideoMs;
            if (clipEnd) mb.setClipEndPositionMs(start + totalVideoMs);
            long itemDurMs = clipEnd ? totalVideoMs : availMs;
            long videoUs = totalVideoMs * 1000L;
            long fadeUs = Math.min(1_500_000L, videoUs / 3);
            ArrayList<AudioProcessor> ap = new ArrayList<>();
            ap.add(new MusicGainProcessor(project.musicVolume, false, project.musicFadeOut, videoUs, fadeUs));
            EditedMediaItem audioItem = new EditedMediaItem.Builder(mb.build())
                    .setRemoveVideo(true)
                    .setDurationUs(Math.max(1L, itemDurMs * 1000L))
                    .setEffects(new Effects(ap, ImmutableList.<Effect>of()))
                    .build();
            boolean looping = project.musicLoop && availMs < totalVideoMs;
            return new EditedMediaItemSequence(ImmutableList.of(audioItem), looping);
        } catch (Exception e) {
            return null;
        }
    }

    private static Bitmap extractSampleFrame(Context ctx, Uri uri, boolean isImage, long timeMs) {
        if (isImage) {
            try {
                return ctx.getContentResolver().loadThumbnail(uri, new android.util.Size(160, 160), null);
            } catch (Exception e) {
                return null;
            }
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, uri);
            return r.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }
}
