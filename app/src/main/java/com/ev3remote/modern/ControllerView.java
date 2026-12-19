package com.ev3remote.modern;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;

/**
 * Bidang joystick. Posisi jari (atau kemiringan HP) diubah jadi daya motor
 * kiri dan kanan ala "tank drive", dengan rumus yang sama seperti aplikasi lama.
 */
public class ControllerView extends View implements SensorEventListener {

    public interface PowerChangeListener {
        void onPowerChanged(float left, float right);
    }

    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] rotationMatrix = new float[9];
    private final float[] orientation = new float[3];

    private PowerChangeListener listener;
    private int w, h;
    private float currentX, currentY;
    private float leftPower, rightPower;
    private boolean pressed;
    private int displayRotation = Surface.ROTATION_0;
    private boolean sensorRegistered;

    public ControllerView(Context context) {
        this(context, null);
    }

    public ControllerView(Context context, AttributeSet attrs) {
        super(context, attrs);
        axisPaint.setColor(0xFFCCCCCC);
        axisPaint.setStrokeWidth(getResources().getDisplayMetrics().density);
        pointerPaint.setARGB(255, 150, 200, 150);
        if (Build.VERSION.SDK_INT < 28) {
            setLayerType(LAYER_TYPE_SOFTWARE, null); // shadowLayer butuh ini di Android lama
        }
        pointerPaint.setShadowLayer(5f, 0f, 2f, 0xFF000000);
    }

    public void setPowerChangeListener(PowerChangeListener l) {
        listener = l;
    }

    public void setDisplayRotation(int rotation) {
        displayRotation = rotation;
    }

    private void center() {
        currentX = w / 2f;
        currentY = h / 2f;
    }

    private void updatePower() {
        if (w == 0 || h == 0) return;
        float x = 1f - currentX / (w / 2f);   // +1 = kiri, -1 = kanan
        float y = 1f - currentY / (h / 2f);   // +1 = atas (maju), -1 = bawah
        float left = y - x / 2f;
        float right = y + x / 2f;
        if (Math.abs(left) > 1f) {
            right *= Math.abs(1f / left);
            left = Math.signum(left);
        }
        if (Math.abs(right) > 1f) {
            left *= Math.abs(1f / right);
            right = Math.signum(right);
        }
        if (left != leftPower || right != rightPower) {
            leftPower = left;
            rightPower = right;
            if (listener != null) listener.onPowerChanged(left, right);
        }
        invalidate();
    }

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        super.onSizeChanged(nw, nh, ow, oh);
        w = nw;
        h = nh;
        center();
        updatePower();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        c.drawLine(0, h / 2f, w, h / 2f, axisPaint);
        c.drawLine(w / 2f, 0, w / 2f, h, axisPaint);
        c.drawCircle(currentX, currentY, (w + h) / 40f, pointerPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pressed = false;
            center();
            if (action == MotionEvent.ACTION_UP) performClick();
        } else {
            pressed = true;
            getParent().requestDisallowInterceptTouchEvent(true);
            currentX = Math.max(0, Math.min(w, e.getX()));
            currentY = Math.max(0, Math.min(h, e.getY()));
        }
        updatePower();
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    /** Hidup/matikan kemudi dengan memiringkan HP (sensor rotation vector). */
    public void setUseOrientation(Activity activity, boolean use) {
        SensorManager sm = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
        Sensor sensor = sm != null ? sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) : null;
        if (sm != null && sensorRegistered) {
            sm.unregisterListener(this);
            sensorRegistered = false;
        }
        if (use && sm != null && sensor != null) {
            sensorRegistered = sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            center();
            updatePower();
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    public boolean hasOrientationSensor() {
        SensorManager sm = (SensorManager) getContext().getSystemService(Context.SENSOR_SERVICE);
        return sm != null && sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (pressed || event.sensor.getType() != Sensor.TYPE_ROTATION_VECTOR) return;
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values);
        SensorManager.remapCoordinateSystem(rotationMatrix,
                SensorManager.AXIS_X, SensorManager.AXIS_Y, rotationMatrix);
        SensorManager.getOrientation(rotationMatrix, orientation);
        float x = orientation[2] * 2f;   // roll
        float y = orientation[1] * 2f;   // pitch
        switch (displayRotation) {
            case Surface.ROTATION_90: { float t = x; x = -y; y = t; break; }
            case Surface.ROTATION_180: { y = -y; break; }
            case Surface.ROTATION_270: { float t = x; x = y; y = -t; break; }
            default: break;
        }
        y += 0.5f;   // posisi netral: HP agak miring ke arah pengguna
        if (Math.abs(x) > 1f) x = Math.signum(x);
        if (Math.abs(y) > 1f) y = Math.signum(y);
        if (x * x + y * y < 0.0025f) { x = 0; y = 0; }   // zona mati
        currentX = (w / 2f) * (1f + x);
        currentY = (h / 2f) * (1f - y);
        updatePower();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
