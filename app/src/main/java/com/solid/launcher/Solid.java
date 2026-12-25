package com.solid.launcher;

import android.app.ActivityManager;
import android.app.Application;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.SystemClock;

import java.util.List;

/**
 * Freno para la pantalla inferior. Cuando un juego agota la RAM, Android cierra su proceso y lo vuelve a crear al
 * momento, una y otra vez (se han visto 146 en un minuto). Si acaba de pasar, espera aquí, antes de crear ventana y
 * gráficos: cada reinicio cuesta casi nada, y esa pantalla está en negro igualmente.
 */
public final class Solid extends Application {
    private static final long RECENT = 15_000, WAIT = 3_000;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        if (getProcessName().endsWith(":bottom") && BottomActivity.playing(base) && justKilled(base)) SystemClock.sleep(WAIT);
    }

    static boolean justKilled(Context c) {
        List<ApplicationExitInfo> l = c.getSystemService(ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 4);
        for (ApplicationExitInfo i : l) {
            if (!i.getProcessName().endsWith(":bottom")) continue;
            long ago = System.currentTimeMillis() - i.getTimestamp();
            return ago >= 0 && ago < RECENT && (i.getReason() == ApplicationExitInfo.REASON_LOW_MEMORY
                    || i.getReason() == ApplicationExitInfo.REASON_SIGNALED);
        }
        return false;
    }
}
