package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Bitmap;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Guarda, lista, renombra y elimina borradores en getFilesDir()/drafts/*.json. */
final class DraftStore {
    private DraftStore() {}

    static File draftsDir(Context c) {
        File d = new File(c.getFilesDir(), "drafts");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File framesDir(Context c) {
        File d = new File(draftsDir(c), "frames");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File saveFreezeFrame(Context c, Bitmap bmp) throws Exception {
        File out = new File(framesDir(c), "freeze_" + System.currentTimeMillis() + ".jpg");
        try (FileOutputStream fos = new FileOutputStream(out)) {
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos);
        }
        return out;
    }

    static void save(Context c, ProjectModel.ProjectData p) throws Exception {
        if (p == null || p.clips.isEmpty()) return;
        p.updatedAtMs = System.currentTimeMillis();
        String safeId = p.id.replaceAll("[^A-Za-z0-9_\\-]", "_");
        File f = new File(draftsDir(c), safeId + ".json");
        byte[] bytes = p.toJson().getBytes(StandardCharsets.UTF_8);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(bytes);
        }
    }

    static ProjectModel.ProjectData load(Context c, String id) throws Exception {
        String safeId = id.replaceAll("[^A-Za-z0-9_\\-]", "_");
        File f = new File(draftsDir(c), safeId + ".json");
        if (!f.exists()) return null;
        return readFile(f);
    }

    static List<ProjectModel.ProjectData> list(Context c) {
        ArrayList<ProjectModel.ProjectData> out = new ArrayList<>();
        File[] files = draftsDir(c).listFiles((dir, name) -> name.endsWith(".json"));
        if (files == null) return out;
        for (File f : files) {
            try {
                ProjectModel.ProjectData p = readFile(f);
                if (p != null && !p.clips.isEmpty()) out.add(p);
            } catch (Exception ignored) {}
        }
        Collections.sort(out, (a, b) -> Long.compare(b.updatedAtMs, a.updatedAtMs));
        return out;
    }

    static boolean delete(Context c, String id) {
        String safeId = id.replaceAll("[^A-Za-z0-9_\\-]", "_");
        File f = new File(draftsDir(c), safeId + ".json");
        return !f.exists() || f.delete();
    }

    static boolean rename(Context c, String id, String newName) {
        try {
            ProjectModel.ProjectData p = load(c, id);
            if (p == null) return false;
            p.name = newName == null || newName.trim().isEmpty() ? "Proyecto" : newName.trim();
            save(c, p);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static ProjectModel.ProjectData readFile(File f) throws Exception {
        byte[] buf = new byte[(int) Math.min(f.length(), 4 * 1024 * 1024)];
        try (FileInputStream fis = new FileInputStream(f)) {
            int off = 0, n;
            while (off < buf.length && (n = fis.read(buf, off, buf.length - off)) > 0) off += n;
            return ProjectModel.ProjectData.fromJson(new String(buf, 0, off, StandardCharsets.UTF_8));
        }
    }
}
