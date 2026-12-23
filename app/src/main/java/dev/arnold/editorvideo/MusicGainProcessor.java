package dev.arnold.editorvideo;

import androidx.media3.common.C;
import androidx.media3.common.audio.BaseAudioProcessor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/* Aplica el volumen de la pista y, si se pide, desvanecimiento de entrada y/o salida. */
final class MusicGainProcessor extends BaseAudioProcessor {
private final float gain;
private final boolean fadeIn;
private final boolean fadeOut;
private final long totalUs;
private final long fadeUs;
private long framesDone;

MusicGainProcessor(float gain, boolean fadeOut, long totalUs, long fadeUs) {
    this(gain, false, fadeOut, totalUs, fadeUs);
}

MusicGainProcessor(float gain, boolean fadeIn, boolean fadeOut, long totalUs, long fadeUs) {
    this.gain = gain;
    this.fadeIn = fadeIn;
    this.fadeOut = fadeOut;
    this.totalUs = totalUs;
    this.fadeUs = fadeUs;
}

private boolean supported() {
    int e = inputAudioFormat.encoding;
    return e == C.ENCODING_PCM_16BIT || e == C.ENCODING_PCM_FLOAT;
}

@Override
public boolean isActive() {
    return super.isActive() && supported() && (gain != 1f || (fadeIn && fadeUs > 0) || (fadeOut && fadeUs > 0));
}

@Override
protected void onFlush() {
    framesDone = 0;
}

private float factor(long frameIndex) {
    float f = gain;
    if (fadeUs > 0 && (fadeIn || fadeOut)) {
        long tUs = frameIndex * 1_000_000L / Math.max(1, inputAudioFormat.sampleRate);
        if (fadeIn && tUs < fadeUs) {
            f *= Math.max(0f, (float) tUs / fadeUs);
        }
        if (fadeOut && totalUs > 0) {
            long left = totalUs - tUs;
            if (left < fadeUs) {
                f *= Math.max(0f, (float) left / fadeUs);
            }
        }
    }
    return f;
}

@Override
public void queueInput(ByteBuffer in) {
    int ch = Math.max(1, inputAudioFormat.channelCount);
    boolean isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT;
    int bytes = in.remaining();
    ByteBuffer out = replaceOutputBuffer(bytes).order(ByteOrder.nativeOrder());
    ByteBuffer src = in.order(ByteOrder.nativeOrder());
    int bpf = isFloat ? 4 : 2;
    int samples = bytes / bpf;
    for (int i = 0; i < samples; i++) {
        float f = factor(framesDone + i / ch);
        if (isFloat) {
            float v = src.getFloat() * f;
            out.putFloat(Math.max(-1f, Math.min(1f, v)));
        } else {
            int v = Math.round(src.getShort() * f);
            out.putShort((short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v)));
        }
    }
    while (src.hasRemaining() && out.hasRemaining()) out.put(src.get());
    framesDone += samples / ch;
    in.position(in.limit());
    out.flip();
}


}
