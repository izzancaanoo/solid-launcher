package com.solid.launcher;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.KeyEvent;

import com.solid.launcher.Shelf.Item;

import java.util.List;

/**
 * Inicio al estilo de una consola: un carrusel con la tarjeta elegida en grande y, debajo, sus juegos.
 * Dibuja sobre {@link Shelf} y, como ella, solo pide frames mientras algo se mueve.
 */
final class Rail {
    private static final long FADE = 280;

    private final Shelf v;
    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<Item> tiles;
    /** Posición elegida; en modo circular crece sin límite y se reduce con {@link #index}. */
    private int sel;
    /** Posición animada: persigue a sel. */
    private float pos;
    /** Juego elegido en la fila de abajo, o -1 si el foco está en el carrusel. */
    private int game = -1;
    private float rowScroll, focus;
    private boolean dragging, dragRow;
    private long frame;

    private String back, oldBack;
    private long backAt;

    // Medidas
    private float w, h, big, small, gap, railY, textY, rowY, coverW, coverH, rowGap;

    Rail(Shelf v, float dp, List<Item> tiles, int selected) {
        this.v = v;
        this.dp = dp;
        this.tiles = tiles;
        line.setStyle(Paint.Style.STROKE);
        sel = Math.max(0, Math.min(selected, tiles.size() - 1));
        pos = sel;
    }

    /** Contenido nuevo (un escaneo, una carátula) sin perder el sitio. */
    void update(List<Item> l) {
        Object was = tile().data;
        int i = index(sel);
        for (int k = 0; k < l.size(); k++) if (l.get(k).data.equals(was)) i = k;
        tiles = l;
        sel = Math.min(i, l.size() - 1);
        pos = sel;
        List<Item> row = tile().row;
        if (game >= row.size()) game = row.size() - 1;
    }

    void layout(float width, float height) {
        w = width;
        h = height;
        float top = 60 * dp, room = h - top - 30 * dp;
        big = Math.min(176 * dp, room * .455f);
        small = big * .62f;
        gap = 16 * dp;
        railY = top + 10 * dp + big / 2;
        textY = railY + big / 2 + 34 * dp;
        rowY = textY + 38 * dp;
        coverH = Math.max(60 * dp, h - rowY - 48 * dp);
        coverW = coverH * 2 / 3;
        rowGap = 12 * dp;
        rowScroll = rowTarget();
    }

    // ---- Selección ----

    private boolean loop() {
        return tiles.size() >= 8;
    }

    private int index(int k) {
        return Math.floorMod(k, tiles.size());
    }

    private Item tile() {
        return tiles.get(index(sel));
    }

    int selected() {
        return index(sel);
    }

    Item current() {
        return game >= 0 ? tile().row.get(game) : tile();
    }

    private void select(int k) {
        if (!loop()) k = Math.max(0, Math.min(k, tiles.size() - 1));
        if (k != sel) {
            sel = k;
            game = -1;
            rowScroll = 0;
        }
        v.postInvalidateOnAnimation();
    }

    void move(int key) {
        int n = tile().row.size();
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (game < 0) select(sel - 1);
                else if (game > 0) game--;
            }
            case KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (game < 0) select(sel + 1);
                else if (game < n - 1) game++;
            }
            case KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (game < 0 && n > 0) game = 0;
            }
            case KeyEvent.KEYCODE_DPAD_UP -> game = -1;
        }
        v.postInvalidateOnAnimation();
    }

    // ---- Táctil ----

    void down(float y) {
        dragRow = y > rowY - 12 * dp;
    }

    void drag(float dx) {
        if (dragRow) rowScroll = Math.max(0, Math.min(rowScroll + dx, rowMax()));
        else {
            pos += dx / (small + gap);
            if (!loop()) pos = Math.max(-.3f, Math.min(pos, tiles.size() - .7f));
        }
        dragging = true;
        v.invalidate();
    }

    void fling(float vx) {
        if (dragRow) rowScroll = Math.max(0, Math.min(rowScroll - vx * .18f, rowMax()));
        else {
            dragging = false;
            select(Math.round(pos - vx * .16f / (small + gap)));
        }
    }

    /** Se levanta el dedo: encaja en la tarjeta más cercana. */
    void release() {
        if (dragging && !dragRow) select(Math.round(pos));
        dragging = false;
        v.invalidate();
    }

    /** Lo que hay bajo el dedo: una tarjeta lateral solo se elige; la central y los juegos se devuelven. */
    Item hit(float x, float y) {
        if (y > rowY - 8 * dp) {
            List<Item> row = tile().row;
            int i = (int) Math.floor((x - rowX()) / (coverW + rowGap));
            if (i < 0 || i >= row.size() || y > rowY + coverH + 8 * dp) return null;
            game = i;
            return row.get(i);
        }
        for (int k = sel - 5; k <= sel + 5; k++) {
            if (!loop() && (k < 0 || k >= tiles.size())) continue;
            float s = size(k - pos) / 2;
            if (Math.abs(x - center(k - pos)) > s || Math.abs(y - railY) > s) continue;
            game = -1;
            if (k == sel) return tile();
            select(k);
            return null;
        }
        return null;
    }

    // ---- Geometría ----

    private float size(float d) {
        return small + (big - small) * Math.max(0, 1 - Math.abs(d));
    }

    private float center(float d) {
        float a = Math.abs(d);
        return w / 2 + Math.signum(d) * (a * (small + gap) + (big - small) / 2 * Math.min(a, 1));
    }

    private float rowWidth() {
        int n = tile().row.size();
        return n * coverW + Math.max(0, n - 1) * rowGap;
    }

    private float rowMax() {
        return Math.max(0, rowWidth() - (w - 56 * dp));
    }

    private float rowX() {
        return rowMax() == 0 ? (w - rowWidth()) / 2 : 28 * dp - rowScroll;
    }

    private float rowTarget() {
        if (game < 0) return rowScroll;
        return Math.max(0, Math.min(game * (coverW + rowGap) + coverW / 2 - (w - 56 * dp) / 2, rowMax()));
    }

    // ---- Dibujo ----

    /** Un paso hacia el destino. */
    private static float ease(float from, float to, float dt, float eps) {
        return Math.abs(to - from) < eps ? to : from + (to - from) * (1 - (float) Math.exp(-dt / 75));
    }

    void draw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(48, Math.max(8, now - frame));
        frame = now;
        if (!dragging) pos = ease(pos, sel, dt, .002f);
        float rowTo = game >= 0 && !dragging ? rowTarget() : rowScroll;
        rowScroll = ease(rowScroll, rowTo, dt, .5f);
        float focusTo = game >= 0 ? 1 : 0;
        focus = ease(focus, focusTo, dt, .01f);
        if (!dragging && pos != sel || rowScroll != rowTo || focus != focusTo) v.postInvalidateOnAnimation();

        backdrop(c, now);
        // De fuera a dentro, para que la central quede encima.
        int near = Math.round(pos);
        for (int a = 5; a >= 0; a--)
            for (int s = -1; s <= (a == 0 ? -1 : 1); s += 2) {
                int k = near + s * a;
                if (!loop() && (k < 0 || k >= tiles.size())) continue;
                float d = k - pos, x = center(d), z = size(d);
                if (x + z / 2 > 0 && x - z / 2 < w) tile(c, tiles.get(index(k)), x, z, Math.max(0, 1 - Math.abs(d)));
            }

        // El texto y los juegos se desvanecen a medio camino entre dos tarjetas.
        float off = pos - near, alpha = Math.max(0, 1 - 2.4f * Math.abs(off));
        if (alpha <= .02f) return;
        Item t = tiles.get(index(near));
        boolean moving = alpha < 1;
        if (moving) c.saveLayerAlpha(0, textY - 30 * dp, w, h, (int) (alpha * 255));
        c.save();
        c.translate(-off * 90 * dp, 0);
        Item show = game >= 0 && game < t.row.size() ? t.row.get(game) : t;
        v.style(v.bold, 25, Color.WHITE);
        v.text.setTextAlign(Paint.Align.CENTER);
        CharSequence name = TextUtils.ellipsize(show.title, v.text, w - 80 * dp, TextUtils.TruncateAt.END);
        c.drawText(name, 0, name.length(), w / 2, textY, v.text);
        v.style(v.regular, 13, Shelf.GRAY);
        v.text.setTextAlign(Paint.Align.CENTER);
        if (show.sub != null) c.drawText(show.sub, w / 2, textY + 19 * dp, v.text);
        row(c, t.row);
        c.restore();
        if (moving) c.restore();
    }

    private void tile(Canvas c, Item it, float x, float z, float f) {
        float l = x - z / 2, t = railY - z / 2, r = z * .15f;
        boolean icon = it.img != null && it.img.startsWith("app:"), art = it.img != null && it.img.startsWith("art:");
        int lit = 0xFF000000 | it.color;
        fill.setColor(Color.BLACK);
        fill.setShader(new LinearGradient(l, t, l + z * .35f, t + z, Shelf.mix(lit, Color.BLACK, .38f), Shelf.mix(lit, Color.BLACK, .86f),
                Shader.TileMode.CLAMP));
        c.drawRoundRect(l, t, l + z, t + z, r, r, fill);
        fill.setShader(null);
        if (it.img != null) {
            // Siempre se pide al tamaño grande: así no se vuelve a decodificar al moverse.
            float k = art ? .84f : icon ? .56f : 1, iw = z * k, ih = art ? iw * Art.H / Art.W : iw;
            Covers.Img img = v.covers.get(it.img, (int) (big * k));
            if (img != null) v.image(c, img, x - iw / 2, railY - ih / 2, iw, ih, art ? 0 : icon ? iw * .22f : r);
        }
        // Las que no están elegidas, en penumbra.
        float dark = .5f * (1 - f) + .3f * focus * f;
        if (dark > .01f) {
            fill.setColor((int) (dark * 255) << 24);
            c.drawRoundRect(l, t, l + z, t + z, r, r, fill);
        }
        line.setStrokeWidth(dp);
        line.setColor(0x2EFFFFFF);
        c.drawRoundRect(l, t, l + z, t + z, r, r, line);
        float on = f * (1 - focus);
        if (on > .02f) {
            float o = 5 * dp;
            line.setStrokeWidth(3 * dp);
            line.setColor((int) (on * 255) << 24 | 0xFFFFFF);
            c.drawRoundRect(l - o, t - o, l + z + o, t + z + o, r + o, r + o, line);
        }
    }

    private void row(Canvas c, List<Item> row) {
        float x = rowX(), r = 8 * dp;
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < row.size(); i++) {
                boolean on = i == game;
                if (on != (pass == 1)) continue; // La elegida, encima.
                float l = x + i * (coverW + rowGap);
                if (l > w || l + coverW < 0) continue;
                c.save();
                if (on) c.scale(1 + .1f * focus, 1 + .1f * focus, l + coverW / 2, rowY + coverH / 2);
                v.cover(c, row.get(i), l, rowY, coverW, coverH, r);
                if (!on) {
                    fill.setColor(0x4D000000);
                    c.drawRoundRect(l, rowY, l + coverW, rowY + coverH, r, r, fill);
                } else {
                    float o = 3 * dp;
                    line.setStrokeWidth(2.5f * dp);
                    line.setColor((int) (focus * 255) << 24 | 0xFFFFFF);
                    c.drawRoundRect(l - o, rowY - o, l + coverW + o, rowY + coverH + o, r + o, r + o, line);
                }
                c.restore();
            }
    }

    /** Ambiente: el color de la tarjeta y su carátula muy desenfocada, que se apagan hasta el negro. */
    private void backdrop(Canvas c, long now) {
        int a = (int) Math.floor(pos);
        boolean edge = !loop() && (a < 0 || a + 1 >= tiles.size());
        int color = edge ? tile().color : Shelf.mix(tiles.get(index(a)).color, tiles.get(index(a + 1)).color, pos - a);

        Item cur = current();
        String key = cover(cur.img);
        if (key == null) for (Item i : tile().row) if (key == null) key = cover(i.img);
        if (key == null ? back != null : !key.equals(back)) {
            oldBack = back;
            back = key;
            backAt = now;
        }
        float t = Math.min(1, (now - backAt) / (float) FADE);
        if (t < 1) {
            blur(c, oldBack, 1 - t);
            v.postInvalidateOnAnimation();
        }
        blur(c, back, t);

        float rad = w * .5f;
        c.save();
        c.scale(1, .62f, w / 2, railY);
        fill.setColor(Color.BLACK);
        fill.setShader(new RadialGradient(w / 2, railY, rad, 0x66000000 | color & 0xFFFFFF, color & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(w / 2, railY, rad, fill);
        c.restore();
        // Hacia abajo y a los lados, negro puro: en OLED son píxeles apagados.
        fill.setColor(Color.BLACK);
        fill.setShader(new LinearGradient(0, railY - big * .3f, 0, textY + 4 * dp, 0, Color.BLACK, Shader.TileMode.CLAMP));
        c.drawRect(0, railY - big * .3f, w, h, fill);
        fill.setColor(Color.BLACK);
        fill.setShader(new LinearGradient(0, 0, w, 0, new int[]{Color.BLACK, 0, 0, Color.BLACK}, new float[]{0, .3f, .7f, 1},
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, textY + 4 * dp, fill);
        fill.setShader(null);
    }

    private static String cover(String img) {
        return img == null || img.startsWith("app:") || img.startsWith("art:") ? null : img;
    }

    /** 9 píxeles de ancho estirados a toda la pantalla: un desenfoque que no cuesta memoria. */
    private void blur(Canvas c, String key, float alpha) {
        Covers.Img img = key == null ? null : v.covers.get(key, 9);
        if (img == null) return;
        float bottom = textY + 4 * dp, k = Math.max(w / img.w, bottom / img.h);
        c.save();
        c.clipRect(0, 0, w, bottom);
        c.translate((w - img.w * k) / 2, (bottom - img.h * k) / 2);
        c.scale(k, k);
        img.paint.setAlpha((int) (alpha * 95));
        c.drawRect(0, 0, img.w, img.h, img.paint);
        c.restore();
    }
}
