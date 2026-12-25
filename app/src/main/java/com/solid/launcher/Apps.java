package com.solid.launcher;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;

/** Aplicaciones instaladas; lo comparten la pantalla principal y la inferior. */
final class Apps {
    static final Intent LAUNCHABLE = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);

    /** game: juego o emulador, es decir, algo que necesita toda la RAM. */
    record App(String id, String label, String pkg, boolean game) {}

    private Apps() {}

    @SuppressWarnings("deprecation")
    static boolean isGame(ApplicationInfo a) {
        return a.category == ApplicationInfo.CATEGORY_GAME || (a.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
    }

    /** Lento: fuera del hilo principal. */
    static List<App> load(Context c) {
        PackageManager pm = c.getPackageManager();
        List<App> l = new ArrayList<>();
        Set<String> emus = Catalog.get(c).packages();
        for (ResolveInfo r : pm.queryIntentActivities(LAUNCHABLE, 0)) {
            ActivityInfo a = r.activityInfo;
            if (!a.packageName.equals(c.getPackageName()))
                l.add(new App(new ComponentName(a.packageName, a.name).flattenToString(), r.loadLabel(pm).toString(),
                        a.packageName, isGame(a.applicationInfo) || emus.contains(a.packageName)));
        }
        l.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER));
        return l;
    }

    static List<Shelf.Section> section(List<App> apps) {
        List<Shelf.Item> l = new ArrayList<>(apps.size());
        for (App a : apps) l.add(new Shelf.Item(Shelf.APP, a, a.label, null, "app:" + a.id, 0xFFFFFFFF));
        return List.of(new Shelf.Section(null, Shelf.APP, l));
    }

    static Intent intent(App a) {
        return new Intent(LAUNCHABLE).setComponent(ComponentName.unflattenFromString(a.id));
    }

    static Intent info(App a) {
        return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null));
    }

    static Intent uninstall(App a) {
        return new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.pkg, null));
    }

    /** Pregunta en qué pantalla abrirla: Launch.TOP o Launch.BOTTOM. */
    static Sheet askScreen(Context c, App a, IntConsumer open) {
        return new Sheet(c, "Abrir " + a.label + " en")
                .row("Pantalla superior", null, () -> open.accept(Launch.TOP))
                .row("Pantalla inferior", null, () -> open.accept(Launch.BOTTOM));
    }

    static boolean start(Context c, Intent i, int display) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            c.startActivity(i, Launch.options(c, display));
            return true;
        } catch (ActivityNotFoundException e) {
            toast(c, "La aplicación no está instalada o no admite este juego");
        } catch (SecurityException e) {
            toast(c, "Sin permiso para abrirlo. Vuelve a añadir la carpeta o elige otro emulador");
        }
        return false;
    }

    private static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_LONG).show();
    }
}
