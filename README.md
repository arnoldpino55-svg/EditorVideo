# Editor de Video (versión básica)

App Android gratuita para editar videos en el celular:

- Recortar, unir clips, velocidad (0.25x–4x) y exportar a la galería (Media3 Transformer).
- Estabilizador con OpenCV (seguimiento de puntos + suavizado + recorte).
- Subtítulos automáticos con whisper.cpp en el celular (modelo tiny/base que se descarga la primera vez), editables, quemados en el video o exportados como .srt.
- Seguimiento con zoom: marcas un sujeto y la cámara lo sigue con zoom suave (OpenCV TrackerMIL + keyframes con easing).

Licencia: GPL-3.0. Compilado con GitHub Actions (artefacto apk-debug).
