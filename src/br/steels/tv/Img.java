package br.steels.tv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Carrega capas da internet com pouco uso de memória: reduz na leitura, guarda em disco e num cache pequeno. */
class Img {

    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(10 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) {
            return b.getByteCount();
        }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void load(Context ctx, final String url, final ImageView iv, final int widthPx) {
        iv.setTag(url);
        if (url == null || url.isEmpty()) return;
        Bitmap hit = MEM.get(url);
        if (hit != null) {
            iv.setImageBitmap(hit);
            return;
        }
        final File file = new File(ctx.getCacheDir(), "capa_" + Integer.toHexString(url.hashCode()) + ".jpg");
        POOL.execute(() -> {
            try {
                if (!file.exists() || file.length() == 0) {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    File tmp = new File(file.getPath() + ".tmp");
                    try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(tmp)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    } finally {
                        c.disconnect();
                    }
                    if (!tmp.renameTo(file)) return;
                }
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getPath(), o);
                int sample = 1;
                while (o.outWidth / (sample * 2) >= widthPx) sample *= 2;
                o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                o.inDither = true;
                final Bitmap b = BitmapFactory.decodeFile(file.getPath(), o);
                if (b == null) {
                    file.delete();
                    return;
                }
                MEM.put(url, b);
                MAIN.post(() -> {
                    if (url.equals(iv.getTag())) iv.setImageBitmap(b);
                });
            } catch (Exception ignored) {
            }
        });
    }
}
