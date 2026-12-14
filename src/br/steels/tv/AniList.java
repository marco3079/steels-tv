package br.steels.tv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Cliente da API do AniList (GraphQL em https://graphql.anilist.co).
 *
 * Calendário, busca e detalhes são públicos (sem chave). O login é opcional e usa o
 * "implicit grant" do AniList. Como a TV não tem navegador, o launcher abre um servidor na
 * rede local: a pessoa abre http://IP-DA-TV:8765 no celular, autoriza no site do AniList e a
 * página de retorno (docs/anilist.html, no GitHub Pages) devolve o acesso para a TV.
 * O Client ID (número público, criado em anilist.co/settings/developer) fica em
 * res/values/strings.xml (anilist_client_id).
 */
class AniList {

    static final String URL_API = "https://graphql.anilist.co";
    static final int PORT = 8765;

    static final String MEDIA = "id title{romaji english} coverImage{large extraLarge} status episodes format averageScore "
            + "popularity isAdult isFavourite nextAiringEpisode{airingAt episode} externalLinks{site type url} mediaListEntry{progress status}";
    static final String RELATIONS = " relations{edges{relationType node{id type status title{romaji english} coverImage{large extraLarge}}}} streamingEpisodes{title thumbnail url site}";

    /** Um anime, só com o que as telas usam. */
    static class Anime {
        int id, episodes, score, popularity, nextEpisode;
        long nextAt;          // millis do próximo episódio (0 = sem previsão)
        String title = "", picture = "", pictureLarge = "", status = "", format = "";
        boolean adult, favourite;
        List<String> platforms = new ArrayList<>();
        List<String> platformUrls = new ArrayList<>(); // mesma ordem de platforms
        int progress = -1;    // episódios assistidos na conta (-1 = não está na lista ou sem login)
        String listStatus = "";
        List<Anime> sequels = new ArrayList<>(); // só nas consultas com RELATIONS
        /** Episódios com link de plataforma: {título, miniatura, endereço, plataforma}. Só com RELATIONS. */
        List<String[]> eps = new ArrayList<>();
        // preenchidos pelo calendário: o episódio daquela data
        long at;
        int episode;

        static Anime from(JSONObject m) {
            Anime a = new Anime();
            a.id = m.optInt("id");
            JSONObject t = m.optJSONObject("title");
            if (t != null) {
                String en = t.isNull("english") ? "" : t.optString("english", "");
                a.title = en.isEmpty() ? t.optString("romaji", "") : en;
            }
            JSONObject c = m.optJSONObject("coverImage");
            if (c != null) {
                a.picture = c.optString("large", "");
                a.pictureLarge = c.optString("extraLarge", a.picture);
            }
            a.status = m.optString("status", "");
            a.format = m.optString("format", "");
            a.episodes = m.optInt("episodes", 0);
            a.score = m.optInt("averageScore", 0);
            a.popularity = m.optInt("popularity", 0);
            a.adult = m.optBoolean("isAdult", false);
            a.favourite = m.optBoolean("isFavourite", false);
            JSONObject n = m.optJSONObject("nextAiringEpisode");
            if (n != null) {
                a.nextAt = n.optLong("airingAt", 0) * 1000L;
                a.nextEpisode = n.optInt("episode", 0);
            }
            JSONArray links = m.optJSONArray("externalLinks");
            if (links != null) {
                for (int i = 0; i < links.length(); i++) {
                    JSONObject l = links.optJSONObject(i);
                    if (l != null && "STREAMING".equals(l.optString("type"))) {
                        String site = l.optString("site", "");
                        if (!site.isEmpty() && !a.platforms.contains(site)) {
                            a.platforms.add(site);
                            a.platformUrls.add(l.optString("url", ""));
                        }
                    }
                }
            }
            JSONArray se = m.optJSONArray("streamingEpisodes");
            for (int i = 0; se != null && i < se.length(); i++) {
                JSONObject e = se.optJSONObject(i);
                if (e != null) a.eps.add(new String[]{e.optString("title", ""), e.optString("thumbnail", ""), e.optString("url", ""), e.optString("site", "")});
            }
            JSONObject entry = m.optJSONObject("mediaListEntry");
            if (entry != null) {
                a.progress = entry.optInt("progress", 0);
                a.listStatus = entry.optString("status", "");
            }
            JSONObject rel = m.optJSONObject("relations");
            JSONArray edges = rel == null ? null : rel.optJSONArray("edges");
            if (edges != null) {
                for (int i = 0; i < edges.length(); i++) {
                    JSONObject e = edges.optJSONObject(i);
                    JSONObject node = e == null ? null : e.optJSONObject("node");
                    if (node != null && "SEQUEL".equals(e.optString("relationType")) && "ANIME".equals(node.optString("type"))) {
                        a.sequels.add(from(node));
                    }
                }
            }
            return a;
        }

        boolean airing() {
            return "RELEASING".equals(status);
        }

        /** Último episódio já lançado (0 se ainda não dá para saber). */
        int lastAired() {
            if (nextEpisode > 0) return nextEpisode - 1;
            return "FINISHED".equals(status) ? episodes : 0;
        }

        String statusPt() {
            switch (status) {
                case "RELEASING": return "Em exibição";
                case "FINISHED": return "Finalizado";
                case "NOT_YET_RELEASED": return "Ainda não estreou";
                case "CANCELLED": return "Cancelado";
                case "HIATUS": return "Em pausa";
                default: return "";
            }
        }

        String platformsText() {
            StringBuilder sb = new StringBuilder();
            for (String p : platforms) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(p);
            }
            return sb.toString();
        }
    }

    interface LoginCallback {
        void done(boolean ok, String message);
    }

    final SharedPreferences prefs;
    final String clientId;
    private String nonce = "";
    private ServerSocket server;

    AniList(Context c) {
        prefs = c.getSharedPreferences("anilist", Context.MODE_PRIVATE);
        clientId = c.getString(R.string.anilist_client_id).trim();
    }

    boolean canLogin() {
        return clientId.length() > 0;
    }

    boolean logged() {
        return prefs.getString("token", "").length() > 0;
    }

    String userName() {
        return prefs.getString("user", "");
    }

    void logout() {
        prefs.edit().remove("token").remove("user").remove("uid").apply();
    }

    // ------------------------------------------------------------------ GraphQL

    private JSONObject gql(String query, JSONObject vars) throws Exception {
        JSONObject body = new JSONObject();
        body.put("query", query);
        if (vars != null) body.put("variables", vars);
        HttpURLConnection c = (HttpURLConnection) new URL(URL_API).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "SteelsTV");
        if (logged()) c.setRequestProperty("Authorization", "Bearer " + prefs.getString("token", ""));
        try (OutputStream o = c.getOutputStream()) {
            o.write(body.toString().getBytes("UTF-8"));
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = "";
        if (in != null) {
            try (InputStream i = in) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = i.read(buf)) > 0) out.write(buf, 0, n);
                text = out.toString("UTF-8");
            }
        }
        c.disconnect();
        if (code == 401 || (code == 400 && text.contains("Invalid token"))) {
            logout();
            throw new IOException("o acesso à conta venceu; entre de novo");
        }
        if (code == 429) throw new IOException("muitas consultas seguidas; tente em um minuto");
        if (code >= 400) throw new IOException("o AniList respondeu " + code);
        JSONObject data = new JSONObject(text).optJSONObject("data");
        if (data == null) throw new IOException("resposta vazia do AniList");
        return data;
    }

    private static JSONObject vars(Object... kv) throws Exception {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) o.put((String) kv[i], kv[i + 1]);
        return o;
    }

    private static List<Anime> mediaList(JSONArray arr) {
        List<Anime> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject m = arr.optJSONObject(i);
            if (m != null) out.add(Anime.from(m));
        }
        return out;
    }

    // ------------------------------------------------------------------ consultas

    /** Episódios que vão ao ar entre dois instantes (millis), em ordem de horário. */
    List<Anime> schedule(long from, long to) throws Exception {
        List<Anime> out = new ArrayList<>();
        String q = "query($f:Int,$t:Int,$p:Int){Page(page:$p,perPage:50){pageInfo{hasNextPage} "
                + "airingSchedules(airingAt_greater:$f,airingAt_lesser:$t,sort:TIME){airingAt episode media{" + MEDIA + "}}}}";
        for (int page = 1; page <= 12; page++) {
            JSONObject pg = gql(q, vars("f", from / 1000, "t", to / 1000, "p", page)).getJSONObject("Page");
            JSONArray arr = pg.optJSONArray("airingSchedules");
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject s = arr.getJSONObject(i);
                JSONObject m = s.optJSONObject("media");
                if (m == null) continue;
                Anime a = Anime.from(m);
                if (a.adult) continue;
                a.at = s.optLong("airingAt") * 1000L;
                a.episode = s.optInt("episode");
                out.add(a);
            }
            JSONObject info = pg.optJSONObject("pageInfo");
            if (info == null || !info.optBoolean("hasNextPage")) break;
        }
        return out;
    }

    List<Anime> search(String text) throws Exception {
        String q = "query($s:String){Page(perPage:24){media(search:$s,type:ANIME,isAdult:false,sort:POPULARITY_DESC){" + MEDIA + "}}}";
        return mediaList(gql(q, vars("s", text)).getJSONObject("Page").optJSONArray("media"));
    }

    /** Busca com filtros; qualquer filtro vazio (ou ano 0) é ignorado. */
    List<Anime> browse(String text, Collection<String> genres, String format, String status, String season, int year, String sort) throws Exception {
        JSONObject v = new JSONObject();
        if (text != null && !text.isEmpty()) v.put("s", text);
        if (genres != null && !genres.isEmpty()) v.put("g", new JSONArray(genres));
        if (!format.isEmpty()) v.put("f", format);
        if (!status.isEmpty()) v.put("st", status);
        if (!season.isEmpty()) v.put("se", season);
        if (year > 0) v.put("y", year);
        v.put("o", new JSONArray().put(sort.isEmpty() ? "POPULARITY_DESC" : sort));
        String q = "query($s:String,$g:[String],$f:MediaFormat,$st:MediaStatus,$se:MediaSeason,$y:Int,$o:[MediaSort]){Page(perPage:40){"
                + "media(search:$s,genre_in:$g,format:$f,status:$st,season:$se,seasonYear:$y,sort:$o,type:ANIME,isAdult:false){" + MEDIA + "}}}";
        return mediaList(gql(q, v).getJSONObject("Page").optJSONArray("media"));
    }

    /** Vários animes de uma vez, com as continuações (para a tela de detalhe e para os avisos). */
    List<Anime> byIds(Collection<Integer> ids) throws Exception {
        List<Anime> out = new ArrayList<>();
        List<Integer> all = new ArrayList<>(ids);
        String q = "query($ids:[Int]){Page(perPage:50){media(id_in:$ids,type:ANIME){" + MEDIA + RELATIONS + "}}}";
        for (int i = 0; i < all.size(); i += 50) {
            JSONArray arr = new JSONArray(all.subList(i, Math.min(all.size(), i + 50)));
            out.addAll(mediaList(gql(q, vars("ids", arr)).getJSONObject("Page").optJSONArray("media")));
        }
        return out;
    }

    /** Favoritos da conta. Só com login. */
    List<Anime> accountFavourites() throws Exception {
        JSONObject v = gql("query{Viewer{favourites{anime(page:1,perPage:50){nodes{" + MEDIA + "}}}}}", null).getJSONObject("Viewer");
        return mediaList(v.getJSONObject("favourites").getJSONObject("anime").optJSONArray("nodes"));
    }

    /** O que a conta está assistindo. Só com login. */
    List<Anime> watching() throws Exception {
        List<Anime> out = new ArrayList<>();
        JSONObject c = gql("query($u:Int){MediaListCollection(userId:$u,type:ANIME,status:CURRENT){lists{entries{media{" + MEDIA + "}}}}}",
                vars("u", prefs.getInt("uid", 0))).optJSONObject("MediaListCollection");
        JSONArray lists = c == null ? null : c.optJSONArray("lists");
        for (int i = 0; lists != null && i < lists.length(); i++) {
            JSONArray entries = lists.getJSONObject(i).optJSONArray("entries");
            for (int j = 0; entries != null && j < entries.length(); j++) {
                JSONObject m = entries.getJSONObject(j).optJSONObject("media");
                if (m != null) out.add(Anime.from(m));
            }
        }
        return out;
    }

    /** Liga/desliga o favorito na conta (a API só oferece alternar). */
    void toggleFavourite(int id) throws Exception {
        gql("mutation($id:Int){ToggleFavourite(animeId:$id){anime{pageInfo{total}}}}", vars("id", id));
    }

    /** Grava na conta quantos episódios foram assistidos (e conclui o anime no último). */
    void saveProgress(int id, int progress, boolean completed) throws Exception {
        gql("mutation($id:Int,$p:Int,$s:MediaListStatus){SaveMediaListEntry(mediaId:$id,progress:$p,status:$s){id progress status}}",
                vars("id", id, "p", progress, "s", completed ? "COMPLETED" : "CURRENT"));
    }

    private void loadViewer() throws Exception {
        JSONObject v = gql("query{Viewer{id name}}", null).getJSONObject("Viewer");
        prefs.edit().putInt("uid", v.optInt("id")).putString("user", v.optString("name", "")).apply();
    }

    // ------------------------------------------------------------------ login pelo celular

    static String pagesUrl() {
        String[] p = Version.REPO.split("/");
        return "https://" + p[0].toLowerCase() + ".github.io/" + (p.length > 1 ? p[1] : "") + "/anilist.html";
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /** IP da TV na rede local, ou null sem rede. */
    static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Abre o servidor de login por até 10 minutos. O endereço para o celular é http://IP:8765 */
    synchronized void startLogin(final LoginCallback cb) {
        stopLogin();
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        nonce = sb.toString();
        final String ip = localIp();
        if (ip == null) {
            cb.done(false, "A TV está sem rede.");
            return;
        }
        final ServerSocket ss;
        try {
            ss = new ServerSocket(PORT);
            ss.setSoTimeout(10 * 60 * 1000);
        } catch (IOException e) {
            cb.done(false, "Não foi possível abrir o login na rede: " + e.getMessage());
            return;
        }
        server = ss;
        new Thread(() -> {
            try {
                while (!ss.isClosed()) {
                    try (Socket s = ss.accept()) {
                        s.setSoTimeout(8000);
                        if (handle(s, ip, cb)) break;
                    }
                }
            } catch (IOException e) {
                if (!ss.isClosed()) cb.done(false, "O tempo para entrar acabou. Tente de novo.");
            } finally {
                try {
                    ss.close();
                } catch (IOException ignored) {
                }
            }
        }).start();
    }

    synchronized void stopLogin() {
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
            }
            server = null;
        }
    }

    private static void reply(Socket s, String status, String extraHeader, String html) throws IOException {
        byte[] body = html.getBytes("UTF-8");
        String head = "HTTP/1.1 " + status + "\r\n" + extraHeader + "Content-Type: text/html; charset=utf-8\r\nContent-Length: "
                + body.length + "\r\nConnection: close\r\n\r\n";
        OutputStream o = s.getOutputStream();
        o.write(head.getBytes("UTF-8"));
        o.write(body);
        o.flush();
    }

    private static String page(String msg) {
        return "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<body style='font-family:sans-serif;background:#05070b;color:#fff;padding:32px'>"
                + "<h2 style='color:#1f6bff'>Steel's TV</h2><p style='font-size:18px'>" + msg + "</p>";
    }

    /** @return true quando o login terminou e o servidor pode fechar */
    private boolean handle(Socket s, String ip, LoginCallback cb) throws IOException {
        String line = new BufferedReader(new InputStreamReader(s.getInputStream(), "UTF-8")).readLine();
        if (line == null) return false;
        String[] parts = line.split(" ");
        String path = parts.length > 1 ? parts[1] : "/";
        if (path.startsWith("/cb")) {
            String token = null, st = null;
            int q = path.indexOf('?');
            if (q > 0) {
                for (String kv : path.substring(q + 1).split("&")) {
                    int e = kv.indexOf('=');
                    if (e < 0) continue;
                    String k = kv.substring(0, e), v = URLDecoder.decode(kv.substring(e + 1), "UTF-8");
                    if (k.equals("token")) token = v;
                    if (k.equals("state")) st = v;
                }
            }
            if (token == null || token.isEmpty() || !nonce.equals(st)) {
                reply(s, "400 Bad Request", "", page("Este link de login não vale mais. Comece de novo pela TV."));
                return false;
            }
            prefs.edit().putString("token", token).apply();
            try {
                loadViewer();
                reply(s, "200 OK", "", page("Pronto! Você entrou" + (userName().isEmpty() ? "" : " como <b>" + userName() + "</b>")
                        + ". Pode voltar para a TV."));
                cb.done(true, "");
            } catch (Exception e) {
                logout();
                reply(s, "200 OK", "", page("O AniList recusou o login. Tente de novo pela TV."));
                cb.done(false, "O AniList recusou o login: " + e.getMessage());
            }
            return true;
        }
        if (path.equals("/") || path.startsWith("/?")) {
            String url = pagesUrl() + "?tv=" + enc(ip + ":" + PORT) + "&n=" + enc(nonce) + "&client=" + enc(clientId);
            reply(s, "302 Found", "Location: " + url + "\r\n", "");
            return false;
        }
        reply(s, "404 Not Found", "", "");
        return false;
    }
}
