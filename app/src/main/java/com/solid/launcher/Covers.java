package com.solid.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Imágenes: se decodifican al tamaño exacto al que se pintan, en bitmaps HARDWARE (viven en la GPU, sin copia
 * en el heap) y con un tope fijo de memoria.
 */
final class Covers {
    static final int W = 360, H = 540;
    private static final int CACHE_KB = 20 * 1024, QUEUE = 80;

    static final class Img {
        final int w, h;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        final long born = android.os.SystemClock.uptimeMillis();
        final int kb;

        Img(Bitmap b) {
            w = b.getWidth();
            h = b.getHeight();
            kb = Math.max(1, w * h * 4 / 1024);
            paint.setShader(new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        }
    }

    private final class Job implements Runnable {
        final String key;
        final int width;

        Job(String key, int width) {
            this.key = key;
            this.width = width;
        }

        /** Cada tamaño se guarda aparte: una miniatura no sirve para la cuadrícula. */
        String id() {
            return key + "@" + width;
        }

        @Override
        public void run() {
            Bitmap b = null;
            try {
                b = decode(key, width);
            } catch (Exception | OutOfMemoryError e) {
                // Sin imagen se pinta el marcador.
                Log.w("Solid", "imagen " + key, e);
            }
            Img img = b == null ? null : new Img(b);
            main.post(() -> {
                pending.remove(id());
                if (img != null) {
                    cache.put(id(), img);
                    onReady.run();
                } else {
                    failed.add(id());
                }
            });
        }
    }

    private final Context ctx;
    private final File dir;
    private final Runnable onReady;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Job> pending = new HashMap<>();
    private final Set<String> failed = new HashSet<>();
    private final LruCache<String, Img> cache = new LruCache<>(CACHE_KB) {
        @Override
        protected int sizeOf(String k, Img v) {
            return v.kb;
        }
    };
    /** LIFO: lo último pedido es lo que se está viendo. */
    private final LinkedBlockingDeque<Runnable> queue = new LinkedBlockingDeque<>() {
        @Override
        public boolean offer(Runnable r) {
            return offerFirst(r);
        }
    };
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 3, TimeUnit.SECONDS, queue);

    Covers(Context c, Runnable onReady) {
        ctx = c.getApplicationContext();
        dir = new File(c.getFilesDir(), "covers");
        dir.mkdirs();
        this.onReady = onReady;
        pool.allowCoreThreadTimeOut(true);
    }

    /** Claves: nombre de fichero de carátula, "app:paquete/actividad", "art:sistema" o "https://…". */
    Img get(String key, int width) {
        if (key == null) return null;
        String id = key + "@" + width;
        Img img = cache.get(id);
        if (img != null) return img;
        if (!pending.containsKey(id) && !failed.contains(id)) {
            Job j = new Job(key, width);
            pending.put(id, j);
            pool.execute(j);
            if (queue.size() > QUEUE && queue.pollLast() instanceof Job old) pending.remove(old.id());
        }
        return null;
    }

    void clear() {
        for (Runnable r; (r = queue.poll()) != null; ) if (r instanceof Job j) pending.remove(j.id());
        cache.evictAll();
        failed.clear();
    }

    private Bitmap decode(String key, int width) throws Exception {
        if (key.startsWith("app:")) {
            Drawable d;
            try {
                d = ctx.getPackageManager().getActivityIcon(ComponentName.unflattenFromString(key.substring(4)));
            } catch (PackageManager.NameNotFoundException e) {
                return null;
            }
            Bitmap b = Bitmap.createBitmap(width, width, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, width, width);
            d.draw(new Canvas(b));
            Bitmap hw = b.copy(Bitmap.Config.HARDWARE, false);
            b.recycle();
            return hw;
        }
        if (key.startsWith("art:")) {
            Bitmap b = Bitmap.createBitmap(width, width * Art.H / Art.W, Bitmap.Config.ARGB_8888);
            Art.draw(new Canvas(b), key.substring(4), width);
            Bitmap hw = b.copy(Bitmap.Config.HARDWARE, false);
            b.recycle();
            return hw;
        }
        ImageDecoder.Source src = key.startsWith("http")
                ? ImageDecoder.createSource(ByteBuffer.wrap(Sgdb.download(key)))
                : ImageDecoder.createSource(new File(dir, key));
        return ImageDecoder.decodeBitmap(src, (dec, info, s) -> {
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            if (w > width) dec.setTargetSize(width, Math.max(1, Math.round((float) h * width / w)));
        });
    }

    /** Recorta a 2:3, reduce y guarda. Devuelve el nombre del fichero. */
    String store(byte[] data) throws IOException {
        return store(ImageDecoder.createSource(ByteBuffer.wrap(data)));
    }

    String store(Uri uri) throws IOException {
        return store(ImageDecoder.createSource(ctx.getContentResolver(), uri));
    }

    private String store(ImageDecoder.Source src) throws IOException {
        Bitmap b = ImageDecoder.decodeBitmap(src, (dec, info, s) -> {
            int w = info.getSize().getWidth(), h = info.getSize().getHeight();
            float k = Math.max((float) W / w, (float) H / h);
            int tw = Math.max(W, Math.round(w * k)), th = Math.max(H, Math.round(h * k));
            dec.setTargetSize(tw, th);
            int x = (tw - W) / 2, y = (th - H) / 2;
            dec.setCrop(new Rect(x, y, x + W, y + H));
            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        ByteArrayOutputStream out = new ByteArrayOutputStream(65536);
        b.compress(Bitmap.CompressFormat.WEBP_LOSSY, 86, out);
        b.recycle();
        String name = java.util.UUID.randomUUID() + ".webp";
        try (FileOutputStream f = new FileOutputStream(new File(dir, name))) {
            out.writeTo(f);
        }
        return name;
    }

    void delete(String name) {
        if (name == null) return;
        new File(dir, name).delete();
    }
}
