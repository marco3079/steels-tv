package br.steels.tv;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Telas de animes (dados do AniList):
 *   página 6 = Animes (busca, favoritos, avisos, conta)
 *   página 7 = Calendário de lançamentos (7 dias)
 *   página 8 = detalhe de um anime
 *   página 9 = login pelo celular
 * Favoritos, avisos e o que já foi visto ficam guardados na TV (preferências "anilist").
 */
class AnimeUi {

    static final int P_ANIMES = 6, P_CALENDAR = 7, P_DETAIL = 8, P_LOGIN = 9, P_FILTER = 10;
    static final long DAY = 24L * 3600 * 1000;
    static final String[] DIAS = {"Domingo", "Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado"};

    final Home h;
    final AniList api;
    final Locale br = new Locale("pt", "BR");

    // calendário
    List<AniList.Anime> week;
    long weekAt;
    boolean weekLoading;
    String weekError;
    // tela Animes
    List<AniList.Anime> results, watching;
    String query = "", status = "";
    boolean checking;
    long checkedAt;
    // detalhe
    AniList.Anime detail;
    int detailFrom = P_ANIMES;
    // login
    String loginMsg = "";

    AnimeUi(Home h) {
        this.h = h;
        this.api = new AniList(h);
    }

    // ------------------------------------------------------------------ dados guardados na TV

    JSONObject json(String key) {
        try {
            return new JSONObject(api.prefs.getString(key, "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    JSONArray notices() {
        try {
            return new JSONArray(api.prefs.getString("notices", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    List<AniList.Anime> favs() {
        List<AniList.Anime> out = new ArrayList<>();
        JSONObject f = json("favs");
        JSONArray names = f.names();
        for (int i = 0; names != null && i < names.length(); i++) {
            JSONObject o = f.optJSONObject(names.optString(i));
            if (o == null) continue;
            AniList.Anime a = new AniList.Anime();
            a.id = o.optInt("id");
            a.title = o.optString("title");
            a.picture = o.optString("picture");
            a.pictureLarge = o.optString("large", a.picture);
            out.add(a);
        }
        return out;
    }

    boolean isFav(int id) {
        return json("favs").has(String.valueOf(id));
    }

    void putFav(JSONObject f, AniList.Anime a) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", a.id);
        o.put("title", a.title);
        o.put("picture", a.picture);
        o.put("large", a.pictureLarge);
        f.put(String.valueOf(a.id), o);
    }

    void addNotice(JSONArray list, String text, AniList.Anime a) throws Exception {
        JSONObject n = new JSONObject();
        n.put("t", System.currentTimeMillis());
        n.put("text", text);
        n.put("id", a.id);
        n.put("unread", true);
        JSONArray out = new JSONArray();
        out.put(n);
        for (int i = 0; i < list.length() && i < 29; i++) out.put(list.get(i));
        while (list.length() > 0) list.remove(0);
        for (int i = 0; i < out.length(); i++) list.put(out.get(i));
    }

    int unread() {
        int n = 0;
        JSONArray l = notices();
        for (int i = 0; i < l.length(); i++) if (l.optJSONObject(i) != null && l.optJSONObject(i).optBoolean("unread")) n++;
        return n;
    }

    void markRead() {
        JSONArray l = notices();
        boolean changed = false;
        for (int i = 0; i < l.length(); i++) {
            JSONObject o = l.optJSONObject(i);
            if (o != null && o.optBoolean("unread")) {
                try {
                    o.put("unread", false);
                    changed = true;
                } catch (Exception ignored) {
                }
            }
        }
        if (changed) api.prefs.edit().putString("notices", l.toString()).apply();
    }

    void refresh(int page) {
        h.refreshAnimeChip();
        if (h.page == page) h.showPage(page);
    }

    // ------------------------------------------------------------------ peças visuais

    LinearLayout column() {
        LinearLayout v = new LinearLayout(h);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setClipChildren(false);
        v.setClipToPadding(false);
        v.setPadding(h.dp(8), h.dp(26), 0, h.dp(30));
        return v;
    }

    View scroll(LinearLayout v) {
        ScrollView sv = new ScrollView(h);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipChildren(false);
        sv.setClipToPadding(false);
        sv.addView(v);
        return sv;
    }

    void header(LinearLayout v, String title, String sub) {
        v.addView(h.text(title, 28, Home.WHITE, Typeface.BOLD_ITALIC));
        TextView s = h.text(sub, 12, Home.MUTED, Typeface.NORMAL);
        s.setPadding(0, h.dp(2), 0, h.dp(12));
        v.addView(s);
    }

    TextView note(String s) {
        TextView t = h.text(s, 11.5f, 0xFF8D95A3, Typeface.NORMAL);
        t.setSingleLine(false);
        t.setPadding(h.dp(2), h.dp(8), h.dp(26), h.dp(4));
        return t;
    }

    TextView badge(String s, int bg) {
        TextView t = h.text(s, 8.5f, Home.WHITE, Typeface.BOLD);
        t.setPadding(h.dp(5), h.dp(2), h.dp(5), h.dp(2));
        t.setBackground(h.rr(bg, h.dp(5)));
        return t;
    }

    /** Capa com título embaixo; top = etiqueta no canto (hora do episódio), line2 = segunda linha (plataformas). */
    View poster(final AniList.Anime a, String top, String line2, final int from) {
        FrameLayout f = h.cardShell(h.dp(92), h.dp(150));
        ImageView iv = new ImageView(h);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Img.load(h, a.picture, iv, h.dp(92));
        f.addView(iv, new FrameLayout.LayoutParams(Home.MATCH, h.dp(118)));

        LinearLayout cap = new LinearLayout(h);
        cap.setOrientation(LinearLayout.VERTICAL);
        cap.setPadding(h.dp(5), h.dp(3), h.dp(4), 0);
        cap.setBackgroundColor(0xFF12151C);
        TextView t = h.text(a.title, 8.5f, Home.WHITE, Typeface.BOLD);
        t.setEllipsize(TextUtils.TruncateAt.END);
        cap.addView(t);
        TextView l2 = h.text(line2 == null ? "" : line2, 7.5f, 0xFF8FB4FF, Typeface.NORMAL);
        l2.setEllipsize(TextUtils.TruncateAt.END);
        cap.addView(l2);
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(Home.MATCH, h.dp(32));
        cl.gravity = Gravity.BOTTOM;
        f.addView(cap, cl);

        if (top != null && !top.isEmpty()) {
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Home.WRAP, Home.WRAP);
            bl.leftMargin = h.dp(4);
            bl.topMargin = h.dp(4);
            f.addView(badge(top, 0xE61553D6), bl);
        }
        if (isFav(a.id)) {
            FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(h.dp(16), h.dp(16));
            sl.gravity = Gravity.RIGHT;
            sl.rightMargin = h.dp(4);
            sl.topMargin = h.dp(4);
            f.addView(new Home.Icon(h, Home.Icon.STAR, 0xFFFFD34D), sl);
        }
        f.setContentDescription(a.title);
        f.setOnClickListener(x -> openDetail(a, from));
        return f;
    }

    void posterRow(LinearLayout v, List<AniList.Anime> list, int from, boolean firstHere) {
        LinearLayout row = h.hRow(v);
        boolean first = firstHere;
        for (AniList.Anime a : list) {
            View c = poster(a, null, a.platformsText(), from);
            if (first) c.setTag("first");
            first = false;
            row.addView(c);
        }
    }

    // ------------------------------------------------------------------ calendário (página 7)

    void loadWeek() {
        if (weekLoading) return;
        weekLoading = true;
        weekError = null;
        new Thread(() -> {
            List<AniList.Anime> got = null;
            String err = null;
            try {
                long start = startOfToday();
                got = api.schedule(start - 1000, start + 7 * DAY);
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final List<AniList.Anime> g = got;
            final String er = err;
            h.handler.post(() -> {
                weekLoading = false;
                if (g != null) {
                    week = g;
                    weekAt = System.currentTimeMillis();
                } else weekError = er;
                refresh(P_CALENDAR);
            });
        }).start();
    }

    static long startOfToday() {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    View calendar() {
        LinearLayout v = column();
        header(v, "Calendário de lançamentos", "Episódios dos próximos 7 dias, no horário da TV, e onde assistir · dados do AniList");
        long start = startOfToday();
        if (week == null || System.currentTimeMillis() - weekAt > 3 * 3600 * 1000L || weekAt < start) {
            if (!weekLoading && weekError == null) loadWeek();
        }
        if (week == null) {
            v.addView(note(weekError != null ? "Não foi possível carregar o calendário (" + weekError + ")." : "Carregando o calendário…"));
            if (weekError != null) {
                View retry = h.pill("Tentar de novo", Home.Icon.SEARCH, 0xCC10131A, Home.WHITE, 0xFF2B303B);
                retry.setTag("first");
                retry.setOnClickListener(x -> {
                    weekError = null;
                    refresh(P_CALENDAR);
                });
                v.addView(retry, new LinearLayout.LayoutParams(h.dp(140), h.dp(36)));
            }
            return scroll(v);
        }
        List<List<AniList.Anime>> days = new ArrayList<>();
        for (int i = 0; i < 7; i++) days.add(new ArrayList<AniList.Anime>());
        for (AniList.Anime a : week) {
            int d = (int) ((a.at - start) / DAY);
            if (a.at >= start && d >= 0 && d < 7) days.get(d).add(a);
        }
        SimpleDateFormat hm = new SimpleDateFormat("HH:mm", br), dm = new SimpleDateFormat("dd/MM", br);
        boolean firstDone = false;
        for (int d = 0; d < 7; d++) {
            List<AniList.Anime> list = days.get(d);
            // os mais populares do dia (até 24), mostrados em ordem de horário
            Collections.sort(list, (x, y) -> y.popularity - x.popularity);
            if (list.size() > 24) list = new ArrayList<>(list.subList(0, 24));
            Collections.sort(list, (x, y) -> Long.compare(x.at, y.at));
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(start + d * DAY + DAY / 2);
            String name = (d == 0 ? "Hoje · " : d == 1 ? "Amanhã · " : "") + DIAS[c.get(Calendar.DAY_OF_WEEK) - 1]
                    + "  " + dm.format(c.getTime()) + "  ·  " + list.size() + (list.size() == 1 ? " episódio" : " episódios");
            v.addView(h.sectionLabel(name, h.dp(d == 0 ? 0 : 10)));
            if (list.isEmpty()) {
                v.addView(note("Nenhum lançamento."));
                continue;
            }
            LinearLayout row = h.hRow(v);
            for (AniList.Anime a : list) {
                String plat = a.platformsText();
                View card = poster(a, hm.format(new Date(a.at)) + "  ep " + a.episode, plat.isEmpty() ? "Plataforma não informada" : plat, P_CALENDAR);
                if (!firstDone) {
                    card.setTag("first");
                    firstDone = true;
                }
                row.addView(card);
            }
        }
        return scroll(v);
    }

    // ------------------------------------------------------------------ Animes (página 6)

    View animes() {
        markRead();
        h.refreshAnimeChip();
        LinearLayout v = column();
        header(v, "Animes", api.logged() ? "Conta do AniList: " + api.userName()
                : "Busque, favorite e receba avisos de episódios e temporadas novas · dados do AniList");

        LinearLayout btns = new LinearLayout(h);
        btns.setClipChildren(false);
        btns.setPadding(h.dp(2), 0, 0, h.dp(4));
        View search = h.pill("Buscar anime", Home.Icon.SEARCH, Home.WHITE, 0xFF0A0C10, Home.WHITE);
        search.setTag("first");
        search.setOnClickListener(x -> searchDialog());
        btns.addView(search, lp(128));
        View adv = h.pill("Busca avançada", Home.Icon.GRID, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        adv.setOnClickListener(x -> h.showPage(P_FILTER));
        btns.addView(adv, lp(140));
        View check = h.pill("Verificar novidades", Home.Icon.UPDATE, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        check.setOnClickListener(x -> checkNotices(true));
        btns.addView(check, lp(160));
        View acc = h.pill(api.logged() ? "Sair da conta" : "Entrar no AniList", Home.Icon.USER, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        acc.setOnClickListener(x -> {
            if (api.logged()) {
                api.logout();
                watching = null;
                status = "Você saiu da conta. Os favoritos continuam guardados na TV.";
                refresh(P_ANIMES);
            } else startLogin();
        });
        btns.addView(acc, lp(150));
        v.addView(btns);
        if (!status.isEmpty()) v.addView(note(status));

        // avisos
        JSONArray ns = notices();
        v.addView(h.sectionLabel("Avisos", h.dp(8)));
        if (ns.length() == 0) {
            v.addView(note("Nenhum aviso ainda. Favorite um anime para ser avisado quando sair episódio novo ou temporada nova."));
        } else {
            SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm", br);
            for (int i = 0; i < ns.length() && i < 6; i++) {
                JSONObject n = ns.optJSONObject(i);
                if (n == null) continue;
                LinearLayout line = new LinearLayout(h);
                line.setPadding(h.dp(2), h.dp(5), 0, 0);
                line.addView(h.text(f.format(new Date(n.optLong("t"))), 10, 0xFF6FA5FF, Typeface.NORMAL));
                TextView t = h.text(n.optString("text"), 11.5f, 0xFFE3E6EC, Typeface.NORMAL);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setPadding(h.dp(10), 0, h.dp(26), 0);
                line.addView(t);
                v.addView(line);
            }
        }

        if (results != null) {
            v.addView(h.sectionLabel(resultsTitle, h.dp(14)));
            if (results.isEmpty()) v.addView(note("Nada encontrado."));
            else posterRow(v, results, P_ANIMES, false);
        }

        List<AniList.Anime> fv = favs();
        v.addView(h.sectionLabel("Favoritos", h.dp(14)));
        if (fv.isEmpty()) v.addView(note("Você ainda não favoritou nenhum anime. Abra um anime e escolha Favoritar."));
        else posterRow(v, fv, P_ANIMES, false);

        if (api.logged()) {
            v.addView(h.sectionLabel("Assistindo (da sua conta)", h.dp(14)));
            if (watching == null) {
                v.addView(note("Carregando a sua lista…"));
                loadWatching();
            } else if (watching.isEmpty()) v.addView(note("Sua lista \"Assistindo\" está vazia."));
            else posterRow(v, watching, P_ANIMES, false);
        }
        return scroll(v);
    }

    LinearLayout.LayoutParams lp(int widthDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(h.dp(widthDp), h.dp(36));
        p.rightMargin = h.dp(10);
        return p;
    }

    void loadWatching() {
        new Thread(() -> {
            List<AniList.Anime> got;
            try {
                got = api.watching();
            } catch (Exception e) {
                got = new ArrayList<>();
            }
            final List<AniList.Anime> g = got;
            h.handler.post(() -> {
                watching = g;
                refresh(P_ANIMES);
            });
        }).start();
    }

    void searchDialog() {
        final EditText input = new EditText(h);
        input.setSingleLine(true);
        input.setHint("Nome do anime");
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setText(query);
        final AlertDialog d = new AlertDialog.Builder(h, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Buscar anime")
                .setView(input)
                .setPositiveButton("Buscar", (x, w) -> doSearch(input.getText().toString()))
                .setNegativeButton("Cancelar", null)
                .create();
        input.setOnEditorActionListener((tv, action, ev) -> {
            d.dismiss();
            doSearch(input.getText().toString());
            return true;
        });
        d.show();
    }

    void doSearch(String text) {
        final String q = text.trim();
        if (q.isEmpty()) return;
        query = q;
        status = "Buscando…";
        refresh(P_ANIMES);
        new Thread(() -> {
            List<AniList.Anime> got = null;
            String err = null;
            try {
                got = api.search(q);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final List<AniList.Anime> g = got;
            final String er = err;
            h.handler.post(() -> {
                if (g != null) {
                    results = g;
                    resultsTitle = "Resultados para \u201C" + q + "\u201D";
                    status = "";
                } else status = "A busca falhou (" + er + ").";
                refresh(P_ANIMES);
            });
        }).start();
    }

    // ------------------------------------------------------------------ busca avançada (página 10)

    static final String[][] GENEROS = {{"Action", "Ação"}, {"Adventure", "Aventura"}, {"Comedy", "Comédia"}, {"Drama", "Drama"},
            {"Fantasy", "Fantasia"}, {"Romance", "Romance"}, {"Sci-Fi", "Ficção científica"}, {"Slice of Life", "Cotidiano"},
            {"Sports", "Esportes"}, {"Supernatural", "Sobrenatural"}, {"Mystery", "Mistério"}, {"Psychological", "Psicológico"},
            {"Thriller", "Suspense"}, {"Horror", "Terror"}, {"Mecha", "Mecha"}, {"Music", "Música"}, {"Mahou Shoujo", "Garota mágica"},
            {"Ecchi", "Ecchi"}};
    static final String[][] FORMATOS = {{"", "Qualquer"}, {"TV", "Série de TV"}, {"MOVIE", "Filme"}, {"OVA", "OVA"}, {"ONA", "ONA (web)"},
            {"SPECIAL", "Especial"}, {"TV_SHORT", "Curta"}};
    static final String[][] SITUACOES = {{"", "Qualquer"}, {"RELEASING", "Em exibição"}, {"FINISHED", "Finalizado"}, {"NOT_YET_RELEASED", "Em breve"}};
    static final String[][] TEMPORADAS = {{"", "Qualquer"}, {"WINTER", "Inverno (jan–mar)"}, {"SPRING", "Primavera (abr–jun)"},
            {"SUMMER", "Verão (jul–set)"}, {"FALL", "Outono (out–dez)"}};
    static final String[][] ORDENS = {{"POPULARITY_DESC", "Mais populares"}, {"SCORE_DESC", "Melhor nota"}, {"TRENDING_DESC", "Em alta"},
            {"START_DATE_DESC", "Mais recentes"}};

    final Set<String> fGenres = new LinkedHashSet<>();
    String fFormat = "", fStatus = "", fSeason = "", fYear = "", fSort = "POPULARITY_DESC", resultsTitle = "";

    /** Etiqueta marcável; pinta sozinha conforme seleção e foco. */
    TextView chip(String label, final boolean[] on) {
        final TextView t = h.text(label, 11, Home.WHITE, Typeface.NORMAL);
        t.setGravity(Gravity.CENTER);
        t.setPadding(h.dp(13), 0, h.dp(13), 0);
        t.setFocusable(true);
        final GradientDrawable g = h.rr(0xCC10131A, h.dp(15));
        t.setBackground(g);
        final Runnable paint = () -> {
            g.setColor(on[0] ? 0xFF1553D6 : 0xCC10131A);
            g.setStroke(h.dp(t.isFocused() ? 2 : 1), t.isFocused() ? Home.WHITE : on[0] ? 0xFF5C9BFF : 0xFF2B303B);
            t.setTypeface(Typeface.DEFAULT, on[0] ? Typeface.BOLD : Typeface.NORMAL);
        };
        t.setTag(R.string.app_name, paint);
        t.setOnFocusChangeListener((x, has) -> paint.run());
        paint.run();
        return t;
    }

    static void repaint(View chip) {
        Object p = chip.getTag(R.string.app_name);
        if (p instanceof Runnable) ((Runnable) p).run();
    }

    void addChip(LinearLayout row, View c) {
        int w = Home.WRAP;
        if (c instanceof TextView) { // largura medida em negrito, para o texto não cortar ao marcar
            android.graphics.Paint m = new android.graphics.Paint(((TextView) c).getPaint());
            m.setTypeface(Typeface.DEFAULT_BOLD);
            w = (int) m.measureText(((TextView) c).getText().toString()) + h.dp(30);
        }
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h.dp(30));
        p.rightMargin = h.dp(8);
        row.addView(c, p);
    }

    /** Linha em que só uma opção fica marcada. */
    void choiceRow(LinearLayout v, String title, String[][] opts, final String[] holder) {
        v.addView(h.sectionLabel(title, h.dp(8)));
        final LinearLayout row = h.hRow(v);
        final List<boolean[]> states = new ArrayList<>();
        for (final String[] o : opts) {
            final boolean[] on = {o[0].equals(holder[0])};
            states.add(on);
            TextView c = chip(o[1], on);
            c.setOnClickListener(x -> {
                holder[0] = o[0];
                for (int i = 0; i < states.size(); i++) {
                    states.get(i)[0] = states.get(i) == on;
                    repaint(row.getChildAt(i));
                }
                saveFilter(title, o[0]);
            });
            addChip(row, c);
        }
    }

    void saveFilter(String title, String value) {
        if (title.startsWith("Formato")) fFormat = value;
        else if (title.startsWith("Situação")) fStatus = value;
        else if (title.startsWith("Temporada")) fSeason = value;
        else if (title.startsWith("Ano")) fYear = value;
        else fSort = value;
    }

    View filterPage() {
        LinearLayout v = column();
        header(v, "Busca avançada", "Combine nome, categorias, formato, situação, temporada e ano · dados do AniList");

        LinearLayout btns = new LinearLayout(h);
        btns.setClipChildren(false);
        btns.setPadding(h.dp(2), 0, 0, h.dp(2));
        View go = h.pill("Buscar", Home.Icon.SEARCH, Home.WHITE, 0xFF0A0C10, Home.WHITE);
        go.setTag("first");
        go.setOnClickListener(x -> doBrowse());
        btns.addView(go, lp(100));
        final String nome = query.isEmpty() ? "Nome: qualquer" : "Nome: " + (query.length() > 18 ? query.substring(0, 18) + "…" : query);
        View name = h.pill(nome, Home.Icon.SEARCH, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        name.setOnClickListener(x -> nameDialog());
        btns.addView(name, lp(Math.max(150, 60 + nome.length() * 7)));
        View clear = h.pill("Limpar filtros", Home.Icon.PLUS, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        clear.setOnClickListener(x -> {
            fGenres.clear();
            fFormat = fStatus = fSeason = fYear = query = "";
            fSort = "POPULARITY_DESC";
            refresh(P_FILTER);
        });
        btns.addView(clear, lp(130));
        View back = h.pill("Voltar", Home.Icon.PLAY, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        back.setOnClickListener(x -> h.showPage(P_ANIMES));
        btns.addView(back, lp(96));
        v.addView(btns);

        v.addView(h.sectionLabel("Categorias (pode marcar várias)", h.dp(8)));
        LinearLayout gr = h.hRow(v);
        for (final String[] gname : GENEROS) {
            final boolean[] on = {fGenres.contains(gname[0])};
            final TextView c = chip(gname[1], on);
            c.setOnClickListener(x -> {
                on[0] = !on[0];
                if (on[0]) fGenres.add(gname[0]);
                else fGenres.remove(gname[0]);
                repaint(c);
            });
            addChip(gr, c);
        }
        choiceRow(v, "Formato", FORMATOS, new String[]{fFormat});
        choiceRow(v, "Situação", SITUACOES, new String[]{fStatus});
        choiceRow(v, "Temporada do ano", TEMPORADAS, new String[]{fSeason});
        int now = Calendar.getInstance().get(Calendar.YEAR);
        String[][] anos = new String[14][];
        anos[0] = new String[]{"", "Qualquer"};
        for (int i = 1; i < anos.length; i++) anos[i] = new String[]{String.valueOf(now + 2 - i), String.valueOf(now + 2 - i)};
        choiceRow(v, "Ano", anos, new String[]{fYear});
        choiceRow(v, "Ordenar por", ORDENS, new String[]{fSort});
        return scroll(v);
    }

    void nameDialog() {
        final EditText input = new EditText(h);
        input.setSingleLine(true);
        input.setHint("Nome do anime (opcional)");
        input.setText(query);
        new AlertDialog.Builder(h, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Nome")
                .setView(input)
                .setPositiveButton("OK", (x, w) -> {
                    query = input.getText().toString().trim();
                    refresh(P_FILTER);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    void doBrowse() {
        final List<String> genres = new ArrayList<>(fGenres);
        List<String> parts = new ArrayList<>();
        if (!query.isEmpty()) parts.add("\u201C" + query + "\u201D");
        for (String[] g : GENEROS) if (fGenres.contains(g[0])) parts.add(g[1]);
        for (String[] o : FORMATOS) if (!fFormat.isEmpty() && o[0].equals(fFormat)) parts.add(o[1]);
        for (String[] o : SITUACOES) if (!fStatus.isEmpty() && o[0].equals(fStatus)) parts.add(o[1]);
        for (String[] o : TEMPORADAS) if (!fSeason.isEmpty() && o[0].equals(fSeason)) parts.add(o[1]);
        if (!fYear.isEmpty()) parts.add(fYear);
        final String title = parts.isEmpty() ? "Resultados" : "Resultados: " + TextUtils.join(" · ", parts);
        final String q = query, fo = fFormat, st = fStatus, se = fSeason, so = fSort;
        final int year = fYear.isEmpty() ? 0 : Integer.parseInt(fYear);
        status = "Buscando…";
        h.showPage(P_ANIMES);
        new Thread(() -> {
            List<AniList.Anime> got = null;
            String err = null;
            try {
                got = api.browse(q, genres, fo, st, se, year, so);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final List<AniList.Anime> g = got;
            final String er = err;
            h.handler.post(() -> {
                if (g != null) {
                    results = g;
                    resultsTitle = title;
                    status = "";
                } else status = "A busca falhou (" + er + ").";
                refresh(P_ANIMES);
            });
        }).start();
    }

    // ------------------------------------------------------------------ detalhe (página 8)

    void openDetail(AniList.Anime a, int from) {
        detail = a;
        askWatched = false;
        askEpisode = 0;
        detailFrom = from;
        status = "";
        h.showPage(P_DETAIL);
        final int id = a.id;
        new Thread(() -> {
            try {
                List<AniList.Anime> got = api.byIds(Collections.singletonList(id));
                if (got.isEmpty()) return;
                final AniList.Anime full = got.get(0);
                h.handler.post(() -> {
                    if (detail != null && detail.id == id) {
                        full.at = detail.at;
                        full.episode = detail.episode;
                        detail = full;
                        refresh(P_DETAIL);
                    }
                });
            } catch (Exception ignored) {
            }
        }).start();
    }

    View detailPage() {
        final AniList.Anime a = detail;
        LinearLayout v = column();
        if (a == null) return scroll(v);
        LinearLayout row = new LinearLayout(h);
        row.setClipChildren(false);

        FrameLayout pf = new FrameLayout(h);
        GradientDrawable bg = h.rr(Home.CARD, h.dp(10));
        pf.setBackground(bg);
        pf.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        pf.setClipToOutline(true);
        ImageView iv = new ImageView(h);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Img.load(h, a.pictureLarge.isEmpty() ? a.picture : a.pictureLarge, iv, h.dp(170));
        pf.addView(iv, new FrameLayout.LayoutParams(Home.MATCH, Home.MATCH));
        row.addView(pf, new LinearLayout.LayoutParams(h.dp(170), h.dp(240)));

        LinearLayout col = new LinearLayout(h);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setPadding(h.dp(20), 0, h.dp(26), 0);
        TextView title = h.text(a.title, 22, Home.WHITE, Typeface.BOLD);
        title.setSingleLine(false);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);

        List<String> info = new ArrayList<>();
        if (!a.statusPt().isEmpty()) info.add(a.statusPt());
        if (a.episodes > 0) info.add(a.episodes + " episódios");
        if (a.score > 0) info.add("Nota " + a.score + "/100");
        if (!info.isEmpty()) col.addView(line(TextUtils.join("  ·  ", info), Home.MUTED));
        SimpleDateFormat f = new SimpleDateFormat("EEEE, dd/MM 'às' HH:mm", br);
        if (a.nextAt > 0) col.addView(line("Próximo episódio: " + a.nextEpisode + " — " + f.format(new Date(a.nextAt)), 0xFFE3E6EC));
        col.addView(line("Onde assistir: " + (a.platforms.isEmpty() ? "não informado" : a.platformsText()), 0xFF8FB4FF));
        for (AniList.Anime s : a.sequels) {
            col.addView(line("Continuação: " + s.title + (s.statusPt().isEmpty() ? "" : " — " + s.statusPt()), 0xFFE3E6EC));
        }

        // assistir no app oficial da plataforma (os que estão instalados na TV)
        LinearLayout watch = new LinearLayout(h);
        watch.setClipChildren(false);
        watch.setPadding(0, h.dp(10), 0, 0);
        int shown = 0;
        for (int i = 0; i < a.platforms.size() && shown < 2; i++) {
            final String pkg = Platforms.packageFor(a.platforms.get(i));
            final Home.AppInfo app = pkg == null ? null : h.find(pkg);
            if (app == null) continue;
            final String url = i < a.platformUrls.size() ? a.platformUrls.get(i) : "";
            String label = "Assistir no " + app.label;
            View wb = h.pill(label, Home.Icon.PLAY, 0xFF1553D6, Home.WHITE, 0xFF5C9BFF);
            wb.setOnClickListener(x -> {
                askWatched = api.logged();
                askEpisode = 0;
                h.openPlatform(app, url);
            });
            watch.addView(wb, lp(64 + label.length() * 7));
            shown++;
        }
        if (shown > 0) col.addView(watch);

        // progresso na conta do AniList
        boolean markFocus = false;
        if (api.logged()) {
            final int done = Math.max(a.progress, 0), next = askEpisode > done ? askEpisode : done + 1;
            int aired = a.lastAired();
            boolean canMark = (aired == 0 || next <= aired) && (a.episodes == 0 || next <= a.episodes) && !"NOT_YET_RELEASED".equals(a.status);
            col.addView(line("Seu progresso no AniList: " + (a.progress < 0 ? "ainda não está na sua lista" : done + (a.episodes > 0 ? " de " + a.episodes : "") + " episódios assistidos")
                    + (canMark ? "" : a.progress >= 0 ? " · você está em dia" : ""), 0xFFE3E6EC));
            if (canMark) {
                View mb = h.pill("Marcar ep. " + next + " como assistido", Home.Icon.PLUS, askWatched ? Home.WHITE : 0xCC10131A,
                        askWatched ? 0xFF0A0C10 : Home.WHITE, askWatched ? Home.WHITE : 0xFF2B303B);
                if (askWatched) {
                    mb.setTag("first");
                    markFocus = true;
                }
                mb.setOnClickListener(x -> markWatched(a, next));
                LinearLayout mrow = new LinearLayout(h);
                mrow.setClipChildren(false);
                mrow.setPadding(0, h.dp(10), 0, 0);
                mrow.addView(mb, lp(230));
                col.addView(mrow);
            }
        }

        LinearLayout btns = new LinearLayout(h);
        btns.setClipChildren(false);
        btns.setPadding(0, h.dp(16), 0, 0);
        final boolean fav = isFav(a.id);
        View fb = h.pill(fav ? "Remover dos favoritos" : "Favoritar", Home.Icon.STAR, fav ? 0xCC10131A : Home.WHITE,
                fav ? Home.WHITE : 0xFF0A0C10, fav ? 0xFF2B303B : Home.WHITE);
        if (!markFocus) fb.setTag("first");
        fb.setOnClickListener(x -> toggleFav(a));
        btns.addView(fb, lp(fav ? 180 : 110));
        View back = h.pill("Voltar", Home.Icon.PLAY, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        back.setOnClickListener(x -> h.showPage(detailFrom));
        btns.addView(back, lp(96));
        col.addView(btns);
        if (!status.isEmpty()) col.addView(note(status));
        col.addView(note(fav ? "Você será avisado na TV quando sair episódio novo ou temporada nova deste anime."
                : "Favorite para ser avisado na TV de episódios e temporadas novas."));

        row.addView(col, new LinearLayout.LayoutParams(0, Home.WRAP, 1));
        v.addView(row);

        // episódios com link direto para o app da plataforma (só das plataformas instaladas na TV)
        List<Object[]> eps = new ArrayList<>(); // {número, título, miniatura, endereço, app}
        for (int i = 0; i < a.eps.size(); i++) {
            String[] e = a.eps.get(i);
            String pkg = Platforms.packageFor(e[3]);
            Home.AppInfo app = pkg == null ? null : h.find(pkg);
            if (app == null) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9]+)").matcher(e[0]);
            int num = m.find() ? Integer.parseInt(m.group(1)) : i + 1;
            eps.add(new Object[]{num, e[0], e[1], e[2], app});
        }
        if (!eps.isEmpty()) {
            Collections.sort(eps, (x, y) -> (Integer) x[0] - (Integer) y[0]);
            int done = Math.max(a.progress, 0);
            int from = 0; // séries longas: começa perto do próximo episódio a assistir
            if (eps.size() > 40) {
                for (int i = 0; i < eps.size(); i++) {
                    if ((Integer) eps.get(i)[0] > done) {
                        from = Math.max(0, i - 2);
                        break;
                    }
                }
                from = Math.min(from, eps.size() - 40);
            }
            int to = Math.min(eps.size(), from + 40);
            v.addView(h.sectionLabel("Episódios  ·  " + eps.size() + (to - from < eps.size() ? "  (mostrando " + eps.get(from)[0] + " a " + eps.get(to - 1)[0] + ")" : ""), h.dp(16)));
            LinearLayout er = h.hRow(v);
            for (int i = from; i < to; i++) {
                final Object[] e = eps.get(i);
                final int num = (Integer) e[0];
                FrameLayout ec = h.cardShell(h.dp(150), h.dp(108));
                ImageView th = new ImageView(h);
                th.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Img.load(h, (String) e[2], th, h.dp(150));
                if (num <= done) th.setAlpha(0.45f);
                ec.addView(th, new FrameLayout.LayoutParams(Home.MATCH, h.dp(84)));
                TextView t = h.text((String) e[1], 8.5f, num <= done ? Home.MUTED : Home.WHITE, Typeface.BOLD);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setPadding(h.dp(6), h.dp(5), h.dp(6), 0);
                t.setBackgroundColor(0xFF12151C);
                FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(Home.MATCH, h.dp(24));
                tl.gravity = Gravity.BOTTOM;
                ec.addView(t, tl);
                FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(Home.WRAP, Home.WRAP);
                bl.leftMargin = h.dp(4);
                bl.topMargin = h.dp(4);
                ec.addView(badge(num <= done ? "ep " + num + " · assistido" : "ep " + num, num <= done ? 0xE62B303B : 0xE61553D6), bl);
                ec.setOnClickListener(x -> {
                    askWatched = api.logged();
                    askEpisode = num;
                    h.openPlatform((Home.AppInfo) e[4], (String) e[3]);
                });
                er.addView(ec);
            }
        }
        return scroll(v);
    }

    boolean askWatched; // voltou de um app de streaming: deixa "marcar como assistido" em foco
    int askEpisode;     // episódio aberto pela lista (0 = abriu pela série)

    void markWatched(final AniList.Anime a, final int episode) {
        status = "Gravando no AniList…";
        askWatched = false;
        askEpisode = 0;
        refresh(P_DETAIL);
        new Thread(() -> {
            String msg;
            try {
                boolean last = a.episodes > 0 && episode >= a.episodes;
                api.saveProgress(a.id, episode, last);
                a.progress = episode;
                msg = "Episódio " + episode + " marcado como assistido no AniList." + (last ? " Anime concluído!" : "");
            } catch (Exception e) {
                msg = "Não foi possível gravar no AniList (" + e.getMessage() + ").";
            }
            final String m = msg;
            h.handler.post(() -> {
                status = m;
                watching = null;
                refresh(P_DETAIL);
            });
        }).start();
    }

    TextView line(String s, int color) {
        TextView t = h.text(s, 12, color, Typeface.NORMAL);
        t.setSingleLine(false);
        t.setPadding(0, h.dp(6), 0, 0);
        return t;
    }

    void toggleFav(final AniList.Anime a) {
        final boolean adding = !isFav(a.id);
        try {
            JSONObject f = json("favs");
            if (adding) putFav(f, a);
            else f.remove(String.valueOf(a.id));
            api.prefs.edit().putString("favs", f.toString()).apply();
        } catch (Exception ignored) {
        }
        status = adding ? "Favoritado." : "Removido dos favoritos.";
        refresh(P_DETAIL);
        // espelha na conta só quando o estado de lá é diferente (a API só sabe alternar)
        if (api.logged() && a.favourite != adding) {
            new Thread(() -> {
                String msg;
                try {
                    api.toggleFavourite(a.id);
                    a.favourite = adding;
                    msg = adding ? "Favoritado na TV e na sua conta do AniList." : "Removido dos favoritos na TV e na conta.";
                } catch (Exception e) {
                    msg = "Guardado na TV, mas a conta do AniList não aceitou (" + e.getMessage() + ").";
                }
                final String m = msg;
                h.handler.post(() -> {
                    status = m;
                    refresh(P_DETAIL);
                });
            }).start();
        }
    }

    // ------------------------------------------------------------------ login (página 9)

    void startLogin() {
        if (!api.canLogin()) {
            status = "O login ainda não foi configurado neste launcher (falta o Client ID do AniList; veja o README).";
            refresh(P_ANIMES);
            return;
        }
        loginMsg = "Aguardando você entrar pelo celular…";
        api.startLogin((ok, message) -> h.handler.post(() -> {
            if (ok) {
                status = "Você entrou como " + api.userName() + ".";
                watching = null;
                importFavourites();
                h.showPage(P_ANIMES);
            } else {
                loginMsg = message;
                refresh(P_LOGIN);
            }
        }));
        h.showPage(P_LOGIN);
    }

    /** Traz para a TV os favoritos que já existem na conta. */
    void importFavourites() {
        new Thread(() -> {
            try {
                List<AniList.Anime> acc = api.accountFavourites();
                JSONObject f = json("favs");
                for (AniList.Anime a : acc) if (!f.has(String.valueOf(a.id))) putFav(f, a);
                api.prefs.edit().putString("favs", f.toString()).apply();
                h.handler.post(() -> refresh(P_ANIMES));
            } catch (Exception ignored) {
            }
        }).start();
    }

    View loginPage() {
        LinearLayout v = column();
        header(v, "Entrar no AniList", "A TV não tem navegador, então o login é feito pelo celular.");
        String ip = AniList.localIp();
        String[] steps = {
                "1.  Conecte o celular no mesmo Wi-Fi da TV.",
                "2.  No navegador do celular, abra o endereço abaixo.",
                "3.  Entre na sua conta do AniList e toque em Authorize.",
        };
        for (String s : steps) v.addView(line(s, 0xFFE3E6EC));
        TextView addr = h.text(ip == null ? "TV sem rede" : "http://" + ip + ":" + AniList.PORT, 30, 0xFF6FA5FF, Typeface.BOLD);
        addr.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        addr.setPadding(0, h.dp(16), 0, h.dp(10));
        v.addView(addr);
        v.addView(note(loginMsg));
        v.addView(note("A senha é digitada só no site do AniList, no seu celular. A TV recebe apenas a autorização."));
        View cancel = h.pill("Cancelar", Home.Icon.PLAY, 0xCC10131A, Home.WHITE, 0xFF2B303B);
        cancel.setTag("first");
        cancel.setOnClickListener(x -> {
            api.stopLogin();
            h.showPage(P_ANIMES);
        });
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(h.dp(110), h.dp(36));
        cl.topMargin = h.dp(10);
        v.addView(cancel, cl);
        return scroll(v);
    }

    // ------------------------------------------------------------------ avisos

    /**
     * Confere episódios e temporadas novas dos favoritos (e do que a conta está assistindo).
     * Uma consulta só para todos. Na primeira vez que um anime é conferido, guarda o ponto de
     * partida sem avisar de episódio (mas avisa se já existe continuação anunciada ou no ar).
     */
    void checkNotices(final boolean manual) {
        if (checking) return;
        checking = true;
        if (manual) {
            status = "Verificando novidades…";
            refresh(P_ANIMES);
        }
        new Thread(() -> {
            int novos = 0;
            String err = null;
            try {
                Set<Integer> ids = new LinkedHashSet<>();
                for (AniList.Anime a : favs()) ids.add(a.id);
                if (api.logged()) {
                    List<AniList.Anime> w = api.watching();
                    for (AniList.Anime a : w) ids.add(a.id);
                    final List<AniList.Anime> wf = w;
                    h.handler.post(() -> watching = wf);
                }
                if (!ids.isEmpty()) {
                    JSONObject seen = json("seen");
                    JSONArray ns = notices();
                    for (AniList.Anime a : api.byIds(ids)) {
                        String key = String.valueOf(a.id);
                        JSONObject s = seen.optJSONObject(key);
                        boolean first = s == null;
                        if (first) s = new JSONObject();
                        int aired = a.lastAired();
                        if (!first && aired > s.optInt("ep", 0)) {
                            addNotice(ns, "Episódio " + aired + " de " + a.title + " saiu"
                                    + (a.platforms.isEmpty() ? "" : " (" + a.platformsText() + ")"), a);
                            novos++;
                        }
                        if (aired > 0) s.put("ep", aired);
                        JSONObject sq = s.optJSONObject("sq");
                        if (sq == null) sq = new JSONObject();
                        for (AniList.Anime q : a.sequels) {
                            String old = sq.optString(String.valueOf(q.id), "");
                            if (old.isEmpty() && ("NOT_YET_RELEASED".equals(q.status) || q.airing())) {
                                addNotice(ns, (q.airing() ? "Temporada nova no ar: " : "Temporada nova anunciada: ") + q.title, q);
                                novos++;
                            } else if (!old.isEmpty() && !old.equals(q.status) && q.airing()) {
                                addNotice(ns, "Temporada nova estreou: " + q.title, q);
                                novos++;
                            }
                            sq.put(String.valueOf(q.id), q.status);
                        }
                        s.put("sq", sq);
                        seen.put(key, s);
                    }
                    api.prefs.edit().putString("seen", seen.toString()).putString("notices", ns.toString()).apply();
                }
            } catch (Exception e) {
                err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            final int n = novos;
            final String er = err;
            h.handler.post(() -> {
                checking = false;
                checkedAt = System.currentTimeMillis();
                if (manual) {
                    status = er != null ? "Não foi possível verificar (" + er + ")."
                            : n > 0 ? n + (n == 1 ? " aviso novo." : " avisos novos.") : "Nenhuma novidade.";
                }
                if (n > 0) Toast.makeText(h, n == 1 ? "1 aviso novo de anime" : n + " avisos novos de animes", Toast.LENGTH_LONG).show();
                refresh(P_ANIMES);
            });
        }).start();
    }
}
