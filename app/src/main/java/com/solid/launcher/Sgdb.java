package com.solid.launcher;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Cliente mínimo de SteamGridDB (API v2). Bloqueante: usar fuera del hilo principal. */
final class Sgdb {
    static String base = "https://www.steamgriddb.com/api/v2/";
    static String steam = "https://cdn.cloudflare.steamstatic.com/steam/apps/";
    private static final int MAX_BYTES = 12 << 20;

    record Match(int id, String name) {}

    record Grid(String url, String thumb) {}

    /** Error con mensaje para mostrar; fatal si no tiene sentido seguir con más juegos. */
    static final class ApiException extends IOException {
        final boolean fatal;

        ApiException(String m, boolean fatal) {
            super(m);
            this.fatal = fatal;
        }
    }

    private Sgdb() {}

    static List<Match> search(String key, String name) throws IOException {
        List<Match> out = new ArrayList<>();
        String want = Catalog.norm(name);
        try {
            JSONArray a = api(key, "search/autocomplete/" + Uri.encode(name.replace('/', ' ')));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Match m = new Match(o.getInt("id"), o.optString("name"));
                // El nombre exacto, primero.
                if (Catalog.norm(m.name).equals(want) && (out.isEmpty() || !Catalog.norm(out.get(0).name).equals(want)))
                    out.add(0, m);
                else out.add(m);
            }
        } catch (JSONException e) {
            throw new ApiException("Respuesta inesperada de SteamGridDB", false);
        }
        return out;
    }

    static List<Grid> grids(String key, int game) throws IOException {
        List<Grid> out = new ArrayList<>();
        try {
            JSONArray a = api(key, "grids/game/" + game
                    + "?dimensions=600x900,342x482,660x930&types=static&nsfw=false&humor=false");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String url = o.getString("url");
                out.add(new Grid(url, o.optString("thumb", url)));
            }
        } catch (JSONException e) {
            throw new ApiException("Respuesta inesperada de SteamGridDB", false);
        }
        return out;
    }

    private static JSONArray api(String key, String path) throws IOException, JSONException {
        HttpURLConnection c = open(base + path);
        try {
            c.setRequestProperty("Authorization", "Bearer " + key);
            int code = c.getResponseCode();
            if (code == 401 || code == 403) throw new ApiException("SteamGridDB rechaza la clave API", true);
            if (code == 404) return new JSONArray();
            if (code == 429) throw new ApiException("SteamGridDB pide esperar un poco", true);
            if (code != 200) throw new ApiException("SteamGridDB: error " + code, code >= 500);
            JSONArray a = new JSONObject(new String(read(c), StandardCharsets.UTF_8)).optJSONArray("data");
            return a == null ? new JSONArray() : a;
        } finally {
            c.disconnect();
        }
    }

    /** Carátula oficial de Steam: no necesita clave. */
    static String steamCover(int app) {
        return steam + app + "/library_600x900.jpg";
    }

    static byte[] download(String url) throws IOException {
        HttpURLConnection c = open(url);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            return read(c);
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "SolidLauncher/1.0");
        return c;
    }

    private static byte[] read(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
            byte[] buf = new byte[16384];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new IOException("Imagen demasiado grande");
            }
            return out.toByteArray();
        }
    }
}
