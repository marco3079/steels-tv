package br.steels.tv;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Camada das plataformas de streaming: é o único lugar que sabe qual app de TV corresponde a
 * cada plataforma e como abrir um anime ou episódio dentro dele.
 *
 * O launcher não toca vídeo nem extrai nada de site nenhum: ele só abre o app oficial instalado,
 * na conta de quem está usando. Para acrescentar outra fonte licenciada, inclua aqui o nome
 * (como aparece no AniList), o pacote do app e, se o app tiver, o formato do atalho.
 */
final class Platforms {

    private Platforms() {
    }

    /** {trecho do nome no AniList, pacote do app de TV}. */
    private static final String[][] APPS = {
            {"crunchyroll", "com.crunchyroll.crunchyroid"},
            {"netflix", "com.netflix.ninja"},
            {"amazon", "com.amazon.amazonvideo.livingroom"},
            {"prime video", "com.amazon.amazonvideo.livingroom"},
            {"disney", "com.disney.disneyplus"},
            {"youtube", "com.google.android.youtube.tv"},
            {"hbo", "com.wbd.stream"},
            {"hidive", "com.hidive.android"},
            {"globoplay", "com.globo.globotv"},
    };

    private static final Pattern CRUNCHYROLL = Pattern.compile("crunchyroll[.]com/(?:[a-z-]+/)?(series|watch)/([A-Z0-9]+)");

    /** Pacote do app de TV da plataforma, ou null se o launcher não conhece. */
    static String packageFor(String site) {
        String s = site == null ? "" : site.toLowerCase(Locale.ROOT);
        if (s.equals("max")) return "com.wbd.stream";
        for (String[] a : APPS) if (s.contains(a[0])) return a[1];
        return null;
    }

    /**
     * Endereço que o app entende para abrir direto no anime ou no episódio.
     * @return o atalho, ou null para abrir o app na tela inicial dele
     */
    static String deepLink(String pkg, String url) {
        if (url == null || url.isEmpty()) return null;
        if ("com.crunchyroll.crunchyroid".equals(pkg)) {
            // o app de TV só aceita crunchyroll://series/ID e crunchyroll://watch/ID
            Matcher m = CRUNCHYROLL.matcher(url);
            return m.find() ? "crunchyroll://" + m.group(1) + "/" + m.group(2) : null;
        }
        return url.startsWith("http") ? url : null;
    }
}
