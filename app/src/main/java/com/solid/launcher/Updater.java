package com.solid.launcher;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Actualizaciones desde las releases de GitHub. Android solo acepta el APK si está firmado con la misma clave
 * que el instalado, así que una descarga manipulada no se puede instalar.
 */
final class Updater {
    static String api = "https://api.github.com/repos/izzancaanoo/solid-launcher/releases/latest";

    record Release(String version, String url) {}

    private Updater() {}

    static String current(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** "1.10" es más nueva que "1.9". */
    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? number(x[i]) : 0, q = i < y.length ? number(y[i]) : 0;
            if (p != q) return p > q;
        }
        return false;
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** La última versión publicada si es más nueva que la instalada, o null. */
    static Release check(Context c) throws IOException {
        try {
            JSONObject o = new JSONObject(new String(Sgdb.download(api), StandardCharsets.UTF_8));
            String v = o.getString("tag_name").replaceFirst("^v", "");
            if (!newer(v, current(c))) return null;
            JSONArray a = o.getJSONArray("assets");
            for (int i = 0; i < a.length(); i++) {
                JSONObject f = a.getJSONObject(i);
                if (f.getString("name").endsWith(".apk")) return new Release(v, f.getString("browser_download_url"));
            }
            return null;
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private static File file(Context c) {
        return new File(c.getCacheDir(), "update.apk");
    }

    static void download(Context c, Release r) throws IOException {
        File tmp = new File(c.getCacheDir(), "update.tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(Sgdb.download(r.url));
        }
        if (!tmp.renameTo(file(c))) throw new IOException("No se puede guardar la actualización");
        if (ready(c) == null) throw new IOException("APK no válido");
    }

    /** Versión ya descargada y pendiente de instalar, o null. Borra las que ya no sirven. */
    static String ready(Context c) {
        File f = file(c);
        if (!f.exists()) return null;
        PackageInfo p = c.getPackageManager().getPackageArchiveInfo(f.getPath(), 0);
        if (p != null && c.getPackageName().equals(p.packageName) && p.versionName != null
                && newer(p.versionName, current(c))) return p.versionName;
        f.delete();
        return null;
    }

    /** Instala lo descargado. Desde Android 12, sin preguntar en cuanto Solid es quien instaló la versión actual. */
    static void install(Context c) throws IOException {
        PackageInstaller pi = c.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = pi.createSession(p);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            File f = file(c);
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("solid", 0, f.length())) {
                in.transferTo(out);
                s.fsync(out);
            }
            // El sistema añade el resultado al intent, por eso tiene que ser mutable.
            int mutable = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            s.commit(PendingIntent.getBroadcast(c, 0, new Intent(c, Result.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | mutable).getIntentSender());
        } catch (IOException | RuntimeException e) {
            try {
                pi.abandonSession(id);
            } catch (RuntimeException ignored) {
                // Ya estaba cerrada.
            }
            throw e;
        }
    }

    /** Resultado de la instalación. No exportado: solo lo llama el sistema a través del PendingIntent. */
    public static final class Result extends BroadcastReceiver {
        @Override
        @SuppressWarnings("deprecation")
        public void onReceive(Context c, Intent i) {
            int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                file(c).delete();
                Toast.makeText(c, status == PackageInstaller.STATUS_FAILURE_CONFLICT
                        ? "La actualización está firmada con otra clave" : "No se ha podido actualizar", Toast.LENGTH_LONG).show();
            }
        }
    }
}
