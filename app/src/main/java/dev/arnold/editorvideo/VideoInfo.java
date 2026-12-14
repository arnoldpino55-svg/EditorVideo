package dev.arnold.editorvideo;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;

final class VideoInfo {
    final Uri uri;
    final String name;
    final int width, height, rotation;
    final long durationMs;

    private VideoInfo(Uri uri, String name, int w, int h, int rot, long dur) {
        this.uri = uri; this.name = name; this.width = w; this.height = h; this.rotation = rot; this.durationMs = dur;
    }

    int displayW() { return rotation % 180 == 0 ? width : height; }
    int displayH() { return rotation % 180 == 0 ? height : width; }

    private static int num(String s) {
        try { return s == null ? 0 : Integer.parseInt(s.trim()); } catch (Exception e) { return 0; }
    }

    static VideoInfo load(Context c, Uri u) throws Exception {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        int w, h, rot; long dur;
        try {
            r.setDataSource(c, u);
            w = num(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            h = num(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            rot = num(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            dur = d == null ? 0 : Long.parseLong(d.trim());
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
        if (w <= 0 || h <= 0) throw new Exception("No es un video válido");
        rot = ((rot % 360) + 360) % 360;
        String name = "video";
        try (Cursor cur = c.getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) {
                String n = cur.getString(0);
                if (n != null) name = n;
            }
        } catch (Exception ignored) {}
        return new VideoInfo(u, name, w, h, rot, dur);
    }

    Bitmap firstFrame(Context c) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(c, uri);
            return r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (Exception e) {
            return null;
        } finally {
            try { r.release(); } catch (Exception ignored) {}
        }
    }
}
