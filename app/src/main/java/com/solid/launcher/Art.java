package com.solid.launcher;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;

/**
 * Ilustración de cada carpeta, dibujada con código: no ocupa nada en el APK y sale nítida a cualquier tamaño.
 * Lienzo de {@link #W} × {@link #H} unidades. Covers la pinta una vez y la guarda como cualquier otra imagen.
 */
final class Art {
    static final int W = 110, H = 76;
    private static final int DARK = 0xFF23242B, BLACK = 0xFF15161B, LIGHT = 0xFFE4E6EC, GREY = 0xFFA9ADB8;

    private final Canvas c;
    private final int accent;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Art(Canvas c, int accent) {
        this.c = c;
        this.accent = accent;
    }

    static void draw(Canvas c, String id, int width) {
        c.scale((float) width / W, (float) width / W);
        new Art(c, Look.color(id)).system(id);
    }

    private void system(String id) {
        switch (id) {
            case "switch", "switch2" -> hybrid();
            case "nds" -> clamshell(LIGHT, false);
            case "n3ds" -> clamshell(accent, true);
            case "gb" -> brick(0xFFC9CAD0, 0xFFA3B545, 0xFFB0305C);
            case "gbc" -> brick(accent, 0xFF9FD8C0, DARK);
            case "supervision", "megaduck", "gamate", "gameandwatch", "gmaster", "gamecom", "pokemini", "arduboy" ->
                    brick(GREY, 0xFFA3B545, DARK);
            case "gba" -> handheld(accent, 40, 27, false, LIGHT);
            case "psp" -> handheld(DARK, 56, 32, false, GREY);
            case "psvita" -> handheld(DARK, 52, 30, true, GREY);
            case "gamegear", "atarilynx", "ngp", "ngpc", "wonderswan", "wonderswancolor" ->
                    handheld(DARK, 38, 28, false, accent);
            case "wiiu" -> handheld(LIGHT, 54, 32, true, DARK);
            case "gc" -> cube();
            case "wii" -> wii();
            case "n64", "n64dd" -> cartridgeConsole(0xFF3A3C46, 4);
            case "nes", "famicom", "fds" -> nes();
            case "snes", "sfc", "snesna", "satellaview", "sufami", "sgb" -> snes();
            case "megadrive", "genesis", "megadrivejp", "mastersystem", "sega32x", "sega32xjp", "sega32xna", "sg-1000",
                 "colecovision", "intellivision", "atari2600", "atari5200", "atari7800", "atarijaguar", "supergrafx",
                 "pcengine", "tg16", "vectrex", "channelf", "odyssey2", "videopac" -> cartridgeConsole(DARK, 2);
            case "psx" -> discConsole(0xFFC3C6CF, 0xFFAEB2BD);
            case "dreamcast" -> discConsole(LIGHT, 0xFFD2D5DD);
            case "saturn", "saturnjp", "segacd", "megacd", "megacdjp", "3do", "cdimono1", "neogeocd", "neogeocdjp", "pcenginecd",
                 "tg-cd", "pcfx", "amigacd32", "cdtv", "atarijaguarcd" -> discConsole(0xFF34363F, 0xFF23252C);
            case "ps2", "ps3" -> tower();
            case "ps4", "ps5" -> pad(DARK, false);
            case "xbox", "xbox360", "xboxone" -> pad(id.equals("xbox") ? DARK : LIGHT, true);
            case "arcade", "mame", "fbneo", "fba", "neogeo", "cps", "cps1", "cps2", "cps3", "naomi", "naomi2", "naomigd",
                 "atomiswave", "model2", "model3", "daphne", "consolearcade", "namco2x6", "triforce", "stv", "mess" -> arcade();
            case "pcgames", "windows", "steam", "epic" -> pc();
            case "dos", "pc", "pc88", "pc98", "x68000", "x1", "scummvm", "apple2", "apple2gs", "macintosh" -> crt();
            case "amiga", "amiga600", "amiga1200", "amstradcpc", "atari800", "atarist", "atarixe", "bbcmicro", "c64", "c16",
                 "vic20", "plus4", "msx", "msx1", "msx2", "msxturbor", "zxspectrum", "zx81", "adam", "archimedes", "coco",
                 "dragon32", "electron", "oric", "samcoupe", "spectravideo", "tanodragon", "ti99", "to8", "trs-80" -> keyboard();
            case "android", "androidgames", "androidapps" -> phone();
            case "fav" -> star();
            case "apps" -> grid();
            case "add" -> folder();
            default -> cartridge();
        }
    }

    // ---- Piezas ----

    private static int mix(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    /** Volumen: luz arriba, sombra abajo. */
    private void shade(int color, float top, float bottom) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.BLACK);
        p.setShader(new LinearGradient(0, top, 0, bottom, mix(color, Color.WHITE, .16f), mix(color, Color.BLACK, .3f),
                Shader.TileMode.CLAMP));
    }

    private void flat(int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
    }

    private void box(float x, float y, float w, float h, float r, int color) {
        shade(color, y, y + h);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
        edge();
        c.drawRoundRect(x + .4f, y + .4f, x + w - .4f, y + h - .4f, r, r, p);
    }

    /** Filo claro que separa la silueta del fondo negro. */
    private void edge() {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(.8f);
        p.setColor(0x38FFFFFF);
    }

    private void body(Path path, float top, float bottom, int color) {
        shade(color, top, bottom);
        c.drawPath(path, p);
        edge();
        c.drawPath(path, p);
    }

    private void bar(float x, float y, float w, float h, float r, int color) {
        flat(color);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
    }

    private void dot(float x, float y, float r, int color) {
        flat(color);
        c.drawCircle(x, y, r, p);
    }

    /** Pantalla encendida del color del sistema, con un reflejo en diagonal. */
    private void screen(float x, float y, float w, float h, int color) {
        bar(x - 1.6f, y - 1.6f, w + 3.2f, h + 3.2f, 2.6f, 0xFF08080A);
        p.setColor(Color.BLACK);
        p.setShader(new LinearGradient(x, y, x + w, y + h, mix(color, Color.WHITE, .25f), mix(color, Color.BLACK, .62f),
                Shader.TileMode.CLAMP));
        c.drawRoundRect(x, y, x + w, y + h, 1.4f, 1.4f, p);
        Path s = new Path();
        s.moveTo(x + w * .52f, y);
        s.lineTo(x + w * .78f, y);
        s.lineTo(x + w * .42f, y + h);
        s.lineTo(x + w * .16f, y + h);
        s.close();
        flat(0x1EFFFFFF);
        c.drawPath(s, p);
    }

    private void cross(float x, float y, float s, int color) {
        float t = s * .36f;
        bar(x - s, y - t, s * 2, t * 2, t * .5f, color);
        bar(x - t, y - s, t * 2, s * 2, t * .5f, color);
    }

    private void four(float x, float y, float d, float r, int... col) {
        dot(x, y - d, r, col[0]);
        dot(x + d, y, r, col[1 % col.length]);
        dot(x, y + d, r, col[2 % col.length]);
        dot(x - d, y, r, col[3 % col.length]);
    }

    private void stick(float x, float y, float r, int color) {
        dot(x, y, r, 0xFF08080A);
        shade(color, y - r, y + r);
        c.drawCircle(x, y, r * .74f, p);
    }

    // ---- Portátiles ----

    private void hybrid() {
        Path l = new Path(), r = new Path();
        l.addRoundRect(3, 16, 23, 64, new float[]{11, 11, 0, 0, 0, 0, 11, 11}, Path.Direction.CW);
        r.addRoundRect(87, 16, 107, 64, new float[]{0, 0, 11, 11, 11, 11, 0, 0}, Path.Direction.CW);
        body(l, 16, 64, 0xFF16B4E0);
        body(r, 16, 64, 0xFFFF4554);
        box(22, 15, 66, 50, 2.5f, BLACK);
        screen(27, 20, 56, 40, accent);
        stick(13, 30, 5.2f, DARK);
        four(13, 47, 4.3f, 1.9f, BLACK);
        four(97, 30, 4.3f, 1.9f, BLACK);
        stick(97, 47, 5.2f, DARK);
    }

    private void clamshell(int color, boolean wide) {
        box(18, 1, 74, 37, 5, color);
        box(18, 39, 74, 36, 5, mix(color, Color.BLACK, .12f));
        bar(30, 36.5f, 50, 4, 2, mix(color, Color.BLACK, .45f));
        int key = color == LIGHT ? 0xFF6B6F7C : 0xFF2A1014;
        if (wide) {
            screen(29, 6, 52, 27, accent);
            stick(27, 50, 4.4f, DARK);
            cross(27, 64, 4, key);
        } else {
            screen(35, 6, 40, 28, accent);
            cross(27, 54, 4.6f, key);
        }
        screen(38, 45, 34, 24, accent);
        four(83, 54, 4, 1.8f, key);
    }

    private void brick(int color, int lcd, int keys) {
        box(32, 1, 46, 74, 5, color);
        bar(36, 6, 38, 31, 3, 0xFF3B3D48);
        screen(42, 10, 26, 23, lcd);
        dot(39, 19, 1, 0xFFFF4040);
        cross(43, 50, 5, DARK);
        dot(62, 53, 3.7f, keys);
        dot(71, 48.5f, 3.7f, keys);
        c.save();
        c.rotate(-24, 52, 66);
        bar(45, 65, 6.5f, 2.2f, 1.1f, 0xFF6B6F7C);
        bar(54, 65, 6.5f, 2.2f, 1.1f, 0xFF6B6F7C);
        c.restore();
    }

    private void handheld(int color, float sw, float sh, boolean sticks, int keys) {
        Path b = new Path();
        b.addRoundRect(2, 14, 108, 65, new float[]{20, 20, 20, 20, 22, 22, 22, 22}, Path.Direction.CW);
        body(b, 14, 65, color);
        screen(55 - sw / 2, 39 - sh / 2, sw, sh, accent);
        float e = (106 - sw) / 4 + 2.5f;
        if (sticks) {
            stick(e, 30, 4.6f, DARK);
            stick(110 - e, 30, 4.6f, DARK);
            cross(e, 46, 4.4f, keys);
            four(110 - e, 46, 4, 1.8f, keys);
        } else {
            cross(e, 38, 5.6f, keys);
            four(110 - e, 38, 4.8f, 2.2f, keys);
        }
    }

    private void phone() {
        box(8, 13, 94, 52, 8, BLACK);
        screen(13, 17, 84, 44, accent);
        flat(0xF2FFFFFF);
        Path t = new Path();
        t.moveTo(49, 29);
        t.lineTo(65, 39);
        t.lineTo(49, 49);
        t.close();
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        p.setStrokeWidth(3);
        p.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(t, p);
        dot(17.5f, 39, 1.4f, 0xFF08080A);
    }

    // ---- Sobremesa ----

    private void cube() {
        box(24, 18, 62, 55, 5, accent);
        bar(24, 18, 62, 13, 5, mix(accent, Color.WHITE, .22f));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5);
        p.setShader(null);
        p.setColor(mix(accent, Color.BLACK, .35f));
        c.drawRoundRect(40, 5, 70, 26, 6, 6, p);
        bar(24, 22, 62, 9, 0, mix(accent, Color.WHITE, .22f));
        dot(55, 44, 10, mix(accent, Color.BLACK, .4f));
        dot(55, 44, 7, mix(accent, Color.WHITE, .1f));
        for (int i = 0; i < 4; i++) {
            dot(34.5f + i * 13.7f, 64, 4, 0xFF1B1826);
            dot(34.5f + i * 13.7f, 64, 1.6f, GREY);
        }
    }

    private void wii() {
        box(26, 4, 26, 62, 3, LIGHT);
        bar(42, 10, 2.6f, 42, 1.3f, accent);
        dot(33, 57, 2, accent);
        box(20, 65, 38, 8, 2, GREY);
        box(70, 8, 17, 65, 5, 0xFFF3F4F8);
        cross(78.5f, 18, 4.2f, GREY);
        dot(78.5f, 29, 3.4f, 0xFFC9CDD6);
        for (int i = -1; i < 2; i++) dot(78.5f + i * 4.6f, 37, 1.4f, accent);
        dot(78.5f, 52, 2.1f, GREY);
        dot(78.5f, 58, 2.1f, GREY);
        for (int i = 0; i < 4; i++) dot(74 + i * 3, 67, .9f, accent);
    }

    private void nes() {
        box(8, 6, 94, 36, 3, 0xFFD5D6DB);
        bar(8, 24, 94, 7, 0, 0xFF4B4D57);
        bar(16, 10, 48, 12, 2, 0xFFBFC1C9);
        bar(16, 34, 9, 4, 1, accent);
        bar(28, 34, 9, 4, 1, 0xFF8B8E99);
        box(20, 45, 70, 29, 3, 0xFFD5D6DB);
        bar(23, 50, 64, 20, 2, DARK);
        cross(34, 60, 6, 0xFF08080A);
        cross(34, 60, 5, 0xFF4B4D57);
        bar(45, 62, 7, 2.6f, 1.3f, 0xFF8B8E99);
        bar(54, 62, 7, 2.6f, 1.3f, 0xFF8B8E99);
        dot(69, 61, 4, accent);
        dot(79.5f, 61, 4, accent);
    }

    private void snes() {
        Path b = new Path();
        b.addCircle(28, 40, 25, Path.Direction.CW);
        b.op(circle(82, 40, 25), Path.Op.UNION);
        Path m = new Path();
        m.addRect(28, 16, 82, 54, Path.Direction.CW);
        b.op(m, Path.Op.UNION);
        body(b, 15, 65, 0xFFD3D5DD);
        dot(82, 40, 18, 0xFFB4B7C2);
        cross(28, 40, 9, DARK);
        four(82, 40, 9, 4.6f, 0xFF3F6FE0, 0xFFE0404A, 0xFFE9B93A, 0xFF3FA45C);
        c.save();
        c.rotate(-30, 55, 42);
        bar(45, 40, 8.5f, 3.2f, 1.6f, 0xFF5A5D69);
        bar(57, 40, 8.5f, 3.2f, 1.6f, 0xFF5A5D69);
        c.restore();
    }

    private static Path circle(float x, float y, float r) {
        Path q = new Path();
        q.addCircle(x, y, r, Path.Direction.CW);
        return q;
    }

    private void cartridgeConsole(int color, int ports) {
        box(33, 3, 44, 30, 3, mix(accent, Color.BLACK, .3f));
        bar(38, 8, 34, 16, 1.5f, accent);
        flat(0x30FFFFFF);
        c.drawRoundRect(38, 8, 72, 13, 1.5f, 1.5f, p);
        Path b = new Path();
        b.addRoundRect(6, 28, 104, 70, new float[]{14, 14, 14, 14, 6, 6, 6, 6}, Path.Direction.CW);
        body(b, 28, 70, color);
        bar(28, 32, 54, 5, 2.5f, 0xFF08080A);
        bar(6.6f, 46, 96.8f, 1.6f, 0, 0x60000000);
        float x = 55 - (ports - 1) * 8.5f;
        for (int i = 0; i < ports; i++) {
            dot(x + i * 17, 58, 5.4f, 0xFF08080A);
            dot(x + i * 17, 58, 3, 0xFF4B4D57);
        }
        dot(15, 58, 2, accent);
    }

    private void discConsole(int color, int lid) {
        box(9, 8, 92, 62, 6, color);
        dot(55, 34, 24.5f, mix(color, Color.BLACK, .35f));
        shade(lid, 10, 58);
        c.drawCircle(55, 34, 23, p);
        // Disco a la vista, con brillo.
        dot(55, 34, 15, 0xFF101015);
        p.setShader(new android.graphics.SweepGradient(55, 34, new int[]{accent, 0xFFF4F6FA, accent, 0xFF8E94A3, accent,
                0xFFF4F6FA, accent}, null));
        c.drawCircle(55, 34, 14, p);
        dot(55, 34, 4.4f, lid);
        dot(55, 34, 1.8f, 0xFF101015);
        bar(18, 60, 20, 5, 1.5f, 0xFF15161B);
        bar(72, 60, 20, 5, 1.5f, 0xFF15161B);
        dot(17, 17, 3.4f, mix(color, Color.BLACK, .3f));
        dot(93, 17, 2, accent);
    }

    private void tower() {
        box(12, 2, 25, 72, 2.5f, BLACK);
        for (int i = 0; i < 6; i++) bar(16, 9 + i * 5, 17, 1.8f, .9f, 0xFF32343E);
        bar(16, 44, 17, 2.6f, 1.3f, accent);
        dot(24.5f, 63, 2.2f, accent);
        c.save();
        c.translate(39, 21);
        c.scale(.65f, .65f);
        pad(DARK, false);
        c.restore();
    }

    private void pad(int color, boolean offset) {
        Path b = new Path();
        b.moveTo(28, 13);
        b.cubicTo(38, 10, 42, 16, 55, 16);
        b.cubicTo(68, 16, 72, 10, 82, 13);
        b.cubicTo(96, 16, 106, 48, 104, 64);
        b.cubicTo(102, 76, 90, 74, 82, 62);
        b.cubicTo(77, 54, 73, 53, 55, 53);
        b.cubicTo(37, 53, 33, 54, 28, 62);
        b.cubicTo(20, 74, 8, 76, 6, 64);
        b.cubicTo(4, 48, 14, 16, 28, 13);
        b.close();
        body(b, 12, 72, color);
        int key = color == LIGHT ? 0xFF6B6F7C : 0xFF08080A;
        if (offset) {
            stick(27, 29, 7, 0xFF4B4D57);
            cross(41, 43, 5.4f, key);
            stick(69, 43, 7, 0xFF4B4D57);
            four(83, 29, 6.4f, 3, 0xFFF2B632, 0xFFE84B4B, 0xFF55B948, 0xFF3F7BE0);
            dot(55, 25, 4.4f, accent);
        } else {
            cross(26, 30, 6.4f, 0xFF4B4D57);
            four(84, 30, 6.6f, 3, 0xFF45C49C, 0xFFE8606A, 0xFF6C9BEA, 0xFFD886C4);
            stick(41, 44, 7, 0xFF4B4D57);
            stick(69, 44, 7, 0xFF4B4D57);
            bar(43, 21, 24, 11, 2.5f, accent);
        }
    }

    // ---- Otros ----

    private void arcade() {
        Path b = new Path();
        b.moveTo(32, 2);
        b.lineTo(78, 2);
        b.lineTo(80, 18);
        b.lineTo(77, 40);
        b.lineTo(86, 49);
        b.lineTo(83, 75);
        b.lineTo(27, 75);
        b.lineTo(24, 49);
        b.lineTo(33, 40);
        b.lineTo(30, 18);
        b.close();
        body(b, 2, 75, DARK);
        bar(34, 5, 42, 10, 2, accent);
        bar(40, 9, 30, 2, 1, 0xC0FFFFFF);
        screen(38, 19, 34, 21, accent);
        Path t = new Path();
        t.moveTo(33, 43);
        t.lineTo(77, 43);
        t.lineTo(84, 51);
        t.lineTo(26, 51);
        t.close();
        body(t, 43, 51, 0xFF4B4D57);
        bar(39, 40, 1.8f, 7, .9f, GREY);
        dot(39.9f, 40, 2.8f, 0xFFE8434F);
        for (int i = 0; i < 3; i++) dot(57 + i * 6.5f, 47, 2, i == 0 ? 0xFFFFD257 : i == 1 ? 0xFF58B4F0 : 0xFF6CCB3F);
        bar(46, 57, 18, 13, 2, BLACK);
        bar(50, 60, 2, 5, 1, accent);
        bar(58, 60, 2, 5, 1, accent);
    }

    private void pc() {
        // Torre
        box(80, 8, 27, 65, 3.5f, BLACK);
        for (int i = 0; i < 2; i++) {
            float y = 25 + i * 22;
            dot(93.5f, y, 9, 0xFF08080A);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.8f);
            p.setColor(i == 0 ? accent : 0xFFB45CFF);
            c.drawCircle(93.5f, y, 7.4f, p);
            dot(93.5f, y, 2.2f, p.getColor());
        }
        bar(86, 64, 15, 2, 1, accent);
        // Monitor
        bar(34, 58, 12, 11, 0, 0xFF32343E);
        box(24, 67, 32, 6, 3, 0xFF3A3C46);
        box(3, 6, 74, 54, 4, BLACK);
        screen(7, 10, 66, 44, accent);
        // Mando en pantalla
        c.save();
        c.translate(20, 16);
        c.scale(.36f, .4f);
        flat(0xF2FFFFFF);
        Path b = new Path();
        b.addRoundRect(8, 16, 102, 66, new float[]{26, 26, 26, 26, 30, 30, 30, 30}, Path.Direction.CW);
        c.drawPath(b, p);
        int ink = mix(accent, Color.BLACK, .55f);
        cross(34, 40, 11, ink);
        dot(70, 47, 6, ink);
        dot(84, 34, 6, ink);
        c.restore();
    }

    private void crt() {
        box(22, 2, 66, 52, 5, 0xFFD9D3C2);
        screen(30, 9, 50, 36, 0xFF1C4A33);
        flat(0xFF7CF29A);
        Path t = new Path();
        t.moveTo(36, 18);
        t.lineTo(43, 24);
        t.lineTo(36, 30);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        c.drawPath(t, p);
        bar(47, 29, 12, 3, 0, 0xFF7CF29A);
        box(12, 57, 86, 17, 3, 0xFFCBC4B1);
        bar(60, 62, 30, 3, 1.5f, 0xFF4B4D57);
        dot(20, 65, 2, 0xFF7CF29A);
    }

    private void keyboard() {
        box(4, 22, 102, 48, 6, 0xFFCFC7B4);
        for (int r = 0; r < 4; r++)
            for (int k = 0; k < 11; k++) bar(11 + k * 7.3f + r * 1.5f, 32 + r * 7.2f, 5.9f, 5.7f, 1.2f, r == 0 && k > 8 ? accent : 0xFF4B4538);
        bar(30, 61.5f, 48, 5, 1.2f, 0xFF4B4538);
        for (int i = 0; i < 4; i++) bar(80 + i * 5, 26, 4, 2, 0, new int[]{0xFFE8434F, 0xFFFFC53D, 0xFF55B948, 0xFF3F7BE0}[i]);
    }

    private void cartridge() {
        Path b = new Path();
        b.addRoundRect(26, 3, 84, 73, new float[]{6, 6, 6, 6, 2, 2, 2, 2}, Path.Direction.CW);
        body(b, 3, 73, 0xFF3A3C46);
        for (int i = 0; i < 4; i++) bar(33 + i * 12, 7, 8, 2, 1, 0x60000000);
        screen(33, 15, 44, 38, accent);
        dot(55, 34, 9, 0x40FFFFFF);
        dot(55, 34, 5, 0xE0FFFFFF);
        for (int i = 0; i < 7; i++) bar(35 + i * 6, 64, 4, 9, .8f, 0xFFD9B45A);
    }

    private void star() {
        Path s = new Path();
        for (int i = 0; i < 10; i++) {
            double a = Math.PI * i / 5 - Math.PI / 2;
            float r = i % 2 == 0 ? 33 : 15.5f;
            float x = 64 + (float) Math.cos(a) * r, y = 41 + (float) Math.sin(a) * r;
            if (i == 0) s.moveTo(x, y);
            else s.lineTo(x, y);
        }
        s.close();
        shade(accent, 8, 70);
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        p.setStrokeWidth(6);
        p.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(s, p);
    }

    private void grid() {
        int[] col = {0xFFFF5470, 0xFFFFC53D, 0xFF3DDC84, 0xFF58B4F0, 0xFF7A6BFF, 0xFFFF8A3D, 0xFF3EC6F0, 0xFFE4E6EC, 0xFFB45CFF};
        for (int i = 0; i < 9; i++) box(37 + i % 3 * 24, 3 + i / 3 * 24, 20, 20, 6, col[i]);
    }

    private void folder() {
        bar(22, 8, 34, 20, 5, mix(accent, Color.BLACK, .35f));
        box(22, 16, 72, 56, 7, accent);
        bar(55.5f, 31, 5, 26, 2.5f, Color.WHITE);
        bar(45, 41.5f, 26, 5, 2.5f, Color.WHITE);
    }
}
