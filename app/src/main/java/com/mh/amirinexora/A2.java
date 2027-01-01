package com.mh.amirinexora;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * قسم المباشر في الأميري نكسورا = باقات A2 (احمد ال علي TV).
 * يجلب صفحات index.php مباشرة من A2 عند التشغيل مع كاش 5 أيام،
 * حتى تكون الباقات والقنوات والأفلام محدثة من مصدرها.
 */
public final class A2 {
    public static final String BASE = "https://jefytey7556.optikl.ink/A2/index.php";
    public static final long CACHE_MS = 5L * 24 * 3600 * 1000;

    public static final String[][] PACKAGES = {
            {"genral", "جنرال TV"}, {"tod", "TOD"}, {"ostora", "الأسطورة"},
            {"aymane", "ايمن TV"}
    };

    /** أقسام الأسطورة الترفيهية (أفلام/مسلسلات/مسرحيات/برامج) لا تظهر في المباشر. */
    public static final Set<String> OSTORA_ENT_CATS = new HashSet<>();
    static {
        String[] ids = {"18", "31", "19", "20", "28", "21", "30", "23", "6", "24", "26", "10", "34"};
        for (String id : ids) OSTORA_ENT_CATS.add(id);
    }

    private static File dir;

    public static void init(Context c) {
        dir = new File(c.getCacheDir(), "a2");
        dir.mkdirs();
    }

    public static boolean isPackage(String p) {
        for (String[] x : PACKAGES) if (x[0].equals(p)) return true;
        return false;
    }


    public static String packageName(String p) {
        for (String[] x : PACKAGES) if (x[0].equals(p)) return x[1];
        return p;
    }

    /** جلب صفحة A2 مع كاش 5 أيام؛ عند فشل الشبكة يرجع للكاش القديم إن وجد. */
    public static String page(String query, boolean force) throws Exception {
        String url = BASE + "?" + query;
        boolean detail = query.contains("&ch=") || query.contains("&u=");
        if (detail) return Api.fetch(url, null);
        File f = dir == null ? null : new File(dir, md5(url));
        if (!force && f != null && f.exists()
                && System.currentTimeMillis() - f.lastModified() < CACHE_MS) {
            return read(f);
        }
        try {
            String body = Api.fetch(url, null);
            // صفحات الخطأ (تعذّر جلب الأقسام) لا تُخزّن حتى تُعاد المحاولة لاحقًا
            if (f != null && !body.contains("class=\"err\"")) {
                try (OutputStream o = new FileOutputStream(f)) {
                    o.write(body.getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) { }
            }
            return body;
        } catch (Exception e) {
            if (f != null && f.exists()) return read(f);
            throw e;
        }
    }

    private static String read(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally { in.close(); }
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) { return String.valueOf(s.hashCode()); }
    }

    public static String unescape(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").trim();
    }

    public static String stripTags(String s) {
        return unescape(s == null ? "" : s.replaceAll("<[^>]+>", " ")).replaceAll("\\s+", " ").trim();
    }

    private static final Pattern CARD = Pattern.compile(
            "<a class=\"(?:card|chrow)\" href=\"([^\"]+)\">(.*?)</a>", Pattern.DOTALL);
    private static final Pattern IMG = Pattern.compile("<img[^>]+src=\"([^\"]+)\"");
    private static final Pattern TT = Pattern.compile("<div class=\"tt\">(.*?)</div>", Pattern.DOTALL);

    /** بطاقات الصفحة: عنوان + صورة + باراميترات الرابط (p/c/sub/ch أو s/u). */
    public static JSONArray cards(String html) throws Exception {
        JSONArray out = new JSONArray();
        Matcher m = CARD.matcher(html == null ? "" : html);
        while (m.find()) {
            String href = unescape(m.group(1));
            String inner = m.group(2);
            JSONObject o = new JSONObject();
            Matcher tm = TT.matcher(inner);
            String title = tm.find() ? stripTags(tm.group(1)) : "";
            if (title.isEmpty()) { // قنوات جنرال/TOD/ايمن تأتي صفوف chrow بعنوان chn
                Matcher cm = Pattern.compile("<span class=\"chn\">(.*?)</span>", Pattern.DOTALL).matcher(inner);
                if (cm.find()) title = stripTags(cm.group(1));
            }
            o.put("title", title);
            Matcher im = IMG.matcher(inner);
            o.put("img", im.find() ? unescape(im.group(1)) : "");
            int q = href.indexOf('?');
            if (q >= 0) {
                for (String pair : href.substring(q + 1).split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        String k = pair.substring(0, eq);
                        String v = pair.substring(eq + 1);
                        try { v = URLDecoder.decode(v, "UTF-8"); } catch (Exception ignored) { }
                        o.put(k, v);
                    }
                }
            }
            if (!o.optString("title").isEmpty()) out.put(o);
        }
        return out;
    }

    public static String errorText(String html) {
        if (html == null) return "";
        Matcher m = Pattern.compile("<div class=\"err\">(.*?)</div>", Pattern.DOTALL).matcher(html);
        return m.find() ? stripTags(m.group(1)) : "";
    }


    /** يفك صيغ روابط A2: بادئة 413<F>، وروابط متعددة مفصولة بـ ! وكل رابط معه <<R>>ريفيرر. */
    public static java.util.List<String[]> expandUrl(String raw) {
        java.util.List<String[]> out = new java.util.ArrayList<>();
        if (raw == null) return out;
        String v = raw.trim();
        for (String seg : v.split("!(?=https?://)")) {
            seg = seg.trim();
            if (seg.isEmpty()) continue;
            String ref = "";
            int r = seg.indexOf("<<R>>");
            if (r >= 0) { ref = seg.substring(r + 5).trim(); seg = seg.substring(0, r).trim(); }
            seg = seg.replaceFirst("^\\d+<F>", "").trim();
            if (seg.startsWith("//")) seg = "https:" + seg;
            if (seg.startsWith("http://") || seg.startsWith("https://")) out.add(new String[]{seg, ref});
        }
        return out;
    }

    public static boolean isDirectStream(String u) {
        String l = u == null ? "" : u.toLowerCase();
        int q = l.indexOf('?'); if (q >= 0) l = l.substring(0, q);
        return l.endsWith(".m3u8") || l.endsWith(".m3u") || l.endsWith(".mpd") || l.endsWith(".mp4")
                || l.endsWith(".webm") || l.endsWith(".mkv") || l.endsWith(".m4v") || l.endsWith(".mov")
                || l.endsWith(".flv") || l.endsWith(".avi") || l.endsWith(".3gp")
                || l.endsWith(".ts") || l.endsWith(".mp3") || l.endsWith(".aac") || l.endsWith(".m4a")
                || l.endsWith("mono.json") || l.contains(".m3u8") || l.contains(".mpd") || Extractor.hasMp4(l);
    }

    private static String hostOf(String u) {
        try { String h = new java.net.URI(u).getHost(); return h == null ? "" : h.replaceFirst("^www\\.", ""); }
        catch (Exception e) { return ""; }
    }

    private static final Pattern KV = Pattern.compile(
            "<span class=\"k\">(.*?)</span>\\s*<div class=\"v\"[^>]*>\\s*<code[^>]*>(.*?)</code>", Pattern.DOTALL);

    private static final Pattern HEADER_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9-]*$");

    /** هيدر واحد من A2: يمر كله عدا Host/Content-Length/Connection، وباسم قياسي للمعروفة. */
    static void putHeader(JSONObject headers, String k, String v) throws Exception {
        if (k == null || v == null || v.isEmpty() || !HEADER_NAME.matcher(k).matches()) return;
        if (k.equalsIgnoreCase("host") || k.equalsIgnoreCase("content-length")
                || k.equalsIgnoreCase("connection")) return;
        String name = k;
        if (k.equalsIgnoreCase("user-agent")) name = "User-Agent";
        else if (k.equalsIgnoreCase("referer")) name = "Referer";
        else if (k.equalsIgnoreCase("origin")) name = "Origin";
        else if (k.equalsIgnoreCase("cookie")) name = "Cookie";
        headers.put(name, v);
    }

    /** صفحة قناة: اسم + صورة + سيرفرات بجودات وروابط وهيدرز. */
    public static JSONObject channelDetail(String html) throws Exception {
        JSONObject out = new JSONObject();
        Matcher nm = Pattern.compile("<div class=\"chnm\">(.*?)</div>", Pattern.DOTALL).matcher(html);
        out.put("title", nm.find() ? stripTags(nm.group(1)) : "");
        Matcher im = Pattern.compile("<div class=\"chhead\"><img[^>]+src=\"([^\"]+)\"").matcher(html);
        out.put("img", im.find() ? unescape(im.group(1)) : "");

        java.util.List<String> labels = new java.util.ArrayList<>();
        Matcher lm = Pattern.compile("<button class=\"srvchip[^\"]*\"[^>]*>(.*?)</button>", Pattern.DOTALL).matcher(html);
        while (lm.find()) labels.add(stripTags(lm.group(1)));

        JSONArray servers = new JSONArray();
        String[] parts = html.split("<div class=\"srvp\"");
        for (int i = 1; i < parts.length; i++) {
            JSONObject s = new JSONObject();
            s.put("label", i - 1 < labels.size() ? labels.get(i - 1) : ("سيرفر " + i));
            JSONObject headers = new JSONObject();
            Matcher kv = KV.matcher(parts[i]);
            while (kv.find()) {
                String k = stripTags(kv.group(1));
                String v = unescape(kv.group(2));
                if (k.contains("رابط التشغيل")) { s.put("url", v); continue; }
                if (k.equalsIgnoreCase("Headers")) {
                    // كل هيدرز A2 تمر كما هي (use-multi-hosts/key/id وغيرها)،
                    // عدا ما يكسر الطلب: Host/Content-Length/Connection
                    for (String line : v.split("\n")) {
                        int c = line.indexOf(':');
                        if (c > 0) putHeader(headers, line.substring(0, c).trim(),
                                line.substring(c + 1).trim());
                    }
                } else {
                    // مفاتيح مفردة مثل User-Agent/Referer/Origin/Cookie/ID
                    putHeader(headers, k, v);
                }
            }
            String rawUrl = s.optString("url");
            if (!rawUrl.isEmpty()) {
                java.util.List<String[]> urlParts = expandUrl(rawUrl);
                if (urlParts.isEmpty()) urlParts.add(new String[]{rawUrl, ""});
                for (int pi = 0; pi < urlParts.size(); pi++) {
                    JSONObject ps = new JSONObject(s.toString());
                    JSONObject ph = new JSONObject(headers.toString());
                    String pu = urlParts.get(pi)[0], pref = urlParts.get(pi)[1];
                    if (!pref.isEmpty()) ph.put("Referer", pref);
                    ps.put("url", pu);
                    ps.put("referer", pref);
                    ps.put("direct", isDirectStream(pu));
                    if (urlParts.size() > 1) ps.put("label", s.optString("label") + " · " + hostOf(pu));
                    ps.put("headers", ph);
                    servers.put(ps);
                }
            }
        }
        out.put("servers", servers);
        return out;
    }

}
