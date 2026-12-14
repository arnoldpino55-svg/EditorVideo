#include <jni.h>
#include <atomic>
#include <string>
#include "whisper.h"

static std::atomic<int> g_progress{0};

static void on_progress(struct whisper_context *, struct whisper_state *, int progress, void *) {
    g_progress.store(progress);
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_arnold_editorvideo_Whisper_progress(JNIEnv *, jclass) {
    return g_progress.load();
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_arnold_editorvideo_Whisper_transcribe(JNIEnv *env, jclass, jstring jmodel, jfloatArray jsamples,
                                               jint threads, jstring jlang) {
    g_progress.store(0);
    const char *mp = env->GetStringUTFChars(jmodel, nullptr);
    std::string model(mp);
    env->ReleaseStringUTFChars(jmodel, mp);
    const char *lp = env->GetStringUTFChars(jlang, nullptr);
    std::string lang(lp);
    env->ReleaseStringUTFChars(jlang, lp);

    std::string out;
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(model.c_str(), cparams);
    if (!ctx) {
        out = "ERROR\tNo se pudo cargar el modelo\n";
    } else {
        whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
        p.n_threads = threads;
        p.language = lang.c_str();
        p.detect_language = false;
        p.translate = false;
        p.print_progress = false;
        p.print_realtime = false;
        p.print_timestamps = false;
        p.print_special = false;
        p.no_context = true;
        p.progress_callback = on_progress;
        p.progress_callback_user_data = nullptr;
        jsize n = env->GetArrayLength(jsamples);
        jfloat *s = env->GetFloatArrayElements(jsamples, nullptr);
        int rc = whisper_full(ctx, p, s, n);
        env->ReleaseFloatArrayElements(jsamples, s, JNI_ABORT);
        if (rc != 0) {
            out = "ERROR\tFallo la transcripcion\n";
        } else {
            const char *ls = whisper_lang_str(whisper_full_lang_id(ctx));
            out += "LANG\t";
            out += ls ? ls : "?";
            out += "\n";
            int ns = whisper_full_n_segments(ctx);
            for (int i = 0; i < ns; i++) {
                long long t0 = (long long) whisper_full_get_segment_t0(ctx, i) * 10;
                long long t1 = (long long) whisper_full_get_segment_t1(ctx, i) * 10;
                const char *tx = whisper_full_get_segment_text(ctx, i);
                std::string t(tx ? tx : "");
                for (char &c : t) if (c == '\n' || c == '\t' || c == '\r') c = ' ';
                out += std::to_string(t0) + "\t" + std::to_string(t1) + "\t" + t + "\n";
            }
        }
        whisper_free(ctx);
    }
    g_progress.store(100);
    jbyteArray arr = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(arr, 0, (jsize) out.size(), (const jbyte *) out.data());
    return arr;
}
