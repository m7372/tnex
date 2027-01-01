package com.mh.amirinexora;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * أفلام ومسلسلات الأميري نكسورا من الوي TV (aloytv.video).
 * الكتالوج عبر WordPress REST العام (أقسام/بحث/حلقات بتصنيف series)،
 * والسيرفرات من صفحة /watch/<slug>/servers/ مباشرة، والتشغيل على
 * المشغل الداخلي فقط عبر Extractor. مثبت حيًا حتى مقطع فعلي:
 * فيلم عربي + حلقة عربية (ليل خرمس 4) + حلقة تركية.
 * (MyCima أُزيل: كل سيرفراته عبر govid.live ترد 403 Cloudflare للجلب الخام.)
 */
public final class Aloy {
    public static final String BASE = "https://aloytv.video";
    private static final String API = BASE + "/wp-json/wp/v2";
    private static final String FIELDS =
            "_fields=id,slug,title,link,categories,series,featured_media,_links,_embedded&_embed=wp:featuredmedia";

    /** سيرفرات تعمل مع Extractor أولًا، والمعروفة بأنها تحتاج JS أو محظورة في الأخير. */
    private static final String[] GOOD_HOSTS = {"1vid", "vidspeed", "uqload", "vidmoly", "smoothpre",
            "vidhide", "byse", "vidara", "mixdrop", "dood", "playmogo", "streamwish", "filemoon"};
    private static final String[] BAD_HOSTS = {"hgcloud", "cybervynx", "voe.", "listeamed", "do7go",
            "veev", "mp4upload"};

    /** id -> {الاسم، أنماط أسماء أقسام الموقع (مطبّعة)، نوع: movie|series} */
    public static final String[][] CATS = {
            {"movies", "أفلام", "افلام", "movie"},
            {"series", "مسلسلات", "مسلسلات|انمي|برامج تلفزيونية", "series"},
            {"arabic_movies", "أفلام عربي", "افلام عربي|افلام عربية", "movie"},
            {"foreign_movies", "أفلام أجنبي", "افلام اجنبية", "movie"},
            {"turkish_movies", "أفلام تركية", "افلام تركية", "movie"},
            {"hindi_movies", "أفلام هندي", "افلام هندية", "movie"},
            {"anime_movies", "أفلام كرتون", "افلام كرتون", "movie"},
            {"arabic_series", "مسلسلات عربي", "مسلسلات عربية|مسلسلات مصرية", "series"},
            {"foreign_series", "مسلسلات أجنبي", "مسلسلات اجنبية", "series"},
            {"turkish_series", "مسلسلات تركية", "مسلسلات تركية", "series"},
            {"asian_series", "مسلسلات آسيوية", "مسلسلات اسيوية", "series"},
            {"dubbed_series", "مسلسلات مدبلجة", "مدبلجة|مدبلج", "series"},
            {"anime_series", "مسلسلات كرتون", "مسلسلات كرتون", "series"},
            {"ramadan_series", "مسلسلات رمضان", "مسلسلات رمضان", "series"},
            {"plays", "مسرحيات وبرامج", "مسرحيات|برامج تلفزيونية", "series"},
    };

    private Aloy() { }

    private static Map<String, String> headers(String referer) {
        Map<String, String> h = new HashMap<>();
        h.put("User-Agent", Api.BROWSER_UA);
        h.put("Accept-Language", "ar,en;q=0.9");
        h.put("Referer", referer == null ? BASE + "/" : referer);
        return h;
    }

    public static String catName(String id) {
        for (String[] c : CATS) if (c[0].equals(id)) return c[1];
        return id;
    }

    private static String[] catDef(String id) {
        for (String[] c : CATS) if (c[0].equals(id)) return c;
        return null;
    }

    static String slugOf(String u) {
        if (u == null) return "";
        String p = u;
        int hash = p.indexOf('#');
        if (hash >= 0) p = p.substring(0, hash);
        int q = p.indexOf('?');
        if (q >= 0) p = p.substring(0, q);
        p = p.replaceFirst("^https?://[^/]+", "");
        String[] parts = p.split("/");
        for (int i = parts.length - 1; i >= 0; i--) if (!parts[i].isEmpty()) return parts[i];
        return "";
    }

    static String host(String u) {
        try {
            String h = new java.net.URI(u).getHost();
            return h == null ? "" : h.toLowerCase().replaceFirst("^www\\.", "");
        } catch (Exception e) { return ""; }
    }

    private static String norm(String s) {
        return (s == null ? "" : s).replace("أ", "ا").replace("إ", "ا").replace("آ", "ا")
                .replace("ة", "ة").trim();
    }

    // أقسام الموقع تُحل بالاسم عند أول طلب وتُخزّن في الذاكرة، حتى لا تنكسر عند تغيّر المعرفات
    private static volatile List<JSONObject> siteCats;

    private static List<JSONObject> siteCats() throws Exception {
        List<JSONObject> cached = siteCats;
        if (cached != null) return cached;
        List<JSONObject> all = new ArrayList<>();
        for (int page = 1; page <= 3; page++) {
            String body = Api.fetch(API + "/categories?per_page=100&page=" + page
                    + "&_fields=id,name,count", headers(BASE + "/"));
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) all.add(arr.getJSONObject(i));
            if (arr.length() < 100) break;
        }
        siteCats = all;
        return all;
    }

    private static String catIds(String catId) throws Exception {
        String[] def = catDef(catId);
        if (def == null) throw new IOException("قسم غير صالح");
        String[] pats = def[2].split("\\|");
        StringBuilder ids = new StringBuilder();
        for (JSONObject c : siteCats()) {
            if (c.optInt("count") <= 0) continue;
            String n = norm(c.optString("name"));
            boolean match = false;
            for (String p : pats) {
                String np = norm(p);
                // "افلام" و"مسلسلات" العامتان: بداية الاسم فقط حتى لا تختلط الأنواع
                if (np.equals("افلام") || np.equals("مسلسلات")) {
                    if (n.startsWith(np)) { match = true; break; }
                } else if (n.contains(np)) { match = true; break; }
            }
            if (match) {
                if (ids.length() > 0) ids.append(',');
                ids.append(c.optInt("id"));
            }
        }
        if (ids.length() == 0) throw new IOException("تعذر جلب أقسام الوي TV");
        return ids.toString();
    }

    private static String poster(JSONObject p) {
        try {
            JSONObject emb = p.optJSONObject("_embedded");
            if (emb == null) return "";
            JSONArray fm = emb.optJSONArray("wp:featuredmedia");
            if (fm == null || fm.length() == 0) return "";
            JSONObject m = fm.getJSONObject(0);
            JSONObject md = m.optJSONObject("media_details");
            JSONObject sizes = md == null ? null : md.optJSONObject("sizes");
            if (sizes != null) {
                for (String k : new String[]{"medium", "medium_large", "thumbnail", "full"}) {
                    JSONObject sz = sizes.optJSONObject(k);
                    if (sz != null && !sz.optString("source_url").isEmpty()) {
                        return Extractor.encodeUrl(sz.optString("source_url"));
                    }
                }
            }
            return Extractor.encodeUrl(m.optString("source_url"));
        } catch (Exception e) {
            return "";
        }
    }

    private static String titleOf(JSONObject p) {
        JSONObject t = p.optJSONObject("title");
        String s = t == null ? p.optString("slug") : A2.stripTags(t.optString("rendered"));
        return s.replaceAll("\\s+اون\\s*لاين$", "").trim();
    }

    private static int seriesId(JSONObject p) {
        JSONArray ser = p.optJSONArray("series");
        return ser != null && ser.length() > 0 ? ser.optInt(0) : 0;
    }

    private static JSONObject item(JSONObject p, boolean seriesCard) throws Exception {
        String slug = p.optString("slug");
        String link = p.optString("link");
        int sid = seriesId(p);
        String title = titleOf(p);
        if (seriesCard) {
            // بطاقة مسلسل: اسم العمل بدون رقم الحلقة
            title = title.replaceAll("\\s+الحلقة\\s+\\d+.*$", "")
                    .replaceAll("\\s+الحلقة\\s+\\S+.*$", "").trim();
        }
        JSONObject o = new JSONObject();
        o.put("url", link + (sid > 0 ? "#sid=" + sid : ""));
        o.put("title", title);
        o.put("poster", poster(p));
        o.put("slug", slug);
        return o;
    }

    public static JSONObject list(String catId, int page) throws Exception {
        String[] def = catDef(catId);
        if (def == null) throw new IOException("قسم غير صالح");
        if (page < 1) page = 1;
        boolean series = "series".equals(def[3]);
        int perPage = series ? 100 : 36;
        String url = API + "/posts?per_page=" + perPage + "&page=" + page
                + "&categories=" + catIds(catId) + "&" + FIELDS;
        JSONArray posts = new JSONArray(Api.fetch(url, headers(BASE + "/")));
        JSONArray items = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < posts.length(); i++) {
            JSONObject p = posts.getJSONObject(i);
            String slug = p.optString("slug");
            if (!series && !slug.startsWith("film-")) continue;
            if (series) {
                // أحدث حلقة لكل مسلسل مرة واحدة في الصفحة
                int sid = seriesId(p);
                String key = sid > 0 ? "sid" + sid : slug.replaceAll("-e\\d+$", "");
                if (!seen.add(key)) continue;
            } else if (!seen.add(slug)) {
                continue;
            }
            JSONObject o = item(p, series);
            if (!o.optString("title").isEmpty() && !o.optString("url").isEmpty()) items.put(o);
            if (items.length() >= 60) break;
        }
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("cat", catId);
        o.put("catName", catName(catId));
        o.put("page", page);
        // لا نعرف العدد الكلي من الجسم وحده: صفحة ممتلئة تعني غالبًا وجود تالية
        o.put("maxPage", posts.length() >= perPage ? page + 1 : page);
        o.put("items", items);
        return o;
    }

    public static JSONObject search(String q) throws Exception {
        if (q == null || q.trim().isEmpty()) throw new IOException("اكتب كلمة البحث");
        String url = API + "/posts?per_page=40&search=" + Api.enc(q.trim()) + "&" + FIELDS;
        JSONArray posts = new JSONArray(Api.fetch(url, headers(BASE + "/")));
        JSONArray items = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < posts.length(); i++) {
            JSONObject p = posts.getJSONObject(i);
            if (!seen.add(p.optString("slug"))) continue;
            JSONObject o = item(p, false);
            if (!o.optString("title").isEmpty()) items.put(o);
        }
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("query", q.trim());
        o.put("items", items);
        return o;
    }

    private static final Pattern EP_SLUG = Pattern.compile("-e(\\d{1,4})(?:-|$)");
    private static final Pattern SEASON_SLUG = Pattern.compile("-s(\\d{1,3})-e\\d");
    private static final Pattern EP_TITLE = Pattern.compile("الحلقة\\s*(\\d{1,4})");

    /** كل حلقات المسلسل مرتبة بالموسم ثم رقم الحلقة. */
    static JSONArray episodes(int sid) throws Exception {
        TreeMap<Integer, JSONObject> byKey = new TreeMap<>();
        int extra = 900000;
        for (int page = 1; page <= 4; page++) {
            JSONArray arr;
            try {
                arr = new JSONArray(Api.fetch(API + "/posts?per_page=100&page=" + page
                        + "&series=" + sid + "&_fields=title,link,slug", headers(BASE + "/")));
            } catch (Exception e) {
                if (page == 1) throw e;
                break;
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.getJSONObject(i);
                String link = p.optString("link");
                String slug = p.optString("slug", slugOf(link));
                String title = titleOf(p);
                int n = -1;
                Matcher em = EP_SLUG.matcher(slug);
                if (em.find()) n = Integer.parseInt(em.group(1));
                else {
                    Matcher tm = EP_TITLE.matcher(title);
                    if (tm.find()) n = Integer.parseInt(tm.group(1));
                }
                Matcher sm = SEASON_SLUG.matcher(slug);
                int season = sm.find() ? Integer.parseInt(sm.group(1)) : 0;
                int key = n > 0 ? season * 10000 + n : extra++;
                if (byKey.containsKey(key)) continue;
                JSONObject ep = new JSONObject();
                ep.put("url", link + "#sid=" + sid);
                ep.put("title", n > 0
                        ? ((season > 0 ? "الموسم " + season + " · " : "") + "الحلقة " + n)
                        : title);
                byKey.put(key, ep);
            }
            if (arr.length() < 100) break;
        }
        JSONArray out = new JSONArray();
        for (JSONObject ep : byKey.values()) out.put(ep);
        return out;
    }

    private static final Pattern SERVER_BTN = Pattern.compile(
            "<button\\b[^>]*class=\"[^\"]*ay-server-button[^\"]*\"([^>]*)>(.*?)</button>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ATTR_URL = Pattern.compile("data-server-url=[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR_EMBED = Pattern.compile("data-server-embed=[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern IFRAME = Pattern.compile("<iframe\\b[^>]*\\bsrc=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern GO_CONTINUE = Pattern.compile("data-go-continue\\s+href=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);

    static int hostRank(String url) {
        String h = host(url);
        for (int i = 0; i < GOOD_HOSTS.length; i++) if (h.contains(GOOD_HOSTS[i])) return i;
        for (String b : BAD_HOSTS) if (h.contains(b)) return 1000;
        return 100;
    }

    static List<String[]> parseServers(String html) {
        List<String[]> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Matcher m = SERVER_BTN.matcher(html == null ? "" : html);
        int i = 0;
        while (m.find()) {
            i++;
            String attrs = m.group(1);
            String url = "";
            Matcher um = ATTR_URL.matcher(attrs);
            if (um.find()) url = A2.unescape(um.group(1));
            if (url.isEmpty()) {
                Matcher em = ATTR_EMBED.matcher(attrs);
                if (em.find()) {
                    try {
                        String dec = new String(android.util.Base64.decode(em.group(1),
                                android.util.Base64.DEFAULT), "UTF-8");
                        Matcher fm = IFRAME.matcher(A2.unescape(dec));
                        if (fm.find()) url = A2.unescape(fm.group(1));
                    } catch (Exception ignored) { }
                }
            }
            if (url.startsWith("//")) url = "https:" + url;
            if (!url.startsWith("http") || !seen.add(url)) continue;
            String label = A2.stripTags(m.group(2)).replace("▶", "").trim();
            if (label.isEmpty()) label = "سيرفر " + i;
            String h = host(url);
            if (!h.isEmpty() && !label.toLowerCase().contains(h)) label = label + " · " + h;
            out.add(new String[]{label, url});
        }
        Collections.sort(out, new Comparator<String[]>() {
            public int compare(String[] a, String[] b) { return hostRank(a[1]) - hostRank(b[1]); }
        });
        return out;
    }

    /** سيرفرات المشاهدة لصفحة عمل: [اسم، رابط] مرتبة بالأسرع تشغيلًا. */
    public static List<String[]> servers(String postUrl) throws Exception {
        String slug = slugOf(postUrl);
        String html = "";
        try { html = Api.fetch(BASE + "/watch/" + slug + "/servers/", headers(postUrl)); }
        catch (Exception ignored) { }
        List<String[]> list = parseServers(html);
        if (list.isEmpty()) {
            try {
                String go = Api.fetch(BASE + "/go/" + slug + "/watch/", headers(postUrl));
                Matcher m = GO_CONTINUE.matcher(go);
                if (m.find()) list = parseServers(Api.fetch(A2.unescape(m.group(1)), headers(postUrl)));
            } catch (Exception ignored) { }
        }
        return list;
    }

    public static JSONObject detail(String url) throws Exception {
        String h = host(url);
        if (!h.equals("aloytv.video") && !h.endsWith(".aloytv.video")) {
            throw new IOException("رابط عمل غير صالح من الوي TV");
        }
        String link = url;
        int sid = 0;
        int hash = url.indexOf("#sid=");
        if (hash >= 0) {
            link = url.substring(0, hash);
            try { sid = Integer.parseInt(url.substring(hash + 5).trim()); } catch (Exception ignored) { }
        }
        String slug = slugOf(link);
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("url", url);
        o.put("title", "");
        o.put("poster", "");
        o.put("story", "");

        // عنوان/بوستر/قصة/معرف المسلسل من REST بطلب واحد
        try {
            JSONArray arr = new JSONArray(Api.fetch(API + "/posts?slug=" + Api.enc(slug)
                    + "&_fields=title,excerpt,series,featured_media,_links,_embedded&_embed=wp:featuredmedia",
                    headers(BASE + "/")));
            if (arr.length() > 0) {
                JSONObject p = arr.getJSONObject(0);
                o.put("title", titleOf(p));
                o.put("poster", poster(p));
                JSONObject ex = p.optJSONObject("excerpt");
                String story = ex == null ? "" : A2.stripTags(ex.optString("rendered"));
                if (story.length() > 600) story = story.substring(0, 600) + "…";
                o.put("story", story);
                if (sid <= 0) sid = seriesId(p);
            }
        } catch (Exception ignored) { }

        JSONArray servers = new JSONArray();
        for (String[] s : servers(link)) {
            JSONObject sv = new JSONObject();
            sv.put("name", s[0]);
            sv.put("label", s[0]);
            sv.put("url", s[1]);
            sv.put("direct", Extractor.isDirect(s[1]));
            // Referer صفحة العمل نفسها، لا الرئيسية
            sv.put("referer", link);
            servers.put(sv);
        }
        o.put("servers", servers);

        JSONArray episodes = new JSONArray();
        if (sid > 0) {
            try { episodes = episodes(sid); } catch (Exception ignored) { }
        }
        o.put("episodes", episodes);
        o.put("seasons", new JSONArray());
        return o;
    }
}
