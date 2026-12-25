package com.solid.launcher;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * El último juego abierto, y cómo cerrarlo del todo.
 *
 * Android no deja que una app cierre otra que esté en pantalla o tenga un servicio activo. Las consolas AYN traen un
 * servicio del fabricante que sí puede; solo se le piden dos órdenes fijas: detener ese paquete y contar sus procesos.
 */
final class Running {
    record Open(String pkg, String name) {}

    private static final Pattern PKG = Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");

    /** Ejecuta una orden y devuelve su primera línea, o null si la consola no trae el servicio. */
    static UnaryOperator<String> shell = Running::ayn;

    private Running() {}

    /** En un fichero y no en preferencias: lo comparten los procesos de las dos pantallas. */
    private static File file(Context c) {
        return new File(c.getFilesDir(), "open");
    }

    static void set(Context c, String pkg, String name) {
        if (pkg == null || !PKG.matcher(pkg).matches()) return;
        try {
            Files.write(file(c).toPath(), (pkg + "\n" + name).getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            clear(c); // Mejor sin opción de cerrar que cerrando otro.
        }
    }

    static void clear(Context c) {
        file(c).delete();
    }

    static Open get(Context c) {
        try {
            String[] s = new String(Files.readAllBytes(file(c).toPath()), StandardCharsets.UTF_8).split("\n", 2);
            return s.length == 2 && PKG.matcher(s[0]).matches() ? new Open(s[0], s[1]) : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Procesos vivos de la app, con los que haya lanzado ella (p. ej. Wine); -1 si no se puede saber. Lento. */
    private static int processes(Context c, String pkg) {
        try {
            String s = shell.apply("ps -A -o UID | grep -cw " + c.getPackageManager().getApplicationInfo(pkg, 0).uid);
            return s == null ? -1 : Integer.parseInt(s.trim());
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Olvida el juego si ya se cerró por su cuenta; avisa solo en ese caso. */
    static void check(Context c, Runnable gone) {
        Open o = get(c);
        if (o == null) return;
        new Thread(() -> {
            if (processes(c, o.pkg) != 0 || !o.equals(get(c))) return;
            clear(c);
            new Handler(Looper.getMainLooper()).post(gone);
        }, "check").start();
    }

    /** Cierra la app entera; done recibe si se ha comprobado que no queda ningún proceso. */
    static void close(Context c, Open o, Consumer<Boolean> done) {
        new Thread(() -> {
            boolean ok = false;
            if (shell.apply("am force-stop " + o.pkg) != null)
                for (int i = 0; i < 10 && !(ok = processes(c, o.pkg) == 0); i++) android.os.SystemClock.sleep(200);
            boolean closed = ok;
            if (closed && o.equals(get(c))) clear(c);
            new Handler(Looper.getMainLooper()).post(() -> done.accept(closed));
        }, "close").start();
    }

    @SuppressWarnings({"PrivateApi", "DiscouragedPrivateApi"})
    private static String ayn(String cmd) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class)
                    .invoke(null, "PServerBinder");
            if (b == null) return null;
            in.writeStringArray(new String[]{cmd, "1"});
            if (!b.transact(0, in, out, 0)) return null;
            byte[] r = out.createByteArray();
            return r == null ? "" : new String(r, StandardCharsets.UTF_8);
        } catch (Exception | LinkageError e) {
            return null;
        } finally {
            in.recycle();
            out.recycle();
        }
    }
}
