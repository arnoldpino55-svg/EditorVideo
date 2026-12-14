package dev.arnold.editorvideo;

final class Whisper {
    static { System.loadLibrary("whisperjni"); }
    private Whisper() {}
    static native byte[] transcribe(String modelPath, float[] samples16k, int threads, String lang);
    static native int progress();
}
