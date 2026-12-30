package com.nazrulfajar.bloodwave;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Bounded memory/disk cover loader for YouTube Music video ids. */
final class Artwork {
    private static final int MAX_BYTES = 1536 * 1024;
    private static final int TARGET_PX = 320;
    private static final int DISK_LIMIT = 160;
    private static final int DISK_TRIM_TO = 120;
    private static final String TAG_PREFIX = "bw.art:";
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(18 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return Math.max(1, value.getByteCount() / 1024);
        }
    };
    private static final Set<String> LOADING = Collections.synchronizedSet(new HashSet<String>());
    private static final Set<String> FAILED = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "bw-artwork");
        thread.setDaemon(true);
        return thread;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Artwork() {}

    static boolean validId(String id) {
        if (id == null || id.isEmpty() || id.length() > 64) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    static void clear(TextView view) {
        if (view != null) view.setTag(TAG_PREFIX);
    }

    static void bind(Context context, TextView view, String videoId, int radiusDp) {
        if (context == null || view == null) return;
        String key = validId(videoId) ? videoId : "";
        view.setTag(TAG_PREFIX + key);
        if (key.isEmpty()) return;
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            apply(context, view, cached, radiusDp);
            return;
        }
        if (FAILED.contains(key)) return;
        boolean launch = false;
        synchronized (LOADING) {
            if (!LOADING.contains(key)) {
                LOADING.add(key);
                launch = true;
            }
        }
        if (!launch) return;
        final Context app = context.getApplicationContext();
        final String id = key;
        POOL.execute(() -> {
            Bitmap bitmap = load(app, id);
            LOADING.remove(id);
            if (bitmap != null) {
                CACHE.put(id, bitmap);
            } else {
                if (FAILED.size() >= 512) FAILED.clear();
                FAILED.add(id);
            }
            MAIN.post(() -> {
                if (bitmap == null) return;
                Object tag = view.getTag();
                if (tag instanceof String && (TAG_PREFIX + id).equals(tag)) {
                    apply(app, view, bitmap, radiusDp);
                }
            });
        });
    }

    private static void apply(Context context, TextView view, Bitmap bitmap, int radiusDp) {
        view.setText("");
        float radius = radiusDp * context.getResources().getDisplayMetrics().density;
        view.setBackground(new CoverDrawable(bitmap, radius));
    }

    private static Bitmap load(Context context, String id) {
        File dir = new File(context.getCacheDir(), "artwork");
        File file = new File(dir, id + ".img");
        if (file.isFile()) {
            byte[] cached = readBounded(file);
            if (cached != null) {
                Bitmap bitmap = decode(cached);
                if (bitmap != null) return bitmap;
            }
            file.delete();
        }
        String[] urls = {
            "https://i.ytimg.com/vi/" + id + "/maxresdefault.jpg",
            "https://i.ytimg.com/vi/" + id + "/mqdefault.jpg"
        };
        for (String url : urls) {
            byte[] data = fetch(url);
            if (data == null) continue;
            Bitmap bitmap = decode(data);
            if (bitmap == null) continue;
            save(dir, file, data);
            return bitmap;
        }
        return null;
    }

    private static byte[] fetch(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(6000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 BloodWave");
            if (connection.getResponseCode() != 200) return null;
            String type = connection.getContentType();
            if (type != null && !type.toLowerCase(java.util.Locale.US).startsWith("image/")) return null;
            if (connection.getContentLengthLong() > MAX_BYTES) return null;
            InputStream in = connection.getInputStream();
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > MAX_BYTES) return null;
                    out.write(buffer, 0, n);
                }
                return out.size() == 0 ? null : out.toByteArray();
            } finally {
                in.close();
            }
        } catch (Exception failure) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static byte[] readBounded(File file) {
        if (file.length() <= 0 || file.length() > MAX_BYTES) return null;
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() + n > MAX_BYTES) return null;
                out.write(buffer, 0, n);
            }
            return out.toByteArray();
        } catch (Exception failure) {
            return null;
        }
    }

    private static void save(File dir, File file, byte[] data) {
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            File temp = new File(dir, file.getName() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(temp)) {
                out.write(data);
            }
            if (file.exists()) file.delete();
            if (!temp.renameTo(file)) temp.delete();
            trim(dir);
        } catch (Exception ignored) {}
    }

    private static void trim(File dir) {
        File[] files = dir.listFiles();
        if (files == null || files.length <= DISK_LIMIT) return;
        List<File> images = new ArrayList<File>();
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".img")) images.add(f);
        }
        if (images.size() <= DISK_LIMIT) return;
        Collections.sort(images, new Comparator<File>() {
            @Override public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });
        for (int i = 0; i < images.size() - DISK_TRIM_TO; i++) images.get(i).delete();
    }

    private static Bitmap decode(byte[] data) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            int w = bounds.outWidth, h = bounds.outHeight;
            if (w <= 0 || h <= 0 || w > 4096 || h > 4096) return null;
            if ((long) w * (long) h > 6000000L) return null;
            int sample = 1;
            int longest = Math.max(w, h);
            while (longest / sample > 640) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap decoded = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (decoded == null) return null;
            int side = Math.min(decoded.getWidth(), decoded.getHeight());
            if (side <= 0) {
                decoded.recycle();
                return null;
            }
            int x = (decoded.getWidth() - side) / 2;
            int y = (decoded.getHeight() - side) / 2;
            Bitmap crop = (side == decoded.getWidth() && side == decoded.getHeight())
                ? decoded : Bitmap.createBitmap(decoded, x, y, side, side);
            Bitmap out = side == TARGET_PX ? crop : Bitmap.createScaledBitmap(crop, TARGET_PX, TARGET_PX, true);
            if (crop != decoded && crop != out) crop.recycle();
            if (decoded != out && decoded != crop) decoded.recycle();
            return out;
        } catch (Throwable failure) {
            return null;
        }
    }

    private static final class CoverDrawable extends Drawable {
        private final Bitmap bitmap;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final BitmapShader shader;
        private final Matrix matrix = new Matrix();
        private final RectF rect = new RectF();
        private final float radius;

        CoverDrawable(Bitmap bitmap, float radius) {
            this.bitmap = bitmap;
            this.radius = radius;
            this.shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            this.paint.setShader(shader);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty() || bitmap == null) return;
            rect.set(bounds);
            float bw = bounds.width(), bh = bounds.height();
            float scale = Math.max(bw / bitmap.getWidth(), bh / bitmap.getHeight());
            float dx = bounds.left + (bw - bitmap.getWidth() * scale) * 0.5f;
            float dy = bounds.top + (bh - bitmap.getHeight() * scale) * 0.5f;
            matrix.setScale(scale, scale);
            matrix.postTranslate(dx, dy);
            shader.setLocalMatrix(matrix);
            canvas.drawRoundRect(rect, radius, radius, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
