package com.solid.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.widget.Toast;

import com.solid.launcher.Library.Folder;
import com.solid.launcher.Library.Game;
import com.solid.launcher.Shelf.Item;
import com.solid.launcher.Shelf.Section;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class MainActivity extends Activity implements Shelf.Host {
    private static final int REQ_TREE = 1, REQ_IMAGE = 2;
    private static final String HOME = "home", APPS = "apps", FAVS = "fav", ADD = "add", SEARCH = "search";
    private static final Intent LAUNCHABLE = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    /** Margen para que el sistema reciba el estado de la actividad antes de terminar el proceso. */
    private static final long EXIT_DELAY = 2500;

    private record App(String id, String label, String pkg) {}

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Un solo hilo para escaneos y red, que desaparece cuando no hay nada que hacer. */
    private final ThreadPoolExecutor io = new ThreadPoolExecutor(1, 1, 3, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final Runnable exit = () -> {
        save();
        Process.killProcess(Process.myPid());
    };

    private SharedPreferences prefs;
    private Library lib;
    private Covers covers;
    private Shelf shelf;
    private List<App> apps;

    /** HOME, APPS, FAVS, SEARCH o el id de una carpeta. */
    private String screen = HOME;
    private int homeSel;
    private String query = "";
    private boolean started, launched;

    // Selector de carátulas
    private Game picking;
    private int pickReturn;
    private String pickName;
    private List<Sgdb.Match> matches = List.of();
    private int match;

    private volatile int batch;
    private boolean batchRunning, scanning;

    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            clock();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        io.allowCoreThreadTimeOut(true);
        prefs = getSharedPreferences("solid", MODE_PRIVATE);
        Sheet.swap = prefs.getBoolean("swap", false);
        lib = new Library(this);
        covers = new Covers(this, () -> shelf.invalidate());
        shelf = new Shelf(this, covers, this);
        shelf.setSize(prefs.getInt("size", 1));
        setContentView(shelf);
        Sheet.immersive(getWindow());
        shelf.requestFocus();
        // Al volver de un juego se reaparece justo donde se estaba.
        screen = prefs.getString("screen", HOME);
        homeSel = prefs.getInt("homeSel", 0);
        if (SEARCH.equals(screen)) screen = HOME;
        render(prefs.getInt("sel", 0));
        main.postDelayed(this::refreshAndroid, 700);
        main.postDelayed(this::refreshRoots, 900);
        main.postDelayed(this::autoUpdate, 1500);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasCategory(Intent.CATEGORY_HOME) && hasWindowFocus()) go(HOME, 0);
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        launched = false;
        main.removeCallbacks(exit);
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(tick, f);
        clock();
        shelf.invalidate();
    }

    @Override
    protected void onStop() {
        super.onStop();
        started = false;
        unregisterReceiver(tick);
        if (picking != null) endPick();
        savePlace();
        covers.clear();
        apps = null;
        Catalog.release();
        if (launched) {
            batch++; // Corta descargas pendientes: ahora manda el juego.
            if (prefs.getBoolean("zero", true)) main.postDelayed(exit, EXIT_DELAY);
        }
    }

    private void savePlace() {
        prefs.edit().putString("screen", screen).putInt("sel", shelf.selected()).putInt("homeSel", homeSel).commit();
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        if (focus) Sheet.immersive(getWindow());
    }

    @Override
    public void onTrimMemory(int level) {
        if (!started) covers.clear();
    }

    private void clock() {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        String s = DateFormat.getTimeFormat(this).format(new Date());
        if (b != null) {
            int pct = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / Math.max(1, b.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            s = (b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 ? "+" : "") + pct + " %   " + s;
        }
        shelf.setStatus(s);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void save() {
        lib.save();
    }

    // ---- Pantallas ----

    private void go(String s, int sel) {
        if (picking != null) endPick();
        if (HOME.equals(screen) && !HOME.equals(s)) homeSel = shelf.selected();
        screen = s;
        render(sel);
        Folder f = lib.find(s);
        if (f != null && f.tree != null) checkChanged(f);
    }

    private void render() {
        render(shelf.selected());
    }

    private void render(int sel) {
        if (picking != null) return;
        switch (screen) {
            case HOME -> home(sel);
            case APPS -> apps(sel);
            case FAVS -> games("Favoritos", favs(), sel, "Marca juegos con X y aparecerán aquí");
            case SEARCH -> {
                String q = query.toLowerCase(Locale.ROOT);
                List<Game> l = new ArrayList<>();
                for (Folder f : lib.folders)
                    for (Game g : f.games) if (g.visible() && g.title().toLowerCase(Locale.ROOT).contains(q)) l.add(g);
                games("«" + query + "»", l, sel, "Sin resultados");
            }
            default -> {
                Folder f = lib.find(screen);
                if (f == null) {
                    screen = HOME;
                    home(0);
                } else games(f.name, f.visible(), sel, f.android() ? "Añade juegos desde Aplicaciones" : "Carpeta vacía");
            }
        }
    }

    private void home(int sel) {
        List<Game> recent = new ArrayList<>();
        int total = 0;
        for (Folder f : lib.folders)
            for (Game g : f.games)
                if (g.visible()) {
                    if (!f.android()) total++;
                    if (g.last > 0) recent.add(g);
                }
        recent.sort(Comparator.comparingLong((Game g) -> -g.last));
        List<Section> s = new ArrayList<>();
        // Una sola fila de recientes.
        float dp = getResources().getDisplayMetrics().density;
        int row = Math.max(3, (int) (getResources().getDisplayMetrics().widthPixels / dp / new int[]{98, 122, 154}[prefs.getInt("size", 1)]));
        if (!recent.isEmpty())
            s.add(new Section("Seguir jugando", Shelf.COVER, items(recent.subList(0, Math.min(row, recent.size())))));

        List<Item> tiles = new ArrayList<>();
        List<Game> favs = favs();
        if (!favs.isEmpty()) tiles.add(tile(FAVS, "Favoritos", favs, "fav"));
        boolean any = false;
        for (Folder f : lib.folders) {
            if (f.android()) continue;
            any = true;
            List<Game> l = f.visible();
            if (!f.hidden && !l.isEmpty()) tiles.add(tile(f, f.name, l, f.system));
        }
        if (!any) tiles.add(new Item(Shelf.FOLDER, ADD, "Añadir carpeta de ROMs", "Empieza por aquí", null, 0xFF6E7BFF));
        Folder a = lib.find(Library.ANDROID);
        if (a != null && !a.hidden && !a.visible().isEmpty()) tiles.add(tile(a, a.name, a.visible(), "android"));
        tiles.add(new Item(Shelf.FOLDER, APPS, "Aplicaciones", "Todas las apps", null, Look.color("apps")));
        s.add(new Section(recent.isEmpty() ? null : "Carpetas", Shelf.FOLDER, tiles));
        shelf.show("Solid", total == 0 ? "" : total + " juegos", true, s, null, sel,
                "A", "Abrir", "Y", "Opciones", "START", "Menú");
    }

    private static Item tile(Object data, String name, List<Game> l, String system) {
        Item i = new Item(Shelf.FOLDER, data, name, l.size() == 1 ? "1 juego" : l.size() + " juegos", null, Look.color(system));
        i.fan = new String[Math.min(3, l.size())];
        int n = 0;
        for (Game g : l) {
            if (n == i.fan.length) break;
            if (g.cover != null) i.fan[n++] = g.cover;
        }
        if (n == 0 && l.get(0).folder.android()) for (Game g : l) if (n < i.fan.length) i.fan[n++] = "app:" + g.id;
        return i;
    }

    private static List<Item> items(List<Game> l) {
        List<Item> out = new ArrayList<>(l.size());
        for (Game g : l) {
            String img = g.cover != null ? g.cover : g.folder.android() ? "app:" + g.id : null;
            Item i = new Item(Shelf.COVER, g, g.title(), null, img, Look.color(g.folder.system));
            i.fav = g.is(Library.FAV);
            out.add(i);
        }
        return out;
    }

    private List<Game> favs() {
        List<Game> l = new ArrayList<>();
        for (Folder f : lib.folders) for (Game g : f.games) if (g.visible() && g.is(Library.FAV)) l.add(g);
        l.sort(Comparator.comparing(Game::title, String.CASE_INSENSITIVE_ORDER));
        return l;
    }

    private void games(String title, List<Game> l, int sel, String empty) {
        shelf.show(title, String.valueOf(l.size()), false, List.of(new Section(null, Shelf.COVER, items(l))), empty, sel,
                "A", "Jugar", "X", "Favorito", "Y", "Opciones", "L1 R1", "Carpeta", "L2 R2", "Letra");
    }

    private void apps(int sel) {
        if (apps == null) {
            shelf.show("Aplicaciones", "", false, new ArrayList<>(), "Cargando…", 0);
            io.execute(() -> {
                List<App> l = loadApps();
                main.post(() -> {
                    if (!started) return;
                    apps = l;
                    if (APPS.equals(screen)) render(sel);
                });
            });
            return;
        }
        List<Item> l = new ArrayList<>(apps.size());
        for (App a : apps) l.add(new Item(Shelf.APP, a, a.label, null, "app:" + a.id, 0xFFFFFFFF));
        shelf.show("Aplicaciones", String.valueOf(l.size()), false, List.of(new Section(null, Shelf.APP, l)), "", sel,
                "A", "Abrir", "Y", "Opciones", "L2 R2", "Letra");
    }

    private List<App> loadApps() {
        PackageManager pm = getPackageManager();
        List<App> l = new ArrayList<>();
        for (ResolveInfo r : pm.queryIntentActivities(LAUNCHABLE, 0)) {
            ActivityInfo a = r.activityInfo;
            if (!a.packageName.equals(getPackageName()))
                l.add(new App(new ComponentName(a.packageName, a.name).flattenToString(), r.loadLabel(pm).toString(), a.packageName));
        }
        l.sort(Comparator.comparing(App::label, String.CASE_INSENSITIVE_ORDER));
        return l;
    }

    // ---- Entrada ----

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = Sheet.key(e.getKeyCode());
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down) shelf.move(k);
            }
            case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                // Al soltar, para que la pulsación no llegue a lo que se abra.
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled() && shelf.current() != null) open(shelf.current());
            }
            case KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) back();
            }
            case KeyEvent.KEYCODE_BUTTON_Y -> {
                if (first) {
                    if (shelf.current() != null) options(shelf.current());
                    else menu();
                }
            }
            case KeyEvent.KEYCODE_BUTTON_X -> {
                if (first && picking == null && shelf.current() != null && shelf.current().data instanceof Game g) favorite(g);
            }
            case KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_MENU -> {
                if (first) menu();
            }
            case KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_SEARCH -> {
                if (first) search();
            }
            case KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> {
                if (first) sibling(k == KeyEvent.KEYCODE_BUTTON_R1 ? 1 : -1);
            }
            case KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> {
                if (down && !HOME.equals(screen) && picking == null) shelf.letter(k == KeyEvent.KEYCODE_BUTTON_R2 ? 1 : -1);
            }
            default -> {
                return super.dispatchKeyEvent(e);
            }
        }
        return true;
    }

    /** L1/R1: carpeta anterior o siguiente (o resultado, al elegir carátula). */
    private void sibling(int dir) {
        if (picking != null) {
            if (matches.size() > 1) loadGrids((match + dir + matches.size()) % matches.size());
            return;
        }
        List<String> l = new ArrayList<>();
        if (!favs().isEmpty()) l.add(FAVS);
        for (Folder f : lib.folders) if (!f.hidden && !f.android() && !f.visible().isEmpty()) l.add(f.id);
        Folder a = lib.find(Library.ANDROID);
        if (a != null && !a.hidden && !a.visible().isEmpty()) l.add(a.id);
        l.add(APPS);
        int i = l.indexOf(screen);
        go(l.get(i < 0 ? (dir > 0 ? 0 : l.size() - 1) : (i + dir + l.size()) % l.size()), 0);
    }

    @Override
    public void back() {
        if (picking != null) {
            endPick();
            render(pickReturn);
        } else if (!HOME.equals(screen)) go(HOME, homeSel);
    }

    @Override
    public void open(Item i) {
        Object d = i.data;
        if (d instanceof Folder f) go(f.id, 0);
        else if (d instanceof Game g) play(g);
        else if (d instanceof App a) {
            start(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(ComponentName.unflattenFromString(a.id)), null, false);
        } else if (d instanceof Sgdb.Grid g) applyGrid(g);
        else if (ADD.equals(d)) pickFolder();
        else go((String) d, 0);
    }

    @Override
    public void options(Item i) {
        Object d = i.data;
        if (d instanceof Game g) gameMenu(g);
        else if (d instanceof Folder f) folderMenu(f);
        else if (d instanceof App a) appMenu(a);
        else menu();
    }

    // ---- Jugar ----

    private void play(Game g) {
        Intent i;
        try {
            i = Launch.intent(this, g);
        } catch (Launch.Failure e) {
            toast(e.getMessage());
            return;
        }
        if (i == null) {
            toast("No hay ningún emulador instalado para " + g.folder.name);
            chooseEmulator(g.folder, g);
            return;
        }
        String pkg = i.getComponent() != null ? i.getComponent().getPackageName() : i.getPackage();
        if (prefs.getBoolean("free", true)) Launch.freeRam(this, pkg);
        // RetroArch ignora el juego nuevo si ya está abierto con otro; si es el mismo, se retoma la partida.
        if (i.hasExtra("LIBRETRO") && !g.id.equals(prefs.getString("lastGame", null)))
            getSystemService(android.app.ActivityManager.class).killBackgroundProcesses(pkg);
        if (!start(i, g.folder, true)) return;
        g.last = System.currentTimeMillis();
        prefs.edit().putString("lastGame", g.id).apply();
        save();
    }

    private boolean start(Intent i, Folder f, boolean game) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(i, Launch.options(this, f));
            launched = game;
            return true;
        } catch (ActivityNotFoundException e) {
            toast("La aplicación no está instalada o no admite este juego");
        } catch (SecurityException e) {
            toast("Sin permiso para abrirlo. Vuelve a añadir la carpeta o elige otro emulador");
        }
        return false;
    }

    // ---- Menús ----

    private void favorite(Game g) {
        g.flags ^= Library.FAV;
        save();
        render();
    }

    private void gameMenu(Game g) {
        Sheet s = new Sheet(this, g.title());
        s.row("Jugar", null, () -> play(g));
        s.row(g.is(Library.FAV) ? "Quitar de favoritos" : "Añadir a favoritos", null, () -> favorite(g));
        if (!g.folder.android()) s.row("Emulador", emuLabel(g.folder, g), () -> chooseEmulator(g.folder, g));
        s.row("Carátula de SteamGridDB", null, () -> pickCover(g));
        s.row("Carátula desde un archivo", null, () -> {
            imageFor = g;
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("image/*"), REQ_IMAGE);
        });
        if (g.cover != null) s.row("Quitar carátula", null, () -> {
            setCover(g, null);
            g.tried = true;
            save();
        });
        s.row("Cambiar nombre", null, () -> Sheet.ask(this, "Nombre del juego", g.title(), t -> {
            g.custom = t.isEmpty() || t.equals(g.name) ? null : t;
            g.tried = false;
            Library.sort(g.folder);
            save();
            render();
        }));
        s.row(g.folder.android() ? "Quitar de juegos" : "Ocultar", null, () -> {
            g.flags |= Library.HIDDEN;
            save();
            render();
        });
        s.show();
    }

    private Game imageFor;

    private void folderMenu(Folder f) {
        Sheet s = new Sheet(this, f.name);
        if (!f.android()) {
            s.row("Emulador", emuLabel(f, null), () -> chooseEmulator(f, null));
            s.row("Sistema", Catalog.get(this).systems.containsKey(f.system) ? Catalog.get(this).systems.get(f.system).name : "", () ->
                    chooseSystem(id -> {
                        f.system = id;
                        f.emu = null;
                        rescan(List.of(f));
                    }));
        }
        if (Launch.displays(this).length > 1) {
            String[] names = {"Automática", "Superior", "Inferior"};
            s.row("Pantalla", names[f.display], () -> {
                Sheet p = new Sheet(this, "Abrir los juegos en");
                for (int i = 0; i < 3; i++) {
                    int n = i;
                    p.choice(names[i], f.display == i, () -> {
                        f.display = n;
                        save();
                    });
                }
                p.show();
            });
        }
        s.row("Descargar carátulas que faltan", null, () -> downloadCovers(f.visible()));
        s.row("Cambiar nombre", null, () -> Sheet.ask(this, "Nombre de la carpeta", f.name, t -> {
            if (t.isEmpty()) return;
            f.name = t;
            sortFolders();
            save();
            render();
        }));
        if (!f.android()) s.row("Volver a escanear", null, () -> rescan(List.of(f)));
        int hidden = 0;
        for (Game g : f.games) if (g.is(Library.HIDDEN) && !g.is(Library.MISSING)) hidden++;
        if (hidden > 0 && !f.android()) s.row("Mostrar juegos ocultos", String.valueOf(hidden), () -> {
            for (Game g : f.games) g.flags &= ~Library.HIDDEN;
            save();
            render();
        });
        s.row("Ocultar carpeta", null, () -> {
            f.hidden = true;
            save();
            go(HOME, homeSel);
        });
        s.show();
    }

    private void appMenu(App a) {
        Sheet s = new Sheet(this, a.label);
        Folder f = androidFolder();
        Game g = null;
        for (Game x : f.games) if (x.id.equals(a.id)) g = x;
        boolean in = g != null && g.visible();
        Game old = g;
        s.row(in ? "Quitar de juegos Android" : "Añadir a juegos Android", null, () -> {
            if (in) old.flags |= Library.HIDDEN;
            else if (old != null) old.flags = old.flags & ~(Library.HIDDEN | Library.MISSING);
            else {
                Game n = new Game();
                n.folder = f;
                n.id = a.id;
                n.name = a.label;
                f.games.add(n);
                Library.sort(f);
            }
            save();
        });
        s.row("Información de la app", null, () -> start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", a.pkg, null)), null, false));
        s.row("Desinstalar", null, () -> {
            apps = null;
            start(new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.pkg, null)), null, false);
        });
        s.show();
    }

    @Override
    public void menu() {
        if (picking != null) {
            pickMenu();
            return;
        }
        Folder cur = lib.find(screen);
        Sheet s = new Sheet(this, "Menú");
        if (cur != null) s.row("Opciones de " + cur.name, null, () -> folderMenu(cur));
        s.row("Buscar juego", "SELECT", this::search);
        s.row("Añadir carpeta", null, this::pickFolder);
        s.row("Volver a escanear todo", null, () -> {
            rescan(romFolders());
            refreshRoots();
        });
        s.row("Descargar carátulas que faltan", null, () -> {
            List<Game> l = new ArrayList<>();
            for (Folder f : lib.folders) if (!f.hidden) l.addAll(f.visible());
            downloadCovers(l);
        });
        s.row("Ajustes", null, this::settings);
        s.show();
    }

    private void settings() {
        Sheet s = new Sheet(this, "Ajustes");
        s.row("Clave de SteamGridDB", key().isEmpty() ? "Sin configurar" : "Configurada", () -> askKey(null));
        String[] sizes = {"Pequeñas", "Medianas", "Grandes"};
        int size = prefs.getInt("size", 1);
        s.row("Tamaño de carátulas", sizes[size], () -> {
            prefs.edit().putInt("size", (size + 1) % 3).apply();
            covers.clear();
            shelf.setSize((size + 1) % 3);
            render();
            settings();
        });
        toggle(s, "Cerrar Solid al jugar", "zero", true);
        toggle(s, "Cerrar apps de fondo al jugar", "free", true);
        toggle(s, "Intercambiar A y B", "swap", false);
        List<Folder> hidden = new ArrayList<>();
        for (Folder f : lib.folders) if (f.hidden) hidden.add(f);
        if (!hidden.isEmpty()) s.row("Mostrar carpetas ocultas", String.valueOf(hidden.size()), () -> {
            for (Folder f : hidden) f.hidden = false;
            save();
            render();
        });
        if (!romFolders().isEmpty() || !lib.roots.isEmpty()) s.row("Quitar una carpeta", null, this::removeFolder);
        toggle(s, "Actualizar automáticamente", "update", true);
        s.row("Buscar actualizaciones", Updater.current(this), () -> checkUpdate(true));
        s.row("Usar como launcher principal", null, () -> start(new Intent(Settings.ACTION_HOME_SETTINGS), null, false));
        s.row("Ajustes de Android", null, () -> start(new Intent(Settings.ACTION_SETTINGS), null, false));
        s.show();
    }

    // ---- Actualizaciones ----

    private void autoUpdate() {
        if (!started || !prefs.getBoolean("update", true)) return;
        // Como mucho una consulta cada 12 horas; si ya hay una descargada, se instala.
        long ago = System.currentTimeMillis() - prefs.getLong("checked", 0);
        if (ago < 0 || ago > 12 * 3600_000L || Updater.ready(this) != null) checkUpdate(false);
    }

    private void checkUpdate(boolean manual) {
        if (manual) shelf.setProgress("Buscando actualización…");
        io.execute(() -> {
            String version = null, error = null;
            try {
                version = Updater.ready(this);
                Updater.Release r = Updater.check(this);
                if (r != null && !r.version().equals(version)) {
                    main.post(() -> shelf.setProgress("Descargando Solid " + r.version() + "…"));
                    Updater.download(this, r);
                    version = r.version();
                }
                prefs.edit().putLong("checked", System.currentTimeMillis()).apply();
            } catch (IOException | RuntimeException e) {
                error = "No se ha podido buscar actualizaciones";
            }
            String v = version, err = error;
            main.post(() -> {
                shelf.setProgress(null);
                if (v != null) offerUpdate(v, manual);
                else if (manual) toast(err != null ? err : "Ya tienes la última versión");
            });
        });
    }

    private void offerUpdate(String version, boolean manual) {
        // No interrumpe: si hay algo a medias, se instala la próxima vez que se abra Solid.
        if (!started || launched || !manual && (!hasWindowFocus() || picking != null || batchRunning)) return;
        if (getPackageManager().canRequestPackageInstalls()) {
            installUpdate(version);
            return;
        }
        if (!manual && version.equals(prefs.getString("offered", null))) return;
        prefs.edit().putString("offered", version).apply();
        new Sheet(this, "Solid " + version + " está lista. Permite a Solid instalar aplicaciones para que se actualice sola")
                .row("Dar permiso", null, () -> start(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", getPackageName(), null)), null, false))
                .row("Ahora no", null, () -> {})
                .show();
    }

    private void installUpdate(String version) {
        shelf.setProgress("Instalando Solid " + version + "…");
        // Android cierra la app al actualizarla: se guarda todo antes.
        savePlace();
        save();
        io.execute(() -> {
            boolean ok = true;
            try {
                Updater.install(this);
            } catch (IOException | RuntimeException e) {
                ok = false;
            }
            boolean done = ok;
            main.post(() -> {
                shelf.setProgress(null);
                if (!done) toast("No se ha podido instalar la actualización");
            });
        });
    }

    private void toggle(Sheet s, String label, String pref, boolean def) {
        boolean on = prefs.getBoolean(pref, def);
        s.row(label, on ? "Sí" : "No", () -> {
            prefs.edit().putBoolean(pref, !on).apply();
            Sheet.swap = prefs.getBoolean("swap", false);
            settings();
        });
    }

    private void removeFolder() {
        Sheet s = new Sheet(this, "Quitar de Solid (no borra ningún archivo)");
        for (String root : lib.roots) {
            String path = Scanner.path(DocumentsContract.getTreeDocumentId(Uri.parse(root)));
            s.row(path, "Raíz", () -> Sheet.confirm(this, "¿Quitar " + path + " y sus carpetas?", "Quitar", () -> {
                lib.roots.remove(root);
                for (Folder f : new ArrayList<>(lib.folders)) if (root.equals(f.tree)) drop(f);
                release(root);
            }));
        }
        for (Folder f : romFolders()) {
            if (lib.roots.contains(f.tree)) continue;
            s.row(f.name, null, () -> Sheet.confirm(this, "¿Quitar " + f.name + "?", "Quitar", () -> {
                drop(f);
                release(f.tree);
            }));
        }
        s.show();
    }

    private void drop(Folder f) {
        lib.folders.remove(f);
        for (Game g : f.games) covers.delete(g.cover);
    }

    private void release(String tree) {
        boolean used = false;
        for (Folder f : lib.folders) used |= tree.equals(f.tree);
        if (!used) {
            try {
                getContentResolver().releasePersistableUriPermission(Uri.parse(tree), Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // Ya no lo teníamos.
            }
        }
        save();
        go(HOME, 0);
    }

    private void search() {
        if (picking != null) return;
        Sheet.ask(this, "Buscar juego", "", t -> {
            if (t.isEmpty()) return;
            query = t;
            go(SEARCH, 0);
        });
    }

    // ---- Emuladores ----

    private String emuLabel(Folder f, Game g) {
        String e = g != null ? g.emu : f.emu;
        if (e == null && g != null) return "El de la carpeta";
        if (e == null) {
            List<Launch.Target> l = Launch.available(this, f.system);
            return l.isEmpty() ? "Ninguno instalado" : l.get(0).cmd().title();
        }
        if (e.startsWith(Launch.APP)) return label(e.substring(Launch.APP.length()));
        for (Launch.Target t : Launch.available(this, f.system)) if (t.cmd().title().equals(e)) return t.cmd().title();
        return e;
    }

    private String label(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    /** Emulador de una carpeta entera (g == null) o de un solo juego. */
    private void chooseEmulator(Folder f, Game g) {
        String cur = g != null ? g.emu : f.emu;
        Consumer<String> set = v -> {
            if (g != null) g.emu = v;
            else f.emu = v;
            save();
        };
        Sheet s = new Sheet(this, "Emulador para " + (g != null ? g.title() : f.name));
        s.choice(g != null ? "El de la carpeta (" + emuLabel(f, null) + ")" : "Automático", cur == null, () -> set.accept(null));
        for (Launch.Target t : Launch.available(this, f.system))
            s.choice(t.cmd().title(), t.cmd().title().equals(cur), () -> set.accept(t.cmd().title()));
        boolean other = cur != null && cur.startsWith(Launch.APP);
        s.choice(other ? "Otra: " + label(cur.substring(Launch.APP.length())) : "Otra aplicación…", other, () -> io.execute(() -> {
            List<App> l = loadApps();
            main.post(() -> {
                if (!started) return;
                Sheet p = new Sheet(this, "Abrir con");
                for (App a : l) p.choice(a.label, (Launch.APP + a.pkg).equals(cur), () -> set.accept(Launch.APP + a.pkg));
                p.show();
            });
        }));
        s.show();
    }

    private void chooseSystem(Consumer<String> done) {
        List<Catalog.Sys> l = new ArrayList<>(Catalog.get(this).systems.values());
        l.sort(Comparator.comparing((Catalog.Sys x) -> x.name, String.CASE_INSENSITIVE_ORDER));
        Sheet s = new Sheet(this, "¿De qué sistema son los juegos?");
        for (Catalog.Sys x : l) s.row(x.name, x.id, () -> done.accept(x.id));
        s.show();
    }

    // ---- Carpetas ----

    private void pickFolder() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE);
        } catch (ActivityNotFoundException e) {
            toast("Este dispositivo no tiene selector de carpetas");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (req == REQ_IMAGE && imageFor != null) {
            Game g = imageFor;
            io.execute(() -> {
                try {
                    String name = covers.store(uri);
                    main.post(() -> setCover(g, name));
                } catch (IOException | RuntimeException e) {
                    main.post(() -> toast("No se puede leer la imagen"));
                }
            });
        } else if (req == REQ_TREE) {
            if (!"com.android.externalstorage.documents".equals(uri.getAuthority())) {
                toast("Elige una carpeta de la memoria interna o de la tarjeta SD");
                return;
            }
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            addTree(uri.toString(), DocumentsContract.getTreeDocumentId(uri));
        }
    }

    /** Una carpeta de un sistema ("psp") se añade tal cual; una carpeta de ROMs, por sus subcarpetas. */
    private void addTree(String tree, String id) {
        String name = Scanner.leaf(id);
        Catalog.Sys sys = Catalog.get(this).match(name);
        if (sys != null) {
            rescan(List.of(addFolder(tree, id, sys)));
            return;
        }
        shelf.setProgress("Buscando juegos…");
        io.execute(() -> {
            List<Scanner.Entry> l = new Scanner(this).children(tree, id);
            Catalog cat = Catalog.get(this);
            boolean any = false;
            if (l != null) for (Scanner.Entry e : l) any |= e.dir() && cat.match(e.name()) != null;
            boolean root = any;
            main.post(() -> {
                shelf.setProgress(null);
                if (l == null) toast("No se puede leer la carpeta");
                else if (root) {
                    if (!lib.roots.contains(tree)) lib.roots.add(tree);
                    applyRoot(tree, l);
                } else if (started) chooseSystem(s -> {
                    Folder f = addFolder(tree, id, Catalog.get(this).systems.get(s));
                    f.name = name.isEmpty() ? f.name : name;
                    rescan(List.of(f));
                });
            });
        });
    }

    private Folder addFolder(String tree, String id, Catalog.Sys sys) {
        Folder f = lib.find(id);
        if (f == null) {
            f = new Folder();
            f.id = id;
            f.tree = tree;
            f.name = sys.name;
            f.system = sys.id;
            lib.folders.add(f);
            sortFolders();
        }
        f.hidden = false;
        return f;
    }

    private void sortFolders() {
        lib.folders.sort(Comparator.comparing((Folder f) -> f.name, String.CASE_INSENSITIVE_ORDER));
    }

    private void applyRoot(String tree, List<Scanner.Entry> children) {
        List<Folder> changed = new ArrayList<>();
        for (Scanner.Entry e : children) {
            if (!e.dir()) continue;
            Folder f = lib.find(e.id());
            if (f == null) {
                Catalog.Sys sys = Catalog.get(this).match(e.name());
                if (sys != null) changed.add(addFolder(tree, e.id(), sys));
            } else if (f.mtime != e.mtime()) changed.add(f);
        }
        rescan(changed);
    }

    /**
     * Con una sola consulta por raíz encuentra carpetas nuevas y carpetas con cambios, incluidas las que
     * ES-DE crea vacías y se llenan más tarde.
     */
    private void refreshRoots() {
        for (String tree : new ArrayList<>(lib.roots)) {
            io.execute(() -> {
                List<Scanner.Entry> l = new Scanner(this).children(tree, DocumentsContract.getTreeDocumentId(Uri.parse(tree)));
                if (l != null) main.post(() -> {
                    if (started) applyRoot(tree, l);
                });
            });
        }
    }

    private List<Folder> romFolders() {
        List<Folder> l = new ArrayList<>();
        for (Folder f : lib.folders) if (!f.android()) l.add(f);
        return l;
    }

    /** Al entrar en una carpeta, si ha cambiado en disco se vuelve a leer. */
    private void checkChanged(Folder f) {
        io.execute(() -> {
            long now = new Scanner(this).mtime(f.tree, f.id);
            main.post(() -> {
                if (now != 0 && now != f.mtime) rescan(List.of(f));
            });
        });
    }

    private void rescan(List<Folder> l) {
        if (l.isEmpty()) return;
        shelf.setProgress("Buscando juegos…");
        for (Folder f : l) {
            String system = f.system;
            io.execute(() -> {
                Scanner sc = new Scanner(this);
                Catalog.Sys sys = Catalog.get(this).systems.get(system);
                long now = sc.mtime(f.tree, f.id);
                List<Library.Found> found = sys == null ? null : sc.games(f.tree, f.id, sys);
                main.post(() -> {
                    // Si no se puede leer (SD fuera), se deja como estaba.
                    if (found == null || !system.equals(f.system)) return;
                    Library.merge(f, found);
                    f.mtime = now;
                });
            });
        }
        io.execute(() -> main.post(() -> {
            shelf.setProgress(null);
            save();
            render();
        }));
    }

    // ---- Juegos Android ----

    private Folder androidFolder() {
        Folder f = lib.find(Library.ANDROID);
        if (f == null) {
            f = new Folder();
            f.id = Library.ANDROID;
            f.name = "Android";
            f.system = "android";
            lib.folders.add(f);
        }
        return f;
    }

    /** Detecta juegos Android instalados o desinstalados; si nada ha cambiado, no hace nada más que una consulta. */
    private void refreshAndroid() {
        if (!started) return;
        int seen = prefs.getInt("pkgs", 0);
        io.execute(() -> {
            PackageManager pm = getPackageManager();
            List<ResolveInfo> l = pm.queryIntentActivities(LAUNCHABLE, 0);
            int hash = 1;
            for (ResolveInfo r : l) hash += r.activityInfo.name.hashCode() * 31 + r.activityInfo.packageName.hashCode();
            if (hash == seen) return;
            Set<String> emus = new HashSet<>();
            for (String[] e : Catalog.get(this).emus.values()) for (String x : e) emus.add(x.substring(0, x.indexOf('/')));
            List<Library.Found> found = new ArrayList<>();
            Set<String> all = new HashSet<>();
            for (ResolveInfo r : l) {
                ApplicationInfo a = r.activityInfo.applicationInfo;
                String id = new ComponentName(a.packageName, r.activityInfo.name).flattenToString();
                all.add(id);
                if ((a.category == ApplicationInfo.CATEGORY_GAME || (a.flags & ApplicationInfo.FLAG_IS_GAME) != 0)
                        && !emus.contains(a.packageName)) found.add(new Library.Found(id, r.loadLabel(pm).toString()));
            }
            int h = hash;
            main.post(() -> {
                Folder f = androidFolder();
                Set<String> have = new HashSet<>();
                for (Library.Found x : found) have.add(x.id());
                // Los añadidos a mano siguen mientras estén instalados.
                for (Game g : f.games) if (all.contains(g.id) && have.add(g.id)) found.add(new Library.Found(g.id, g.name));
                Library.merge(f, found);
                prefs.edit().putInt("pkgs", h).apply();
                apps = null;
                save();
                render();
            });
        });
    }

    // ---- Carátulas ----

    private String key() {
        return prefs.getString("sgdb", "");
    }

    private void askKey(Runnable then) {
        Sheet s = new Sheet(this, "Clave de SteamGridDB (gratis)");
        s.row("Conseguir la clave en la web", null, () -> start(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.steamgriddb.com/profile/preferences/api")), null, false));
        s.row("Escribir o pegar la clave", null, () -> Sheet.ask(this, "Clave API", key(), t -> {
            prefs.edit().putString("sgdb", t).apply();
            if (!t.isEmpty() && then != null) then.run();
        }));
        s.show();
    }

    private void setCover(Game g, String name) {
        covers.delete(g.cover);
        g.cover = name;
        save();
        render();
    }

    private void downloadCovers(List<Game> games) {
        if (key().isEmpty()) {
            askKey(() -> downloadCovers(games));
            return;
        }
        if (batchRunning) {
            batch++;
            toast("Descarga detenida");
            return;
        }
        List<Game> todo = new ArrayList<>();
        for (Game g : games) if (g.cover == null && !g.tried) todo.add(g);
        if (todo.isEmpty()) {
            // Segunda pasada: reintenta las que no se encontraron.
            for (Game g : games) if (g.cover == null) todo.add(g);
        }
        if (todo.isEmpty()) {
            toast("No falta ninguna carátula");
            return;
        }
        String key = key();
        int id = ++batch;
        batchRunning = true;
        shelf.setProgress("Carátulas 0/" + todo.size());
        List<String> names = new ArrayList<>();
        for (Game g : todo) names.add(g.title());
        new Thread(() -> {
            String error = null;
            int ok = 0, failures = 0;
            for (int n = 0; n < todo.size() && id == batch; n++) {
                Game g = todo.get(n);
                String file = null;
                boolean tried = true;
                try {
                    List<Sgdb.Match> m = Sgdb.search(key, names.get(n));
                    if (!m.isEmpty()) {
                        List<Sgdb.Grid> grids = Sgdb.grids(key, m.get(0).id());
                        if (!grids.isEmpty()) file = covers.store(Sgdb.download(grids.get(0).thumb()));
                    }
                    failures = 0;
                } catch (Sgdb.ApiException e) {
                    tried = false;
                    error = e.getMessage();
                    if (e.fatal) break;
                } catch (IOException | RuntimeException e) {
                    tried = false;
                    if (++failures >= 3) {
                        error = "Sin conexión con SteamGridDB";
                        break;
                    }
                }
                if (file != null) ok++;
                String f = file;
                boolean t = tried;
                int done = n + 1;
                main.post(() -> {
                    if (f != null) {
                        covers.delete(g.cover);
                        g.cover = f;
                    }
                    g.tried = t;
                    shelf.setProgress("Carátulas " + done + "/" + todo.size());
                    if (done % 8 == 0) {
                        save();
                        if (started && picking == null) render();
                    }
                });
            }
            String msg = error != null ? error : ok + " de " + todo.size() + " carátulas descargadas";
            main.post(() -> {
                batchRunning = false;
                shelf.setProgress(null);
                save();
                render();
                if (started) toast(msg);
            });
        }, "covers").start();
    }

    private void pickCover(Game g) {
        if (key().isEmpty()) {
            askKey(() -> pickCover(g));
            return;
        }
        if (picking == null) pickReturn = shelf.selected();
        searchCovers(g, g.title());
    }

    private void endPick() {
        picking = null;
        matches = List.of();
        covers.clear();
    }

    private void searchCovers(Game g, String name) {
        picking = g;
        pickName = name;
        matches = List.of();
        pickShow(new ArrayList<>(), "Buscando…");
        String key = key();
        io.execute(() -> {
            try {
                List<Sgdb.Match> m = Sgdb.search(key, name);
                main.post(() -> {
                    if (picking != g || !name.equals(pickName)) return;
                    matches = m;
                    if (m.isEmpty()) pickShow(new ArrayList<>(), "Sin resultados. Pulsa START para buscar otro nombre");
                    else loadGrids(0);
                });
            } catch (IOException e) {
                pickError(g, e);
            }
        });
    }

    private void loadGrids(int n) {
        match = n;
        Game g = picking;
        Sgdb.Match m = matches.get(n);
        pickShow(new ArrayList<>(), "Cargando…");
        String key = key();
        io.execute(() -> {
            try {
                List<Sgdb.Grid> l = Sgdb.grids(key, m.id());
                main.post(() -> {
                    if (picking != g || matches.isEmpty() || matches.get(match) != m) return;
                    List<Item> items = new ArrayList<>();
                    for (Sgdb.Grid x : l)
                        items.add(new Item(Shelf.COVER, x, "", null, x.thumb(), Look.color(g.folder.system)));
                    pickShow(items, "Este juego no tiene carátulas verticales. Prueba con R1");
                });
            } catch (IOException e) {
                pickError(g, e);
            }
        });
    }

    private void pickError(Game g, IOException e) {
        String msg = e instanceof Sgdb.ApiException ? e.getMessage() : "Sin conexión con SteamGridDB";
        main.post(() -> {
            if (picking == g) pickShow(new ArrayList<>(), msg);
        });
    }

    private void pickShow(List<Item> items, String empty) {
        String title = matches.isEmpty() ? pickName : matches.get(match).name();
        shelf.show(title, matches.isEmpty() ? "" : "resultado " + (match + 1) + " de " + matches.size(), false,
                List.of(new Section(null, Shelf.COVER, items)), empty, 0,
                "A", "Usar", "L1 R1", "Otro resultado", "START", "Buscar otro nombre");
    }

    private void pickMenu() {
        Game g = picking;
        Sheet s = new Sheet(this, "Carátula de " + g.title());
        s.row("Buscar otro nombre", null, () -> Sheet.ask(this, "Buscar en SteamGridDB", pickName, t -> {
            if (!t.isEmpty()) searchCovers(g, t);
        }));
        for (int i = 0; i < matches.size(); i++) {
            int n = i;
            s.choice(matches.get(i).name(), i == match, () -> loadGrids(n));
        }
        s.show();
    }

    private void applyGrid(Sgdb.Grid x) {
        Game g = picking;
        shelf.setProgress("Guardando…");
        io.execute(() -> {
            try {
                String name = covers.store(Sgdb.download(x.thumb()));
                main.post(() -> {
                    shelf.setProgress(null);
                    if (picking == g) endPick();
                    setCover(g, name);
                    if (picking == null) render(pickReturn);
                });
            } catch (IOException | RuntimeException e) {
                main.post(() -> {
                    shelf.setProgress(null);
                    toast("No se ha podido descargar");
                });
            }
        });
    }
}
