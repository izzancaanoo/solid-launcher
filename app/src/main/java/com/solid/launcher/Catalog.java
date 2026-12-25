package com.solid.launcher;

import android.content.Context;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Sistemas, extensiones y comandos de emuladores (datos de ES-DE). Solo se carga cuando hace falta. */
final class Catalog {
    static final class Cmd {
        String label;
        /** Core de libretro; null si es un emulador independiente. */
        String core;
        String tpl;

        /** Clave del emulador en {@link #emus}; null para apps Android nativas. */
        String emu() {
            if (core != null) return "RETROARCH";
            return tpl.startsWith("%EMULATOR_") ? tpl.substring(10, tpl.indexOf('%', 1)) : null;
        }

        String title() {
            return core != null ? "RetroArch · " + label : label;
        }
    }

    static final class Sys {
        String id, name;
        Set<String> ext;
        final List<Cmd> cmds = new ArrayList<>();
    }

    final Map<String, Sys> systems = new LinkedHashMap<>();
    final Map<String, String[]> emus = new HashMap<>();
    private final Map<String, String> alias = new HashMap<>();

    /** Ficheros que GameNative crea por cada juego instalado (dentro llevan su ID) y la tienda de cada uno. */
    static final Map<String, String> NATIVE = Map.of("steam", "STEAM", "epic", "EPIC", "gog", "GOG",
            "amazon", "AMAZON", "pcgame", "CUSTOM_GAME");
    /** Juegos de Switch ya construidos por Peanuts Native: su acceso directo (.nutshell) o el juego empaquetado (.nup). */
    static final Set<String> PEANUTS = Set.of("nutshell", "nup");
    private static final Set<String> PC = Set.of("windows", "steam", "epic");

    private static Catalog instance;

    static synchronized Catalog get(Context c) {
        if (instance == null) instance = new Catalog(c);
        return instance;
    }

    static synchronized void release() {
        instance = null;
    }

    private Catalog(Context c) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("catalog.txt")), 16384)) {
            Sys sys = null;
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = line.split("\t");
                switch (f[0]) {
                    case "S" -> {
                        sys = new Sys();
                        sys.id = f[1];
                        sys.name = Look.name(f[1], f[2]);
                        sys.ext = new HashSet<>(Arrays.asList(f[3].split(" ")));
                        systems.put(sys.id, sys);
                        alias.putIfAbsent(norm(f[2]), sys.id);
                        alias.putIfAbsent(norm(sys.name), sys.id);
                    }
                    case "R", "C" -> {
                        Cmd cmd = new Cmd();
                        cmd.label = f[1];
                        if (f[0].equals("R")) cmd.core = f[2];
                        else cmd.tpl = f[2];
                        sys.cmds.add(cmd);
                    }
                    case "E" -> emus.put(f[1], f[2].split(" "));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        // Sea cual sea la carpeta de PC que se elija en GameNative, sus juegos aparecen.
        for (String id : new String[]{"windows", "steam", "epic", "pc", "dos"}) systems.get(id).ext.addAll(NATIVE.keySet());
        systems.get("switch").ext.addAll(PEANUTS);
        for (String id : systems.keySet()) alias.put(norm(id), id);
        String[] extra = {"3ds", "n3ds", "ds", "nds", "gamecube", "gc", "ngc", "gc", "ps1", "psx", "psone", "psx",
                "playstation1", "psx", "vita", "psvita", "nsw", "switch", "ns", "switch", "dc", "dreamcast",
                "md", "megadrive", "gg", "gamegear", "sms", "mastersystem", "superfamicom", "sfc", "supernintendo", "snes",
                "gameboy", "gb", "gameboycolor", "gbc", "gameboyadvance", "gba", "ss", "saturn", "pce", "pcengine",
                "vb", "virtualboy", "ws", "wonderswan", "wsc", "wonderswancolor", "fbn", "fbneo", "x360", "xbox360",
                "lynx", "atarilynx", "jaguar", "atarijaguar", "a2600", "atari2600", "nintendo", "nes", "32x", "sega32x",
                "winlator", "windows", "pcgames", "windows", "msdos", "dos", "neogeopocket", "ngp",
                "neogeopocketcolor", "ngpc", "playstationportable", "psp"};
        for (int i = 0; i < extra.length; i += 2) alias.putIfAbsent(extra[i], extra[i + 1]);
    }

    /** Va en la carpeta PC, esté donde esté el fichero. */
    static boolean pc(Library.Game g) {
        return !g.folder.android() && (PC.contains(g.folder.system) || NATIVE.containsKey(Scanner.ext(g.id)));
    }

    static boolean peanuts(Library.Game g) {
        return !g.folder.android() && PEANUTS.contains(Scanner.ext(g.id));
    }

    /** Carpeta en la que puede haber juegos de PC. */
    static boolean pc(Library.Folder f) {
        return PC.contains(f.system) || "pc".equals(f.system) || "dos".equals(f.system);
    }

    /** Paquetes de todos los emuladores conocidos. */
    Set<String> packages() {
        Set<String> out = new HashSet<>();
        out.add(Launch.PEANUTS.getPackageName());
        for (String[] entries : emus.values()) for (String e : entries) out.add(e.substring(0, e.indexOf('/')));
        return out;
    }

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Reconoce el sistema por el nombre de la carpeta. */
    Sys match(String folderName) {
        String id = alias.get(norm(folderName));
        return id == null ? null : systems.get(id);
    }
}
