// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;

/** Hue around the disc, saturation from its centre; brightness is a separate slider. */
final class ColourWheel extends View {
    interface Listener { void changed(float hue, float saturation); }
    private final Paint spectrum = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private float radius, hue, saturation;
    private int pointer = MotionEvent.INVALID_POINTER_ID;
    private Listener listener;

    ColourWheel(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        // The RGB controls provide the same choices with native screen-reader sliders.
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        marker.setStyle(Paint.Style.STROKE);
    }

    void setSelection(float hue, float saturation) {
        this.hue = hue;
        this.saturation = saturation;
        invalidate();
    }

    void setListener(Listener listener) { this.listener = listener; }

    @Override protected void onMeasure(int width, int height) {
        int size = Math.round(280 * density);
        setMeasuredDimension(resolveSize(size, width), resolveSize(size, height));
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        radius = Math.max(1, Math.min(width, height) / 2f - 14 * density);
        spectrum.setShader(new SweepGradient(width / 2f, height / 2f,
                new int[]{Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED}, null));
        white.setShader(new RadialGradient(width / 2f, height / 2f, radius,
                Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        canvas.drawCircle(cx, cy, radius, spectrum);
        canvas.drawCircle(cx, cy, radius, white);
        double angle = Math.toRadians(hue);
        float x = cx + (float) Math.cos(angle) * radius * saturation;
        float y = cy + (float) Math.sin(angle) * radius * saturation;
        marker.setStrokeWidth(5 * density);
        marker.setColor(0xff202124);
        canvas.drawCircle(x, y, 8 * density, marker);
        marker.setStrokeWidth(2.5f * density);
        marker.setColor(Color.WHITE);
        canvas.drawCircle(x, y, 8 * density, marker);
    }

    static float hueAt(float x, float y) {
        return ((float) Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    static float saturationAt(float x, float y, float radius) {
        return radius > 0 ? Math.min(1, (float) Math.hypot(x, y) / radius) : 0;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (Math.hypot(event.getX() - getWidth() / 2f, event.getY() - getHeight() / 2f) > radius + 12 * density)
                return false;
            pointer = event.getPointerId(0);
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        int index = event.findPointerIndex(pointer);
        if (action == MotionEvent.ACTION_CANCEL || (action == MotionEvent.ACTION_POINTER_UP
                && event.getPointerId(event.getActionIndex()) == pointer)) {
            pointer = MotionEvent.INVALID_POINTER_ID;
            getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        if (index < 0) return false;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            float x = event.getX(index) - getWidth() / 2f, y = event.getY(index) - getHeight() / 2f;
            float selectedSaturation = saturationAt(x, y, radius);
            setSelection(selectedSaturation == 0 ? hue : hueAt(x, y), selectedSaturation);
            if (listener != null) listener.changed(hue, saturation);
        }
        if (action == MotionEvent.ACTION_UP) {
            pointer = MotionEvent.INVALID_POINTER_ID;
            getParent().requestDisallowInterceptTouchEvent(false);
            performClick();
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
