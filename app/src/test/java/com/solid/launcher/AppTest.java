package com.solid.launcher;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.view.KeyEvent;
import android.view.PixelCopy;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDialog;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w768dp-h432dp-land-400dpi")
public class AppTest {
    /** Sustituye al proveedor de almacenamiento de Android con un árbol en memoria. */
    public static final class Storage extends ContentProvider {
        static final List<String> FILES = new ArrayList<>();
        static long mtime = 5;

        @Override public boolean onCreate() { return true; }
        @Override public String getType(Uri u) { return null; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }

        private static void add(MatrixCursor c, String id, boolean dir) {
            c.newRow().add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, Scanner.leaf(id))
                    .add(Document.COLUMN_MIME_TYPE, dir ? Document.MIME_TYPE_DIR : "application/octet-stream")
                    .add(Document.COLUMN_LAST_MODIFIED, mtime);
        }

        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
            MatrixCursor c = new MatrixCursor(p);
            String parent = DocumentsContract.getDocumentId(u);
            if (!u.getLastPathSegment().equals("children")) {
                add(c, parent, true);
                return c;
            }
            List<String> seen = new ArrayList<>();
            for (String f : FILES) {
                if (!f.startsWith(parent + "/")) continue;
                String rest = f.substring(parent.length() + 1);
                int i = rest.indexOf('/');
                String id = parent + "/" + (i < 0 ? rest : rest.substring(0, i));
                if (!seen.contains(id)) { seen.add(id); add(c, id, i >= 0); }
            }
            return c;
        }

        static InputStream open(String id) {
            return new ByteArrayInputStream((id.endsWith(".m3u") ? "FF7 (Disc 1).chd\nFF7 (Disc 2).chd\n"
                    : id.endsWith(".steam") ? "374320" : id.endsWith(".epic") ? "77" : "PCSE00001\n").getBytes());
        }
    }

    private static final String AUTH = "com.android.externalstorage.documents";
    private static final String ROOT = "primary:ROMs";
    private final Uri tree = DocumentsContract.buildTreeDocumentUri(AUTH, ROOT);
    private ActivityController<MainActivity> ctl;
    private MainActivity act;

    @Before public void setup() {
        Updater.api = Sgdb.steam = "http://127.0.0.1:1/";
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = AUTH;
        Robolectric.buildContentProvider(Storage.class).create(info);
        Storage.FILES.clear();
        Storage.mtime = 5;
        Running.shell = c -> null;
        String[] files = {
                "psp/Persona 3 Portable (Europe).iso", "psp/God of War - Chains of Olympus (USA).iso", "psp/Patapon.iso",
                "psp/Crisis Core - Final Fantasy VII.iso", "psp/Daxter.iso", "psp/Lumines.iso", "psp/LocoRoco.iso",
                "psp/Tekken 6.iso", "psp/Ridge Racer.iso", "psp/Wipeout Pure.iso", "psp/Jeanne d'Arc.iso",
                "psp/Monster Hunter Freedom Unite.iso", "psp/notas.txt",
                "nds/0168 - Mario Kart DS (Europe).nds", "nds/Legend of Zelda, The - Phantom Hourglass (Europe).nds",
                "3ds/Fire Emblem Awakening.3ds", "snes/Super Metroid.sfc", "snes/EarthBound.sfc", "snes/Donkey Kong Country.sfc",
                "psx/FF7.m3u", "psx/FF7 (Disc 1).chd", "psx/FF7 (Disc 2).chd", "psx/Crash.cue", "psx/Crash (Track 1).bin",
                "switch/Hades.nsp", "switch/Celeste [01002B30028F6000][v0].nsp", "switch/Celeste [01002B30028F6800][v65536].nsp",
                "switch/Zelda/Zelda + DLC.xci", "switch/dlc/Hades Extra.nsp", "switch/Updates/Hades 1.2.nsp",
                "switch/DLC & Updates/otro.nsp", "switch/Zelda/update/Zelda 1.6.nsp", "switch/Metroid [DLC].nsp",
                "psvita/Gravity Rush.psvita", "gba/systeminfo.txt", "saves/x.sav"};
        for (String f : files) file(f);
        install("org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity");
        install("com.retroarch.aarch64", "com.retroarch.browser.retroactivity.RetroActivityFuture");
        install("org.vita3k.emulator", "org.vita3k.emulator.Emulator");
        install("dev.eden.eden_emulator", "org.yuzu.yuzu_emu.activities.EmulationActivity");
    }

    private void file(String f) {
        String id = ROOT + "/" + f;
        Storage.FILES.add(id);
        Shadow.<ShadowContentResolver>extract(RuntimeEnvironment.getApplication().getContentResolver())
                .registerInputStreamSupplier(DocumentsContract.buildDocumentUriUsingTree(tree, id), () -> Storage.open(id));
    }

    private void install(String pkg, String activity) {
        PackageInfo p = new PackageInfo();
        p.packageName = pkg;
        p.applicationInfo = new android.content.pm.ApplicationInfo();
        p.applicationInfo.packageName = pkg;
        p.applicationInfo.name = pkg;
        Shadow.<ShadowPackageManager>extract(RuntimeEnvironment.getApplication().getPackageManager()).installPackage(p);
        ActivityInfo a = new ActivityInfo();
        a.packageName = pkg;
        a.name = activity;
        a.exported = true;
        a.applicationInfo = p.applicationInfo;
        Shadow.<ShadowPackageManager>extract(RuntimeEnvironment.getApplication().getPackageManager()).addOrUpdateActivity(a);
    }

    private void idle() throws Exception {
        for (int i = 0; i < 12; i++) {
            Thread.sleep(25);
            Shadow.<ShadowLooper>extract(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));
        }
    }

    private void launch() throws Exception {
        ctl = Robolectric.buildActivity(MainActivity.class).setup();
        act = ctl.get();
        idle();
    }

    private Library lib() throws Exception { return (Library) field("lib"); }

    private Object field(String n) throws Exception {
        java.lang.reflect.Field f = MainActivity.class.getDeclaredField(n);
        f.setAccessible(true);
        return f.get(act);
    }

    private void addRoot() throws Exception {
        try (Cursor c = act.getContentResolver().query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, ROOT),
                new String[]{Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
            assertTrue("proveedor simulado", c != null && c.getCount() > 5);
        }
        act.onActivityResult(1, Activity.RESULT_OK, new Intent().setData(tree));
        idle();
    }

    private void press(int... keys) throws Exception {
        for (int k : keys) {
            act.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, k));
            act.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, k));
            idle();
        }
    }

    private void shot(String name) throws Exception {
        shot(act, name);
    }

    private void shot(Activity act, String name) throws Exception {
        idle();
        android.view.View v = act.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        // Robolectric solo dibuja al capturar: la primera pasada pide las imágenes.
        for (int i = 0; i < 3; i++) {
            PixelCopy.request(act.getWindow(), b, r -> {}, new android.os.Handler(Looper.getMainLooper()));
            idle();
        }
        save(b, name);
    }

    private void save(Bitmap b, String name) throws Exception {
        File d = new File(System.getProperty("shots"));
        d.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(d, name + ".png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }

    private Library.Folder folder(String name) throws Exception {
        for (Library.Folder f : lib().folders) if (f.id.endsWith("/" + name)) return f;
        return null;
    }

    private List<String> names(String folder) throws Exception {
        return folder(folder).games.stream().map(Library.Game::title).collect(Collectors.toList());
    }

    private Library.Game game(String folder, String title) throws Exception {
        for (Library.Game g : folder(folder).games) if (g.title().equals(title)) return g;
        throw new AssertionError(title + " no está en " + names(folder));
    }

    @Test public void detectaCarpetasEsDe() throws Exception {
        launch();
        addRoot();
        assertEquals(List.of("Celeste", "Hades", "Zelda + DLC"), names("switch"));
        assertEquals(List.of("Crash", "FF7"), names("psx"));
        assertEquals(List.of("Mario Kart DS", "The Legend of Zelda - Phantom Hourglass"), names("nds"));
        assertEquals("n3ds", folder("3ds").system);
        assertEquals(12, names("psp").size());
        assertNull(folder("saves"));
        assertTrue(Scanner.extraDir("Updates") && Scanner.extraDir("DLC") && Scanner.extraDir("dlc_updates"));
        assertFalse(Scanner.extraDir("Zelda DLC") || Scanner.extraDir("Games"));
    }

    @Test public void detectaJuegosEnCarpetaQueEstabaVacia() throws Exception {
        launch();
        addRoot();
        assertEquals(0, folder("gba").games.size());
        Storage.FILES.add(ROOT + "/gba/Metroid Fusion.gba");
        Storage.mtime = 6;
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod("refreshRoots");
        m.setAccessible(true);
        m.invoke(act);
        idle();
        assertEquals(List.of("Metroid Fusion"), names("gba"));
    }

    @Test public void conservaEdicionesAlReescanearYAlReiniciar() throws Exception {
        launch();
        addRoot();
        Library.Game g = game("psp", "Daxter");
        g.custom = "Mi Daxter";
        g.emu = "PPSSPP";
        Storage.FILES.remove(ROOT + "/psp/Daxter.iso");
        Library.merge(folder("psp"), new Scanner(act).games(tree.toString(), ROOT + "/psp", Catalog.get(act).systems.get("psp")));
        assertFalse(game("psp", "Mi Daxter").visible());
        lib().save();
        Library copy = new Library(act);
        assertEquals(lib().folders.size(), copy.folders.size());
        Library.Folder psp = copy.find(ROOT + "/psp");
        Library.merge(psp, List.of(new Library.Found(ROOT + "/psp/Daxter.iso", "Daxter")));
        assertTrue(psp.visible().get(0).title().equals("Mi Daxter") && psp.visible().get(0).emu.equals("PPSSPP"));
    }

    @Test public void construyeLosIntents() throws Exception {
        launch();
        addRoot();
        Intent i = Launch.intent(act, game("psp", "Patapon"));
        assertEquals(new ComponentName("org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity"), i.getComponent());
        assertEquals("content://" + AUTH + "/tree/primary%3AROMs/document/primary%3AROMs%2Fpsp%2FPatapon.iso", i.getDataString());
        assertTrue((i.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
        i = Launch.intent(act, game("snes", "Super Metroid"));
        assertTrue(i.getStringExtra("ROM").endsWith("/ROMs/snes/Super Metroid.sfc"));
        assertTrue(i.getStringExtra("LIBRETRO"), i.getStringExtra("LIBRETRO").matches("/data/user/0/com.retroarch.aarch64/cores/\\w+_libretro_android.so"));
        i = Launch.intent(act, game("psvita", "Gravity Rush"));
        assertArrayEquals(new String[]{"-r", "PCSE00001"}, i.getStringArrayExtra("AppStartParameters"));
        i = Launch.intent(act, game("switch", "Hades"));
        assertEquals("dev.eden.eden_emulator", i.getComponent().getPackageName());
        assertNotNull(i.getData());
        // Un juego concreto con otro emulador que el de su carpeta.
        Library.Game g = game("psp", "Lumines");
        g.emu = "PPSSPP";
        folder("psp").emu = "RetroArch · PPSSPP";
        assertEquals("org.ppsspp.ppsspp", Launch.intent(act, g).getComponent().getPackageName());
        assertEquals("com.retroarch.aarch64", Launch.intent(act, game("psp", "Patapon")).getComponent().getPackageName());
        folder("3ds").system = "xbox360";
        assertNull("sin emulador de Xbox 360", Launch.intent(act, game("3ds", "Fire Emblem Awakening")));
    }

    @Test public void todosLosComandosSeInterpretan() throws Exception {
        launch();
        Catalog c = Catalog.get(act);
        int n = 0;
        for (Catalog.Sys s : c.systems.values()) for (Catalog.Cmd cmd : s.cmds) {
            assertTrue(s.id + " " + cmd.label, cmd.emu() == null || c.emus.containsKey(cmd.emu()));
            n++;
        }
        assertTrue(n > 600);
    }

    private static Bitmap art(int n) {
        Bitmap b = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float h = n * 67 % 360;
        p.setShader(new LinearGradient(0, 0, 300, 600, android.graphics.Color.HSVToColor(new float[]{h, .75f, .95f}),
                android.graphics.Color.HSVToColor(new float[]{(h + 50) % 360, .9f, .2f}), Shader.TileMode.CLAMP));
        k.drawPaint(p);
        p.setShader(null);
        p.setColor(android.graphics.Color.HSVToColor(new float[]{(h + 180) % 360, .4f, 1f}));
        k.drawCircle(120 + n * 37 % 180, 250 + n * 53 % 100, 80 + n * 29 % 70, p);
        return b;
    }

    @Test public void interfaz() throws Exception {
        launch();
        shot("0_vacio");
        addRoot();
        shot("1_sin_caratulas");
        int n = 0;
        Covers covers = (Covers) field("covers");
        for (Library.Folder f : lib().folders) for (Library.Game g : f.games) {
            if (++n % 6 == 0) continue;
            java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
            art(n).compress(Bitmap.CompressFormat.PNG, 100, o);
            g.cover = covers.store(o.toByteArray());
            if (n % 4 == 0) g.last = 1000 + n;
            if (n % 7 == 0) g.flags |= Library.FAV;
        }
        act.back();
        press(KeyEvent.KEYCODE_BUTTON_R1);
        act.back();
        idle();
        Shelf home = (Shelf) field("shelf");
        call("go", "home");
        shot("2_inicio");
        Object first = home.current().data;
        assertEquals("sin «Seguir jugando»", "fav", first);
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT);
        assertTrue(home.current().data instanceof Library.Folder);
        for (int i = 0; i < 4; i++) shot("2_inicio_carpeta");
        Library.Folder at = (Library.Folder) home.current().data;
        press(KeyEvent.KEYCODE_BUTTON_A);
        assertEquals(at.id, field("screen"));
        assertTrue("sus juegos", home.current().data instanceof Library.Game g && g.folder == at);
        for (int i = 0; i < 4; i++) shot("2_inicio_juego");
        press(KeyEvent.KEYCODE_BUTTON_B);
        assertSame("vuelve a la misma tarjeta", at, home.current().data);
        press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_LEFT);
        assertSame(first, home.current().data);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertSame("se acaba, no da la vuelta", first, home.current().data);
        // Táctil: arrastrar pasa tarjetas; tocar una lateral la elige sin abrirla.
        float y = home.getHeight() * .72f, x = home.getWidth() / 2f;
        long t0 = android.os.SystemClock.uptimeMillis();
        home.onTouchEvent(android.view.MotionEvent.obtain(t0, t0, 0, x, y, 0));
        for (int i = 1; i <= 6; i++) home.onTouchEvent(android.view.MotionEvent.obtain(t0, t0 + i * 60, 2, x - i * 50, y, 0));
        home.onTouchEvent(android.view.MotionEvent.obtain(t0, t0 + 700, 1, x - 300, y, 0));
        idle();
        assertNotSame(first, home.current().data);
        assertEquals("home", field("screen"));
        for (int i = 0; i < 9 && !((String) field("screen")).endsWith("/psp"); i++) press(KeyEvent.KEYCODE_BUTTON_R1);
        assertTrue(((String) field("screen")).endsWith("/psp"));
        press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT);
        for (int i = 0; i < 4; i++) shot("3_carpeta");
        press(KeyEvent.KEYCODE_BUTTON_Y);
        Dialog d = ShadowDialog.getLatestDialog();
        assertTrue(d.isShowing());
        android.view.View v = d.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        save(b, "4_menu");
        d.dismiss();
        // Jugar: lanza PPSSPP, guarda la fecha y programa el cierre del proceso.
        press(KeyEvent.KEYCODE_BUTTON_A);
        Intent started = Shadow.<ShadowActivity>extract(act).getNextStartedActivity();
        assertEquals("org.ppsspp.ppsspp", started.getComponent().getPackageName());
        assertEquals(true, field("launched"));
        press(KeyEvent.KEYCODE_BUTTON_B);
        assertEquals("home", field("screen"));
    }

    private static String latest;

    /** SteamGridDB y GitHub de mentira. */
    private static ServerSocket server() throws Exception {
        ServerSocket s = new ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"));
        String host = "http://127.0.0.1:" + s.getLocalPort();
        Thread t = new Thread(() -> {
            while (!s.isClosed()) try (Socket x = s.accept()) {
                answer(x, host);
            } catch (Exception e) {
                if (!s.isClosed()) e.printStackTrace();
            }
        });
        t.setDaemon(true);
        t.start();
        Sgdb.base = host + "/";
        Sgdb.steam = host + "/steam/";
        return s;
    }

    private static void answer(Socket x, String host) throws Exception {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(x.getInputStream()));
            String path = Uri.decode(r.readLine().split(" ")[1]).split("\\?")[0], auth = null;
            for (String l; !(l = r.readLine()).isEmpty(); ) if (l.startsWith("Authorization: ")) auth = l.substring(15);
            int code = 200;
            byte[] body;
            if (path.equals("/latest")) {
                body = ("{\"tag_name\":\"v" + latest + "\",\"assets\":[{\"name\":\"notas.txt\",\"browser_download_url\":\"x\"},"
                        + "{\"name\":\"solid.apk\",\"browser_download_url\":\"" + host + "/apk\"}]}").getBytes();
            } else if (path.equals("/apk")) {
                body = "esto no es un apk".getBytes();
            } else if (path.startsWith("/steam/") && !path.startsWith("/steam/374320/")) {
                code = 404;
                body = new byte[0];
            } else if (path.startsWith("/steam/")) {
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                art(3).compress(Bitmap.CompressFormat.PNG, 100, png);
                body = png.toByteArray();
            } else if (path.startsWith("/img/")) {
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                art(Integer.parseInt(path.substring(5))).compress(Bitmap.CompressFormat.PNG, 100, png);
                body = png.toByteArray();
            } else if (!"Bearer buena".equals(auth)) {
                code = 401;
                body = "{\"success\":false,\"errors\":[\"Authentication Required\"]}".getBytes();
            } else if (path.startsWith("/search/autocomplete/")) {
                String q = path.substring(21);
                body = (q.equals("Lumines") ? "{\"success\":true,\"data\":[]}"
                        : "{\"success\":true,\"data\":[{\"id\":1,\"name\":\"" + q + " Deluxe\"},{\"id\":2,\"name\":\"" + q + "\"}]}").getBytes("UTF-8");
            } else {
                StringBuilder b = new StringBuilder("{\"success\":true,\"data\":[");
                int id = Integer.parseInt(path.substring(path.lastIndexOf('/') + 1));
                for (int k = 0; k < 9; k++) b.append(k > 0 ? "," : "").append("{\"id\":").append(k)
                        .append(",\"url\":\"" + host + "/img/9\",\"thumb\":\"" + host + "/img/" + (id * 100 + k) + "\"}");
                body = b.append("]}").toString().getBytes();
            }
            java.io.OutputStream o = x.getOutputStream();
            o.write(("HTTP/1.1 " + code + " X\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes());
            o.write(body);
            o.flush();
    }

    private void call(String name, Class<?> type, Object arg) throws Exception {
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod(name, type);
        m.setAccessible(true);
        m.invoke(act, arg);
    }

    @Test public void steamGridDb() throws Exception {
        ServerSocket s = server();
        try {
            launch();
            addRoot();
            try {
                Sgdb.search("mala", "Daxter");
                fail();
            } catch (Sgdb.ApiException e) {
                assertTrue(e.fatal);
            }
            assertEquals("el nombre exacto va primero", 2, Sgdb.search("buena", "Daxter").get(0).id());

            act.getSharedPreferences("solid", 0).edit().putString("sgdb", "buena").commit();
            call("downloadCovers", List.class, folder("psp").visible());
            for (int i = 0; i < 40 && (boolean) field("batchRunning"); i++) idle();
            for (Library.Game g : folder("psp").games) {
                assertEquals(g.title(), g.title().equals("Lumines"), g.cover == null);
                assertTrue(g.tried);
            }
            Library.Game g = game("psp", "Lumines");
            for (int i = 0; i < 9 && !((String) field("screen")).endsWith("/psp"); i++) press(KeyEvent.KEYCODE_BUTTON_R1);
            g.custom = "Lumines II";
            call("pickCover", Library.Game.class, g);
            idle();
            press(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT);
            shot("5_elegir_caratula");
            press(KeyEvent.KEYCODE_BUTTON_A);
            for (int i = 0; i < 10 && g.cover == null; i++) idle();
            assertNotNull(g.cover);
            assertNull(field("picking"));
            shot("6_con_caratulas");
        } finally {
            s.close();
        }
    }

    @Test @Config(qualifiers = "w496dp-h432dp-land-400dpi") public void pantallaInferior() throws Exception {
        launch();
        addRoot();
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN);
        shot("7_pantalla_inferior");
    }

    @Test public void peanutsNative() throws Exception {
        launch();
        addRoot();
        // Se acaba de construir un juego y se vuelve a Solid.
        file("switch/Pokémon Legends Z-A [0100F43008C44000].nutshell");
        file("switch/Hades II.nup");
        Storage.mtime++;
        act.onStop();
        act.onStart();
        idle();
        Library.Game z = game("switch", "Pokémon Legends Z-A"), n = game("switch", "Hades II");
        try {
            Launch.intent(act, z);
            fail();
        } catch (Launch.Failure e) {
            assertTrue(e.getMessage().contains("Peanuts Native"));
        }
        install("dev.nxnative.android.peanuts", "dev.nxnative.android.peanuts.Launch");
        folder("switch").emu = "Eden"; // No afecta a los construidos.
        Intent i = Launch.intent(act, z);
        assertEquals(Launch.PEANUTS, i.getComponent());
        assertEquals("/storage/emulated/0/ROMs/switch/Pokémon Legends Z-A [0100F43008C44000].nutshell",
                i.getStringExtra("game").replace(android.os.Environment.getExternalStorageDirectory().getPath(), "/storage/emulated/0"));
        assertEquals(Launch.PEANUTS, Launch.intent(act, n).getComponent());
        assertEquals("dev.eden.eden_emulator", Launch.intent(act, game("switch", "Hades")).getComponent().getPackageName());
        // Quien actualiza desde una versión que no los conocía los ve sin tocar nada.
        folder("switch").games.remove(z);
        result("save");
        act.getSharedPreferences("solid", 0).edit().remove("formats").commit();
        ctl.pause().stop().destroy();
        launch();
        idle();
        assertNotNull(game("switch", "Pokémon Legends Z-A"));
    }

    private List<Object> homeOrder() throws Exception {
        List<Object> l = new ArrayList<>();
        for (Shelf.Item i : ((Shelf) field("shelf")).railItems()) l.add(i.data);
        return l;
    }

    @Test public void ordenarCarpetas() throws Exception {
        launch();
        addRoot();
        call("go", "home");
        Shelf s = (Shelf) field("shelf");
        List<Object> before = homeOrder();
        assertTrue(before.size() > 5);
        // A mano: la primera, dos puestos a la derecha.
        call("startMove", Object.class, before.get(0));
        press(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_DPAD_RIGHT);
        shot("12_ordenar");
        press(KeyEvent.KEYCODE_BUTTON_A);
        assertEquals("home", field("screen"));
        assertEquals(false, field("moving"));
        List<Object> want = new ArrayList<>(before);
        want.add(2, want.remove(0));
        assertEquals(want, homeOrder());
        assertSame("sigue elegida", before.get(0), s.current().data);
        // L1/R1 siguen el mismo orden, y se conserva al reiniciar.
        call("go", "home");
        ctl.pause().stop().destroy();
        launch();
        List<String> ids = new ArrayList<>(), again = new ArrayList<>();
        for (Object o : want) ids.add(o instanceof Library.Folder f ? f.id : (String) o);
        call("go", "home");
        for (Object o : homeOrder()) again.add(o instanceof Library.Folder f ? f.id : (String) o);
        assertEquals(ids, again);
        press(KeyEvent.KEYCODE_BUTTON_R1);
        assertEquals(ids.get(0), field("screen"));
        // Una carpeta oculta que vuelve aparece en su sitio; una nueva, junto a su vecina de siempre.
        android.content.SharedPreferences p = act.getSharedPreferences("solid", 0);
        p.edit().putString("order", p.getString("order", "").replace(ids.get(1) + "\n", "")).commit();
        call("go", "home");
        assertEquals(ids.size(), homeOrder().size());
        java.lang.reflect.Method by = MainActivity.class.getDeclaredMethod("orderBy", java.util.Comparator.class);
        by.setAccessible(true);
        by.invoke(act, java.util.Comparator.comparing((Shelf.Item i) -> i.title).reversed());
        List<Shelf.Item> l = ((Shelf) field("shelf")).railItems();
        assertEquals("apps", l.get(l.size() - 1).data);
        for (int i = 1; i < l.size() - 1; i++) assertTrue(l.get(i - 1).title.compareTo(l.get(i).title) >= 0);
    }

    @Test public void bibliotecaGrande() throws Exception {
        for (int i = 0; i < 3000; i++) Storage.FILES.add(0, ROOT + "/gba/Juego " + i + " (Europe).gba");
        launch();
        call("rescan", List.class, List.of()); // sin carpetas no hace nada
        addRoot();
        for (int i = 0; i < 60 && folder("gba").games.size() < 3000; i++) idle();
        assertEquals(3000, folder("gba").games.size());
        long t = System.nanoTime();
        new Library(act);
        System.out.println("Carga de 3000 juegos: " + (System.nanoTime() - t) / 1_000_000 + " ms, "
                + new File(act.getFilesDir(), "library.bin").length() / 1024 + " KB");
        act.open(new Shelf.Item(Shelf.FOLDER, folder("gba"), "", "", null, 0));
        press(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP);
        Shelf s = (Shelf) field("shelf");
        assertEquals("sin más letras, al final", 2999, s.selected());
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertEquals("se acaba", 2999, s.selected());
        shot("8_final");
        press(KeyEvent.KEYCODE_BUTTON_L2);
        assertEquals("letra", 0, s.selected());
        for (int i = 0; i < 4; i++) shot("8_grande");
    }

    @Test public void actualizaciones() throws Exception {
        assertTrue(Updater.newer("1.10", "1.9") && Updater.newer("2.0", "1.9.9") && Updater.newer("1.1.1", "1.1"));
        assertFalse(Updater.newer("1.1", "1.1") || Updater.newer("1.0", "1.1") || Updater.newer("1.1.0", "1.1"));
        ServerSocket s = server();
        String real = Updater.api;
        try {
            launch();
            Updater.api = Sgdb.base + "latest";
            latest = Updater.current(act);
            assertNull("misma versión", Updater.check(act));
            latest = "99.0";
            Updater.Release r = Updater.check(act);
            assertEquals("99.0", r.version());
            assertTrue(r.url().endsWith("/apk"));
            try {
                Updater.download(act, r);
                fail("un APK corrupto no puede quedar listo para instalar");
            } catch (java.io.IOException expected) {
                assertNull(Updater.ready(act));
            }
            // Una comprobación fallida no rompe nada.
            Updater.api = Sgdb.base + "img/x";
            call("checkUpdate", boolean.class, true);
            idle();
        } finally {
            Updater.api = real;
            s.close();
        }
    }

    private static int launchedOn(ShadowActivity.IntentForResult i) {
        return i.options == null ? -1 : i.options.getInt("android.activity.launchDisplayId", -1);
    }

    private BottomActivity bottom;

    private Object bottomField(String n) throws Exception {
        java.lang.reflect.Field f = BottomActivity.class.getDeclaredField(n);
        f.setAccessible(true);
        return f.get(bottom);
    }

    private void tap(float x, float y) throws Exception {
        long t = android.os.SystemClock.uptimeMillis();
        for (int a : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
            android.view.MotionEvent e = android.view.MotionEvent.obtain(t, t + 20, a, x, y, 0);
            bottom.dispatchTouchEvent(e);
            e.recycle();
        }
        idle();
    }

    private void launchable(String pkg, String activity) throws Exception {
        android.content.IntentFilter f = new android.content.IntentFilter(Intent.ACTION_MAIN);
        f.addCategory(Intent.CATEGORY_LAUNCHER);
        Shadow.<ShadowPackageManager>extract(RuntimeEnvironment.getApplication().getPackageManager())
                .addIntentFilterForActivity(new ComponentName(pkg, activity), f);
    }

    @Test public void cerrarJuego() throws Exception {
        launchable("org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity");
        int id = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w496dp-h432dp-400dpi");
        List<String> cmds = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean[] alive = {true};
        Running.shell = c -> {
            cmds.add(c);
            if (c.startsWith("am ")) alive[0] = false;
            return c.startsWith("ps ") ? alive[0] ? "2\n" : "0\n" : "";
        };
        launch();
        addRoot();
        assertNull(Running.get(act));
        act.open(new Shelf.Item(Shelf.COVER, game("psp", "Patapon"), "", null, null, 0));
        idle();
        assertEquals("org.ppsspp.ppsspp", Running.get(act).pkg());
        assertEquals("Patapon", Running.get(act).name());

        // Vivo: no se olvida.
        Running.check(act, () -> fail("sigue abierto"));
        Thread.sleep(200);
        idle();
        assertNotNull(Running.get(act));

        ActivityController<BottomActivity> c = Robolectric.buildActivity(BottomActivity.class, new Intent(),
                android.app.ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle());
        bottom = c.get();
        c.setup();
        tap(200, 300);
        idle();
        shot(bottom, "11_cerrar_abajo");
        bottom.menu();
        Dialog ask = ShadowDialog.getLatestDialog();
        assertTrue(ask instanceof Sheet && ask.isShowing());
        assertFalse("sin confirmar no cierra", cmds.stream().anyMatch(x -> x.startsWith("am ")));
        ask.dismiss();

        Boolean[] done = {null};
        Running.close(act, Running.get(act), ok -> done[0] = ok);
        for (int i = 0; i < 50 && done[0] == null; i++) {
            Thread.sleep(50);
            idle();
        }
        assertEquals(true, done[0]);
        assertTrue(cmds.contains("am force-stop org.ppsspp.ppsspp"));
        assertNull(Running.get(act));

        // Nada que no sea un paquete llega a la orden.
        Running.set(act, "a.b; reboot", "x");
        assertNull(Running.get(act));
    }

    @Test public void segundaPantalla() throws Exception {
        launchable("org.ppsspp.ppsspp", "org.ppsspp.ppsspp.PpssppActivity");
        launchable("com.retroarch.aarch64", "com.retroarch.browser.retroactivity.RetroActivityFuture");
        launch();
        assertNull(Launch.bottom(act));
        int id = org.robolectric.shadows.ShadowDisplayManager.addDisplay("w496dp-h432dp-400dpi");
        assertEquals(id, Launch.bottom(act).getDisplayId());
        addRoot();
        ShadowActivity top = Shadow.extract(act);

        // Al abrir Solid se abre la de abajo, en su pantalla.
        BottomActivity.showMenu(act, () -> true);
        idle();
        ShadowActivity.IntentForResult i = top.getNextStartedActivityForResult();
        assertEquals(BottomActivity.class.getName(), i.intent.getComponent().getClassName());
        assertEquals(id, launchedOn(i));

        ActivityController<BottomActivity> c = Robolectric.buildActivity(BottomActivity.class, new Intent(),
                android.app.ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle());
        bottom = c.get();
        c.setup();
        idle();
        assertFalse("no se cierra sola", bottom.isFinishing());
        assertNotNull(bottomField("shelf"));
        ShadowActivity low = Shadow.extract(bottom);

        // Ya está viva: no se abre otra.
        BottomActivity.showMenu(act, () -> true);
        idle();
        assertNull(top.getNextStartedActivityForResult());

        // Sin juego: pregunta la pantalla y respeta la elección.
        shot(bottom, "9_apps_abajo");
        Shelf.Item app = ((Shelf) bottomField("shelf")).current();
        assertNotNull(app);
        for (int row = 0; row < 2; row++) {
            bottom.open(app);
            Dialog ask = ShadowDialog.getLatestDialog();
            assertTrue(ask instanceof ScreenPicker && ask.isShowing());
            idle();
            if (row == 0) shot(ask, "10_pantalla_abajo");
            for (int k : row == 0 ? new int[]{KeyEvent.KEYCODE_BUTTON_A} : new int[]{KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BUTTON_A})
                for (int a : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) ask.dispatchKeyEvent(new KeyEvent(a, k));
            assertFalse(ask.isShowing());
            idle();
            assertEquals(row == 0 ? 0 : id, launchedOn(low.getNextStartedActivityForResult()));
            // Un emulador arriba también es jugar; abajo, no.
            assertEquals(row == 1, bottomField("shelf") != null);
            assertNull(low.getNextStartedActivityForResult());
            BottomActivity.showMenu(act, () -> true); // Se vuelve a Solid.
            idle();
        }

        // Juego arriba: negro. Un toque enseña el menú sin abrir nada; el siguiente abre abajo sin preguntar.
        act.open(new Shelf.Item(Shelf.COVER, game("psp", "Patapon"), "", null, null, 0));
        idle();
        assertEquals("org.ppsspp.ppsspp", top.getNextStartedActivityForResult().intent.getComponent().getPackageName());
        assertNull("abajo, negro", bottomField("shelf"));
        assertNull(bottomField("covers"));
        // Reiniciada por falta de RAM con el juego abierto: vuelve en negro.
        c = Robolectric.buildActivity(BottomActivity.class, new Intent(),
                android.app.ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle());
        bottom = c.get();
        c.setup();
        idle();
        assertNull(bottomField("shelf"));
        low = Shadow.extract(bottom);
        tap(200, 300);
        assertNotNull(bottomField("shelf"));
        assertNull(low.getNextStartedActivityForResult());
        bottom.open(((Shelf) bottomField("shelf")).current());
        assertEquals(id, launchedOn(low.getNextStartedActivityForResult()));

        // Sin tocarla, vuelve a negro.
        Shadow.<ShadowLooper>extract(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(16));
        assertNull(bottomField("shelf"));

        // Se vuelve a Solid: menú otra vez.
        BottomActivity.showMenu(act, () -> true);
        idle();
        assertNotNull(bottomField("shelf"));

        // Sin foco no roba el mando; si el sistema se lo da, lo acepta.
        int flag = android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        bottom.onTopResumedActivityChanged(false);
        assertTrue((bottom.getWindow().getAttributes().flags & flag) != 0);
        bottom.onTopResumedActivityChanged(true);
        assertEquals(0, bottom.getWindow().getAttributes().flags & flag);

        // Un juego que se abre abajo no la pone en negro.
        folder("psp").display = Launch.BOTTOM;
        while (top.getNextStartedActivityForResult() != null) { }
        act.open(new Shelf.Item(Shelf.COVER, game("psp", "Patapon"), "", null, null, 0));
        idle();
        assertEquals(id, launchedOn(top.getNextStartedActivityForResult()));
        assertNotNull(bottomField("shelf"));

        BottomActivity.setEnabled(act, false);
        idle();
        assertTrue(bottom.isFinishing());
        assertFalse(BottomActivity.enabled(act));
    }

    private void shot(Dialog d, String name) throws Exception {
        android.view.View v = d.getWindow().getDecorView();
        Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        save(b, name);
    }

    @Test public void selectorDePantallaTactil() throws Exception {
        launch();
        int[] got = {0};
        ScreenPicker p = new ScreenPicker(act, new Apps.App("org.ppsspp.ppsspp/org.ppsspp.ppsspp.PpssppActivity", "PPSSPP",
                "org.ppsspp.ppsspp", true), n -> got[0] = n);
        p.show();
        idle();
        shot(p, "11_pantalla");
        android.view.View v = p.getWindow().getDecorView();
        for (int a : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP})
            v.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, a, v.getWidth() * .62f, v.getHeight() * .55f, 0));
        assertEquals(Launch.BOTTOM, got[0]);
        assertFalse(p.isShowing());
    }

    @Test public void carpetaPcDeGameNative() throws Exception {
        ServerSocket server = server();
        try {
            launch();
            addRoot();
            assertFalse("sin GameNative no hay carpeta PC", call("showPc"));
            install("app.gamenative", "app.gamenative.MainActivity");
            assertTrue(call("showPc"));
            call("go", "pcgames");
            shot("12_pc_vacia");
            act.open(((Shelf) field("shelf")).current());
            idle();
            shot(ShadowDialog.getLatestDialog(), "13_pc_conectar");
            ShadowDialog.getLatestDialog().dismiss();

            // GameNative exporta; da igual a qué carpeta de PC.
            file("windows/DARK SOULS™ III.steam");
            file("windows/Hades_ II.epic");
            file("pc/Portal.steam");
            file("pc/Doom.exe");
            Storage.mtime++;
            act.onStop();
            act.onStart();
            idle();
            @SuppressWarnings("unchecked") List<Library.Game> l = (List<Library.Game>) result("pcGames");
            assertEquals(List.of("DARK SOULS III", "Hades II", "Portal"), l.stream().map(Library.Game::title).collect(Collectors.toList()));
            assertEquals(1, folder("pc").own().size());
            for (int i = 0; i < 60 && l.get(2).cover == null; i++) idle();
            assertNotNull("carátula de Steam sin clave", l.get(0).cover);
            assertNull(l.get(1).cover);
            shot("14_pc");

            Intent i = Launch.intent(act, l.get(0));
            assertEquals("app.gamenative.LAUNCH_GAME", i.getAction());
            assertEquals(new ComponentName("app.gamenative", "app.gamenative.MainActivity"), i.getComponent());
            assertEquals(374320, i.getIntExtra("app_id", 0));
            assertEquals("STEAM", i.getStringExtra("game_source"));
            i = Launch.intent(act, l.get(1));
            assertEquals(77, i.getIntExtra("app_id", 0));
            assertEquals("EPIC", i.getStringExtra("game_source"));
        } finally {
            server.close();
        }
    }

    private Object result(String name) throws Exception {
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod(name);
        m.setAccessible(true);
        return m.invoke(act);
    }

    private boolean call(String name) throws Exception { return (Boolean) result(name); }

    private void call(String name, String screen) throws Exception {
        java.lang.reflect.Method m = MainActivity.class.getDeclaredMethod(name, String.class, int.class);
        m.setAccessible(true);
        m.invoke(act, screen, 0);
        idle();
    }

    @Test public void ilustraciones() throws Exception {
        launch();
        List<String> ids = new ArrayList<>(List.of("pcgames", "fav", "apps", "add", "android", "switch", "n3ds", "nds", "gb", "gbc",
                "gba", "psp", "psvita", "wiiu", "wii", "gc", "n64", "nes", "snes", "psx", "ps2", "ps4", "dreamcast", "saturn",
                "megadrive", "gamegear", "arcade", "neogeo", "xbox", "xbox360", "dos", "c64", "pico8"));
        int cols = 7, w = 330, h = w * Art.H / Art.W;
        Bitmap b = Bitmap.createBitmap(cols * (w + 30), (ids.size() + cols - 1) / cols * (h + 30), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(android.graphics.Color.BLACK);
        for (int i = 0; i < ids.size(); i++) {
            c.save();
            c.translate(i % cols * (w + 30) + 15, i / cols * (h + 30) + 15);
            Art.draw(c, ids.get(i), w);
            c.restore();
        }
        save(b, "15_ilustraciones");
        // Todos los sistemas del catálogo tienen la suya.
        for (String id : Catalog.get(act).systems.keySet()) Art.draw(new Canvas(Bitmap.createBitmap(110, 76, Bitmap.Config.ARGB_8888)), id, 110);
    }
}
