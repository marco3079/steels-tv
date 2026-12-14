package br.steels.tv;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.CornerPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.StatFs;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Tela inicial "Steel's TV": leve, sem bibliotecas, toda desenhada em código. */
public class Home extends Activity {

    static final int BLUE = 0xFF1F6BFF, WHITE = 0xFFFFFFFF, MUTED = 0xFFAEB5C2, CARD = 0xFF12151C;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    /** Ordem dos apps na linha "Seus Apps". */
    static final String[] FAV = {
            "com.netflix.ninja", "com.google.android.youtube.tv", "com.amazon.amazonvideo.livingroom",
            "com.disney.disneyplus", "com.globo.globotv", "com.crunchyroll.crunchyroid"};
    static final String[] MOVIES = {
            "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus",
            "com.globo.globotv", "com.wbd.stream", "com.hbo.hbonow", "com.apple.atve.androidtv.appletv",
            "com.cbs.ca", "com.google.android.youtube.tv"};
    static final String[] SERIES = {
            "com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.disney.disneyplus",
            "com.globo.globotv", "com.crunchyroll.crunchyroid", "com.wbd.stream", "com.hbo.hbonow",
            "com.apple.atve.androidtv.appletv"};
    static final String[] MENU = {"Início", "Filmes", "Séries", "Animes", "Calendário", "Apps", "Configurações"};
    /** Página que cada item do menu abre (os números das páginas antigas foram mantidos). */
    static final int[] MENU_PAGE = {0, 1, 2, AnimeUi.P_ANIMES, AnimeUi.P_CALENDAR, 3, 4};
    static final int[] MENU_ICON = {Icon.HOME, Icon.FILM, Icon.TV, Icon.STAR, Icon.CALENDAR, Icon.GRID, Icon.GEAR};

    static class AppInfo {
        String pkg, label;
        ComponentName cn;
        Drawable banner, icon;
    }

    float density;
    List<AppInfo> apps = new ArrayList<>();
    FrameLayout content;
    View[] menuViews = new View[MENU.length];
    int page = 0;
    boolean dirty = false;
    TextView timeTv, dateTv;
    Icon wifiIcon;
    SharedPreferences prefs;
    final Handler handler = new Handler();

    final Runnable tick = new Runnable() {
        @Override public void run() {
            updateClock();
            handler.postDelayed(this, 20000);
        }
    };

    final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            dirty = true;
        }
    };

    int dp(float v) {
        return Math.round(v * density);
    }

    // ------------------------------------------------------------------ ciclo de vida

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        density = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("steels", MODE_PRIVATE);
        loadApps();
        anime = new AnimeUi(this);

        FrameLayout root = new FrameLayout(this);
        root.addView(new BgView(this, dp(166)), new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.addView(buildSidebar(), new LinearLayout.LayoutParams(dp(166), MATCH));
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setClipChildren(false);
        main.setClipToPadding(false);
        main.setPadding(dp(26), dp(22), 0, 0);
        main.addView(buildTopBar(), new LinearLayout.LayoutParams(MATCH, dp(34)));
        content = new FrameLayout(this);
        content.setClipChildren(false);
        // as páginas rolam com recorte desligado (para o cartão em foco crescer), então o limite fica aqui
        content.addOnLayoutChangeListener((cv, cl, ct, cr, cb, ol, ot, or, ob) ->
                cv.setClipBounds(new android.graphics.Rect(-dp(14), 0, cr - cl + dp(40), cb - ct + dp(40))));
        main.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1));
        row.addView(main, new LinearLayout.LayoutParams(0, MATCH, 1));
        root.addView(row, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
        registerReceiver(screenReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON));
        registerReceiver(installReceiver, new IntentFilter(Update.ACTION_STATUS));
        handler.postDelayed(animeTick, 40000);
        handler.postDelayed(() -> checkUpdate(false), 25000); // confere atualização sem atrasar a abertura
        unmuteBurst();

        showPage(0);
    }

    @Override protected void onDestroy() {
        unregisterReceiver(pkgReceiver);
        unregisterReceiver(screenReceiver);
        unregisterReceiver(installReceiver);
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (dirty) {
            dirty = false;
            loadApps();
            showPage(page);
        }
        if (page == AnimeUi.P_DETAIL && anime.askWatched) showPage(page);
        handler.removeCallbacks(tick);
        tick.run();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    /** Botão Home do controle com o launcher já aberto: volta para o Início. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (page != 0) showPage(0);
    }

    @Override public void onBackPressed() {
        if (page == 5) showPage(4);
        else if (page == AnimeUi.P_DETAIL) showPage(anime.detailFrom);
        else if (page == AnimeUi.P_FILTER) showPage(AnimeUi.P_ANIMES);
        else if (page == AnimeUi.P_LOGIN) {
            anime.api.stopLogin();
            showPage(AnimeUi.P_ANIMES);
        }
        else if (page != 0) showPage(0); // um launcher nunca fecha
    }

    // ------------------------------------------------------------------ dados

    void loadApps() {
        PackageManager pm = getPackageManager();
        LinkedHashMap<String, AppInfo> m = new LinkedHashMap<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo r : pm.queryIntentActivities(q, 0)) {
                String p = r.activityInfo.packageName;
                if (p.equals(getPackageName()) || m.containsKey(p)) continue;
                AppInfo a = new AppInfo();
                a.pkg = p;
                a.label = String.valueOf(r.loadLabel(pm));
                a.cn = new ComponentName(p, r.activityInfo.name);
                Drawable bn = r.activityInfo.loadBanner(pm);
                if (bn == null) bn = r.activityInfo.applicationInfo.loadBanner(pm);
                a.banner = bn;
                if (bn == null) a.icon = r.loadIcon(pm);
                m.put(p, a);
            }
        }
        apps = new ArrayList<>(m.values());
        Collections.sort(apps, (x, y) -> x.label.compareToIgnoreCase(y.label));
    }

    AppInfo find(String pkg) {
        for (AppInfo a : apps) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    List<AppInfo> pick(String[] pkgs) {
        List<AppInfo> out = new ArrayList<>();
        for (String p : pkgs) {
            AppInfo a = find(p);
            if (a != null) out.add(a);
        }
        return out;
    }

    List<AppInfo> recents() {
        String s = prefs.getString("recents", "");
        return s.isEmpty() ? new ArrayList<AppInfo>() : pick(s.split(","));
    }

    // ---- correção do "TV muda ao ligar" ----
    // O Google Assistente silencia o som (STREAM_MUSIC) quando a TV entra em espera e só devolve
    // um tempo depois de ligar; se um app é aberto antes disso, fica sem som. Aqui o launcher
    // devolve o som assim que a tela liga e continua conferindo nos 2 minutos seguintes.
    long wakeAt = android.os.SystemClock.elapsedRealtime();

    final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            wakeAt = android.os.SystemClock.elapsedRealtime();
            unmuteBurst();
        }
    };

    final Runnable unmuteTask = new Runnable() {
        @Override public void run() {
            unmute();
        }
    };

    void unmute() {
        try {
            android.media.AudioManager am = (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
            if (am.isStreamMute(android.media.AudioManager.STREAM_MUSIC)) {
                android.util.Log.i("SteelsTV", "som estava mudo ao ligar: devolvendo");
                am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                        android.media.AudioManager.ADJUST_UNMUTE, 0);
            }
        } catch (Exception ignored) {
        }
    }

    /** Vigia o som a cada 3 s nos 2 primeiros minutos depois de ligar: o Assistente pode reiniciar
     *  atrasado (TV com pouca memória) e silenciar de novo com a tela já ligada. */
    void unmuteBurst() {
        handler.removeCallbacks(unmuteTask);
        for (int ms = 0; ms <= 120000; ms += 3000) handler.postDelayed(unmuteTask, ms);
    }

    void launch(AppInfo a) {
        if (android.os.SystemClock.elapsedRealtime() - wakeAt < 90000) {
            unmute();
            handler.postDelayed(unmuteTask, 2500);
            handler.postDelayed(unmuteTask, 6000);
        }
        try {
            startActivity(new Intent(Intent.ACTION_MAIN).setComponent(a.cn)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (Exception e) {
            Toast.makeText(this, "Não foi possível abrir " + a.label, Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> r = new ArrayList<>(Arrays.asList(prefs.getString("recents", "").split(",")));
        r.remove(a.pkg);
        r.remove("");
        r.add(0, a.pkg);
        while (r.size() > 4) r.remove(r.size() - 1);
        prefs.edit().putString("recents", TextUtils.join(",", r)).apply();
        dirty = true; // atualiza a linha de recentes ao voltar
    }

    void tryStart(Intent... options) {
        for (Intent i : options) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (Exception ignored) {
            }
        }
        Toast.makeText(this, "Indisponível nesta TV", Toast.LENGTH_SHORT).show();
    }

    // ------------------------------------------------------------------ estrutura fixa

    View buildSidebar() {
        LinearLayout s = new LinearLayout(this);
        s.setOrientation(LinearLayout.VERTICAL);
        s.setPadding(dp(14), dp(30), dp(14), dp(26));

        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(dp(8), 0, 0, 0);
        brand.addView(new LogoView(this), new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView name = text(getString(R.string.app_name), 15, WHITE, Typeface.BOLD_ITALIC);
        name.setText(brandText());
        name.setPadding(dp(6), 0, 0, 0);
        brand.addView(name);
        s.addView(brand, new LinearLayout.LayoutParams(MATCH, dp(30)));

        View gap = new View(this);
        s.addView(gap, new LinearLayout.LayoutParams(MATCH, dp(26)));

        for (int i = 0; i < MENU.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(13), 0, dp(4), 0);
            item.setFocusable(true);
            Icon ic = new Icon(this, MENU_ICON[i], MUTED);
            item.addView(ic, new LinearLayout.LayoutParams(dp(19), dp(19)));
            TextView t = text(MENU[i], 12.5f, MUTED, Typeface.NORMAL);
            t.setPadding(dp(11), 0, 0, 0);
            item.addView(t);
            item.setOnFocusChangeListener((v, has) -> styleMenu());
            item.setOnClickListener(v -> {
                if (false) return;
                else showPage(MENU_PAGE[idx]);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, dp(36));
            lp.bottomMargin = dp(6);
            s.addView(item, lp);
            menuViews[i] = item;
        }

        View spacer = new View(this);
        s.addView(spacer, new LinearLayout.LayoutParams(MATCH, 0, 1));
        View line = new View(this);
        line.setBackgroundColor(0xFF1B202A);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(MATCH, dp(1));
        ll.bottomMargin = dp(20);
        s.addView(line, ll);
        for (String f : new String[]{getString(R.string.app_name).toUpperCase(new Locale("pt", "BR")), "SEMPRE COM VOCÊ"}) {
            TextView t = text(f, 8, MUTED, Typeface.NORMAL);
            t.setLetterSpacing(0.22f);
            t.setGravity(Gravity.CENTER);
            s.addView(t, new LinearLayout.LayoutParams(MATCH, dp(15)));
        }
        View bar = new View(this);
        bar.setBackground(rr(BLUE, dp(2)));
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(36), dp(3));
        bl.gravity = Gravity.CENTER_HORIZONTAL;
        bl.topMargin = dp(8);
        s.addView(bar, bl);
        return s;
    }

    void styleMenu() {
        for (int i = 0; i < menuViews.length; i++) {
            LinearLayout item = (LinearLayout) menuViews[i];
            int mp = MENU_PAGE[i];
            boolean sel = mp == page || (page == 5 && mp == 4) || ((page == AnimeUi.P_LOGIN || page == AnimeUi.P_FILTER) && mp == AnimeUi.P_ANIMES)
                    || (page == AnimeUi.P_DETAIL && mp == anime.detailFrom), foc = item.isFocused();
            GradientDrawable g;
            if (sel) {
                g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF2A78FF, 0xFF0F4FE0});
                g.setCornerRadius(dp(10));
                g.setStroke(dp(foc ? 2 : 1), foc ? WHITE : 0xFF5C9BFF);
            } else {
                g = rr(foc ? 0x33FFFFFF : 0x00000000, dp(10));
                if (foc) g.setStroke(dp(2), 0xFF5C9BFF);
            }
            item.setBackground(g);
            int c = (sel || foc) ? WHITE : MUTED;
            ((Icon) item.getChildAt(0)).setColor(c);
            TextView t = (TextView) item.getChildAt(1);
            t.setTextColor(c);
            t.setTypeface(Typeface.SANS_SERIF, sel ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, dp(26), 0);
        bar.setClipChildren(false);

        final LinearLayout search = new LinearLayout(this);
        search.setGravity(Gravity.CENTER_VERTICAL);
        search.setPadding(dp(14), 0, dp(14), 0);
        search.setFocusable(true);
        search.addView(new Icon(this, Icon.SEARCH, WHITE), new LinearLayout.LayoutParams(dp(16), dp(16)));
        TextView hint = text("Buscar filmes, séries e muito mais...", 11, 0xFF8D95A3, Typeface.NORMAL);
        hint.setPadding(dp(12), 0, 0, 0);
        search.addView(hint);
        pillStyle(search, 0xCC0C0F15, 0xFF262B36, dp(17));
        search.setOnClickListener(v -> tryStart(
                new Intent("android.search.action.GLOBAL_SEARCH"),
                new Intent(Intent.ACTION_ASSIST),
                new Intent(Intent.ACTION_WEB_SEARCH)));
        bar.addView(search, new LinearLayout.LayoutParams(dp(290), MATCH));

        bar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));

        aniChip = text("", 10.5f, WHITE, Typeface.BOLD);
        aniChip.setGravity(Gravity.CENTER);
        aniChip.setPadding(dp(12), 0, dp(12), 0);
        aniChip.setFocusable(true);
        aniChip.setVisibility(View.GONE);
        pillStyle(aniChip, 0xFF7A4DFF, 0xFFB79CFF, dp(13));
        aniChip.setOnClickListener(x -> showPage(AnimeUi.P_ANIMES));
        LinearLayout.LayoutParams acl = new LinearLayout.LayoutParams(WRAP, dp(26));
        acl.rightMargin = dp(10);
        bar.addView(aniChip, acl);
        upChip = text("Atualização disponível ", 10.5f, WHITE, Typeface.BOLD);
        upChip.setGravity(Gravity.CENTER);
        upChip.setPadding(dp(12), 0, dp(12), 0);
        upChip.setFocusable(true);
        upChip.setVisibility(View.GONE);
        pillStyle(upChip, 0xFF1553D6, 0xFF5C9BFF, dp(13));
        upChip.setOnClickListener(x -> showPage(5));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(WRAP, dp(26));
        cl.rightMargin = dp(16);
        bar.addView(upChip, cl);
        wifiIcon = new Icon(this, Icon.WIFI, WHITE);
        bar.addView(wifiIcon, new LinearLayout.LayoutParams(dp(19), dp(19)));
        bar.addView(divider());
        timeTv = text("--:--", 13, WHITE, Typeface.NORMAL);
        bar.addView(timeTv);
        bar.addView(divider());
        dateTv = text("", 11, 0xFFD5D9E0, Typeface.NORMAL);
        bar.addView(dateTv);
        FrameLayout avatar = new FrameLayout(this);
        GradientDrawable ag = new GradientDrawable();
        ag.setShape(GradientDrawable.OVAL);
        ag.setColor(0xFF2A2F3A);
        avatar.setBackground(ag);
        avatar.setPadding(dp(5), dp(5), dp(5), dp(5));
        avatar.addView(new Icon(this, Icon.USER, 0xFFE8EBF0), new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(dp(28), dp(28));
        al.leftMargin = dp(16);
        bar.addView(avatar, al);
        return bar;
    }

    View divider() {
        View d = new View(this);
        d.setBackgroundColor(0xFF3A404C);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(20));
        lp.leftMargin = dp(14);
        lp.rightMargin = dp(14);
        d.setLayoutParams(lp);
        return d;
    }

    void updateClock() {
        Locale br = new Locale("pt", "BR");
        Date now = new Date();
        timeTv.setText(new SimpleDateFormat("HH:mm", br).format(now));
        String[] parts = new SimpleDateFormat("d MMM, EEE", br).format(now).replace(".", "").split(" ");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(p.isEmpty() ? p : p.substring(0, 1).toUpperCase(br) + p.substring(1));
        }
        dateTv.setText(sb.toString());
        boolean online = false;
        try {
            NetworkInfo ni = ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
            online = ni != null && ni.isConnected();
        } catch (Exception ignored) {
        }
        wifiIcon.setAlpha(online ? 1f : 0.3f);
    }

    // ------------------------------------------------------------------ páginas

    void showPage(int p) {
        page = p;
        styleMenu();
        content.removeAllViews();
        View v;
        if (p == 0) v = buildHome();
        else if (p == 1) v = buildGrid("Filmes", "Apps para assistir filmes", pick(MOVIES));
        else if (p == 2) v = buildGrid("Séries", "Apps para assistir séries", pick(SERIES));
        else if (p == 3) v = buildGrid("Apps", "Tudo o que está instalado na TV", apps);
        else if (p == 4) v = buildSettings();
        else if (p == 5) v = buildUpdate();
        else if (p == AnimeUi.P_ANIMES) v = anime.animes();
        else if (p == AnimeUi.P_CALENDAR) v = anime.calendar();
        else if (p == AnimeUi.P_DETAIL) v = anime.detailPage();
        else if (p == AnimeUi.P_FILTER) v = anime.filterPage();
        else v = anime.loginPage();
        content.addView(v, new FrameLayout.LayoutParams(MATCH, MATCH));
        View first = v.findViewWithTag("first");
        if (first != null) first.requestFocus();
    }

    View buildHome() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setClipChildren(false);
        v.setClipToPadding(false);
        v.setPadding(0, dp(42), 0, 0);

        TextView title = text("", 50, WHITE, Typeface.BOLD_ITALIC);
        title.setText(brandText());
        title.setIncludeFontPadding(false);
        v.addView(title);
        TextView sub = text(getString(R.string.tagline), 15, 0xFFC2C8D2, Typeface.NORMAL);
        sub.setPadding(dp(2), dp(4), 0, 0);
        v.addView(sub);

        LinearLayout btns = new LinearLayout(this);
        btns.setClipChildren(false);
        btns.setPadding(dp(2), dp(16), 0, 0);
        View play = pill("Assistir", Icon.PLAY, WHITE, 0xFF0A0C10, WHITE);
        play.setOnClickListener(x -> {
            List<AppInfo> r = recents();
            List<AppInfo> f = pick(FAV);
            if (!r.isEmpty()) launch(r.get(0));
            else if (!f.isEmpty()) launch(f.get(0));
            else showPage(3);
        });
        btns.addView(play, new LinearLayout.LayoutParams(dp(108), dp(36)));
        View info = pill("Mais informações", Icon.INFO, 0xCC10131A, WHITE, 0xFF2B303B);
        info.setOnClickListener(x -> showInfo());
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(142), dp(36));
        il.leftMargin = dp(10);
        btns.addView(info, il);
        v.addView(btns);

        v.addView(sectionLabel("Seus Apps", dp(26)));
        List<AppInfo> fav = pick(FAV);
        for (AppInfo a : apps) { // completa a linha se houver poucos favoritos instalados
            if (fav.size() >= 4) break;
            if (!fav.contains(a)) fav.add(a);
        }
        LinearLayout row = hRow(v);
        // largura calculada para todos os cartões (e o "Mais Apps") caberem na tela
        int n = fav.size() + 1;
        int avail = getResources().getDisplayMetrics().widthPixels - dp(166 + 26 + 6 + 26);
        final int cw = Math.min(dp(112), (avail - (n - 1) * dp(11)) / n);
        final int ch = cw * 9 / 16;
        boolean first = true;
        for (AppInfo a : fav) {
            View c = card(a, cw, ch);
            if (first) c.setTag("first");
            first = false;
            row.addView(c);
        }
        row.addView(moreCard(cw, ch));

        v.addView(sectionLabel("Abertos recentemente", dp(8)));
        List<AppInfo> rec = recents();
        if (rec.isEmpty()) {
            TextView t = text("Os apps que você abrir aparecem aqui.", 11, 0xFF7E8695, Typeface.NORMAL);
            t.setPadding(dp(2), dp(8), 0, 0);
            v.addView(t);
        } else {
            LinearLayout rr = hRow(v);
            for (AppInfo a : rec) rr.addView(card(a, dp(140), dp(79)));
        }
        return v;
    }

    View buildGrid(String title, String subtitle, List<AppInfo> list) {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setClipChildren(false);
        v.setClipToPadding(false);
        v.setPadding(dp(8), dp(26), dp(20), dp(30));
        TextView t = text(title, 28, WHITE, Typeface.BOLD_ITALIC);
        v.addView(t);
        TextView s = text(list.isEmpty() ? "Nenhum app desta categoria instalado." : subtitle, 12, MUTED, Typeface.NORMAL);
        s.setPadding(0, dp(2), 0, dp(16));
        v.addView(s);
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % 5 == 0) {
                row = new LinearLayout(this);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                row.setPadding(0, dp(6), 0, dp(6));
                v.addView(row);
            }
            View c = card(list.get(i), dp(128), dp(72));
            if (i == 0) c.setTag("first");
            row.addView(c);
        }
        sv.addView(v);
        return sv;
    }

    /** Página de configurações no visual do launcher; cada bloco abre a tela correspondente do sistema. */
    View buildSettings() {
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setClipChildren(false);
        v.setClipToPadding(false);
        v.setPadding(dp(8), dp(26), dp(20), dp(30));
        v.addView(text("Configurações", 28, WHITE, Typeface.BOLD_ITALIC));

        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        TextView s = text(Build.MANUFACTURER + " · Android TV " + Build.VERSION.RELEASE
                + " · Memória livre " + (mi.availMem >> 20) + " MB"
                + " · Armazenamento livre " + (fs.getAvailableBytes() >> 20) + " MB", 12, MUTED, Typeface.NORMAL);
        s.setPadding(0, dp(2), 0, dp(16));
        v.addView(s);

        Object[][] items = {
                {Icon.WIFI, "Rede e Internet", "Wi-Fi e conexão", Settings.ACTION_WIFI_SETTINGS},
                {Icon.TV, "Imagem e tela", "Brilho, cor e contraste", "cmp:com.tcl.settings/.MainActivity"},
                {Icon.SOUND, "Som", "Volume e saída de áudio", Settings.ACTION_SOUND_SETTINGS},
                {Icon.REMOTE, "Controles", "Parear acessório Bluetooth", "cmp:com.android.tv.settings/.accessories.AddAccessoryActivity"},
                {Icon.GRID, "Apps", "Gerenciar e desinstalar", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS},
                {Icon.DISK, "Armazenamento", "Espaço usado e livre", Settings.ACTION_INTERNAL_STORAGE_SETTINGS},
                {Icon.USER, "Contas", "Conta Google e login", Settings.ACTION_SYNC_SETTINGS},
                {Icon.CLOCK, "Data e hora", "Fuso horário e relógio", Settings.ACTION_DATE_SETTINGS},
                {Icon.GLOBE, "Idioma", "Idioma do sistema", Settings.ACTION_LOCALE_SETTINGS},
                {Icon.INFO, "Sobre a TV", "Versão e atualização", Settings.ACTION_DEVICE_INFO_SETTINGS},
                {Icon.CODE, "Desenvolvedor", "Depuração e animações", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS},
                {Icon.GEAR, "Todas as opções", "Menu do sistema", Settings.ACTION_SETTINGS},
                {Icon.UPDATE, "Atualização", "Versão " + shortSha(Version.COMMIT), "page:5"},
        };
        int avail = getResources().getDisplayMetrics().widthPixels - dp(166 + 26 + 8 + 26);
        int tw = (avail - 3 * dp(11)) / 4, th = dp(64);
        LinearLayout row = null;
        for (int i = 0; i < items.length; i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(this);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                row.setPadding(0, dp(6), 0, dp(6));
                v.addView(row);
            }
            final String action = (String) items[i][3];
            FrameLayout f = cardShell(tw, th);
            f.setBackground(rr(0xE6141821, dp(9)));
            LinearLayout l = new LinearLayout(this);
            l.setGravity(Gravity.CENTER_VERTICAL);
            l.setPadding(dp(12), 0, dp(8), 0);
            FrameLayout badge = new FrameLayout(this);
            badge.setBackground(rr(0xFF173A8F, dp(9)));
            badge.setPadding(dp(8), dp(8), dp(8), dp(8));
            badge.addView(new Icon(this, (Integer) items[i][0], WHITE), new FrameLayout.LayoutParams(MATCH, MATCH));
            l.addView(badge, new LinearLayout.LayoutParams(dp(36), dp(36)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(11), 0, 0, 0);
            TextView a = text((String) items[i][1], 12.5f, WHITE, Typeface.BOLD);
            a.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(a);
            TextView b = text((String) items[i][2], 9.5f, MUTED, Typeface.NORMAL);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setPadding(0, dp(2), 0, 0);
            texts.addView(b);
            l.addView(texts, new LinearLayout.LayoutParams(0, WRAP, 1));
            f.addView(l, new FrameLayout.LayoutParams(MATCH, MATCH));
            f.setOnClickListener(x -> { if (action.startsWith("page:")) { showPage(5); return; } tryStart(action.startsWith("cmp:") ? new Intent().setComponent(ComponentName.unflattenFromString(action.substring(4))) : new Intent(action), new Intent(Settings.ACTION_SETTINGS)); });
            if (i == 0) f.setTag("first");
            row.addView(f);
        }
        sv.addView(v);
        return sv;
    }

    // ------------------------------------------------------------------ atualização pelo GitHub

    Update.Info upInfo;          // última consulta ao GitHub (null = ainda não consultou)
    boolean upChecking, upBusy;  // consultando / baixando ou instalando
    String upStatus = "";        // andamento ou erro mostrado na tela
    long upCheckedAt;
    TextView upChip;             // aviso "Atualização disponível" na barra do topo

    final BroadcastReceiver installReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999);
            if (st == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                upStatus = "Confirme a instalação na janela do sistema.";
                try {
                    startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    upStatus = "Não foi possível abrir a confirmação do sistema.";
                }
            } else if (st == android.content.pm.PackageInstaller.STATUS_SUCCESS) {
                upStatus = "Atualizado. O Steel's TV vai reabrir.";
            } else {
                String m = i.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE);
                upStatus = "A instalação não foi concluída" + (m == null ? "." : ": " + m)
                        + " Se o sistema bloqueou, permita em Configurações > Apps > Acesso especial a apps > Instalar apps desconhecidos > Steel's TV.";
            }
            upBusy = false;
            refreshUpdatePage();
        }
    };

    void refreshUpdatePage() {
        if (upChip != null) upChip.setVisibility(upInfo != null && upInfo.erro == null && upInfo.temNova() ? View.VISIBLE : View.GONE);
        if (page == 5) showPage(5);
    }

    void checkUpdate(final boolean showOnPage) {
        if (upChecking || upBusy) return;
        upChecking = true;
        if (showOnPage) {
            upStatus = "Consultando o GitHub…";
            refreshUpdatePage();
        }
        new Thread(() -> {
            final Update.Info i = Update.check();
            handler.post(() -> {
                upChecking = false;
                upCheckedAt = System.currentTimeMillis();
                upInfo = i;
                upStatus = i.erro != null ? "Não foi possível consultar o GitHub (" + i.erro + ")."
                        : i.temNova() ? "Há uma versão nova." : "Você já está na última versão.";
                refreshUpdatePage();
            });
        }).start();
    }

    void doUpdate() {
        if (upBusy) return;
        upBusy = true;
        upStatus = "Baixando… 0%";
        refreshUpdatePage();
        new Thread(() -> {
            try {
                java.io.File apk = Update.download(this, pct -> handler.post(() -> {
                    if (pct % 10 == 0) {
                        upStatus = "Baixando… " + pct + "%";
                        refreshUpdatePage();
                    }
                }));
                handler.post(() -> {
                    upStatus = "Instalando…";
                    refreshUpdatePage();
                });
                Update.install(this, apk);
            } catch (final Exception e) {
                handler.post(() -> {
                    upBusy = false;
                    upStatus = "A atualização falhou: " + e.getMessage();
                    refreshUpdatePage();
                });
            }
        }).start();
    }

    static String shortSha(String s) {
        return s == null || s.isEmpty() ? "—" : s.substring(0, Math.min(7, s.length()));
    }

    static String niceDate(String iso) { // 2026-12-13T21:00:00-03:00 -> 13/12/2026 21:00
        if (iso == null || iso.length() < 16) return "";
        return iso.substring(8, 10) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4) + " " + iso.substring(11, 16);
    }

    View versionCard(String label, String sha, String msg, String date, boolean highlight) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable g = rr(0xE6141821, dp(9));
        if (highlight) g.setStroke(dp(1), BLUE);
        c.setBackground(g);
        c.addView(text(label, 9.5f, MUTED, Typeface.NORMAL));
        TextView s = text(sha, 22, highlight ? 0xFF6FA5FF : WHITE, Typeface.BOLD);
        s.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        c.addView(s);
        TextView m = text(msg == null || msg.isEmpty() ? " " : msg, 10.5f, 0xFFD5D9E0, Typeface.NORMAL);
        m.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(m);
        c.addView(text(date == null || date.isEmpty() ? " " : date, 9, MUTED, Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP, 1);
        lp.rightMargin = dp(11);
        c.setLayoutParams(lp);
        return c;
    }

    /** Área de atualização: versão instalada x última do GitHub, novidades e botão de atualizar. */
    View buildUpdate() {
        if (upInfo == null || System.currentTimeMillis() - upCheckedAt > 60000) {
            if (!upChecking && !upBusy) {
                upChecking = true;
                upStatus = "Consultando o GitHub…";
                new Thread(() -> {
                    final Update.Info i = Update.check();
                    handler.post(() -> {
                        upChecking = false;
                        upCheckedAt = System.currentTimeMillis();
                        upInfo = i;
                        upStatus = i.erro != null ? "Não foi possível consultar o GitHub (" + i.erro + ")."
                                : i.temNova() ? "Há uma versão nova." : "Você já está na última versão.";
                        refreshUpdatePage();
                    });
                }).start();
            }
        }
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setClipChildren(false);
        v.setClipToPadding(false);
        v.setPadding(dp(8), dp(26), dp(26), dp(30));
        v.addView(text("Atualização", 28, WHITE, Typeface.BOLD_ITALIC));
        TextView sub = text("Compara a versão instalada com o último commit publicado em github.com/" + Version.REPO,
                12, MUTED, Typeface.NORMAL);
        sub.setPadding(0, dp(2), 0, dp(14));
        v.addView(sub);

        boolean ok = upInfo != null && upInfo.erro == null;
        boolean nova = ok && upInfo.temNova();
        LinearLayout cards = new LinearLayout(this);
        cards.addView(versionCard("VERSÃO INSTALADA", shortSha(Version.COMMIT) + "  ·  nº " + Version.NUMBER,
                Version.MESSAGE, niceDate(Version.DATE), false));
        cards.addView(versionCard("ÚLTIMA VERSÃO NO GITHUB",
                ok ? shortSha(upInfo.commit) + (upInfo.numero > 0 ? "  ·  nº " + upInfo.numero : "") : "—",
                ok ? upInfo.mensagem : "", ok ? niceDate(upInfo.data) : "", nova));
        v.addView(cards);

        TextView st = text(upStatus, 12, nova ? 0xFF8DB8FF : 0xFFD5D9E0, Typeface.NORMAL);
        st.setSingleLine(false);
        st.setPadding(dp(2), dp(14), 0, dp(10));
        v.addView(st);

        LinearLayout btns = new LinearLayout(this);
        btns.setClipChildren(false);
        btns.setPadding(dp(2), dp(2), 0, dp(4));
        if (nova && !upBusy) {
            View b = pill("Atualizar agora", Icon.PLAY, WHITE, 0xFF0A0C10, WHITE);
            b.setTag("first");
            b.setOnClickListener(x -> doUpdate());
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(140), dp(36));
            bl.rightMargin = dp(10);
            btns.addView(b, bl);
        }
        if (!upBusy) {
            View b = pill("Verificar de novo", Icon.SEARCH, 0xCC10131A, WHITE, 0xFF2B303B);
            if (!nova) b.setTag("first");
            b.setOnClickListener(x -> checkUpdate(true));
            btns.addView(b, new LinearLayout.LayoutParams(dp(148), dp(36)));
        }
        v.addView(btns);

        if (nova && !upInfo.novidades.isEmpty()) {
            v.addView(sectionLabel("Novidades", dp(14)));
            for (String[] n : upInfo.novidades) {
                LinearLayout line = new LinearLayout(this);
                line.setPadding(dp(2), dp(6), 0, 0);
                TextView sha = text(n[0], 11, 0xFF6FA5FF, Typeface.NORMAL);
                sha.setTypeface(Typeface.MONOSPACE);
                line.addView(sha);
                TextView msg = text(n[1], 11.5f, 0xFFE3E6EC, Typeface.NORMAL);
                msg.setEllipsize(TextUtils.TruncateAt.END);
                msg.setPadding(dp(10), 0, 0, 0);
                line.addView(msg);
                v.addView(line);
            }
        }
        sv.addView(v);
        return sv;
    }

    // ------------------------------------------------------------------ animes (AniList)

    AnimeUi anime;
    TextView aniChip; // "N avisos de animes" na barra do topo

    void refreshAnimeChip() {
        if (aniChip == null || anime == null) return;
        int n = anime.unread();
        aniChip.setText(n == 1 ? "1 aviso de anime" : n + " avisos de animes");
        aniChip.setVisibility(n > 0 ? View.VISIBLE : View.GONE);
    }

    /** Confere episódios e temporadas novas de tempos em tempos enquanto o launcher está vivo. */
    final Runnable animeTick = new Runnable() {
        @Override public void run() {
            anime.checkNotices(false);
            handler.postDelayed(this, 3 * 3600 * 1000L);
        }
    };

    /** Abre o app da plataforma, na página do anime quando o app aceita o endereço. */
    void openPlatform(AppInfo app, String url) {
        String link = Platforms.deepLink(app.pkg, url);
        if (link != null) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(link)).setPackage(app.pkg)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (Exception ignored) { // o app não abre endereços: cai para a abertura normal
            }
        }
        launch(app);
    }

    void showInfo() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);
        StatFs fs = new StatFs(Environment.getDataDirectory().getPath());
        String msg = "Aparelho: " + Build.MANUFACTURER + " " + Build.MODEL
                + "\nAndroid TV: " + Build.VERSION.RELEASE
                + "\nMemória livre: " + (mi.availMem >> 20) + " MB de " + (mi.totalMem >> 20) + " MB"
                + "\nArmazenamento livre: " + (fs.getAvailableBytes() >> 20) + " MB"
                + "\nApps instalados: " + apps.size();
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(getString(R.string.app_name))
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    // ------------------------------------------------------------------ peças visuais

    CharSequence brandText() {
        String n = getString(R.string.app_name);
        SpannableString sp = new SpannableString(n);
        int i = n.lastIndexOf(' ');
        if (i > 0) sp.setSpan(new ForegroundColorSpan(BLUE), i + 1, n.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    TextView text(String s, float sizeDp, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        t.setTextColor(color);
        t.setTypeface(Typeface.SANS_SERIF, style);
        t.setSingleLine(true);
        return t;
    }

    TextView sectionLabel(String s, int top) {
        TextView t = text(s, 13, WHITE, Typeface.BOLD);
        t.setPadding(dp(2), top, 0, 0);
        return t;
    }

    GradientDrawable rr(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    /** Linha horizontal rolável, com folga para o cartão em foco crescer sem ser cortado. */
    LinearLayout hRow(LinearLayout parent) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        LinearLayout row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(dp(6), dp(8), dp(26), dp(8));
        hs.addView(row);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.leftMargin = -dp(4);
        parent.addView(hs, lp);
        return row;
    }

    void pillStyle(final View v, final int bg, final int stroke, final float radius) {
        final GradientDrawable g = rr(bg, radius);
        g.setStroke(dp(1), stroke);
        v.setBackground(g);
        v.setOnFocusChangeListener((x, has) -> {
            g.setStroke(dp(has ? 2 : 1), has ? 0xFF4D8DFF : stroke);
            x.setScaleX(has ? 1.05f : 1f);
            x.setScaleY(has ? 1.05f : 1f);
        });
    }

    View pill(String label, int icon, int bg, int fg, int stroke) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER);
        l.setFocusable(true);
        l.addView(new Icon(this, icon, fg), new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView t = text(label, 11.5f, fg, Typeface.NORMAL);
        t.setPadding(dp(8), 0, 0, 0);
        l.addView(t);
        pillStyle(l, bg, stroke, dp(12));
        return l;
    }

    FrameLayout cardShell(int w, int h) {
        final FrameLayout f = new FrameLayout(this);
        f.setBackground(rr(CARD, dp(9)));
        f.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        f.setClipToOutline(true);
        f.setFocusable(true);
        final GradientDrawable ring = rr(0x00000000, dp(9));
        ring.setStroke(dp(3), 0xFF4D8DFF);
        f.setOnFocusChangeListener((v, has) -> {
            f.setForeground(has ? ring : null);
            v.setScaleX(has ? 1.09f : 1f);
            v.setScaleY(has ? 1.09f : 1f);
            v.setElevation(has ? dp(8) : 0);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.rightMargin = dp(11);
        f.setLayoutParams(lp);
        return f;
    }

    View card(final AppInfo a, int w, int h) {
        FrameLayout f = cardShell(w, h);
        if (a.banner != null) {
            ImageView iv = new ImageView(this);
            Drawable.ConstantState cs = a.banner.getConstantState();
            iv.setImageDrawable(cs != null ? cs.newDrawable(getResources()) : a.banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            f.addView(iv, new FrameLayout.LayoutParams(MATCH, MATCH));
        } else {
            LinearLayout l = new LinearLayout(this);
            l.setGravity(Gravity.CENTER);
            l.setPadding(dp(8), 0, dp(8), 0);
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.icon);
            l.addView(iv, new LinearLayout.LayoutParams(dp(30), dp(30)));
            TextView t = text(a.label, 11, WHITE, Typeface.NORMAL);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(8), 0, 0, 0);
            l.addView(t);
            f.addView(l, new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        f.setContentDescription(a.label);
        f.setOnClickListener(v -> launch(a));
        return f;
    }

    View moreCard(int w, int h) {
        FrameLayout f = cardShell(w, h);
        f.setBackground(rr(0xFF1A1E27, dp(9)));
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.addView(new Icon(this, Icon.PLUS, WHITE), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t = text("Mais Apps", 10, WHITE, Typeface.NORMAL);
        t.setPadding(0, dp(5), 0, 0);
        t.setGravity(Gravity.CENTER);
        l.addView(t);
        f.addView(l, new FrameLayout.LayoutParams(MATCH, MATCH));
        f.setOnClickListener(v -> showPage(3));
        return f;
    }

    // ------------------------------------------------------------------ desenho

    static Path tri(float cx, float cy, float s) {
        Path t = new Path();
        t.moveTo(cx - s * .45f, cy - s * .58f);
        t.lineTo(cx + s * .60f, cy);
        t.lineTo(cx - s * .45f, cy + s * .58f);
        t.close();
        return t;
    }

    /** Logo: "play" azul com recorte escuro e um play menor dentro. */
    static void drawLogo(Canvas c, float cx, float cy, float s) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        p.setPathEffect(new CornerPathEffect(s * .15f));
        Shader blue = new LinearGradient(cx - s * .5f, cy - s * .6f, cx + s * .3f, cy + s * .6f,
                0xFF3F8CFF, 0xFF0B2FA6, Shader.TileMode.CLAMP);
        p.setShader(blue);
        c.drawPath(tri(cx, cy, s), p);
        p.setPathEffect(new CornerPathEffect(s * .08f));
        p.setShader(new LinearGradient(cx, cy - s * .4f, cx, cy + s * .4f, 0xFF0B1B48, 0xFF050B1E, Shader.TileMode.CLAMP));
        c.drawPath(tri(cx - s * .05f, cy, s * .58f), p);
        p.setPathEffect(new CornerPathEffect(s * .04f));
        p.setShader(blue);
        c.drawPath(tri(cx - s * .07f, cy, s * .25f), p);
    }

    static class LogoView extends View {
        LogoView(Context c) {
            super(c);
        }

        @Override protected void onDraw(Canvas c) {
            drawLogo(c, getWidth() * .48f, getHeight() * .5f, getHeight() * .8f);
        }
    }

    /** Fundo: preto azulado com faixas de luz azul e o logo grande; desenhado uma vez só. */
    static class BgView extends View {
        final int sidebar;
        Bitmap bmp;

        BgView(Context c, int sidebar) {
            super(c);
            this.sidebar = sidebar;
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            if (w <= 0 || h <= 0) return;
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
            c.drawColor(0xFF04060A);

            p.setShader(new RadialGradient(w * .80f, h * .40f, w * .55f, 0x66103CA8, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);

            // faixa 1: sobe do rodapé até o topo
            Path a = new Path();
            a.moveTo(w * .40f, h);
            a.cubicTo(w * .64f, h * .62f, w * .56f, h * .26f, w * .70f, 0);
            a.lineTo(w, 0);
            a.lineTo(w, h);
            a.close();
            p.setShader(new LinearGradient(w * .45f, 0, w, h * .6f, 0x55123FBE, 0x00000000, Shader.TileMode.CLAMP));
            c.drawPath(a, p);
            Path ea = new Path();
            ea.moveTo(w * .40f, h);
            ea.cubicTo(w * .64f, h * .62f, w * .56f, h * .26f, w * .70f, 0);
            glowLine(c, ea, w);

            // faixa 2: entra pela direita e desce
            Path b = new Path();
            b.moveTo(w, h * .26f);
            b.cubicTo(w * .80f, h * .52f, w * .66f, h * .80f, w * .50f, h);
            b.lineTo(w, h);
            b.close();
            p.setShader(new LinearGradient(w, h * .3f, w * .6f, h, 0x66124BD8, 0x00000000, Shader.TileMode.CLAMP));
            c.drawPath(b, p);
            Path eb = new Path();
            eb.moveTo(w, h * .26f);
            eb.cubicTo(w * .80f, h * .52f, w * .66f, h * .80f, w * .50f, h);
            glowLine(c, eb, w);

            // logo grande com brilho atrás
            float cx = w * .80f, cy = h * .32f, s = h * .30f;
            p.setShader(new RadialGradient(cx, cy, s * 1.3f, 0x662A6BFF, 0x00000000, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, s * 1.3f, p);
            drawLogo(c, cx, cy, s);

            // indicadores (decorativos)
            p.setShader(null);
            for (int i = 0; i < 4; i++) {
                p.setColor(i == 0 ? BLUE : 0xFF3A4150);
                c.drawCircle(w * .915f + i * w * .018f, h * .485f, w * .0038f, p);
            }

            // escurece a área do texto e desenha o painel lateral
            p.setShader(new LinearGradient(sidebar, 0, w * .62f, 0, 0xCC04060A, 0x0004060A, Shader.TileMode.CLAMP));
            c.drawRect(sidebar, 0, w * .62f, h, p);
            p.setShader(null);
            p.setColor(0xFF05070B);
            c.drawRect(0, 0, sidebar, h, p);
            p.setColor(0xFF161A22);
            c.drawRect(sidebar - 1, 0, sidebar, h, p);
        }

        static void glowLine(Canvas c, Path path, int w) {
            Paint g = new Paint(Paint.ANTI_ALIAS_FLAG);
            g.setStyle(Paint.Style.STROKE);
            g.setStrokeWidth(w * .006f);
            g.setColor(0xAA2F7BFF);
            g.setMaskFilter(new BlurMaskFilter(w * .012f, BlurMaskFilter.Blur.NORMAL));
            c.drawPath(path, g);
            g.setMaskFilter(null);
            g.setStrokeWidth(Math.max(1f, w * .0012f));
            g.setColor(0xCC8FBBFF);
            c.drawPath(path, g);
        }

        @Override protected void onDraw(Canvas c) {
            if (bmp != null) c.drawBitmap(bmp, 0, 0, null);
        }
    }

    /** Ícones vetoriais simples, desenhados numa grade de 24x24. */
    static class Icon extends View {
        static final int HOME = 0, FILM = 1, TV = 2, GRID = 3, GEAR = 4, SEARCH = 5, WIFI = 6, USER = 7,
                PLAY = 8, INFO = 9, PLUS = 10, UPDATE = 17, CALENDAR = 18, STAR = 19, SOUND = 11, REMOTE = 12, DISK = 13, CLOCK = 14, GLOBE = 15, CODE = 16;
        final int type;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        final Path path = new Path();
        final RectF r = new RectF();

        Icon(Context c, int type, int color) {
            super(c);
            this.type = type;
            p.setColor(color);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
        }

        void setColor(int color) {
            p.setColor(color);
            invalidate();
        }

        void fill() {
            p.setStyle(Paint.Style.FILL);
        }

        void stroke(float w) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(w);
        }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight()) / 24f;
            c.save();
            c.translate((getWidth() - 24 * s) / 2f, (getHeight() - 24 * s) / 2f);
            c.scale(s, s);
            path.reset();
            fill();
            switch (type) {
                case HOME:
                    path.moveTo(2.5f, 11.5f);
                    path.lineTo(12, 3);
                    path.lineTo(21.5f, 11.5f);
                    path.lineTo(21.5f, 21);
                    path.lineTo(14.5f, 21);
                    path.lineTo(14.5f, 15);
                    path.lineTo(9.5f, 15);
                    path.lineTo(9.5f, 21);
                    path.lineTo(2.5f, 21);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case FILM:
                    c.drawRoundRect(3, 10.5f, 21, 21, 2, 2, p);
                    c.save();
                    c.rotate(-13, 3, 9.5f);
                    c.drawRoundRect(3, 5.5f, 21, 9, 1, 1, p);
                    c.restore();
                    break;
                case TV:
                    stroke(2);
                    c.drawRoundRect(3, 5, 21, 17, 2, 2, p);
                    c.drawLine(8, 20.5f, 16, 20.5f, p);
                    break;
                case GRID:
                    c.drawRoundRect(3, 3, 10.5f, 10.5f, 1.5f, 1.5f, p);
                    c.drawRoundRect(13.5f, 3, 21, 10.5f, 1.5f, 1.5f, p);
                    c.drawRoundRect(3, 13.5f, 10.5f, 21, 1.5f, 1.5f, p);
                    c.drawRoundRect(13.5f, 13.5f, 21, 21, 1.5f, 1.5f, p);
                    break;
                case GEAR:
                    for (int i = 0; i < 8; i++) {
                        c.save();
                        c.rotate(i * 45, 12, 12);
                        c.drawRoundRect(10.3f, 1.8f, 13.7f, 6, 1, 1, p);
                        c.restore();
                    }
                    stroke(3.4f);
                    c.drawCircle(12, 12, 5.6f, p);
                    break;
                case SEARCH:
                    stroke(2);
                    c.drawCircle(10.5f, 10.5f, 6.5f, p);
                    c.drawLine(15.5f, 15.5f, 21, 21, p);
                    break;
                case WIFI:
                    c.drawCircle(12, 19, 1.7f, p);
                    stroke(2);
                    for (int i = 1; i <= 3; i++) {
                        float rad = 4.6f * i;
                        r.set(12 - rad, 19 - rad, 12 + rad, 19 + rad);
                        c.drawArc(r, 225, 90, false, p);
                    }
                    break;
                case USER:
                    c.drawCircle(12, 8.5f, 4.3f, p);
                    r.set(3.5f, 14.5f, 20.5f, 31);
                    c.drawArc(r, 180, 180, true, p);
                    break;
                case PLAY:
                    path.moveTo(7, 4);
                    path.lineTo(20, 12);
                    path.lineTo(7, 20);
                    path.close();
                    c.drawPath(path, p);
                    break;
                case INFO:
                    c.drawCircle(12, 7.8f, 1.3f, p);
                    stroke(1.8f);
                    c.drawCircle(12, 12, 9.2f, p);
                    c.drawLine(12, 11.2f, 12, 16.8f, p);
                    break;
                case SOUND:
                    path.moveTo(3, 9);
                    path.lineTo(7.5f, 9);
                    path.lineTo(13, 4.5f);
                    path.lineTo(13, 19.5f);
                    path.lineTo(7.5f, 15);
                    path.lineTo(3, 15);
                    path.close();
                    c.drawPath(path, p);
                    stroke(2);
                    r.set(10, 7, 20, 17);
                    c.drawArc(r, -50, 100, false, p);
                    break;
                case REMOTE:
                    stroke(2);
                    c.drawRoundRect(7.5f, 2.5f, 16.5f, 21.5f, 3, 3, p);
                    fill();
                    c.drawCircle(12, 7.5f, 1.8f, p);
                    c.drawCircle(12, 13, 1.1f, p);
                    c.drawCircle(12, 17, 1.1f, p);
                    break;
                case DISK:
                    stroke(2);
                    c.drawRoundRect(3, 6, 21, 18, 2.5f, 2.5f, p);
                    c.drawLine(7, 14, 13, 14, p);
                    fill();
                    c.drawCircle(17, 14, 1.3f, p);
                    break;
                case CLOCK:
                    stroke(2);
                    c.drawCircle(12, 12, 9, p);
                    c.drawLine(12, 6.5f, 12, 12, p);
                    c.drawLine(12, 12, 16, 14.5f, p);
                    break;
                case GLOBE:
                    stroke(1.8f);
                    c.drawCircle(12, 12, 9, p);
                    r.set(8, 3, 16, 21);
                    c.drawOval(r, p);
                    c.drawLine(3, 12, 21, 12, p);
                    break;
                case CODE:
                    stroke(2.2f);
                    path.moveTo(9, 6);
                    path.lineTo(3, 12);
                    path.lineTo(9, 18);
                    path.moveTo(15, 6);
                    path.lineTo(21, 12);
                    path.lineTo(15, 18);
                    c.drawPath(path, p);
                    break;
                case UPDATE:
                    stroke(2.2f);
                    c.drawLine(12, 3.5f, 12, 14.5f, p);
                    path.moveTo(7, 10);
                    path.lineTo(12, 15);
                    path.lineTo(17, 10);
                    c.drawPath(path, p);
                    c.drawLine(4.5f, 20, 19.5f, 20, p);
                    break;
                case CALENDAR:
                    stroke(2);
                    c.drawRoundRect(3.5f, 5.5f, 20.5f, 20.5f, 2.5f, 2.5f, p);
                    c.drawLine(3.5f, 10.5f, 20.5f, 10.5f, p);
                    c.drawLine(8, 3, 8, 7, p);
                    c.drawLine(16, 3, 16, 7, p);
                    break;
                case STAR:
                    for (int i = 0; i < 10; i++) {
                        double ang = -Math.PI / 2 + i * Math.PI / 5;
                        float rad = i % 2 == 0 ? 9.5f : 4.2f;
                        float x = 12 + (float) Math.cos(ang) * rad, y = 12.6f + (float) Math.sin(ang) * rad;
                        if (i == 0) path.moveTo(x, y);
                        else path.lineTo(x, y);
                    }
                    path.close();
                    c.drawPath(path, p);
                    break;
                case PLUS:
                    stroke(2.2f);
                    c.drawLine(12, 4, 12, 20, p);
                    c.drawLine(4, 12, 20, 12, p);
                    break;
            }
            c.restore();
        }
    }
}
