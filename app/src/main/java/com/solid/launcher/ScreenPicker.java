package com.solid.launcher;

import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;

import java.util.function.IntConsumer;

/** "¿En qué pantalla?": dos tarjetas con la consola dibujada y la app en la pantalla correspondiente. */
final class ScreenPicker extends Dialog {
    private static final int ACCENT = 0xFF6E7BFF;

    private final Apps.App app;
    private final IntConsumer open;
    private final View cards;
    private int sel;

    /** open recibe Launch.TOP o Launch.BOTTOM. */
    ScreenPicker(Context c, Apps.App app, IntConsumer open) {
        super(c, R.style.Sheet);
        this.app = app;
        this.open = open;
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0xE6000000));
        cards = new Cards(c);
        setContentView(cards);
        w.setLayout(-1, -1);
        Sheet.immersive(w);
    }

    void choose(int i) {
        dismiss();
        open.accept(i == 0 ? Launch.TOP : Launch.BOTTOM);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (Sheet.key(e.getKeyCode())) {
            case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> {
                if (down) select(0);
            }
            case KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (down) select(1);
            }
            case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!down && !e.isCanceled()) choose(sel);
            }
            case KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> {
                if (!down && !e.isCanceled()) cancel();
            }
            default -> {
                return super.dispatchKeyEvent(e);
            }
        }
        return true;
    }

    private void select(int i) {
        sel = i;
        cards.invalidate();
    }

    private final class Cards extends View {
        private final float dp = getResources().getDisplayMetrics().density;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final Typeface bold = Typeface.create(Typeface.SANS_SERIF, 600, false);
        private Drawable icon;
        /** Lado de las tarjetas y esquina de la primera. */
        private float side, left, top, gap;

        Cards(Context c) {
            super(c);
            line.setStyle(Paint.Style.STROKE);
            text.setTextAlign(Paint.Align.CENTER);
            setContentDescription("Abrir " + app.label() + ": pantalla superior o pantalla inferior");
            try {
                icon = c.getPackageManager().getActivityIcon(ComponentName.unflattenFromString(app.id()));
            } catch (PackageManager.NameNotFoundException e) {
                // Sin icono, la pantalla elegida se ve igual de bien.
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            gap = 24 * dp;
            side = Math.min(210 * dp, Math.min((w - 3 * gap) / 2, h - 130 * dp));
            left = (w - 2 * side - gap) / 2;
            top = (h - side) / 2 + 22 * dp;
        }

        @Override
        protected void onDraw(Canvas c) {
            text.setTypeface(bold);
            text.setTextSize(20 * dp);
            text.setColor(Color.WHITE);
            CharSequence t = TextUtils.ellipsize("¿Dónde abrir " + app.label() + "?", text, getWidth() - 2 * gap, TextUtils.TruncateAt.END);
            c.drawText(t, 0, t.length(), getWidth() / 2f, top - 30 * dp, text);
            for (int i = 0; i < 2; i++) card(c, i, left + i * (side + gap), i == sel);
        }

        private void card(Canvas c, int i, float x, boolean on) {
            float r = 26 * dp, s = side;
            fill.setShader(new LinearGradient(x, top, x + s * .4f, top + s, on ? 0xFF262A4E : 0xFF17171B,
                    on ? 0xFF0D0E1A : 0xFF0B0B0D, Shader.TileMode.CLAMP));
            c.drawRoundRect(x, top, x + s, top + s, r, r, fill);
            line.setColor(on ? Color.WHITE : 0xFF2C2C33);
            line.setStrokeWidth((on ? 2.5f : 1) * dp);
            c.drawRoundRect(x, top, x + s, top + s, r, r, line);

            // La consola abierta: arriba 16:9, abajo casi cuadrada.
            float w = s * .52f, h = w * 9 / 16, w2 = s * .36f, h2 = w2 * .87f, cx = x + s / 2, y = top + s * .13f;
            screen(c, cx - w / 2, y, w, h, i == 0);
            screen(c, cx - w2 / 2, y + h + s * .035f, w2, h2, i == 1);

            text.setTextSize(15 * dp);
            text.setColor(on ? Color.WHITE : 0xFF8B8B95);
            c.drawText(i == 0 ? "Pantalla superior" : "Pantalla inferior", cx, top + s * .9f, text);
        }

        private void screen(Canvas c, float x, float y, float w, float h, boolean lit) {
            float r = 6 * dp;
            fill.setShader(lit ? new LinearGradient(x, y, x + w, y + h, 0xFF9AA4FF, ACCENT, Shader.TileMode.CLAMP) : null);
            fill.setColor(lit ? Color.BLACK : 0xFF050506);
            c.drawRoundRect(x, y, x + w, y + h, r, r, fill);
            line.setColor(lit ? 0x80FFFFFF : 0xFF3A3A43);
            line.setStrokeWidth(1.5f * dp);
            c.drawRoundRect(x, y, x + w, y + h, r, r, line);
            if (!lit || icon == null) return;
            float k = h * .62f;
            icon.setBounds((int) (x + (w - k) / 2), (int) (y + (h - k) / 2), (int) (x + (w + k) / 2), (int) (y + (h + k) / 2));
            icon.draw(c);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a != MotionEvent.ACTION_DOWN && a != MotionEvent.ACTION_UP) return true;
            int hit = -1;
            for (int i = 0; i < 2; i++) {
                float x = left + i * (side + gap);
                if (e.getX() >= x && e.getX() < x + side && e.getY() >= top && e.getY() < top + side) hit = i;
            }
            if (a == MotionEvent.ACTION_DOWN) {
                if (hit >= 0) select(hit);
            } else if (hit < 0) cancel();
            else if (hit == sel) choose(hit);
            return true;
        }
    }
}
