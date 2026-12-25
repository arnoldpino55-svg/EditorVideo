package dev.arnold.editorvideo;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * Escaneo automático de videos, fotos, audios y archivos .srt usando MediaStore
 * sin obligar al usuario a navegar carpetas manualmente.
 */
final class MediaScanner {
    private MediaScanner() {}

    static final String BUCKET_ALL = "RECIENTE";

    static final class MediaEntry {
        final long id;
        final Uri uri;
        final String name;
        final String bucket;
        final boolean isImage;
        final boolean isAudio;
        final boolean isSrt;
        final long durationMs;
        final long dateModifiedSec;
        final long sizeBytes;

        MediaEntry(long id, Uri uri, String name, String bucket, boolean isImage,
                   boolean isAudio, boolean isSrt, long durationMs, long dateModifiedSec, long sizeBytes) {
            this.id = id;
            this.uri = uri;
            this.name = name != null ? name : "archivo";
            this.bucket = (bucket == null || bucket.trim().isEmpty()) ? "Otros" : bucket.trim();
            this.isImage = isImage;
            this.isAudio = isAudio;
            this.isSrt = isSrt;
            this.durationMs = Math.max(0L, durationMs);
            this.dateModifiedSec = dateModifiedSec;
            this.sizeBytes = sizeBytes;
        }
    }

    static List<MediaEntry> scanVideosAndImages(Context c, boolean includeVideos, boolean includeImages) {
        ArrayList<MediaEntry> out = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        if (includeVideos) {
            queryVideos(cr, out);
        }
        if (includeImages) {
            queryImages(cr, out);
        }
        Collections.sort(out, (a, b) -> Long.compare(b.dateModifiedSec, a.dateModifiedSec));
        return out;
    }

    private static void queryVideos(ContentResolver cr, List<MediaEntry> out) {
        String[] proj = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.SIZE
        };
        String sort = MediaStore.Video.Media.DATE_MODIFIED + " DESC, " + MediaStore.Video.Media.DATE_ADDED + " DESC";
        try (Cursor cur = cr.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, proj, null, null, sort)) {
            if (cur == null) return;
            int iId = cur.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
            int iName = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME);
            int iBucket = cur.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);
            int iDur = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION);
            int iMod = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED);
            int iAdd = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED);
            int iSize = cur.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE);
            while (cur.moveToNext()) {
                long id = cur.getLong(iId);
                long size = cur.getLong(iSize);
                if (size <= 0) continue;
                Uri uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
                long mod = cur.getLong(iMod);
                if (mod <= 0) mod = cur.getLong(iAdd);
                out.add(new MediaEntry(id, uri, cur.getString(iName), cur.getString(iBucket),
                        false, false, false, cur.getLong(iDur), mod, size));
            }
        } catch (Exception ignored) {}
    }

    private static void queryImages(ContentResolver cr, List<MediaEntry> out) {
        String[] proj = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                MediaStore.Images.Media.DATE_MODIFIED,
                MediaStore.Images.Media.DATE_ADDED,
                MediaStore.Images.Media.SIZE
        };
        String sort = MediaStore.Images.Media.DATE_MODIFIED + " DESC, " + MediaStore.Images.Media.DATE_ADDED + " DESC";
        try (Cursor cur = cr.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null, sort)) {
            if (cur == null) return;
            int iId = cur.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
            int iName = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME);
            int iBucket = cur.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);
            int iMod = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED);
            int iAdd = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED);
            int iSize = cur.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE);
            while (cur.moveToNext()) {
                long id = cur.getLong(iId);
                long size = cur.getLong(iSize);
                if (size <= 0) continue;
                Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
                long mod = cur.getLong(iMod);
                if (mod <= 0) mod = cur.getLong(iAdd);
                out.add(new MediaEntry(id, uri, cur.getString(iName), cur.getString(iBucket),
                        true, false, false, ProjectModel.DEFAULT_IMAGE_DURATION_MS, mod, size));
            }
        } catch (Exception ignored) {}
    }

    static List<MediaEntry> scanAudio(Context c) {
        ArrayList<MediaEntry> out = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        String[] proj = {
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.SIZE
        };
        String sort = MediaStore.Audio.Media.DATE_MODIFIED + " DESC, " + MediaStore.Audio.Media.DATE_ADDED + " DESC";
        try (Cursor cur = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, null, null, sort)) {
            if (cur == null) return out;
            int iId = cur.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
            int iName = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME);
            int iDur = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
            int iMod = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED);
            int iAdd = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED);
            int iSize = cur.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE);
            while (cur.moveToNext()) {
                long id = cur.getLong(iId);
                long dur = cur.getLong(iDur);
                long size = cur.getLong(iSize);
                if (size <= 0 || dur < 500) continue;
                Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);
                long mod = cur.getLong(iMod);
                if (mod <= 0) mod = cur.getLong(iAdd);
                out.add(new MediaEntry(id, uri, cur.getString(iName), "Audio",
                        false, true, false, dur, mod, size));
            }
        } catch (Exception ignored) {}
        return out;
    }

    static List<MediaEntry> scanSrtFiles(Context c) {
        ArrayList<MediaEntry> out = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        String[] proj = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.SIZE
        };
        String sel = MediaStore.Files.FileColumns.DISPLAY_NAME + " LIKE '%.srt'";
        String sort = MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC";
        try (Cursor cur = cr.query(MediaStore.Files.getContentUri("external"), proj, sel, null, sort)) {
            if (cur != null) {
                int iId = cur.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID);
                int iName = cur.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME);
                int iMod = cur.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED);
                int iSize = cur.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE);
                while (cur.moveToNext()) {
                    long id = cur.getLong(iId);
                    Uri uri = ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), id);
                    out.add(new MediaEntry(id, uri, cur.getString(iName), "Subtítulos",
                            false, false, true, 0L, cur.getLong(iMod), cur.getLong(iSize)));
                }
            }
        } catch (Exception ignored) {}

        // También revisar carpeta pública Descargas/EditorVideo si MediaStore no indexó aún
        File[] dirs = {
                new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "EditorVideo"),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "EditorVideo")
        };
        LinkedHashSet<String> seenNames = new LinkedHashSet<>();
        for (MediaEntry e : out) seenNames.add(e.name.toLowerCase(Locale.US));
        long syntheticId = -1L;
        for (File dir : dirs) {
            if (dir == null || !dir.isDirectory()) continue;
            File[] list = dir.listFiles((d, n) -> n.toLowerCase(Locale.US).endsWith(".srt"));
            if (list == null) continue;
            for (File f : list) {
                if (seenNames.add(f.getName().toLowerCase(Locale.US))) {
                    out.add(new MediaEntry(syntheticId--, Uri.fromFile(f), f.getName(), dir.getName(),
                            false, false, true, 0L, f.lastModified() / 1000L, f.length()));
                }
            }
        }
        Collections.sort(out, (a, b) -> Long.compare(b.dateModifiedSec, a.dateModifiedSec));
        return out;
    }

    static List<String> extractBuckets(List<MediaEntry> items) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        set.add(BUCKET_ALL);
        for (MediaEntry e : items) {
            if (e.bucket != null && !e.bucket.isEmpty()) set.add(e.bucket);
        }
        return new ArrayList<>(set);
    }

    static String formatBadgeDuration(long ms) {
        long s = Math.max(0L, ms / 1000L);
        long m = s / 60L;
        long sec = s % 60L;
        if (m == 0) return String.format(Locale.US, ":%02d", sec);
        return String.format(Locale.US, "%d:%02d", m, sec);
    }
}
