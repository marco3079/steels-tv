package br.steels.tv;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Atualização pelo GitHub: a versão é o commit.
 * A cada commit no ramo main, o GitHub Actions compila o APK e publica na release "latest"
 * junto com um versao.json (commit, data, mensagem, numero). Aqui a TV compara o commit
 * instalado (Version.COMMIT) com o publicado, lista os commits que faltam, baixa e instala.
 */
class Update {

    static final String ACTION_STATUS = "br.steels.tv.INSTALL_STATUS";

    static class Info {
        String commit, data, mensagem, erro;
        int numero;
        /** Commits que faltam aqui, do mais novo para o mais antigo: {sha curto, mensagem}. */
        List<String[]> novidades = new ArrayList<>();

        boolean temNova() {
            return commit != null && !commit.equals(Version.COMMIT);
        }
    }

    interface Progress {
        void on(int percent);
    }

    static String base() {
        return "https://github.com/" + Version.REPO + "/releases/download/latest/";
    }

    static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "SteelsTV");
        c.setRequestProperty("Accept", "application/vnd.github+json, */*");
        int code = c.getResponseCode();
        if (code != 200) throw new IOException("o GitHub respondeu " + code);
        return c;
    }

    static String get(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Consulta o GitHub. Nunca lança: o erro volta em Info.erro. */
    static Info check() {
        Info i = new Info();
        try {
            JSONObject v = new JSONObject(get(base() + "versao.json"));
            i.commit = v.getString("commit");
            i.data = v.optString("data", "");
            i.mensagem = v.optString("mensagem", "");
            i.numero = v.optInt("numero", 0);
        } catch (Exception e) {
            i.erro = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return i;
        }
        if (i.temNova() && Version.COMMIT.length() == 40) {
            try { // lista do que mudou; se falhar, a atualização continua disponível
                JSONObject cmp = new JSONObject(get("https://api.github.com/repos/" + Version.REPO
                        + "/compare/" + Version.COMMIT + "..." + i.commit));
                JSONArray a = cmp.getJSONArray("commits");
                for (int j = a.length() - 1; j >= 0 && i.novidades.size() < 8; j--) {
                    JSONObject o = a.getJSONObject(j);
                    String msg = o.getJSONObject("commit").getString("message");
                    int nl = msg.indexOf('\n');
                    i.novidades.add(new String[]{o.getString("sha").substring(0, 7), nl > 0 ? msg.substring(0, nl) : msg});
                }
            } catch (Exception ignored) {
            }
        }
        if (i.temNova() && i.novidades.isEmpty() && i.mensagem != null && !i.mensagem.isEmpty()) {
            i.novidades.add(new String[]{i.commit.substring(0, Math.min(7, i.commit.length())), i.mensagem});
        }
        return i;
    }

    static File download(Context ctx, Progress p) throws IOException {
        File out = new File(ctx.getCacheDir(), "SteelsTV.apk");
        HttpURLConnection c = open(base() + "SteelsTV.apk");
        long total = c.getContentLength(), done = 0;
        try (InputStream in = c.getInputStream(); OutputStream o = new FileOutputStream(out)) {
            byte[] buf = new byte[16384];
            int n, last = -1;
            while ((n = in.read(buf)) > 0) {
                o.write(buf, 0, n);
                done += n;
                int pct = total > 0 ? (int) (done * 100 / total) : 0;
                if (pct != last) {
                    last = pct;
                    p.on(pct);
                }
            }
        } finally {
            c.disconnect();
        }
        if (out.length() < 10000) throw new IOException("arquivo baixado incompleto");
        return out;
    }

    /** Entrega o APK ao instalador do sistema; o resultado chega por broadcast ACTION_STATUS. */
    static void install(Context ctx, File apk) throws IOException {
        PackageInstaller pi = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(ctx.getPackageName());
        int id = pi.createSession(params);
        PackageInstaller.Session s = pi.openSession(id);
        try (OutputStream o = s.openWrite("SteelsTV.apk", 0, apk.length()); InputStream in = new FileInputStream(apk)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            s.fsync(o);
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 /* FLAG_MUTABLE */ : 0);
        PendingIntent pend = PendingIntent.getBroadcast(ctx, id,
                new Intent(ACTION_STATUS).setPackage(ctx.getPackageName()), flags);
        s.commit(pend.getIntentSender());
        s.close();
    }
}
