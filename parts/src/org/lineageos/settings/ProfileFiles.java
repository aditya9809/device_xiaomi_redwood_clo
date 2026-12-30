// SPDX-License-Identifier: Apache-2.0
package org.lineageos.settings;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.widget.Toast;

import androidx.preference.PreferenceManager;

import org.lineageos.settings.refreshrate.RefreshUtils;
import org.lineageos.settings.thermal.ThermalUtils;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class ProfileFiles {
    static final int EXPORT = 5301, IMPORT = 5302;
    private final Activity host;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;

    ProfileFiles(Activity host) {
        this.host = host;
        prefs = PreferenceManager.getDefaultSharedPreferences(host);
    }

    void choose(int request) {
        Intent picker = new Intent(request == EXPORT ? Intent.ACTION_CREATE_DOCUMENT
                : Intent.ACTION_OPEN_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE);
        if (request == EXPORT) picker.putExtra(Intent.EXTRA_TITLE, "redwood-profiles.txt");
        if (!PartsGuard.run("document picker", () -> {
            ResolveInfo target = host.getPackageManager().resolveActivity(picker,
                    PackageManager.MATCH_SYSTEM_ONLY | PackageManager.MATCH_DEFAULT_ONLY);
            if (target == null) throw new IllegalStateException("No system document picker");
            picker.setClassName(target.activityInfo.packageName, target.activityInfo.name);
            host.startActivityForResult(picker, request);
        })) message("System document picker unavailable");
    }

    private void message(String text) {
        host.runOnUiThread(() -> {
            if (!host.isFinishing() && !host.isDestroyed()) {
                Toast.makeText(host, text, Toast.LENGTH_LONG).show();
            }
        });
    }

    void handle(int request, Uri uri) {
        io.execute(() -> {
            try {
                if (uri == null || !"content".equals(uri.getScheme())
                        || !DocumentsContract.isDocumentUri(host, uri)) {
                    message("Select a document in the system file picker");
                    return;
                }
                if (request == EXPORT) {
                    byte[] data = ProfileFormat.from(prefs.getAll()).encode().getBytes(StandardCharsets.UTF_8);
                    try (OutputStream out = host.getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new java.io.IOException();
                        out.write(data);
                    }
                    message("App profiles exported");
                } else if (request == IMPORT) {
                    byte[] data;
                    try (InputStream in = host.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new java.io.IOException();
                        data = in.readNBytes(ProfileFormat.MAX_BYTES + 1);
                    }
                    ProfileFormat file = ProfileFormat.decode(new String(data, StandardCharsets.UTF_8),
                            RefreshUtils.availableModes(host));
                    host.runOnUiThread(() -> confirm(file));
                }
            } catch (RuntimeException | java.io.IOException e) {
                message(request == EXPORT ? "Could not write backup"
                        : "Unreadable or incompatible backup. Check the file and display modes.");
            }
        });
    }

    private void confirm(ProfileFormat file) {
        if (host.isFinishing() || host.isDestroyed()) return;
        new AlertDialog.Builder(host).setTitle("Replace all app profiles?")
                .setMessage("Only restore a file you trust. This replaces per-app refresh, cooling "
                        + "and touch choices. Safe mode and system settings stay unchanged.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Restore", (d, i) -> {
                    SharedPreferences.Editor edit = prefs.edit();
                    prefs.getAll().forEach((key, value) -> {
                        if (ProfileFormat.isTouch(key, value)) edit.remove(key);
                    });
                    file.entries().forEach(edit::putString);
                    edit.apply();
                    ThermalUtils.startService(host);
                    message("App profiles restored");
                }).show();
    }

    void close() { io.shutdown(); }
}
