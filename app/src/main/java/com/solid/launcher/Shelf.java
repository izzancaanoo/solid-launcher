package com.solid.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/**
 * Toda la interfaz en una sola vista: secciones de carpetas, carátulas e iconos.
 * Solo dibuja lo visible y solo se repinta cuando algo cambia; en reposo no genera ni un frame.
 */
final class Shelf extends View {
    static final int FOLDER = 0, COVER = 1, APP = 2;

    static final class Item {
        final int type;
        final Object data;
        final String title, sub, img;
        final int color;
        boolean fav;
        private String fit;
        private float fitW;
        private StaticLayout art;

        Item(int type, Object data, String title, String sub, String img, int color) {
            this.type = type;
            this.data = data;
            this.title = title;
            this.sub = sub;
            this.img = img;
            this.color = color;
        }
    }

    static final class Section {
        final String title;
        final int type;
        final List<Item> items;
        private int cols;
        private float top, tileW, tileH, rowH;

        Section(String title, int type, List<Item> items) {
            this.title = title;
            this.type = type;
            this.items = items;
        }

        private int rows() {
            return (items.size() + cols - 1) / cols;
        }
    }

    interface Host {
        void open(Item i);

        void options(Item i);

        void menu();

        void back();
    }

    static final int GRAY = 0xFF8B8B95, DIM = 0xFF5A5A63, LINE = 0xFF222227;

    private final Host host;
    final Covers covers;
    private final float dp;
    final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fade = new Paint();
    final Typeface bold = Typeface.create(Typeface.SANS_SERIF, 600, false);
    final Typeface regular = Typeface.create(Typeface.SANS_SERIF, 400, false);
    private final OverScroller scroller;
    private final GestureDetector gestures;

    private List<Section> sections = new ArrayList<>();
    /** El inicio y las carpetas de juegos; null en las cuadrículas. */
    private Rail rail;
    private String title = "", subtitle = "", status = "", empty = "", progress;
    private String[] hints = {};
    private boolean root = true, menu = true;
    private String action;
    private float actionX;
    private int sizeMode = 1;

    private int sel, prev = -1;
    private long selAt;
    private boolean keys;
    private float scroll, contentH;
    private float header, footer, pad, gap;

    Shelf(Context c, Covers covers, Host host) {
        super(c);
        this.covers = covers;
        this.host = host;
        dp = getResources().getDisplayMetrics().density;
        header = 60 * dp;
        footer = 30 * dp;
        pad = 28 * dp;
        gap = 14 * dp;
        stroke.setStyle(Paint.Style.STROKE);
        fade.setShader(new LinearGradient(0, header, 0, header + 10 * dp, Color.BLACK, 0, Shader.TileMode.CLAMP));
        scroller = new OverScroller(c);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setDefaultFocusHighlightEnabled(false);
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                scroller.forceFinished(true);
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (rail != null) rail.drag(dx);
                else setScroll(scroll + dy);
                return true;
            }

            @Override
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (rail != null) {
                    rail.fling(vx);
                    return true;
                }
                scroller.fling(0, (int) scroll, 0, (int) -vy, 0, 0, 0, (int) maxScroll());
                postInvalidateOnAnimation();
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (e.getY() < header) {
                    if (menu ? e.getX() > getWidth() - 72 * dp : action != null && e.getX() > actionX) host.menu();
                    else if (!root && e.getX() < getWidth() / 2f) host.back();
                    return true;
                }
                if (rail != null) {
                    Item it = rail.hit(e.getX(), e.getY());
                    invalidate();
                    if (it != null) host.open(it);
                    return true;
                }
                int i = hit(e.getX(), e.getY());
                if (i >= 0) {
                    sel = i;
                    host.open(item(i));
                }
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (rail != null) {
                    Item it = e.getY() < header ? null : rail.hit(e.getX(), e.getY());
                    if (it == null) return;
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    host.options(it);
                    return;
                }
                int i = e.getY() < header ? -1 : hit(e.getX(), e.getY());
                if (i < 0) return;
                sel = i;
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                host.options(item(i));
            }
        });
    }

    // ---- Contenido ----

    /** Un carrusel en vez de secciones. La clave distingue una pantalla de otra. */
    void showRail(String key, String title, String subtitle, boolean root, List<Item> tiles, int selected, String... hints) {
        Rail old = rail;
        show(title, subtitle, root, new ArrayList<>(), null, 0, hints);
        if (old == null || !old.key.equals(key)) rail = new Rail(this, dp, key, tiles, selected);
        else (rail = old).update(tiles);
        rail.layout(getWidth(), getHeight(), sizeMode);
    }

    /** Modo de ordenar: mover la selección mueve la tarjeta, salvo las primeras. */
    void setMoving(boolean on, int fixed) {
        if (rail != null) rail.setMoving(on, fixed);
    }

    List<Item> railItems() {
        return rail == null ? List.of() : rail.items();
    }

    static int mix(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    void show(String title, String subtitle, boolean root, List<Section> s, String empty, int selected, String... hints) {
        this.title = title;
        this.subtitle = subtitle;
        this.root = root;
        this.empty = empty;
        this.hints = hints;
        sections = s;
        rail = null;
        prev = -1;
        sel = Math.max(0, Math.min(selected, count() - 1));
        scroller.forceFinished(true);
        layoutSections();
        scroll = 0;
        if (count() > 0) scroll = target();
        setContentDescription(title);
        invalidate();
    }

    void setStatus(String s) {
        if (!s.equals(status)) {
            status = s;
            invalidate();
        }
    }

    /** Quita el botón de menú (pantalla inferior). */
    /** Botón arriba a la derecha en lugar del menú; null lo quita. Al tocarlo, host.menu(). */
    void setAction(String label) {
        action = label;
        invalidate();
    }

    void hideMenu() {
        menu = false;
    }

    /** Texto de tareas en curso, o null. */
    void setProgress(String s) {
        progress = s;
        invalidate();
    }

    void setSize(int mode) {
        sizeMode = mode;
        if (rail != null) rail.layout(getWidth(), getHeight(), mode);
        layoutSections();
        if (count() > 0) scroll = target();
        invalidate();
    }

    int selected() {
        return rail != null ? rail.selected() : sel;
    }

    Item current() {
        return rail != null ? rail.current() : count() == 0 ? null : item(sel);
    }

    private int count() {
        int n = 0;
        for (Section s : sections) n += s.items.size();
        return n;
    }

    private Item item(int i) {
        for (Section s : sections) {
            if (i < s.items.size()) return s.items.get(i);
            i -= s.items.size();
        }
        return null;
    }

    // ---- Geometría ----

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (rail != null) rail.layout(w, h, sizeMode);
        layoutSections();
        if (count() > 0) scroll = target();
    }

    private void layoutSections() {
        float w = getWidth() - 2 * pad;
        if (w <= 0) return;
        float y = header + 13 * dp;
        for (Section s : sections) {
            float want = switch (s.type) {
                case APP -> 78 * dp;
                default -> (sizeMode == 0 ? 84 : sizeMode == 1 ? 106 : 138) * dp;
            };
            s.cols = Math.max(1, Math.round((w + gap) / (want + gap)));
            s.tileW = (w - gap * (s.cols - 1)) / s.cols;
            s.tileH = switch (s.type) {
                case APP -> s.tileW;
                default -> s.tileW * 1.5f;
            };
            s.rowH = s.tileH + 32 * dp;
            if (s.title != null) y += 26 * dp;
            s.top = y;
            y += s.rows() * s.rowH + 6 * dp;
        }
        contentH = y;
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    private float maxScroll() {
        return Math.max(0, contentH + footer - getHeight());
    }

    private void setScroll(float v) {
        scroll = Math.max(0, Math.min(v, maxScroll()));
        invalidate();
    }

    private int hit(float x, float y) {
        y += scroll;
        int base = 0;
        for (Section s : sections) {
            if (y >= s.top && y < s.top + s.rows() * s.rowH) {
                int col = (int) ((x - pad) / (s.tileW + gap)), row = (int) ((y - s.top) / s.rowH);
                int i = row * s.cols + col;
                return x >= pad && col < s.cols && i < s.items.size() ? base + i : -1;
            }
            base += s.items.size();
        }
        return -1;
    }

    /** Desplazamiento que deja visible el elemento seleccionado. */
    private float target() {
        if (getWidth() == 0) return 0; // Aún sin medir: onSizeChanged lo recalcula.
        int i = sel;
        for (Section s : sections) {
            if (i < s.items.size()) {
                int row = i / s.cols;
                float top = s.top + row * s.rowH - (row == 0 && s.title != null ? 34 : 13) * dp;
                float bottom = s.top + (row + 1) * s.rowH;
                float v = scroll;
                if (top - v < header) v = top - header;
                if (bottom - v > getHeight() - footer) v = bottom - getHeight() + footer;
                return Math.max(0, Math.min(v, maxScroll()));
            }
            i -= s.items.size();
        }
        return 0;
    }

    // ---- Entrada ----

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (keys) {
            keys = false;
            invalidate();
        }
        boolean done = gestures.onTouchEvent(e);
        if (rail != null && (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL)) rail.release();
        return done;
    }

    private void select(int i) {
        if (i == sel || i < 0 || i >= count()) return;
        prev = sel;
        sel = i;
        selAt = SystemClock.uptimeMillis();
        int from = (int) scroll, to = (int) target();
        scroller.forceFinished(true);
        if (from != to) scroller.startScroll(0, from, 0, to - from, 180);
        invalidate();
    }

    boolean move(int key) {
        if (rail != null) {
            keys = true;
            rail.move(key);
            return true;
        }
        if (count() == 0) return false;
        if (!keys) {
            // La primera pulsación tras tocar la pantalla solo enseña el foco.
            keys = true;
            scroll = target();
            invalidate();
            return true;
        }
        int base = 0, n = 0;
        while (sel - base >= sections.get(n).items.size()) base += sections.get(n++).items.size();
        Section s = sections.get(n);
        int i = sel - base, size = s.items.size(), col = i % s.cols;
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (i > 0) select(sel - 1);
            }
            case KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (i < size - 1) select(sel + 1);
            }
            case KeyEvent.KEYCODE_DPAD_UP -> {
                if (i >= s.cols) select(sel - s.cols);
                else {
                    int b = base;
                    for (int k = n - 1; k >= 0; k--) {
                        Section p = sections.get(k);
                        b -= p.items.size();
                        if (p.items.isEmpty()) continue;
                        select(b + Math.min(p.items.size() - 1, (p.rows() - 1) * p.cols + map(col, s, p)));
                        break;
                    }
                }
            }
            case KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (i / s.cols < s.rows() - 1) select(base + Math.min(size - 1, i + s.cols));
                else {
                    int b = base + size;
                    for (int k = n + 1; k < sections.size(); k++) {
                        Section p = sections.get(k);
                        if (p.items.isEmpty()) continue;
                        select(b + Math.min(p.items.size() - 1, map(col, s, p)));
                        break;
                    }
                }
            }
        }
        return true;
    }

    private static int map(int col, Section from, Section to) {
        return Math.min(to.cols - 1, (int) ((col + .5f) * to.cols / from.cols));
    }

    /** Salta a la siguiente letra inicial. */
    void letter(int dir) {
        int n = rail != null ? rail.count() : count();
        if (n == 0) return;
        keys = true;
        int i = selected();
        char c = initial(i);
        while (i + dir >= 0 && i + dir < n && initial(i) == c) i += dir;
        if (dir < 0) {
            char d = initial(i);
            while (i > 0 && initial(i - 1) == d) i--;
        }
        if (rail != null) rail.select(i);
        else select(i);
    }

    private char initial(int i) {
        String t = (rail != null ? rail.item(i) : item(i)).title;
        char c = t.isEmpty() ? '#' : Character.toUpperCase(t.charAt(0));
        return Character.isLetter(c) ? c : '#';
    }

    // ---- Dibujo ----

    @Override
    protected void onDraw(Canvas c) {
        if (rail != null) {
            rail.draw(c);
            drawHeader(c);
            if (keys) drawHints(c);
            return;
        }
        if (scroller.computeScrollOffset()) {
            scroll = Math.max(0, Math.min(scroller.getCurrY(), maxScroll()));
            postInvalidateOnAnimation();
        }
        float t = Math.min(1f, (SystemClock.uptimeMillis() - selAt) / 130f);
        t = 1 - (1 - t) * (1 - t);
        if (t < 1) postInvalidateOnAnimation();

        int base = 0, h = getHeight();
        Section selS = null;
        int selI = sel;
        if (keys && sel < count()) {
            for (Section s : sections) {
                if (selI < s.items.size()) {
                    selS = s;
                    break;
                }
                selI -= s.items.size();
            }
        }
        if (selS != null) {
            halo(c, selS, selI, prev < 0 ? 1 : t);
            c.drawRect(0, header, getWidth(), header + 10 * dp, fade);
        }
        for (Section s : sections) {
            int n = s.items.size();
            if (s.title != null && n > 0) {
                float y = s.top - 14 * dp - scroll;
                if (y > 0 && y < h + 20 * dp) {
                    style(bold, 13, GRAY);
                    c.drawText(s.title, pad, y, text);
                }
            }
            int first = Math.max(0, (int) ((scroll - s.top) / s.rowH)) * s.cols;
            for (int i = first; i < n; i++) {
                float y = s.top + (i / s.cols) * s.rowH - scroll;
                if (y > h) break;
                if (base + i == sel && keys) continue;
                tile(c, s, i, base + i == prev && keys ? 1 - t : 0);
            }
            base += n;
        }
        if (selS != null) tile(c, selS, selI, prev < 0 ? 1 : t);
        if (base == 0) drawEmpty(c);
        drawHeader(c);
        if (keys) drawHints(c);
    }

    void style(Typeface f, float sp, int color) {
        text.setTypeface(f);
        text.setTextSize(sp * dp);
        text.setColor(color);
        text.setTextAlign(Paint.Align.LEFT);
    }

    private void tile(Canvas c, Section s, int i, float focus) {
        Item it = s.items.get(i);
        float x = pad + (i % s.cols) * (s.tileW + gap), y = s.top + (i / s.cols) * s.rowH - scroll;
        float w = s.tileW, h = s.tileH, r = it.type == APP ? 18 * dp : 0;
        c.save();
        if (focus > 0) {
            float cx = x + w / 2, cy = y + h / 2;
            float k = 1 + .06f * focus;
            c.scale(k, k, cx, cy);
        }
        switch (it.type) {
            case APP -> {
                Covers.Img img = covers.get(it.img, (int) w);
                if (img != null) image(c, img, x + w * .1f, y + w * .1f, w * .8f, h * .8f, w * .18f);
            }
            default -> cover(c, it, x, y, w, h, r);
        }
        if (focus > 0) {
            float o = 3 * dp;
            stroke.setColor((int) (focus * 255) << 24 | 0xFFFFFF);
            stroke.setStrokeWidth(2 * dp);
            c.drawRoundRect(x - o, y - o, x + w + o, y + h + o, r + o, r + o, stroke);
        }
        c.restore();
        style(focus > .5f ? bold : regular, 11.5f, focus > .5f ? Color.WHITE : GRAY);
        if (it.fit == null || it.fitW != w) {
            it.fit = TextUtils.ellipsize(it.title, text, w, TextUtils.TruncateAt.END).toString();
            it.fitW = w;
        }
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText(it.fit, x + w / 2, y + h + (focus > 0 ? 17 + 6 * focus : 17) * dp, text);
    }

    /** Resplandor del color del sistema, por debajo de todas las tarjetas. */
    private void halo(Canvas c, Section s, int i, float focus) {
        Item it = s.items.get(i);
        float w = s.tileW, h = s.tileH, m = Math.max(w, h), rad = m * .95f;
        float cx = pad + (i % s.cols) * (w + gap) + w / 2, cy = s.top + (i / s.cols) * s.rowH - scroll + h / 2;
        c.save();
        c.scale(w / m, h / m, cx, cy);
        fill.setShader(new RadialGradient(cx, cy, rad, (it.color & 0xFFFFFF) | (int) (focus * 0x90) << 24,
                it.color & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, fill);
        fill.setShader(null);
        c.restore();
    }

    void image(Canvas c, Covers.Img img, float x, float y, float w, float h, float r) {
        float k = Math.max(w / img.w, h / img.h);
        long age = SystemClock.uptimeMillis() - img.born;
        img.paint.setAlpha(age >= 160 ? 255 : (int) (age * 255 / 160));
        if (age < 160) postInvalidateOnAnimation();
        c.save();
        c.translate(x, y);
        c.scale(k, k);
        float dx = (img.w - w / k) / 2, dy = (img.h - h / k) / 2;
        c.translate(-dx, -dy);
        c.drawRoundRect(dx, dy, dx + w / k, dy + h / k, r / k, r / k, img.paint);
        c.restore();
    }

    void cover(Canvas c, Item it, float x, float y, float w, float h, float r) {
        boolean icon = it.img != null && it.img.startsWith("app:");
        Covers.Img img = covers.get(it.img, (int) (icon ? w * .55f : w));
        if (img == null || icon) {
            card(c, x, y, w, h, r, it.color);
            if (icon) {
                if (img != null) image(c, img, x + w * .225f, y + h * .32f, w * .55f, w * .55f, w * .13f);
            } else if (it.img == null) {
                if (it.art == null || it.art.getWidth() != (int) (w * .8f)) {
                    TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
                    p.setTypeface(bold);
                    p.setTextSize(w * .125f);
                    p.setColor(0xFFEDEDF2);
                    it.art = StaticLayout.Builder.obtain(it.title, 0, it.title.length(), p, (int) (w * .8f))
                            .setMaxLines(5).setEllipsize(TextUtils.TruncateAt.END)
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
                }
                c.save();
                c.translate(x + w * .1f, y + h - w * .12f - it.art.getHeight());
                it.art.draw(c);
                c.restore();
            }
        }
        if (img != null && !icon) image(c, img, x, y, w, h, r);
        if (it.fav) {
            fill.setColor(Color.BLACK);
            c.drawCircle(x + w - 12 * dp, y + 12 * dp, 7 * dp, fill);
            fill.setColor(Look.color("fav"));
            c.drawCircle(x + w - 12 * dp, y + 12 * dp, 4 * dp, fill);
        }
    }

    /** Tarjeta sin carátula: del color del sistema a negro puro. */
    private void card(Canvas c, float x, float y, float w, float h, float r, int color) {
        fill.setColor(Color.BLACK);
        c.drawRoundRect(x, y, x + w, y + h, r, r, fill);
        fill.setShader(new LinearGradient(x + w, y, x + w * .2f, y + h * .8f,
                (color & 0xFFFFFF) | 0x73000000, color & 0xFFFFFF, Shader.TileMode.CLAMP));
        c.drawRoundRect(x, y, x + w, y + h, r, r, fill);
        fill.setShader(null);
        stroke.setColor(LINE);
        stroke.setStrokeWidth(dp);
        c.drawRoundRect(x, y, x + w, y + h, r, r, stroke);
    }

    private void drawEmpty(Canvas c) {
        if (empty == null) return;
        style(regular, 15, GRAY);
        text.setTextAlign(Paint.Align.CENTER);
        c.drawText(empty, getWidth() / 2f, getHeight() / 2f, text);
    }

    private void drawHeader(Canvas c) {
        float w = getWidth(), y = 38 * dp;
        fill.setColor(Color.BLACK);
        if (rail == null) c.drawRect(0, 0, w, header, fill);
        if (scroll > 0) c.drawRect(0, header, w, header + 10 * dp, fade);

        float x = pad;
        if (!root) {
            stroke.setColor(GRAY);
            stroke.setStrokeWidth(2 * dp);
            c.drawLine(x + 7 * dp, y - 14 * dp, x, y - 7 * dp, stroke);
            c.drawLine(x, y - 7 * dp, x + 7 * dp, y, stroke);
            x += 20 * dp;
        }
        // Menú
        float mx = w - pad - 18 * dp;
        if (action != null && !menu) {
            style(bold, 14, Color.WHITE);
            float tw = text.measureText(action);
            actionX = w - pad - tw - 28 * dp;
            fill.setColor(0xFF232329);
            c.drawRoundRect(actionX, y - 23 * dp, w - pad, y + 11 * dp, 17 * dp, 17 * dp, fill);
            c.drawText(action, actionX + 14 * dp, y - dp, text);
            mx = actionX;
        }
        fill.setColor(GRAY);
        for (int i = 0; menu && i < 3; i++)
            c.drawRoundRect(mx + (i == 2 ? 6 * dp : 0), y - (13 - i * 6) * dp, mx + 18 * dp, y - (11 - i * 6) * dp, dp, dp, fill);

        style(regular, 14, GRAY);
        text.setTextAlign(Paint.Align.RIGHT);
        String right = progress != null ? progress + "     " + status : status;
        c.drawText(right, mx - 20 * dp, y, text);
        float room = mx - 40 * dp - text.measureText(right) - x;

        style(bold, 24, Color.WHITE);
        CharSequence t = TextUtils.ellipsize(title, text, Math.max(0, room), TextUtils.TruncateAt.END);
        c.drawText(t, 0, t.length(), x, y, text);
        x += text.measureText(t, 0, t.length()) + 12 * dp;
        style(regular, 14, DIM);
        c.drawText(subtitle, x, y, text);
    }

    private void drawHints(Canvas c) {
        float h = getHeight(), y = h - 10 * dp, x = getWidth() - pad;
        fill.setColor(Color.BLACK);
        c.drawRect(0, h - footer, getWidth(), h, fill);
        for (int i = hints.length - 2; i >= 0; i -= 2) {
            style(regular, 12, GRAY);
            x -= text.measureText(hints[i + 1]);
            c.drawText(hints[i + 1], x, y, text);
            style(bold, 11, Color.WHITE);
            float kw = text.measureText(hints[i]);
            x -= kw + 12 * dp;
            stroke.setColor(0xFF44444C);
            stroke.setStrokeWidth(dp);
            c.drawRoundRect(x - 5 * dp, y - 12 * dp, x + kw + 5 * dp, y + 4 * dp, 8 * dp, 8 * dp, stroke);
            c.drawText(hints[i], x, y, text);
            x -= 22 * dp;
        }
    }
}
