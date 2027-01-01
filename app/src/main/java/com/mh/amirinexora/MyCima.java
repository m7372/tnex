package com.mh.amirinexora;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * أفلام ومسلسلات الأميري نكسورا من MyCima (mycima.business).
 * البطاقة div.GridItem، البوستر data-lazy-style على .BG--GridItem،
 * الترقيم /page/N/، البحث POST /filtering/ بحقل keywords،
 * الحلقات .EpisodesList، السيرفرات ul#watch li[data-watch] عبر govid.
 * استخراج السيرفرات مثبت حيًا؛ تشغيل govid يحتاج تجربة جهاز المستخدم
 * (من شبكة التطوير يرد 403 Cloudflare)، ويمر عبر Extractor/المشغل الداخلي فقط.
 * أُعيد في 1.0.2 كمصدر إضافي جنب الوي TV بطلب المستخدم: الأساسي NEXORA
 * يشغّل Vidsharing فعليًا على جهازه وشبكته (فوبيا الحلقة 10 بجودة 360p).
 * ترتيب السيرفرات كما يرسله الموقع حرفيًا (Vidsharing أولًا غالبًا).
 */
public final class MyCima {
    public static final String BASE = "https://mycima.business";
    private static final String UA_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    /** id -> {الاسم, المسار} */
    public static final String[][] CATS = {
            {"movies", "أفلام", "/movies/"},
            {"series", "مسلسلات", "/series/"},
            {"arabic_movies", "أفلام عربي", "/category/افلام-عربي/"},
            {"foreign_movies", "أفلام أجنبي", "/category/افلام-اجنبي/"},
            {"hindi_movies", "أفلام هندي", "/category/افلام-هندي/"},
            {"anime_movies", "أفلام أنمي", "/category/افلام-انمي/"},
            {"arabic_series", "مسلسلات عربي", "/category/مسلسلات-عربي/"},
            {"foreign_series", "مسلسلات أجنبي", "/category/مسلسلات-اجنبي/"},
            {"turkish_series", "مسلسلات تركية", "/category/مسلسلات-تركية/"},
            {"dubbed_series", "مسلسلات مدبلجة", "/category/مسلسلات-مدبلجة/"},
            {"anime_series", "مسلسلات أنمي", "/category/مسلسلات-انمي/"},
            {"wrestling", "مصارعة", "/category/عروض-مصارعة/"},
    };

    private MyCima() { }

    private static Map<String, String> headers() {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", UA_DESKTOP);
        h.put("Accept-Language", "ar,en-US;q=0.9");
        h.put("Referer", BASE + "/");
        return h;
    }

    public static String catPath(String id) {
        for (String[] c : CATS) if (c[0].equals(id)) return c[2];
        return null;
    }

    public static String catName(String id) {
        for (String[] c : CATS) if (c[0].equals(id)) return c[1];
        return id;
    }

    /** يرمّز غير ASCII في المسارات العربية. */
    static String encodePath(String raw) {
        return Extractor.encodeUrl(raw);
    }

    private static final Pattern CARD = Pattern.compile(
            "<div class=\"GridItem\">\\s*<div class=\"Thumb--GridItem\">\\s*"
                    + "<a\\s+href=\"([^\"]+)\"\\s+title=\"([^\"]*)\"\\s*>\\s*"
                    + "<span class=\"BG--GridItem[^\"]*\"[^>]*data-lazy-style=\"--image:\\s*url\\(([^)]+)\\)",
            Pattern.DOTALL);
    private static final Pattern CARD_FALLBACK = Pattern.compile(
            "<div class=\"GridItem\">.*?<a\\s+href=\"([^\"]+)\"\\s+title=\"([^\"]*)\"",
            Pattern.DOTALL);
    private static final Pattern PAGE_NO = Pattern.compile("/page/(\\d+)/");

    static JSONArray cards(String html) throws Exception {
        JSONArray out = new JSONArray();
        java.util.Set<String> seen = new java.util.HashSet<>();
        Matcher m = CARD.matcher(html == null ? "" : html);
        while (m.find()) {
            String url = A2.unescape(m.group(1));
            if (!seen.add(url)) continue;
            JSONObject o = new JSONObject();
            o.put("url", url);
            o.put("title", A2.unescape(m.group(2)));
            o.put("poster", m.group(3).trim().replaceAll("^['\"]|['\"]$", ""));
            out.put(o);
        }
        if (out.length() == 0) {
            Matcher f = CARD_FALLBACK.matcher(html == null ? "" : html);
            while (f.find()) {
                String url = A2.unescape(f.group(1));
                if (!seen.add(url)) continue;
                JSONObject o = new JSONObject();
                o.put("url", url);
                o.put("title", A2.unescape(f.group(2)));
                o.put("poster", "");
                out.put(o);
            }
        }
        return out;
    }

    static int maxPage(String html) {
        int max = 1;
        Matcher m = PAGE_NO.matcher(html == null ? "" : html);
        while (m.find()) {
            try { max = Math.max(max, Integer.parseInt(m.group(1))); } catch (Exception ignored) { }
        }
        return max;
    }

    public static JSONObject list(String catId, int page) throws Exception {
        String path = catPath(catId);
        if (path == null) throw new IOException("قسم غير صالح");
        if (page < 1) page = 1;
        String url = BASE + encodePath(path) + (page > 1 ? "page/" + page + "/" : "");
        String html = Api.fetch(url, headers());
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("cat", catId);
        o.put("catName", catName(catId));
        o.put("page", page);
        o.put("maxPage", maxPage(html));
        o.put("items", cards(html));
        return o;
    }

    public static JSONObject search(String q) throws Exception {
        if (q == null || q.trim().isEmpty()) throw new IOException("اكتب كلمة البحث");
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("keywords", q.trim());
        String html = Api.postForm(BASE + "/filtering/", fields, headers());
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("query", q.trim());
        o.put("items", cards(html));
        return o;
    }

    static boolean allowedDetailUrl(String url) {
        try {
            java.net.URI u = new java.net.URI(url);
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
            // النطاق يتنقل (business/locker/recipes/wang...): أي mycima.* يقبل
            return host.startsWith("mycima.") || host.contains(".mycima.");
        } catch (Exception e) {
            return false;
        }
    }

    private static final Pattern OG_TITLE = Pattern.compile(
            "<meta property=\"og:title\" content=\"([^\"]+)\"");
    private static final Pattern OG_IMAGE = Pattern.compile(
            "<meta property=\"og:image\" content=\"([^\"]+)\"");
    private static final Pattern TITLE_TAG = Pattern.compile(
            "<title[^>]*>(.*?)</title>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern SERVER = Pattern.compile(
            "<li[^>]+data-watch=\"([^\"]+)\"[^>]*>(.*?)</li>", Pattern.DOTALL);
    private static final Pattern EPISODE = Pattern.compile(
            "<a[^>]+href=\"([^\"]+)\"[^>]*>\\s*<div class=\"Thumb\">.*?<episodetitle>(.*?)</episodetitle>",
            Pattern.DOTALL);
    private static final Pattern SEASON = Pattern.compile(
            "<li class=\"([^\"]*)\">\\s*<a class=\"no-ajax\" data-season=\"(\\d+)\"[^>]*>(.*?)</a>",
            Pattern.DOTALL);
    private static final Pattern STORY = Pattern.compile(
            "class=\"[^\"]*Story[^\"]*\"[^>]*>(.*?)</div>", Pattern.DOTALL);

    public static JSONObject detail(String url) throws Exception {
        if (!allowedDetailUrl(url)) throw new IOException("رابط عمل غير صالح");
        String html;
        try {
            html = Api.fetch(encodePath(url), headers());
        } catch (Exception e) {
            // نطاق البطاقة (wang مثلًا) يرد 500 أحيانًا: نفس المسار على business
            String alt = url.replaceFirst("^https?://[^/]+", BASE);
            if (alt.equals(url)) throw e;
            html = Api.fetch(encodePath(alt), headers());
        }
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("url", url);

        String title = "";
        Matcher tm = OG_TITLE.matcher(html);
        if (tm.find()) title = A2.unescape(tm.group(1));
        if (title.isEmpty()) {
            Matcher tt = TITLE_TAG.matcher(html);
            if (tt.find()) title = A2.stripTags(tt.group(1));
        }
        title = title.replaceAll("\\s*-\\s*وي سيما.*$", "").trim();
        o.put("title", title);

        Matcher im = OG_IMAGE.matcher(html);
        o.put("poster", im.find() ? A2.unescape(im.group(1)) : "");

        String story = "";
        Matcher sm = STORY.matcher(html);
        if (sm.find()) story = A2.stripTags(sm.group(1));
        if (story.length() > 600) story = story.substring(0, 600) + "…";
        o.put("story", story);

        JSONArray servers = new JSONArray();
        Matcher sv = SERVER.matcher(html);
        while (sv.find()) {
            JSONObject s = new JSONObject();
            s.put("name", A2.stripTags(sv.group(2)));
            s.put("label", A2.stripTags(sv.group(2)));
            s.put("url", A2.unescape(sv.group(1)));
            s.put("direct", false);
            s.put("referer", BASE + "/");
            servers.put(s);
        }
        o.put("servers", servers);

        JSONArray episodes = new JSONArray();
        java.util.Set<String> seenEp = new java.util.HashSet<>();
        Matcher ep = EPISODE.matcher(html);
        while (ep.find()) {
            String epUrl = A2.unescape(ep.group(1));
            if (epUrl.contains(".apk") || !seenEp.add(epUrl)) continue;
            JSONObject e = new JSONObject();
            e.put("url", epUrl);
            e.put("title", A2.stripTags(ep.group(2)));
            episodes.put(e);
        }
        // الحلقات تأتي تنازليًا من الموقع؛ نعرضها تصاعديًا
        JSONArray ordered = new JSONArray();
        for (int i = episodes.length() - 1; i >= 0; i--) ordered.put(episodes.get(i));
        o.put("episodes", ordered);

        JSONArray seasons = new JSONArray();
        Matcher se = SEASON.matcher(html);
        while (se.find()) {
            JSONObject s = new JSONObject();
            s.put("id", se.group(2));
            s.put("title", A2.stripTags(se.group(3)));
            s.put("active", se.group(1).contains("active"));
            seasons.put(s);
        }
        o.put("seasons", seasons);
        return o;
    }
}
