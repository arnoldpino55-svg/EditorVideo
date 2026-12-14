package dev.arnold.editorvideo;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Descarga el modelo de whisper (gratis, Hugging Face) la primera vez. */
final class ModelManager {
    static File file(Context c, String name) {
        return new File(new File(c.getFilesDir(), "models"), "ggml-" + name + ".bin");
    }

    static boolean has(Context c, String name) {
        File f = file(c, name);
        return f.exists() && f.length() > 30_000_000L;
    }

    static File ensure(Context c, String name, FrameReader.Progress pr) throws Exception {
        File f = file(c, name);
        if (has(c, name)) return f;
        f.getParentFile().mkdirs();
        File part = new File(f.getPath() + ".part");
        String u = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-" + name + ".bin";
        HttpURLConnection con = null;
        for (int hop = 0; hop < 6; hop++) {
            con = (HttpURLConnection) new URL(u).openConnection();
            con.setInstanceFollowRedirects(false);
            con.setConnectTimeout(20000);
            con.setReadTimeout(30000);
            int code = con.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = con.getHeaderField("Location");
                con.disconnect();
                if (loc == null) throw new Exception("Redirección inválida");
                u = new URL(new URL(u), loc).toString();
                continue;
            }
            if (code != 200) throw new Exception("Error de descarga HTTP " + code);
            break;
        }
        long total = con.getContentLengthLong();
        long got = 0;
        int last = -1;
        try (InputStream in = con.getInputStream(); OutputStream os = new FileOutputStream(part)) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                os.write(buf, 0, n);
                got += n;
                if (total > 0 && pr != null) {
                    int p = (int) (got * 100 / total);
                    if (p != last) { last = p; pr.onProgress(p); }
                }
            }
        } finally {
            con.disconnect();
        }
        if (got < 30_000_000L || (total > 0 && got != total)) {
            part.delete();
            throw new Exception("Descarga incompleta, inténtalo de nuevo");
        }
        if (!part.renameTo(f)) throw new Exception("No se pudo guardar el modelo");
        return f;
    }
}
