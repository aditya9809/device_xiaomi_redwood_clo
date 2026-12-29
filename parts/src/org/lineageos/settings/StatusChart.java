// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.ArrayDeque;

final class StatusChart extends View {
    private static final long WINDOW = 120000;
    private final ArrayDeque<Readings> samples = new ArrayDeque<>();
    private final Path line = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean charge;
    private final int accent, companion;
    private final android.graphics.DashPathEffect dashed;

    StatusChart(Context context, boolean charge, int accent, int companion) {
        super(context);
        this.charge = charge;
        this.accent = accent;
        this.companion = companion;
        float unit = getResources().getDisplayMetrics().density;
        dashed = new android.graphics.DashPathEffect(new float[]{4 * unit, 3 * unit}, 0);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(28 * getResources().getDisplayMetrics().scaledDensity);
    }

    void add(Readings sample) {
        if (charge) samples.clear();
        samples.add(sample);
        while (samples.getFirst().time < sample.time - WINDOW) samples.remove();
        setContentDescription(charge ? percentage(sample) : "Recent CPU and battery temperatures");
        invalidate();
    }

    private String percentage(Readings r) {
        return r.percent < 0 ? "—" : r.percent + "%";
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (samples.isEmpty()) return;
        float w = getWidth(), h = getHeight();
        float unit = getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setPathEffect(null);
        if (charge) {
            Readings r = samples.getLast();
            float radius = Math.min(w, h) * .4f;
            paint.setStrokeWidth(10 * unit);
            paint.setColor(0x30808080);
            canvas.drawCircle(w / 2, h / 2, radius, paint);
            paint.setColor(accent);
            canvas.drawArc(w / 2 - radius, h / 2 - radius, w / 2 + radius, h / 2 + radius,
                    -90, Math.max(0, r.percent) * 3.6f, false, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawText(percentage(r), w / 2, (h - paint.ascent() - paint.descent()) / 2, paint);
            return;
        }
        paint.setColor(0x50808080);
        paint.setStrokeWidth(unit);
        for (int i = 1; i <= 3; i++) canvas.drawLine(0, h*i/4, w, h*i/4, paint);
        paint.setStrokeWidth(2 * unit);
        for (int series = 0; series < 2; series++) {
            paint.setColor(series == 0 ? accent : companion);
            paint.setPathEffect(series == 0 ? null : dashed);
            line.rewind();
            float lastY = Float.NaN;
            long previous = 0;
            for (Readings r : samples) {
                float x = w * (1 - (samples.getLast().time - r.time) / (float) WINDOW);
                float temp = series == 0 ? r.cpu : r.battery;
                float y = h * (1 - temp / 100);
                if (Float.isFinite(y)) {
                    if (Float.isFinite(lastY) && r.time - previous < 5000) {
                        line.lineTo(x, y);
                    } else {
                        line.moveTo(x, y);
                    }
                    canvas.drawPoint(x, y, paint);
                }
                lastY = y;
                previous = r.time;
            }
            canvas.drawPath(line, paint);
        }
    }
}
