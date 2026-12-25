package com.solid.launcher;

import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Process;
import android.provider.DocumentsContract;
import android.view.Display;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resuelve qué emulador usar y construye el intent. */
final class Launch {
    /** Emulador elegido a mano fuera del catálogo: "pkg:paquete". */
    static final String APP = "pkg:";
    static final ComponentName PEANUTS = new ComponentName("dev.nxnative.android.peanuts", "dev.nxnative.android.peanuts.Launch");
    private static final Pattern TOKEN = Pattern.compile("%([^%]+)%(?:=(\"(?:[^\"\\\\]|\\\\.)*\"|\\S+))?");
    /** Multisistema: solo por defecto si no hay nada más específico. */
    private static final Set<String> GENERIC = Set.of("MAME4DROID", "MAME4DROID-CURRENT", "MAME4DROID-2024",
            "NOODS", "SKYEMU", "SUPER3");

    record Target(Catalog.Cmd cmd, ComponentName component) {}

    static final class Failure extends Exception {
        Failure(String m) {
            super(m);
        }
    }

    private Launch() {}

    static ComponentName installed(Context c, Catalog.Cmd cmd) {
        String emu = cmd.emu();
        if (emu == null) return null;
        String[] entries = Catalog.get(c).emus.get(emu);
        if (entries == null) return null;
        for (String e : entries) {
            ComponentName cn = ComponentName.unflattenFromString(e);
            try {
                c.getPackageManager().getActivityInfo(cn, 0);
                return cn;
            } catch (PackageManager.NameNotFoundException ignored) {
                // Siguiente variante.
            }
        }
        return null;
    }

    /** Emuladores instalados para un sistema, en orden de preferencia. */
    static List<Target> available(Context c, String system) {
        List<Target> own = new ArrayList<>(), ra = new ArrayList<>(), generic = new ArrayList<>();
        Catalog.Sys sys = Catalog.get(c).systems.get(system);
        if (sys == null) return own;
        for (Catalog.Cmd cmd : sys.cmds) {
            if (cmd.emu() == null) {
                own.add(new Target(cmd, null));
                continue;
            }
            ComponentName cn = installed(c, cmd);
            if (cn == null) continue;
            (cmd.core != null ? ra : GENERIC.contains(cmd.emu()) ? generic : own).add(new Target(cmd, cn));
        }
        own.addAll(ra);
        own.addAll(generic);
        return own;
    }

    /** Intent del juego, o null si no hay ningún emulador instalado para él. */
    static Intent intent(Context c, Library.Game g) throws Failure {
        if (g.folder.android()) {
            return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(ComponentName.unflattenFromString(g.id));
        }
        if (Catalog.peanuts(g)) return peanuts(c, g); // Ningún emulador abre estos ficheros.
        String choice = g.emu != null ? g.emu : g.folder.emu;
        if (choice != null && choice.startsWith(APP)) {
            Uri uri = uri(g, g.id);
            Intent i = new Intent(Intent.ACTION_VIEW).setPackage(choice.substring(APP.length()));
            i.setDataAndType(uri, "application/octet-stream");
            if (c.getPackageManager().resolveActivity(i, 0) == null) i.setData(uri);
            grant(i, uri);
            return i;
        }
        if (choice == null || choice.startsWith("GameNative")) {
            Intent i = gameNative(c, g);
            if (i != null) return i;
        }
        List<Target> list = available(c, g.folder.system);
        if (list.isEmpty()) return null;
        Target t = list.get(0);
        if (choice != null) for (Target x : list) if (x.cmd.title().equals(choice)) t = x;
        return build(c, g, t);
    }

    /** Peanuts Native arranca el juego construido; si le falta algo, se abre con ese juego delante. */
    private static Intent peanuts(Context c, Library.Game g) throws Failure {
        if (exists(c, PEANUTS) == null) throw new Failure("Este juego necesita Peanuts Native, y no está instalado");
        return new Intent().setComponent(PEANUTS).putExtra("game", Scanner.path(g.id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    /** GameNative, si está instalado. */
    static ComponentName gameNative(Context c) {
        return exists(c, new ComponentName("app.gamenative", "app.gamenative.MainActivity"));
    }

    private static ComponentName exists(Context c, ComponentName cn) {
        try {
            c.getPackageManager().getActivityInfo(cn, 0);
            return cn;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** El mismo intent que usan los accesos directos de GameNative: abre el juego sin pasar por su menú. */
    private static Intent gameNative(Context c, Library.Game g) throws Failure {
        String store = Catalog.NATIVE.get(Scanner.ext(g.id));
        ComponentName cn = store == null ? null : gameNative(c);
        if (cn == null) return null;
        return new Intent("app.gamenative.LAUNCH_GAME").setComponent(cn).putExtra("app_id", nativeId(c, g))
                .putExtra("game_source", store).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    /** ID de la tienda guardado en el fichero. */
    static int nativeId(Context c, Library.Game g) throws Failure {
        try {
            return Integer.parseInt(read(c, uri(g, g.id), Scanner.leaf(g.id)));
        } catch (NumberFormatException e) {
            throw new Failure("El fichero del juego no contiene su ID. Vuelve a sincronizar en GameNative");
        }
    }

    private static Intent build(Context c, Library.Game g, Target t) throws Failure {
        Uri uri = uri(g, g.id);
        Intent i = new Intent();
        if (t.component != null) i.setComponent(t.component);

        if (t.cmd.core != null) {
            String pkg = t.component.getPackageName();
            i.setAction(Intent.ACTION_MAIN);
            i.putExtra("ROM", Scanner.path(g.id));
            i.putExtra("LIBRETRO", "/data/user/" + user() + "/" + pkg + "/cores/" + t.cmd.core + ".so");
            i.putExtra("CONFIGFILE", Environment.getExternalStorageDirectory() + "/Android/data/" + pkg + "/files/retroarch.cfg");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            return i;
        }

        String type = null;
        Uri data = null;
        Matcher m = TOKEN.matcher(t.cmd.tpl);
        while (m.find()) {
            String key = m.group(1), raw = m.group(2);
            if (raw == null) {
                switch (key) {
                    case "ACTIVITY_CLEAR_TASK" -> i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    case "ACTIVITY_CLEAR_TOP" -> i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    case "ACTIVITY_NO_HISTORY" -> i.addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY);
                }
                continue;
            }
            if (raw.startsWith("\"")) raw = raw.substring(1, raw.length() - 1).replace("\\\"", "\"");
            String v = expand(c, g, t, uri, raw);
            if (key.equals("ANDROIDAPP")) {
                Intent app = v.indexOf('/') > 0
                        ? new Intent(Intent.ACTION_MAIN).setComponent(ComponentName.unflattenFromString(v))
                        : c.getPackageManager().getLaunchIntentForPackage(v);
                if (app == null) throw new Failure("No está instalada la app " + v);
                return app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            } else if (key.equals("ACTION")) i.setAction(v);
            else if (key.equals("CATEGORY")) i.addCategory(v);
            else if (key.equals("MIMETYPE")) type = v;
            else if (key.equals("DATA")) data = Uri.parse(v);
            else if (key.startsWith("EXTRA_")) i.putExtra(key.substring(6), v);
            else if (key.startsWith("EXTRAARRAY_")) i.putExtra(key.substring(11), v.split(","));
            else if (key.startsWith("EXTRABOOL_")) i.putExtra(key.substring(10), v.equals("true") || v.equals("1"));
            else if (key.startsWith("EXTRAINTEGER_")) {
                try {
                    i.putExtra(key.substring(13), Integer.parseInt(v));
                } catch (NumberFormatException e) {
                    throw new Failure("El fichero del juego debe contener un número de ID");
                }
            }
        }
        if (type != null) i.setDataAndType(data, type);
        else if (data != null) i.setData(data);
        grant(i, uri);
        return i;
    }

    private static void grant(Intent i, Uri uri) {
        // El permiso solo viaja en data y clipData, así que los que reciben la URI como extra también lo tienen.
        if (!uri.equals(i.getData())) i.setClipData(ClipData.newRawUri(null, uri));
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    private static String expand(Context c, Library.Game g, Target t, Uri uri, String s) throws Failure {
        String path = Scanner.path(g.id), file = Scanner.leaf(g.id);
        int dot = file.lastIndexOf('.');
        String base = dot > 0 ? file.substring(0, dot) : file;
        String inject = null;
        int cut = s.indexOf("%INJECT%=");
        if (cut >= 0) {
            inject = s.substring(cut + 9);
            s = s.substring(0, cut);
        } else if (s.equals("%FILEINJECT%")) {
            inject = "%ROM%";
            s = "";
        }
        String folder = Scanner.path(g.folder.id);
        s = s.replace("%ROMSAF%", uri.toString()).replace("%ROMPROVIDER%", uri.toString())
                .replace("%ROMRAW%", path).replace("%ROM%", path).replace("%BASENAME%", base)
                .replace("%GAMEDIRRAW%", parent(path)).replace("%FOLDER%", folder)
                .replace("%ROMPATHRAW%", parent(folder))
                .replace("%INTERNALDATA%", "/data/user/" + user())
                .replace("%EXTERNALDATA%", Environment.getExternalStorageDirectory().getPath())
                .replace("%ANDROIDPACKAGE%", t.component == null ? "" : t.component.getPackageName());
        if (inject == null) return s;
        String name = inject.replace("%ROM%", file).replace("%BASENAME%", base);
        return s + read(c, uri(g, g.id.substring(0, g.id.length() - file.length()) + name), name);
    }

    private static String read(Context c, Uri uri, String name) throws Failure {
        try (InputStream in = c.getContentResolver().openInputStream(uri);
             BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
            String l = r.readLine();
            if (l != null && !l.isBlank()) return l.trim();
        } catch (IOException | RuntimeException ignored) {
            // Mismo mensaje que si está vacío.
        }
        throw new Failure("No se puede leer " + name);
    }

    private static String parent(String path) {
        int i = path.lastIndexOf('/');
        return i > 0 ? path.substring(0, i) : path;
    }

    private static Uri uri(Library.Game g, String docId) {
        return DocumentsContract.buildDocumentUriUsingTree(Uri.parse(g.folder.tree), docId);
    }

    private static int user() {
        return Process.myUid() / 100000;
    }

    /** Pantalla donde abrir algo; AUTO la deja a elección del sistema. */
    static final int AUTO = 0, TOP = 1, BOTTOM = 2;

    /** La segunda pantalla, o null si solo hay una. */
    static Display bottom(Context c) {
        Display found = null;
        for (Display d : c.getSystemService(DisplayManager.class).getDisplays()) {
            // La integrada tiene un ID menor que las que se conectan después (HDMI, grabación…).
            if (d.getDisplayId() != Display.DEFAULT_DISPLAY && (d.getFlags() & Display.FLAG_PRIVATE) == 0
                    && (found == null || d.getDisplayId() < found.getDisplayId())) found = d;
        }
        return found;
    }

    static Bundle options(Context c, int screen) {
        if (screen == AUTO) return null;
        Display b = bottom(c);
        if (b == null) return null;
        return ActivityOptions.makeBasic()
                .setLaunchDisplayId(screen == TOP ? Display.DEFAULT_DISPLAY : b.getDisplayId()).toBundle();
    }

    /** Cierra apps en segundo plano (nunca las del sistema, ni emuladores con una partida a medias). */
    static void freeRam(Context c, String keep) {
        if (!c.getSharedPreferences("solid", Context.MODE_PRIVATE).getBoolean("free", true)) return;
        Set<String> skip = Catalog.get(c).packages();
        skip.add(c.getPackageName());
        skip.add(keep);
        ActivityManager am = c.getSystemService(ActivityManager.class);
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(q, 0)) {
            ApplicationInfo a = r.activityInfo.applicationInfo;
            if ((a.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && skip.add(a.packageName)) {
                am.killBackgroundProcesses(a.packageName);
            }
        }
    }
}
