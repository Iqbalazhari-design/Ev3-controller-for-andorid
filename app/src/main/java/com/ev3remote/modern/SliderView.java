package com.ev3remote.modern;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * Slider untuk motor tambahan (lengan, capit, dll). Nilai -1..1.
 * Kalau "sticky" (Tetap), posisi tidak kembali ke tengah saat jari dilepas.
 */
public class SliderView extends View {

    public interface ChangeListener {
        void onSliderPositionChanged(SliderView slider);
    }

    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ChangeListener listener;
    private int w, h;
    private float position;
    private boolean sticky;

    public SliderView(Context c) { this(c, null); }

    public SliderView(Context c, AttributeSet a) { this(c, a, 0); }

    public SliderView(Context c, AttributeSet a, int defStyle) {
        super(c, a, defStyle);
        axisPaint.setColor(0xFFCCCCCC);
        axisPaint.setStrokeWidth(getResources().getDisplayMetrics().density);
        pointerPaint.setARGB(255, 150, 200, 150);
        if (Build.VERSION.SDK_INT < 28) setLayerType(LAYER_TYPE_SOFTWARE, null);
        pointerPaint.setShadowLayer(5f, 0f, 2f, 0xFF000000);
    }

    public float getPosition() { return position; }

    public void setChangeListener(ChangeListener l) { listener = l; }

    public void setSticky(boolean s) {
        if (sticky != s) {
            position = 0;
            invalidate();
        }
        sticky = s;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (!enabled) position = 0;
        setAlpha(enabled ? 1f : 0.35f);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        super.onSizeChanged(nw, nh, ow, oh);
        w = nw;
        h = nh;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (!isEnabled()) return;
        if (w >= h) {
            c.drawLine(w / 2f, 0, w / 2f, h, axisPaint);
            float cx = w - ((w - h) * ((position + 1f) / 2f) + h / 2f);
            c.drawCircle(cx, h / 2f, h / 2f, pointerPaint);
        } else {
            c.drawLine(0, h / 2f, w, h / 2f, axisPaint);
            float cy = h - ((h - w) * ((position + 1f) / 2f) + w / 2f);
            c.drawCircle(w / 2f, cy, w / 2f, pointerPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled() || w == h) return true;
        float old = position;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!sticky) position = 0;
            if (action == MotionEvent.ACTION_UP) performClick();
        } else {
            getParent().requestDisallowInterceptTouchEvent(true);
            if (w >= h) {
                position = (w / 2f - e.getX()) / ((w - h) / 2f);
            } else {
                position = (h / 2f - e.getY()) / ((h - w) / 2f);
            }
            if (position > 1f) position = 1f;
            else if (position < -1f) position = -1f;
            else if (position >= -0.05f && position <= 0.05f) position = 0f;
        }
        if (old != position && listener != null) listener.onSliderPositionChanged(this);
        invalidate();
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
