package com.solid.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Pantalla inferior: el menú de aplicaciones, o negro mientras se juega arriba (en OLED, píxeles apagados).
 *
 * Vive en su propio proceso para que el de la pantalla principal pueda cerrarse entero al jugar. Solo acepta el
 * foco cuando el sistema se lo da: así, tocar aquí no le quita el mando ni pausa el juego de arriba.
 */
public final class BottomActivity extends Activity implements Shelf.Host {
    private static final String ACTION = "com.solid.launcher.BOTTOM", DO = "do";
    private static final String GAME = "game", MENU = "menu", CLOSE = "close";
    /** Con un juego arriba, el menú vuelve a negro tras este tiempo sin tocarlo. */
    private static final long IDLE = 15_000;

    private static BottomActivity live;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable sleep = this::sleep;
    private Covers covers;
    /** null mientras está en negro. */
    private Shelf shelf;
    private Dialog sheet;
    private boolean game, focused, visible, swallow;
    private int load;

    private final BroadcastReceiver orders = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (isOrderedBroadcast()) setResultCode(RESULT_OK); // "Estoy viva"
            switch (String.valueOf(i.getStringExtra(DO))) {
                case GAME -> {
                    playing(true);
                    sleep();
                }
                case MENU -> {
                    if (!game && shelf != null) {
                        action();
                        return;
                    }
                    playing(false);
                    main.removeCallbacks(sleep);
                    if (visible) wake();
                }
                case CLOSE -> finishAndRemoveTask();
            }
        }
    };

    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (shelf != null && visible) loadApps();
        }
    };

    // ---- Órdenes desde la pantalla principal (otro proceso) ----

    private static Intent order(Context c, String what) {
        return new Intent(ACTION).setPackage(c.getPackageName()).putExtra(DO, what).addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
    }

    /** Se abre un juego arriba: abajo, negro. */
    static void gameStarted(Context c) {
        c.sendBroadcast(order(c, GAME));
    }

    static boolean enabled(Context c) {
        return c.getPackageManager().getComponentEnabledSetting(new ComponentName(c, BottomActivity.class))
                != PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    static void setEnabled(Activity a, boolean on) {
        if (!on) a.sendBroadcast(order(a, CLOSE));
        a.getPackageManager().setComponentEnabledSetting(new ComponentName(a, BottomActivity.class),
                on ? PackageManager.COMPONENT_ENABLED_STATE_DEFAULT : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
        if (on) showMenu(a, () -> true);
    }

    /** Muestra el menú abajo; si no estaba abierta, la abre y devuelve el foco a la pantalla principal. */
    static void showMenu(Activity a, java.util.function.BooleanSupplier stillVisible) {
        if (Launch.bottom(a) == null || !enabled(a)) return;
        a.sendOrderedBroadcast(order(a, MENU), null, new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (getResultCode() == RESULT_OK || !stillVisible.getAsBoolean()) return;
                Intent open = new Intent(a, BottomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                if (!Apps.start(a, open, Launch.BOTTOM)) return;
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (!stillVisible.getAsBoolean()) return;
                    for (ActivityManager.AppTask t : a.getSystemService(ActivityManager.class).getAppTasks())
                        if (t.getTaskInfo() != null && t.getTaskInfo().taskId == a.getTaskId()) t.moveToFront();
                }, 500);
            }
        }, null, RESULT_CANCELED, null, null);
    }

    // ---- Ciclo de vida ----

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // El sistema puede abrirla por su cuenta si Solid es el launcher principal: nunca dos a la vez.
        if (live != null && live != this) live.finishAndRemoveTask();
        live = this;
        if (getDisplay() != null && getDisplay().getDisplayId() == Display.DEFAULT_DISPLAY) {
            finishAndRemoveTask(); // Sin segunda pantalla no pinta nada.
            return;
        }
        // Guardado en disco: si Android la reinicia por falta de RAM, tiene que volver en negro, no con el menú.
        game = playing(this);
        focusable(false);
        Sheet.immersive(getWindow());
        IntentFilter f = new IntentFilter(ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(orders, f, RECEIVER_NOT_EXPORTED);
        else registerReceiver(orders, f);
        IntentFilter p = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        p.addAction(Intent.ACTION_PACKAGE_REMOVED);
        p.addDataScheme("package");
        registerReceiver(packages, p);
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        // También al cerrar una app de esta pantalla: si se sigue jugando arriba, vuelve a negro.
        if (game) sleep();
        else wake();
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().getDecorView().post(this::claimKeyboard); // después de que la ventana exista
    }

    /**
     * La Thor dibuja el teclado sobre una ventana concreta de esta pantalla, y si se recrea sigue apuntando a la antigua:
     * el teclado consta como abierto pero no se ve. Lo corrige al cambiar "second_create", que el sistema intenta
     * escribir en nombre del launcher, pero solo se lo permite a los de fábrica. Basta con avisar del cambio.
     */
    private void claimKeyboard() {
        try {
            getContentResolver().notifyChange(Settings.System.getUriFor("second_create"), null);
        } catch (RuntimeException e) {
            Log.w("Solid", "No se pudo reclamar el teclado", e);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        sleep(); // Tapada por otra app: nada de esto hace falta en memoria.
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (live == this) live = null;
        main.removeCallbacks(sleep);
        for (BroadcastReceiver r : new BroadcastReceiver[]{orders, packages}) {
            try {
                unregisterReceiver(r);
            } catch (IllegalArgumentException ignored) {
                // No llegó a registrarse.
            }
        }
    }

    static boolean playing(Context c) {
        return c.getSharedPreferences("bottom", MODE_PRIVATE).getBoolean(GAME, false);
    }

    private void playing(boolean on) {
        game = on;
        getSharedPreferences("bottom", MODE_PRIVATE).edit().putBoolean(GAME, on).apply();
    }

    @Override
    public void onTopResumedActivityChanged(boolean top) {
        focusable(top);
    }

    /**
     * Sin foco sigue recibiendo toques, pero el mando va a la otra pantalla. ALT_FOCUSABLE_IM es imprescindible: la Thor
     * muestra aquí el teclado de las apps de arriba, y solo lo pinta si la ventana de debajo lo admite. Con
     * NOT_FOCUSABLE a secas, Android lo da por abierto pero no se ve.
     */
    private static final int NO_FOCUS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;

    private void focusable(boolean on) {
        focused = on;
        if (on) getWindow().clearFlags(NO_FOCUS);
        else getWindow().addFlags(NO_FOCUS);
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        if (focus) Sheet.immersive(getWindow());
    }

    // ---- Negro / menú ----

    private void sleep() {
        main.removeCallbacks(sleep);
        load++;
        if (sheet != null) sheet.dismiss();
        sheet = null;
        if (covers != null) covers.clear();
        covers = null;
        shelf = null;
        View black = new View(this);
        black.setBackgroundColor(Color.BLACK);
        setContentView(black);
    }

    private void wake() {
        Sheet.swap = getSharedPreferences("solid", MODE_PRIVATE).getBoolean("swap", false);
        if (shelf == null) {
            covers = new Covers(this, () -> {
                if (shelf != null) shelf.invalidate();
            });
            shelf = new Shelf(this, covers, this);
            shelf.hideMenu();
            shelf.show("Aplicaciones", "", true, new ArrayList<>(), "Cargando…", 0);
            setContentView(shelf);
            shelf.requestFocus();
        }
        loadApps();
        action();
        Running.check(this, this::action);
        touched();
    }

    /** "Cerrar juego", solo si hay alguno abierto. */
    private void action() {
        if (shelf != null) shelf.setAction(Running.get(this) != null ? "✕  Cerrar juego" : null);
    }

    private void loadApps() {
        int id = ++load;
        new Thread(() -> {
            List<Apps.App> l = Apps.load(this);
            Catalog.release();
            main.post(() -> {
                if (id == load && shelf != null)
                    shelf.show("Aplicaciones", String.valueOf(l.size()), true, Apps.section(l), "", shelf.selected(),
                            "A", "Abrir", "Y", "Opciones", "L2 R2", "Letra");
            });
        }, "apps").start();
    }

    private void touched() {
        main.removeCallbacks(sleep);
        if (game) main.postDelayed(sleep, IDLE);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            swallow = shelf == null;
            // El toque que enciende la pantalla no debe abrir nada.
            if (swallow) wake();
        }
        touched();
        return swallow || super.dispatchTouchEvent(e);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = Sheet.key(e.getKeyCode());
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down && shelf != null) shelf.move(k);
            }
            case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!down && !e.isCanceled() && shelf != null && shelf.current() != null) open(shelf.current());
            }
            case KeyEvent.KEYCODE_BUTTON_Y -> {
                if (down && e.getRepeatCount() == 0 && shelf != null && shelf.current() != null) options(shelf.current());
            }
            case KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2 -> {
                if (down && shelf != null) shelf.letter(k == KeyEvent.KEYCODE_BUTTON_R2 ? 1 : -1);
            }
            case KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_START -> { }
            default -> {
                return super.dispatchKeyEvent(e);
            }
        }
        touched();
        return true;
    }

    // ---- Abrir ----

    @Override
    public void open(Shelf.Item i) {
        Apps.App a = (Apps.App) i.data;
        // Con un juego arriba, lo normal es querer la app aquí; la otra opción sigue en la pulsación larga.
        if (game) launch(a, Launch.BOTTOM);
        else show(new ScreenPicker(this, a, d -> launch(a, d)));
    }

    @Override
    public void options(Shelf.Item i) {
        Apps.App a = (Apps.App) i.data;
        show(new Sheet(this, a.label())
                .row("Abrir en la pantalla superior", null, () -> launch(a, Launch.TOP))
                .row("Abrir en la pantalla inferior", null, () -> launch(a, Launch.BOTTOM))
                .row("Información de la app", null, () -> Apps.start(this, Apps.info(a), Launch.BOTTOM))
                .row("Desinstalar", null, () -> Apps.start(this, Apps.uninstall(a), Launch.BOTTOM)));
    }

    private void show(Dialog s) {
        sheet = s;
        if (!focused) s.getWindow().addFlags(NO_FOCUS);
        s.show();
    }

    private void launch(Apps.App a, int display) {
        boolean play = display == Launch.TOP && a.game();
        if (play) Launch.freeRam(this, a.pkg());
        if (Apps.start(this, Apps.intent(a), display) && play) {
            Running.set(this, a.pkg(), a.label());
            playing(true);
            sleep();
        }
    }

    @Override
    public void menu() {
        Running.Open o = Running.get(this);
        if (o == null) return;
        show(Sheet.closing(this, o, () -> Running.close(this, o, ok -> {
            if (!ok) {
                Apps.forceStop(this, o.pkg(), Launch.BOTTOM);
                return;
            }
            Apps.toast(this, o.name() + " cerrado");
            playing(false);
            if (visible) wake();
            Apps.start(this, new Intent(this, MainActivity.class), Launch.TOP);
        })));
    }

    @Override
    public void back() {}
}
