package com.solid.launcher;

import android.content.Context;
import android.util.AtomicFile;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Carpetas y juegos, en un único fichero binario. Solo se modifica desde el hilo principal. */
final class Library {
    static final int FAV = 1, HIDDEN = 2, MISSING = 4;
    static final String ANDROID = "android";
    private static final int VERSION = 1;

    static final class Game {
        Folder folder;
        /** docId de SAF, o "paquete/actividad" en los juegos Android. */
        String id;
        String name;
        String custom;
        String emu;
        String cover;
        int flags;
        long last;
        /** Ya se buscó carátula automática y no había. */
        boolean tried;

        String title() {
            return custom != null ? custom : name;
        }

        boolean is(int f) {
            return (flags & f) != 0;
        }

        boolean visible() {
            return (flags & (HIDDEN | MISSING)) == 0;
        }
    }

    static final class Folder {
        /** URI del árbol con permiso persistente (null en la carpeta Android). */
        String tree;
        /** docId de la carpeta. */
        String id;
        String name;
        String system;
        String emu;
        /** 0 = la decide el sistema, 1 = principal, 2 = secundaria. */
        int display;
        boolean hidden;
        long mtime;
        List<Game> games = new ArrayList<>();

        List<Game> visible() {
            List<Game> l = new ArrayList<>(games.size());
            for (Game g : games) if (g.visible()) l.add(g);
            return l;
        }

        /** Los que se ven en esta carpeta: los de PC tienen la suya. */
        List<Game> own() {
            List<Game> l = visible();
            l.removeIf(Catalog::pc);
            return l;
        }

        boolean android() {
            return ANDROID.equals(id);
        }
    }

    /** Resultado de escanear un fichero. */
    record Found(String id, String name) {}

    final List<Folder> folders = new ArrayList<>();
    /** Carpetas raíz (URI de árbol): sus subcarpetas se detectan solas. */
    final List<String> roots = new ArrayList<>();
    private final AtomicFile file;

    Library(Context c) {
        file = new AtomicFile(new File(c.getFilesDir(), "library.bin"));
        if (!file.getBaseFile().exists()) return;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(file.openRead(), 32768))) {
            if (in.readInt() != VERSION) return;
            for (int n = in.readInt(); n > 0; n--) roots.add(in.readUTF());
            for (int n = in.readInt(); n > 0; n--) {
                Folder f = new Folder();
                f.tree = str(in);
                f.id = str(in);
                f.name = str(in);
                f.system = str(in);
                f.emu = str(in);
                f.display = in.readByte();
                f.hidden = in.readBoolean();
                f.mtime = in.readLong();
                int count = in.readInt();
                f.games = new ArrayList<>(count);
                for (; count > 0; count--) {
                    Game g = new Game();
                    g.folder = f;
                    g.id = str(in);
                    g.name = str(in);
                    g.custom = str(in);
                    g.emu = str(in);
                    g.cover = str(in);
                    g.flags = in.readByte();
                    g.last = in.readLong();
                    g.tried = in.readBoolean();
                    f.games.add(g);
                }
                folders.add(f);
            }
        } catch (IOException e) {
            // Conserva una copia en vez de machacarla en el próximo guardado.
            file.getBaseFile().renameTo(new File(c.getFilesDir(), "library.bad"));
        }
    }

    void save() {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(65536);
        FileOutputStream os = null;
        try {
            DataOutputStream out = new DataOutputStream(buf);
            out.writeInt(VERSION);
            out.writeInt(roots.size());
            for (String r : roots) out.writeUTF(r);
            out.writeInt(folders.size());
            for (Folder f : folders) {
                str(out, f.tree);
                str(out, f.id);
                str(out, f.name);
                str(out, f.system);
                str(out, f.emu);
                out.writeByte(f.display);
                out.writeBoolean(f.hidden);
                out.writeLong(f.mtime);
                out.writeInt(f.games.size());
                for (Game g : f.games) {
                    str(out, g.id);
                    str(out, g.name);
                    str(out, g.custom);
                    str(out, g.emu);
                    str(out, g.cover);
                    out.writeByte(g.flags);
                    out.writeLong(g.last);
                    out.writeBoolean(g.tried);
                }
            }
            os = file.startWrite();
            buf.writeTo(os);
            file.finishWrite(os);
        } catch (IOException e) {
            if (os != null) file.failWrite(os);
        }
    }

    private static String str(DataInputStream in) throws IOException {
        return in.readBoolean() ? in.readUTF() : null;
    }

    private static void str(DataOutputStream out, String s) throws IOException {
        out.writeBoolean(s != null);
        if (s != null) out.writeUTF(s);
    }

    Folder find(String id) {
        for (Folder f : folders) if (f.id.equals(id)) return f;
        return null;
    }

    /** Aplica un escaneo conservando las ediciones; lo que ya no está pero tiene datos se guarda como ausente. */
    static void merge(Folder f, List<Found> found) {
        Map<String, Game> old = new HashMap<>();
        for (Game g : f.games) old.put(g.id, g);
        List<Game> games = new ArrayList<>(found.size());
        for (Found x : found) {
            Game g = old.remove(x.id);
            if (g == null) {
                g = new Game();
                g.folder = f;
                g.id = x.id;
            }
            g.name = x.name;
            g.flags &= ~MISSING;
            games.add(g);
        }
        for (Game g : old.values()) {
            if (g.custom != null || g.emu != null || g.cover != null || g.last != 0 || (g.flags & (FAV | HIDDEN)) != 0) {
                g.flags |= MISSING;
                games.add(g);
            }
        }
        f.games = games;
        sort(f);
    }

    static void sort(Folder f) {
        f.games.sort(Comparator.comparing(Game::title, String.CASE_INSENSITIVE_ORDER));
    }

    private static final Pattern TAGS = Pattern.compile("\\s*[(\\[][^)\\]]*[)\\]]");
    private static final Pattern NUMBER = Pattern.compile("^\\d{4} ?- ?");
    private static final Pattern THE = Pattern.compile("^(.*?), (The|A|An|El|La|Los|Las|Le|Les|Der|Die|Das)\\b(.*)$");

    /** "0123 - Legend of Zelda, The - Foo (Europe) [!].nds" → "The Legend of Zelda - Foo" */
    static String clean(String file) {
        int dot = file.lastIndexOf('.');
        String s = dot > 0 ? file.substring(0, dot) : file;
        String t = TAGS.matcher(s).replaceAll("");
        t = NUMBER.matcher(t).replaceFirst("").replaceAll("[™®©]", "").replaceAll("[_\\s]+", " ").trim();
        t = THE.matcher(t).replaceFirst("$2 $1$3").trim();
        return t.isEmpty() ? s : t;
    }
}
