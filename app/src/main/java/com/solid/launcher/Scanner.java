package com.solid.launcher;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lee carpetas a través de SAF. No toca la biblioteca: devuelve resultados. Usar fuera del hilo principal. */
final class Scanner {
    private static final int MAX_DEPTH = 4;
    private static final Set<String> SKIP = Set.of("bios", "saves", "states", "savestates", "media", "images",
            "covers", "videos", "manuals", "cheats", "textures", "screenshots", "downloaded_images");

    /** Carpetas "dlc", "updates", "DLC & Updates"…: su contenido no son juegos. */
    private static final Set<String> EXTRA = Set.of("dlc", "dlcs", "update", "updates", "upd", "patch", "patches",
            "addon", "addons", "actualizacion", "actualización", "actualizaciones", "parches");
    private static final Set<String> JOIN = Set.of("and", "y", "e", "nsp", "game", "games");
    private static final Pattern EXTRA_TAG = Pattern.compile("(?i)[(\\[](dlcs?|upd|updates?|patch)( ?v?[\\d.]+)?[)\\]]");
    /** ID de título de Switch: los juegos base acaban en 000; updates (800) y DLC, no. */
    private static final Pattern TITLE_ID = Pattern.compile("(?i)[(\\[]01[0-9a-f]{11}([0-9a-f]{3})[)\\]]");

    static boolean extraDir(String name) {
        boolean any = false;
        for (String t : name.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (t.isEmpty() || JOIN.contains(t)) continue;
            if (!EXTRA.contains(t)) return false;
            any = true;
        }
        return any;
    }

    static boolean extraFile(String name) {
        if (EXTRA_TAG.matcher(name).find()) return true;
        Matcher m = TITLE_ID.matcher(name);
        return m.find() && !m.group(1).equals("000");
    }

    record Entry(String id, String name, boolean dir, long mtime) {}

    private final ContentResolver cr;

    Scanner(Context c) {
        cr = c.getContentResolver();
    }

    /** Hijos de una carpeta, o null si no se puede leer (SD fuera, permiso perdido…). */
    List<Entry> children(String tree, String docId) {
        Uri uri = DocumentsContract.buildChildDocumentsUriUsingTree(Uri.parse(tree), docId);
        String[] cols = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
                Document.COLUMN_LAST_MODIFIED};
        try (Cursor c = cr.query(uri, cols, null, null, null)) {
            if (c == null) return null;
            List<Entry> out = new ArrayList<>(c.getCount());
            while (c.moveToNext()) {
                String name = c.getString(1);
                if (name == null || name.startsWith(".")) continue;
                out.add(new Entry(c.getString(0), name, Document.MIME_TYPE_DIR.equals(c.getString(2)), c.getLong(3)));
            }
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    long mtime(String tree, String docId) {
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(tree), docId);
        try (Cursor c = cr.query(uri, new String[]{Document.COLUMN_LAST_MODIFIED}, null, null, null)) {
            return c != null && c.moveToFirst() ? c.getLong(0) : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Juegos de una carpeta, o null si no se puede leer. */
    List<Library.Found> games(String tree, String docId, Catalog.Sys sys) {
        List<Library.Found> out = new ArrayList<>();
        return walk(tree, docId, sys, out, 0) ? out : null;
    }

    private boolean walk(String tree, String docId, Catalog.Sys sys, List<Library.Found> out, int depth) {
        List<Entry> list = children(tree, docId);
        if (list == null) return false;

        // Con hojas .cue/.gdi/.ccd/.mds, las pistas sueltas no son juegos; con .m3u, los discos tampoco.
        boolean sheet = false;
        Set<String> inPlaylist = new HashSet<>();
        for (Entry e : list) {
            // Igual que ES-DE: una carpeta con noload.txt se ignora.
            if (e.name.equals("noload.txt")) return true;
            String x = ext(e.name);
            if (x.equals("cue") || x.equals("gdi") || x.equals("ccd") || x.equals("mds")) sheet = true;
            if (x.equals("m3u") && !e.dir) readPlaylist(tree, e.id, inPlaylist);
        }
        for (Entry e : list) {
            String x = ext(e.name);
            boolean match = !x.isEmpty() && sys.ext.contains(x);
            if (e.dir && !match) {
                if (depth < MAX_DEPTH && !SKIP.contains(e.name.toLowerCase(Locale.ROOT)) && !extraDir(e.name)
                        && !walk(tree, e.id, sys, out, depth + 1)) return false;
                continue;
            }
            if (!match || inPlaylist.contains(e.name) || extraFile(e.name)) continue;
            if (sheet && (x.equals("bin") || x.equals("img") || x.equals("raw") || x.equals("sub") || x.equals("mdf"))) continue;
            out.add(new Library.Found(e.id, Library.clean(e.name)));
        }
        return true;
    }

    private void readPlaylist(String tree, String docId, Set<String> names) {
        Uri uri = DocumentsContract.buildDocumentUriUsingTree(Uri.parse(tree), docId);
        try (InputStream in = cr.openInputStream(uri);
             BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
            for (String l; (l = r.readLine()) != null; ) {
                l = l.trim();
                if (!l.isEmpty() && !l.startsWith("#")) names.add(l.substring(l.lastIndexOf('/') + 1));
            }
        } catch (IOException | RuntimeException ignored) {
            // Lista ilegible: se muestran los discos sueltos.
        }
    }

    static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    /** "primary:ROMs/psp" → "/storage/emulated/0/ROMs/psp" */
    static String path(String docId) {
        int i = docId.indexOf(':');
        if (i < 0) return docId;
        String vol = docId.substring(0, i), rel = docId.substring(i + 1);
        String base = vol.equals("primary") ? Environment.getExternalStorageDirectory().getPath() : "/storage/" + vol;
        return rel.isEmpty() ? base : base + "/" + rel;
    }

    /** Último tramo de un docId o ruta. */
    static String leaf(String docId) {
        return docId.substring(Math.max(docId.lastIndexOf('/'), docId.lastIndexOf(':')) + 1);
    }
}
