package dev.arnold.editorvideo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Línea de tiempo visual estilo InShot: regla de tiempo (00:00, 00:02…), bloques de clips
 * seleccionables, asas verdes arrastrables en modo Recortar, línea de reproducción y zoom.
 */
final class TimelineView extends View {
    interface Listener {
        void onSelectClip(int index);
        void onScrubTimeline(long timelineMs);
        void onTrimChanged(int clipIndex, long newStartMs, long newEndMs, boolean finished);
    }

    private Listener listener;
    private List<ProjectModel.ClipItem> clips = new ArrayList<>();
    private int selectedIndex = 0;
    private long playheadMs = 0L;
    private boolean trimMode = false;
    private boolean zoomed = false;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rulerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint selStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint playheadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final int DRAG_NONE = 0;
    private static final int DRAG_PLAYHEAD = 1;
    private static final int DRAG_TRIM_LEFT = 2;
    private static final int DRAG_TRIM_RIGHT = 3;
    private int dragMode = DRAG_NONE;
    private float dragStartX = 0f;
    private long dragOrigStartMs = 0L;
    private long dragOrigEndMs = 0L;

    TimelineView(Context c) {
        super(c);
        bgPaint.setColor(0xFF14181F);
        rulerPaint.setColor(0xFF78909C);
        rulerPaint.setTextSize(Ui.dp(c, 10));
        rulerPaint.setStrokeWidth(Ui.dp(c, 1));

        clipPaint.setStyle(Paint.Style.FILL);
        selStrokePaint.setStyle(Paint.Style.STROKE);
        selStrokePaint.setStrokeWidth(Ui.dp(c, 2.5f));
        selStrokePaint.setColor(0xFF2ECC71);

        handlePaint.setColor(0xFF2ECC71);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(Ui.dp(c, 11));

        playheadPaint.setColor(0xFFFF5252);
        playheadPaint.setStrokeWidth(Ui.dp(c, 2.5f));
    }

    void setListener(Listener l) { this.listener = l; }

    void setData(List<ProjectModel.ClipItem> clips, int selectedIndex, long playheadMs) {
        this.clips = clips != null ? clips : new ArrayList<>();
        this.selectedIndex = Math.max(0, Math.min(Math.max(0, this.clips.size() - 1), selectedIndex));
        this.playheadMs = Math.max(0L, playheadMs);
        invalidate();
    }

    void setPlayheadMs(long ms) {
        this.playheadMs = Math.max(0L, ms);
        invalidate();
    }

    void setTrimMode(boolean enabled) {
        this.trimMode = enabled;
        invalidate();
    }

    void setZoomed(boolean zoomed) {
        this.zoomed = zoomed;
        invalidate();
    }

    boolean isZoomed() { return zoomed; }

    private long totalDurationMs() {
        long sum = 0L;
        for (ProjectModel.ClipItem c : clips) sum += c.effectiveDurationMs();
        return Math.max(1L, sum);
    }

    private float contentLeft() { return Ui.dp(getContext(), 12); }
    private float contentRight() { return Math.max(contentLeft() + 10, getWidth() - Ui.dp(getContext(), 12)); }
    private float contentWidth() { return Math.max(10f, contentRight() - contentLeft()); }

    private float msToX(long ms) {
        long total = totalDurationMs();
        float frac = (float) ms / (float) total;
        if (zoomed && selectedIndex >= 0 && selectedIndex < clips.size()) {
            long clipStart = 0L;
            for (int i = 0; i < selectedIndex; i++) clipStart += clips.get(i).effectiveDurationMs();
            long clipDur = Math.max(1L, clips.get(selectedIndex).effectiveDurationMs());
            frac = (float) (ms - clipStart) / (float) clipDur;
        }
        return contentLeft() + Math.max(0f, Math.min(1f, frac)) * contentWidth();
    }

    private long xToMs(float x) {
        float frac = (x - contentLeft()) / contentWidth();
        frac = Math.max(0f, Math.min(1f, frac));
        if (zoomed && selectedIndex >= 0 && selectedIndex < clips.size()) {
            long clipStart = 0L;
            for (int i = 0; i < selectedIndex; i++) clipStart += clips.get(i).effectiveDurationMs();
            long clipDur = Math.max(1L, clips.get(selectedIndex).effectiveDurationMs());
            return clipStart + Math.round(frac * clipDur);
        }
        return Math.round(frac * totalDurationMs());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        canvas.drawRect(0, 0, w, h, bgPaint);

        float rulerH = Ui.dp(getContext(), 22);
        long total = totalDurationMs();
        long viewStart = 0L;
        long viewDur = total;
        if (zoomed && selectedIndex >= 0 && selectedIndex < clips.size()) {
            for (int i = 0; i < selectedIndex; i++) viewStart += clips.get(i).effectiveDurationMs();
            viewDur = Math.max(1L, clips.get(selectedIndex).effectiveDurationMs());
        }

        // Regla de tiempo
        int ticks = 6;
        for (int i = 0; i <= ticks; i++) {
            float tx = contentLeft() + (contentWidth() * i) / ticks;
            long tms = viewStart + (viewDur * i) / ticks;
            canvas.drawLine(tx, rulerH - Ui.dp(getContext(), 6), tx, rulerH, rulerPaint);
            canvas.drawText(Ui.timeShort(tms), Math.max(2f, tx - Ui.dp(getContext(), 12)), rulerH - Ui.dp(getContext(), 8), rulerPaint);
        }

        float trackTop = rulerH + Ui.dp(getContext(), 6);
        float trackBottom = h - Ui.dp(getContext(), 8);
        float r = Ui.dp(getContext(), 6);

        long cursor = 0L;
        for (int i = 0; i < clips.size(); i++) {
            ProjectModel.ClipItem clip = clips.get(i);
            long dur = clip.effectiveDurationMs();
            if (zoomed && i != selectedIndex) {
                cursor += dur;
                continue;
            }
            float x1 = msToX(cursor);
            float x2 = msToX(cursor + dur);
            if (x2 - x1 < Ui.dp(getContext(), 4)) x2 = x1 + Ui.dp(getContext(), 4);

            clipPaint.setColor(i == selectedIndex ? 0xFF283A4E : (clip.isImage ? 0xFF3E2723 : 0xFF222A35));
            RectF rect = new RectF(x1 + 1, trackTop, x2 - 1, trackBottom);
            canvas.drawRoundRect(rect, r, r, clipPaint);

            if (i == selectedIndex) {
                canvas.drawRoundRect(rect, r, r, selStrokePaint);
                if (trimMode) {
                    float hw = Ui.dp(getContext(), 10);
                    canvas.drawRoundRect(new RectF(rect.left, trackTop, rect.left + hw, trackBottom), 4, 4, handlePaint);
                    canvas.drawRoundRect(new RectF(rect.right - hw, trackTop, rect.right, trackBottom), 4, 4, handlePaint);
                }
            }

            if (x2 - x1 > Ui.dp(getContext(), 42)) {
                String lbl = (i + 1) + " · " + String.format(Locale.US, "%.1fs", dur / 1000f);
                canvas.drawText(lbl, x1 + Ui.dp(getContext(), trimMode && i == selectedIndex ? 14 : 6),
                        (trackTop + trackBottom) / 2f + Ui.dp(getContext(), 4), textPaint);
            }
            cursor += dur;
        }

        // Línea de reproducción (playhead)
        float px = msToX(playheadMs);
        canvas.drawLine(px, 0, px, h, playheadPaint);
        canvas.drawCircle(px, rulerH, Ui.dp(getContext(), 4.5f), playheadPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (clips.isEmpty()) return false;
        float x = event.getX();
        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            // Verificar asas de recorte si estamos en trimMode
            if (trimMode && selectedIndex >= 0 && selectedIndex < clips.size()) {
                long cs = 0L;
                for (int i = 0; i < selectedIndex; i++) cs += clips.get(i).effectiveDurationMs();
                ProjectModel.ClipItem sel = clips.get(selectedIndex);
                float lx = msToX(cs);
                float rx = msToX(cs + sel.effectiveDurationMs());
                float tol = Ui.dp(getContext(), 22);
                if (Math.abs(x - lx) <= tol) {
                    dragMode = DRAG_TRIM_LEFT;
                    dragStartX = x;
                    dragOrigStartMs = sel.startMs;
                    dragOrigEndMs = sel.endMs;
                    return true;
                }
                if (Math.abs(x - rx) <= tol) {
                    dragMode = DRAG_TRIM_RIGHT;
                    dragStartX = x;
                    dragOrigStartMs = sel.startMs;
                    dragOrigEndMs = sel.endMs;
                    return true;
                }
            }

            // Seleccionar clip tocado y mover playhead
            long ms = xToMs(x);
            int tapped = findClipIndexAt(ms);
            if (tapped >= 0 && tapped != selectedIndex) {
                selectedIndex = tapped;
                if (listener != null) listener.onSelectClip(tapped);
            }
            dragMode = DRAG_PLAYHEAD;
            playheadMs = ms;
            if (listener != null) listener.onScrubTimeline(ms);
            invalidate();
            return true;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (dragMode == DRAG_PLAYHEAD) {
                long ms = xToMs(x);
                playheadMs = ms;
                if (listener != null) listener.onScrubTimeline(ms);
                invalidate();
                return true;
            } else if ((dragMode == DRAG_TRIM_LEFT || dragMode == DRAG_TRIM_RIGHT)
                    && selectedIndex >= 0 && selectedIndex < clips.size()) {
                ProjectModel.ClipItem sel = clips.get(selectedIndex);
                float dxFrac = (x - dragStartX) / contentWidth();
                long deltaMs = Math.round(dxFrac * sel.sourceDurationMs);
                long ns = dragOrigStartMs;
                long ne = dragOrigEndMs;
                if (dragMode == DRAG_TRIM_LEFT) {
                    ns = Math.max(0L, Math.min(dragOrigEndMs - ProjectModel.MIN_CLIP_MS, dragOrigStartMs + deltaMs));
                } else {
                    ne = Math.min(sel.sourceDurationMs, Math.max(dragOrigStartMs + ProjectModel.MIN_CLIP_MS, dragOrigEndMs + deltaMs));
                }
                if (listener != null) listener.onTrimChanged(selectedIndex, ns, ne, false);
                return true;
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if ((dragMode == DRAG_TRIM_LEFT || dragMode == DRAG_TRIM_RIGHT)
                    && selectedIndex >= 0 && selectedIndex < clips.size()) {
                ProjectModel.ClipItem sel = clips.get(selectedIndex);
                if (listener != null) listener.onTrimChanged(selectedIndex, sel.startMs, sel.endMs, true);
            }
            dragMode = DRAG_NONE;
            getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        return super.onTouchEvent(event);
    }

    private int findClipIndexAt(long ms) {
        long cursor = 0L;
        for (int i = 0; i < clips.size(); i++) {
            long dur = clips.get(i).effectiveDurationMs();
            if (ms <= cursor + dur || i == clips.size() - 1) return i;
            cursor += dur;
        }
        return 0;
    }
}
