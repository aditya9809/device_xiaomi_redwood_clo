// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.Equalizer;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.UserHandle;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Attach only to active media sessions. Never insert an effect on the global mix. */
final class MediaTone extends AudioManager.AudioPlaybackCallback {
    static final String[] LABELS = {"Off", "Warm", "Clear speech", "Soft treble"};
    private static final String KEY = "media_tone";
    private static MediaTone current;
    private final Map<Integer, Equalizer> effects = new HashMap<>();
    private final AudioManager audio;
    private final HandlerThread thread = new HandlerThread("RedwoodMediaTone");
    private int preset;
    private volatile boolean stopped;

    private MediaTone(Context context, int preset) {
        audio = context.getSystemService(AudioManager.class);
        this.preset = preset;
    }

    static int selected(Context context) {
        int value = context.getSharedPreferences(KEY, 0).getInt(KEY, 0);
        return value >= 0 && value < LABELS.length ? value : 0;
    }

    static void select(Context context, int value) {
        context.getSharedPreferences(KEY, 0).edit().putInt(KEY, value).apply();
        refresh(context);
    }

    // Called on the application main thread. The default profile starts no worker.
    static void refresh(Context context) {
        int target = ProfileSwitch.enabled(context) ? selected(context) : 0;
        MediaTone previous = current;
        if (previous != null) {
            if (target != 0) {
                new Handler(previous.thread.getLooper()).post(() -> {
                    if (previous.stopped || previous.preset == target) return;
                    previous.preset = target;
                    for (Equalizer eq : previous.effects.values()) release(eq);
                    previous.effects.clear();
                    PartsGuard.run("update media preset", () -> previous.update(
                            previous.audio.getActivePlaybackConfigurations()));
                });
                return;
            }
            previous.stopped = true;
            PartsGuard.run("audio callback cleanup",
                    () -> previous.audio.unregisterAudioPlaybackCallback(previous));
            new Handler(previous.thread.getLooper()).post(() -> {
                for (Equalizer eq : previous.effects.values()) release(eq);
                previous.effects.clear();
                previous.thread.quitSafely();
            });
            current = null;
        }
        if (target == 0) return;
        MediaTone next = new MediaTone(context.getApplicationContext(), target);
        next.thread.start();
        Handler handler = new Handler(next.thread.getLooper());
        if (!PartsGuard.run("media callback",
                () -> next.audio.registerAudioPlaybackCallback(next, handler))) {
            next.thread.quitSafely();
            return;
        }
        current = next;
        handler.post(() -> PartsGuard.run("media snapshot", () ->
                next.onPlaybackConfigChanged(next.audio.getActivePlaybackConfigurations())));
    }

    @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> players) {
        if (stopped) return;
        PartsGuard.run("media equalizer", () -> update(players));
    }

    private void update(List<AudioPlaybackConfiguration> players) {
        Set<Integer> active = new HashSet<>();
        for (AudioPlaybackConfiguration player : players) {
            int id = player.getSessionId();
            if (id > 0 && player.isActive()
                    && UserHandle.getUserId(player.getClientUid()) == UserHandle.myUserId()
                    && player.getAudioAttributes().getUsage() == AudioAttributes.USAGE_MEDIA) {
                active.add(id);
            }
        }
        effects.entrySet().removeIf(entry -> {
            if (active.contains(entry.getKey())) return false;
            release(entry.getValue());
            return true;
        });
        for (int id : active) {
            if (!effects.containsKey(id)) {
                // Remember unsupported sessions until playback stops.
                effects.put(id, null);
                PartsGuard.run("media preset", () -> attach(id));
            }
        }
    }

    private void attach(int id) {
        Equalizer eq = new Equalizer(-1, id);
        try {
            if (!eq.hasControl() || eq.getEnabled()) return;
            short[] range = eq.getBandLevelRange();
            // A preset must never request gain or enable an unconfigured EQ.
            short bands = eq.getNumberOfBands();
            if (bands <= 0 || range[0] > 0 || range[1] < 0) return;
            short floor = range[0];
            for (short band = 0; band < bands; band++) {
                int hz = eq.getCenterFreq(band) / 1000;
                int cut = preset == 1 ? (hz < 250 ? 0 : hz < 3000 ? -150 : -250)
                        : preset == 2 ? (hz < 300 ? -350 : hz > 5000 ? -200 : 0)
                        : (hz < 2000 ? 0 : hz < 6000 ? -200 : -400);
                eq.setBandLevel(band, (short) Math.max(floor, cut));
            }
            if (!stopped && eq.hasControl() && eq.setEnabled(true) == AudioEffect.SUCCESS) effects.put(id, eq);
        } finally {
            if (effects.get(id) != eq) release(eq);
        }
    }

    private static void release(Equalizer eq) {
        if (eq != null) PartsGuard.run("release media effect", eq::release);
    }
}
