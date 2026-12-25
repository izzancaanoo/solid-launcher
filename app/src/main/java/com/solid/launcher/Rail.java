package com.solid.launcher;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.KeyEvent;

import com.solid.launcher.Shelf.Item;

import java.util.ArrayList;
import java.util.List;

/**
 * Carrusel al estilo de una consola, para el inicio y para los juegos de cada carpeta: la tarjeta elegida, en grande,
 * a la izquierda, y las demás apoyadas en la misma línea hacia la derecha. Si caben todas, se quedan
 * quietas y lo que se mueve es la selección.
 * Dibuja sobre {@link Shelf} y, como ella, solo pide frames mientras algo se mueve.
 */
final class Rail {
    /** Tarjetas que se recorren como mucho al saltar lejos. */
    private static final int JUMP = 6;

    /** Pantalla a la que pertenece: si cambia, se empieza de nuevo. */
    final String key;
    private final Shelf v;
    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<Item> tiles;
    private int sel;
    /** Posición animada: persigue a sel. */
    private float pos;
    private boolean dragging;
    /** Al ordenar, elegir otra posición lleva allí la tarjeta. Las primeras {@link #fixed} no se tocan. */
    private boolean moving;
    private int fixed;
    /** Lo que les falta a las demás para llegar a su sitio tras mover una, en tarjetas. */
    private float slide;
    private long frame;

    // Medidas: alto y ancho de la tarjeta grande, y ancho de las pequeñas.
    private float w, bigH, bigW, smallW, gap, left, base;

    Rail(Shelf v, float dp, String key, List<Item> tiles, int selected) {
        this.v = v;
        this.dp = dp;
        this.key = key;
        this.tiles = new ArrayList<>(tiles);
        line.setStyle(Paint.Style.STROKE);
        sel = clamp(selected);
        pos = sel;
    }

    /** Contenido nuevo (un escaneo, una carátula) sin perder el sitio. */
    void update(List<Item> l) {
        Object was = current().data;
        int i = sel;
        for (int k = 0; k < l.size(); k++) if (l.get(k).data.equals(was)) i = k;
        tiles = new ArrayList<>(l);
        sel = clamp(i);
        pos = sel;
    }

    void layout(float width, float height, int size) {
        w = width;
        left = 28 * dp;
        gap = 16 * dp;
        base = height - 46 * dp;
        boolean covers = tiles.get(0).type == Shelf.COVER;
        // Encima quedan la cabecera y el nombre.
        float room = base - 132 * dp;
        bigH = Math.min(room, (covers ? size == 0 ? 200 : size == 1 ? 240 : 280 : 200) * dp);
        bigW = covers ? bigH * 2 / 3 : bigH;
        smallW = bigW * .62f;
    }

    // ---- Selección ----

    private int clamp(int i) {
        return Math.max(0, Math.min(i, tiles.size() - 1));
    }

    private boolean fits() {
        return tiles.size() * (smallW + gap) - gap + bigW - smallW <= w - 2 * left;
    }

    void setMoving(boolean on, int fixed) {
        moving = on;
        this.fixed = fixed;
        if (on && sel < fixed) {
            sel = clamp(fixed);
            pos = sel;
        }
        v.invalidate();
    }

    List<Item> items() {
        return tiles;
    }

    int count() {
        return tiles.size();
    }

    Item item(int i) {
        return tiles.get(i);
    }

    int selected() {
        return sel;
    }

    Item current() {
        return tiles.get(sel);
    }

    void select(int i) {
        int k = clamp(i);
        if (moving) {
            k = Math.max(k, fixed);
            tiles.add(k, tiles.remove(sel));
            slide = fits() ? 0 : Math.max(-JUMP, Math.min(k - sel, JUMP));
            pos = k;
        }
        sel = k;
        pos = Math.max(sel - JUMP, Math.min(pos, sel + JUMP));
        v.postInvalidateOnAnimation();
    }

    void move(int k) {
        if (k == KeyEvent.KEYCODE_DPAD_LEFT) select(sel - 1);
        if (k == KeyEvent.KEYCODE_DPAD_RIGHT) select(sel + 1);
    }

    // ---- Táctil ----

    void drag(float dx) {
        dragging = true;
        pos = Math.max(-.3f, Math.min(pos + dx / (smallW + gap), tiles.size() - .7f));
        v.invalidate();
    }

    void fling(float vx) {
        dragging = false;
        select(Math.round(pos - vx * .16f / (smallW + gap)));
    }

    /** Se levanta el dedo: encaja en la tarjeta más cercana. */
    void release() {
        if (dragging) select(Math.round(pos));
        dragging = false;
    }

    /** Lo que hay bajo el dedo: la tarjeta elegida se devuelve; otra cualquiera solo se elige. */
    Item hit(float x, float y) {
        for (int k = first(); k <= last(); k++) {
            float l = x(k), s = scale(k);
            if (x < l || x > l + bigW * s || y > base || y < base - bigH * s) continue;
            if (k == sel) return current();
            select(k);
            return null;
        }
        return null;
    }

    // ---- Geometría ----

    private float scale(int k) {
        return .62f + .38f * Math.max(0, 1 - Math.abs(k - pos));
    }

    /** Borde izquierdo. */
    private float x(int k) {
        float step = smallW + gap, scroll = fits() ? 0 : (pos - (k == sel ? 0 : slide)) * step;
        return left + k * step + (bigW - smallW) * Math.max(0, Math.min(k - pos, 1)) - scroll;
    }

    private int first() {
        return Math.max(0, (int) pos - span());
    }

    private int last() {
        return Math.min(tiles.size() - 1, (int) pos + span());
    }

    private int span() {
        return (int) (w / (smallW + gap)) + 2 + JUMP;
    }

    // ---- Dibujo ----

    void draw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(48, Math.max(8, now - frame));
        frame = now;
        if (!dragging && pos != sel) {
            pos = Math.abs(sel - pos) < .002f ? sel : pos + (sel - pos) * (1 - (float) Math.exp(-dt / 75));
            if (pos != sel) v.postInvalidateOnAnimation();
        }
        if (slide != 0) {
            slide = Math.abs(slide) < .002f ? 0 : slide * (float) Math.exp(-dt / 75);
            v.postInvalidateOnAnimation();
        }
        for (int k = first(); k <= last(); k++) if (k != sel) tile(c, k);
        tile(c, sel); // La elegida, por encima de las que se cruzan con ella.

        // El nombre se desvanece a medio camino entre dos tarjetas.
        int near = clamp(Math.round(pos));
        float off = pos - near, alpha = Math.max(0, 1 - 2.4f * Math.abs(off));
        if (alpha <= .02f) return;
        Item t = tiles.get(near);
        int a = (int) (alpha * 255) << 24;
        float ty = base - bigH - 40 * dp;
        v.style(v.bold, 27, a | 0xFFFFFF);
        CharSequence name = TextUtils.ellipsize(t.title, v.text, w - 2 * left, TextUtils.TruncateAt.END);
        // Sobre su tarjeta, o lo más cerca que quepa.
        float tx = Math.max(left, Math.min(x(near), w - left - v.text.measureText(name, 0, name.length()))) - off * 60 * dp;
        c.drawText(name, 0, name.length(), tx, ty, v.text);
        v.style(v.regular, 13, a | Shelf.GRAY & 0xFFFFFF);
        if (t.sub != null) c.drawText(t.sub, tx, ty + 20 * dp, v.text);
    }

    /** Se dibuja siempre a tamaño grande y se escala: así no se vuelve a decodificar nada al moverse. */
    private void tile(Canvas c, int k) {
        Item it = tiles.get(k);
        float x = x(k), s = scale(k), f = Math.max(0, 1 - Math.abs(k - pos));
        if (x > w || x + bigW * s < 0) return;
        c.save();
        c.translate(x, base - bigH * s);
        c.scale(s, s);
        if (it.type == Shelf.COVER) v.cover(c, it, 0, 0, bigW, bigH, 0);
        else {
            boolean icon = it.img.startsWith("app:"), art = it.img.startsWith("art:");
            int lit = 0xFF000000 | it.color;
            fill.setColor(Color.BLACK);
            fill.setShader(new LinearGradient(0, 0, bigW * .35f, bigH, Shelf.mix(lit, Color.BLACK, .38f),
                    Shelf.mix(lit, Color.BLACK, .86f), Shader.TileMode.CLAMP));
            c.drawRect(0, 0, bigW, bigH, fill);
            fill.setShader(null);
            float iw = bigW * (art ? .84f : icon ? .56f : 1), ih = art ? iw * Art.H / Art.W : iw;
            Covers.Img img = v.covers.get(it.img, (int) iw);
            if (img != null) v.image(c, img, (bigW - iw) / 2, (bigH - ih) / 2, iw, ih, 0);
        }
        // Las que no están elegidas, en penumbra.
        if (f < 1) {
            fill.setColor((int) (.45f * (1 - f) * 255) << 24);
            c.drawRect(0, 0, bigW, bigH, fill);
        }
        c.restore();
        if (f > .02f) {
            float o = 5 * dp;
            line.setStrokeWidth(3 * dp);
            line.setColor((int) (f * 255) << 24 | (moving ? Look.color("fav") : 0xFFFFFF) & 0xFFFFFF);
            c.drawRect(x - o, base - bigH * s - o, x + bigW * s + o, base + o, line);
        }
    }
}
