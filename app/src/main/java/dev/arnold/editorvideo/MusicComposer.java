package dev.arnold.editorvideo;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import com.google.common.collect.ImmutableList;
import java.util.ArrayList;

/* Arma la composición: video (con o sin audio original) + la música elegida. */
final class MusicComposer {
static final class AudioInfo {
final Uri uri;
final String name;
final long durationMs;
final String mime;
AudioInfo(Uri u, String n, long d, String m) { uri = u; name = n; durationMs = d; mime = m; }
}

static final class UserError extends Exception {
    UserError(String m) { super(m); }
}

static boolean hasAudioTrack(Context c, Uri u) {
    MediaExtractor ex = new MediaExtractor();
    try {
        ex.setDataSource(c, u, null);
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String m = f.getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith("audio/")) return true;
        }
    } catch (Throwable ignored) {
    } finally {
        try { ex.release(); } catch (Throwable ignored) {}
    }
    return false;
}

static AudioInfo loadAudio(Context c, Uri u) throws Exception {
    MediaExtractor ex = new MediaExtractor();
    String mime = null;
    long durUs = 0;
    try {
        ex.setDataSource(c, u, null);
        for (int i = 0; i < ex.getTrackCount(); i++) {
            MediaFormat f = ex.getTrackFormat(i);
            String m = f.getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith("audio/")) {
                mime = m;
                if (f.containsKey(MediaFormat.KEY_DURATION)) durUs = f.getLong(MediaFormat.KEY_DURATION);
                break;
            }
        }
    } finally {
        ex.release();
    }
    if (mime == null) throw new UserError("El archivo elegido no tiene audio. Elige un archivo de música (mp3, m4a, aac, wav u ogg).");
    long durMs = durUs / 1000;
    if (durMs <= 0) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, u);
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (d != null) durMs = Long.parseLong(d.trim());
        } catch (Exception ignored) {
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }
    if (durMs <= 0) throw new UserError("No se pudo saber cuánto dura el audio. Prueba con otro archivo.");
    String name = "audio";
    try (android.database.Cursor cur = c.getContentResolver().query(u, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
        if (cur != null && cur.moveToFirst() && cur.getString(0) != null) name = cur.getString(0);
    } catch (Exception ignored) {}
    return new AudioInfo(u, name, durMs, mime);
}

/** Compatibilidad con la firma anterior (sin mezcla ni fade in). */
static Composition build(VideoInfo v, AudioInfo a, long offsetMs, float volume, boolean loop, boolean fadeOut, boolean forPreview) {
    return build(v, a, offsetMs, volume, loop, false, fadeOut, false, 1f, false, forPreview);
}

/**
 * @param keepOriginal true para conservar y mezclar el audio original del video.
 * @param videoHasAudio true si el video tiene pista de audio.
 * @param forPreview true para la vista previa.
 */
static Composition build(VideoInfo v, AudioInfo a, long offsetMs, float volume, boolean loop,
                         boolean fadeIn, boolean fadeOut, boolean keepOriginal, float origVolume,
                         boolean videoHasAudio, boolean forPreview) {
    long videoUs = v.durationMs * 1000L;
    boolean mixOrig = keepOriginal && videoHasAudio;

    EditedMediaItem.Builder videoBuilder = new EditedMediaItem.Builder(MediaItem.fromUri(v.uri))
            .setRemoveAudio(!mixOrig)
            .setDurationUs(videoUs);
    if (mixOrig) {
        ArrayList<AudioProcessor> vap = new ArrayList<>();
        vap.add(new MusicGainProcessor(origVolume, false, false, videoUs, 0));
        videoBuilder.setEffects(new Effects(vap, ImmutableList.<Effect>of()));
    }
    EditedMediaItemSequence videoSeq = new EditedMediaItemSequence(ImmutableList.of(videoBuilder.build()));

    long start = Math.max(0, Math.min(offsetMs, a.durationMs - 100));
    long availMs = a.durationMs - start;
    MediaItem.Builder mb = new MediaItem.Builder().setUri(a.uri);
    if (start > 0) mb.setClipStartPositionMs(start);
    boolean clipEnd = availMs > v.durationMs;
    if (clipEnd) mb.setClipEndPositionMs(start + v.durationMs);
    long itemDurMs = clipEnd ? v.durationMs : availMs;

    long fadeUs = Math.min(1_500_000L, videoUs / 3);
    ArrayList<AudioProcessor> ap = new ArrayList<>();
    ap.add(new MusicGainProcessor(volume, fadeIn, fadeOut, videoUs, fadeUs));
    EditedMediaItem audioItem = new EditedMediaItem.Builder(mb.build())
            .setRemoveVideo(true)
            .setDurationUs(Math.max(1, itemDurMs * 1000L))
            .setEffects(new Effects(ap, ImmutableList.<Effect>of()))
            .build();

    boolean looping = loop && availMs < v.durationMs;
    EditedMediaItemSequence audioSeq = new EditedMediaItemSequence(ImmutableList.of(audioItem), looping);

    return new Composition.Builder(ImmutableList.of(videoSeq, audioSeq))
            .setTransmuxVideo(true)
            .build();
}


}
