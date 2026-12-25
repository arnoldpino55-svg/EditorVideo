package dev.arnold.editorvideo;

import androidx.media3.effect.RgbMatrix;

/** Aplica filtro de color + intensidad + opacidad mezclada hacia el color de fondo en GPU (Media3 1.4.1). */
final class ColorFilterEffect implements RgbMatrix {
    private final float[] matrix;

    ColorFilterEffect(ProjectModel.FilterPreset preset, float intensity, float opacity, int bgColor) {
        this.matrix = ProjectModel.buildColorMatrix4x4(preset, intensity, opacity, bgColor);
    }

    @Override
    public float[] getMatrix(long presentationTimeUs, boolean useHdr) {
        return matrix;
    }
}
