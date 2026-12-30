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
    private final TouchGrid heat = new TouchGrid();
    private final android.content.SharedPreferences baseline;

    void baseline(boolean save) {
        if (save && (session.active || session.frames < 30 || session.missing > 0 || refresh <= 0)) {
            android.widget.Toast.makeText(getContext(),
                    "Finish a longer gesture with at least 30 frames and no missing reports",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        android.content.SharedPreferences.Editor prefs = baseline.edit().clear();
        if (save) prefs.putInt("rate", Math.round(refresh))
                .putInt("frames", session.frames).putInt("late", session.overBudget);
        prefs.apply();
        showResults();
    }

    private String compare() {
        int frames = baseline.getInt("frames", 0);
        if (frames <= 0) return "";
        int rate = baseline.getInt("rate", 0);
        double saved = 100.0 * baseline.getInt("late", 0) / frames;
        String label = String.format(Locale.getDefault(), "\nBaseline   %.1f%% over budget at %d Hz", saved, rate);
        if (session.active || session.frames < 30 || session.missing > 0) return label;
        if (rate != Math.round(refresh)) return label + "\nMatch display rates to compare.";
        return label + String.format(Locale.getDefault(), "\nChange   %+.1f percentage points",
                100.0 * session.overBudget / session.frames - saved);
    }

    TouchPad(Context context, TextView result, int accent, int companion) {
        super(context);
        this.result = result;
        baseline = context.getSharedPreferences("parts_motion_reference", Context.MODE_PRIVATE);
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
        heat.clear();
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
                for (int p = 0; p < event.getPointerCount(); p++) {
                    heat.add(event.getHistoricalX(p, i), event.getHistoricalY(p, i), getWidth(), getHeight());
                }
            }
            session.sample(event.getEventTimeNanos());
        }
        session.peakTouches = Math.max(session.peakTouches, event.getPointerCount());
        count = 0;
        for (int i = 0; i < event.getPointerCount() && count < points.length; i++) {
            if (action == MotionEvent.ACTION_POINTER_UP && i == event.getActionIndex()) continue;
            heat.add(event.getX(i), event.getY(i), getWidth(), getHeight());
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
                + (session.missing > 0 ? "\nMissing frame reports   " + session.missing : "")
                + "\nCoverage   " + heat.covered + " / " + heat.hits.length + " cells" + compare());
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(accent);
        paint.setStyle(Paint.Style.FILL);
        float w = (float) getWidth() / TouchGrid.COLS;
        float h = (float) getHeight() / TouchGrid.ROWS;
        for (int i = 0; i < heat.hits.length; i++) {
            float x = (i % TouchGrid.COLS + .5f) * w;
            float y = (i / TouchGrid.COLS + .5f) * h;
            int hits = heat.hits[i];
            paint.setAlpha(hits == 0 ? 90 : 65 + 14 * hits);
            canvas.drawCircle(x, y, hits == 0 ? unit : Math.min(w, h) * .39f, paint);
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
