// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.app.Activity;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

final class HardwareChecks implements SensorEventListener {
    private static final int[] TYPES = {Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_LIGHT, Sensor.TYPE_PROXIMITY};
    private static final String[] NAMES = {"Acceleration", "Rotation", "Light", "Proximity"};
    private static final String[] UNITS = {"m/s²", "rad/s", "lx", "cm"};
    private final Activity host;
    private final TextView readings;
    private final TextView network;
    private final SensorManager manager;
    private final String[] values = new String[TYPES.length];
    private ToneGenerator tone;
    private final Runnable release = this::releaseTone;
    private final Runnable refresh = this::show;
    private boolean running;

    HardwareChecks(Activity host, TextView readings, TextView network) {
        this.host = host;
        this.readings = readings;
        this.network = network;
        manager = host.getSystemService(SensorManager.class);
    }

    void start() {
        running = true;
        for (int i = 0; i < TYPES.length; i++) {
            values[i] = "Unavailable";
            if (manager == null) continue;
            Sensor s = manager.getDefaultSensor(TYPES[i]);
            if (s != null && manager.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL)) {
                values[i] = "Waiting";
            }
        }
        show();
        network();
    }

    void network() {
        if (!PartsGuard.run("connectivity", () -> {
            ConnectivityManager cm = host.getSystemService(ConnectivityManager.class);
            NetworkCapabilities c = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (c == null) {
                network.setText("No active network");
                return;
            }
            String kind = c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? "VPN"
                    : c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
                    : c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "Mobile data"
                    : "Other network";
            network.setText(kind + (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    ? "  ·  Android verified internet access" : "  ·  Internet unverified"));
        })) network.setText("Network status unavailable");
    }

    private void show() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < TYPES.length; i++) {
            if (i > 0) out.append('\n');
            out.append(NAMES[i]).append("   ").append(values[i]);
        }
        readings.setText(out);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!running || event.values.length == 0) return;
        for (int i = 0; i < TYPES.length; i++) {
            if (TYPES[i] != event.sensor.getType()) continue;
            float[] v = event.values;
            double n = i < 2 && v.length >= 3
                    ? Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) : v[0];
            values[i] = String.format(Locale.getDefault(), "%.2f %s", n, UNITS[i]);
            if (readings.getHandler() != null && !readings.getHandler().hasCallbacks(refresh)) readings.postDelayed(refresh, 350);
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    void haptic(int style) {
        if (!PartsGuard.run("haptic preview", () -> {
            Vibrator vibrator = host.getSystemService(Vibrator.class);
            if (vibrator == null || !vibrator.hasVibrator()) throw new IllegalStateException();
            int effect = style == 0 || style == 3 ? VibrationEffect.EFFECT_TICK
                    : style == 1 ? VibrationEffect.EFFECT_CLICK : VibrationEffect.EFFECT_HEAVY_CLICK;
            VibrationEffect preview = VibrationEffect.createPredefined(effect);
            if (style == 3 && vibrator.hasAmplitudeControl()) {
                preview = VibrationEffect.createWaveform(new long[] {5, 5, 5, 5, 5, 5, 5},
                        new int[] {2, 12, 26, 32, 26, 12, 2}, -1);
            } else if (style == 3 && vibrator.areAllPrimitivesSupported(
                    VibrationEffect.Composition.PRIMITIVE_TICK)) {
                preview = VibrationEffect.startComposition()
                        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.15f).compose();
            }
            vibrator.vibrate(preview,
                    VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
        })) unavailable();
    }

    void beep() {
        if (!PartsGuard.run("audio test", () -> {
            releaseTone();
            tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 20);
            readings.postDelayed(release, 500);
            if (!tone.startTone(ToneGenerator.TONE_PROP_BEEP, 200)) unavailable();
        })) unavailable();
    }

    private void unavailable() {
        Toast.makeText(host, "Test unavailable", Toast.LENGTH_SHORT).show();
    }

    private void releaseTone() {
        readings.removeCallbacks(release);
        if (tone != null) tone.release();
        tone = null;
    }

    void stop() {
        running = false;
        readings.removeCallbacks(refresh);
        if (manager != null) manager.unregisterListener(this);
        releaseTone();
    }
}
