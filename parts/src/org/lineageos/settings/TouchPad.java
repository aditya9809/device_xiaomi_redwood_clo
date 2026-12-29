// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.FrameMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.TextView;

import java.util.Locale;

/** A local input surface. No global touch hooks, storage or background sampling. */
final class TouchPad extends View implements Window.OnFrameMetricsAvailableListener {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] points = new float[64];
    private final float unit;
    private final int accent, companion;
    private final TextView result;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable publish = this::showResults;
    private int count;
    private MotionSession session = new MotionSession();
    private Window window;
    private float refresh;

    TouchPad(Context context, TextView result, int accent, int companion) {
        super(context);
        this.result = result;
        this.accent = accent;
        this.companion = companion;
        unit = getResources().getDisplayMetrics().density;
        setContentDescription("Touch test area. Slide one or more fingers here.");
        setClickable(true);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        showResults();
    }

    void start(Window host) {
        if (window == null && PartsGuard.run("frame metrics",
                () -> host.addOnFrameMetricsAvailableListener(this, main))) {
            window = host;
        }
        showResults();
    }

    void stop() {
        if (window != null) {
            PartsGuard.run("frame listener cleanup",
                    () -> window.removeOnFrameMetricsAvailableListener(this));
            window = null;
        }
        main.removeCallbacks(publish);
        reset();
    }

    void reset() {
        session = new MotionSession();
        java.util.Arrays.fill(points, 0f);
        count = 0;
        refresh = 0;
        invalidate();
        showResults();
    }

    @Override
    public void onFrameMetricsAvailable(Window host, FrameMetrics frame, int dropped) {
        if (host != window) return;
        int before = session.frames;
        session.frame(frame.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP),
                frame.getMetric(FrameMetrics.TOTAL_DURATION),
                frame.getMetric(FrameMetrics.DEADLINE), dropped);
        // Include late reports for the gesture, without a redraw loop.
        if (before != session.frames && !session.active) queueResults();
    }

    private void queueResults() {
        if (!main.hasCallbacks(publish)) main.postDelayed(publish, 180);
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            reset();
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            getParent().requestDisallowInterceptTouchEvent(true);
            refresh = 0;
            session.begin(event.getEventTimeNanos());
        }
        if (!session.active) return true;
        if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < event.getHistorySize(); i++) {
                session.sample(event.getHistoricalEventTimeNanos(i));
            }
            session.sample(event.getEventTimeNanos());
        }
        session.peakTouches = Math.max(session.peakTouches, event.getPointerCount());
        count = 0;
        for (int i = 0; i < event.getPointerCount() && count < points.length; i++) {
            if (action == MotionEvent.ACTION_POINTER_UP && i == event.getActionIndex()) continue;
            points[count++] = event.getX(i);
            points[count++] = event.getY(i);
        }
        if (action == MotionEvent.ACTION_UP) {
            session.finish(event.getEventTimeNanos());
            count = 0;
            java.util.Arrays.fill(points, 0f);
            performClick();
            showResults();
        } else {
            queueResults();
        }
        postInvalidateOnAnimation();
        return true;
    }

    private void showResults() {
        Display display = getDisplay();
        if (display != null && (session.active || refresh == 0 || session.peakTouches == 0)) {
            refresh = display.getRefreshRate();
        }
        double rate = session.rate();
        String hz = Double.isFinite(rate) ? String.format(Locale.getDefault(), "%.0f Hz", rate)
                : "Move for at least ¼ second";
        String timing = session.frames == 0 ? "No frame data"
                : String.format(Locale.getDefault(), "%d of %d over budget  ·  %.1f ms longest",
                        session.overBudget, session.frames, session.longest / 1e6);
        result.setText("Display   " + (refresh > 0 ? Math.round(refresh) + " Hz" : "Unavailable")
                + "    ·    Peak touches   " + session.peakTouches
                + "\nTouch events   " + hz + "\n" + timing
                + (session.missing > 0 ? "\nMissing frame reports   " + session.missing : ""));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(accent);
        paint.setStyle(Paint.Style.FILL);
        paint.setAlpha(85);
        float step = 24 * unit;
        for (float x = step; x < getWidth(); x += step) {
            for (float y = step; y < getHeight(); y += step) canvas.drawCircle(x, y, unit, paint);
        }
        for (int i = 0; i < count; i += 2) {
            paint.setColor(i % 4 == 0 ? accent : companion);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * unit);
            canvas.drawCircle(points[i], points[i + 1], 28 * unit, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(points[i], points[i + 1], 6 * unit, paint);
        }
    }
}
