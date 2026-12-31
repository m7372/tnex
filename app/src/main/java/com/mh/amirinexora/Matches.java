package com.mh.amirinexora;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * مباريات الأميري نكسورا من YS Scores (www.ysscores.com):
 * جلسة CSRF + كوكيز، منطقة السعودية (ksa)، ثم مباريات التاريخ المطلوب.
 * إن حجب Cloudflare الطلب من شبكة الجهاز يرجع خطأ واضحًا مع إعادة محاولة.
 */
public final class Matches {
    private static final String BASE = "https://www.ysscores.com";
    private static final String UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    private Matches() { }

    private static final class Resp {
        int code;
        String body = "";
        final List<String> cookies = new ArrayList<>();
    }

    private static Resp request(String method, String url, Map<String, String> fields,
                                String cookie, String token) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        Api.relax(c, url);
        c.setConnectTimeout(12000);
        c.setReadTimeout(25000);
        c.setInstanceFollowRedirects(true);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", UA_MOBILE);
        c.setRequestProperty("Accept-Language", "ar,en;q=0.9");
        c.setRequestProperty("Referer", BASE + "/ar/home");
        if (cookie != null && !cookie.isEmpty()) c.setRequestProperty("Cookie", cookie);
        if ("POST".equals(method)) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            c.setRequestProperty("X-Requested-With", "XMLHttpRequest");
            if (token != null && !token.isEmpty()) c.setRequestProperty("X-CSRF-Token", token);
            StringBuilder body = new StringBuilder();
            if (fields != null) for (Map.Entry<String, String> f : fields.entrySet()) {
                if (body.length() > 0) body.append('&');
                body.append(Api.enc(f.getKey())).append('=').append(Api.enc(f.getValue()));
            }
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
            if (h.getKey() != null && h.getKey().equalsIgnoreCase("Set-Cookie")) {
                for (String v : h.getValue()) {
                    int semi = v.indexOf(';');
                    r.cookies.add(semi > 0 ? v.substring(0, semi) : v);
                }
            }
        }
        InputStream in = r.code >= 200 && r.code < 400 ? c.getInputStream() : c.getErrorStream();
        if (in != null) {
            try {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                r.body = bos.toString("UTF-8");
            } finally {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
        try { c.disconnect(); } catch (Exception ignored) { }
        return r;
    }

    private static String mergeCookies(String existing, List<String> fresh) {
        Map<String, String> jar = new LinkedHashMap<>();
        if (existing != null) for (String part : existing.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0) jar.put(p.substring(0, eq), p);
        }
        for (String p : fresh) {
            int eq = p.indexOf('=');
            if (eq > 0) jar.put(p.substring(0, eq), p);
        }
        StringBuilder sb = new StringBuilder();
        for (String v : jar.values()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(v);
        }
        return sb.toString();
    }

    private static final Pattern TOKEN = Pattern.compile(
            "name=\"_token\"\\s+content=\"([^\"]+)\"|content=\"([^\"]+)\"\\s+name=\"_token\"");
    private static final Pattern CHAMP = Pattern.compile("champ_title=\"([^\"]+)\"");
    private static final Pattern MATCH = Pattern.compile(
            "<a\\s[^>]*class=\"[^\"]*ajax-match-item[^\"]*\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern STATUS = Pattern.compile(
            "result-status-text\">(.*?)</span>", Pattern.DOTALL);
    private static final Pattern DATE = Pattern.compile(
            "class=\"match-date\">(.*?)</b>", Pattern.DOTALL);
    private static final Pattern HOME_RES = Pattern.compile(
            "first-team-result[^\"]*\">([^<]+)<");
    private static final Pattern AWAY_RES = Pattern.compile(
            "second-team-result[^\"]*\">([^<]+)<");

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile(Pattern.quote(name) + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? A2.unescape(m.group(1)) : "";
    }

    static JSONArray parse(String html) throws Exception {
        JSONArray out = new JSONArray();
        if (html == null) return out;
        // نمشي على البطولات والمباريات بترتيب ظهورها في الصفحة
        List<int[]> marks = new ArrayList<>(); // [pos, kind] kind: 0 بطولة، 1 مباراة
        Matcher cm = CHAMP.matcher(html);
        while (cm.find()) marks.add(new int[]{cm.start(), 0});
        Matcher mm = MATCH.matcher(html);
        while (mm.find()) marks.add(new int[]{mm.start(), 1});
        marks.sort((a, b) -> Integer.compare(a[0], b[0]));

        String champ = "";
        for (int[] mark : marks) {
            if (mark[1] == 0) {
                Matcher c = CHAMP.matcher(html);
                if (c.find(mark[0])) champ = A2.unescape(c.group(1));
                continue;
            }
            Matcher m = MATCH.matcher(html);
            if (!m.find(mark[0])) continue;
            String whole = m.group(0);
            int tagEnd = whole.indexOf('>');
            String openTag = tagEnd > 0 ? whole.substring(0, tagEnd) : whole;
            String inner = m.group(1);
            JSONObject o = new JSONObject();
            o.put("champ", champ);
            o.put("home", attr(openTag, "home_name"));
            o.put("away", attr(openTag, "away_name"));
            o.put("homeImg", attr(openTag, "home_image"));
            o.put("awayImg", attr(openTag, "away_image"));
            o.put("round", attr(openTag, "title"));
            Matcher st = STATUS.matcher(inner);
            o.put("status", st.find() ? A2.stripTags(st.group(1)) : "");
            Matcher hr = HOME_RES.matcher(inner);
            Matcher ar = AWAY_RES.matcher(inner);
            String homeScore = hr.find() ? hr.group(1).trim() : "";
            String awayScore = ar.find() ? ar.group(1).trim() : "";
            o.put("homeScore", homeScore);
            o.put("awayScore", awayScore);
            String time = "";
            if (homeScore.isEmpty()) {
                Matcher dt = DATE.matcher(inner);
                if (dt.find()) time = A2.stripTags(dt.group(1));
            }
            o.put("time", time);
            if (!o.optString("home").isEmpty() || !o.optString("away").isEmpty()) out.put(o);
        }
        return out;
    }

    public static JSONObject day(String date) throws Exception {
        if (date == null || !date.matches("\\d{4}-\\d{2}-\\d{2}")) {
            throw new IOException("تاريخ غير صالح");
        }
        Resp home = request("GET", BASE + "/ar/home", null, "", "");
        if (home.code == 403 || home.body.contains("Just a moment")) {
            throw new IOException("مصدر المباريات محجوب حاليًا من هذه الشبكة (Cloudflare)، جرّب إعادة المحاولة");
        }
        Matcher tm = TOKEN.matcher(home.body);
        if (!tm.find()) throw new IOException("تعذر بدء جلسة المباريات، جرّب إعادة المحاولة");
        String token = tm.group(1) != null ? tm.group(1) : tm.group(2);
        String cookie = mergeCookies("", home.cookies);

        Map<String, String> zone = new LinkedHashMap<>();
        zone.put("_token", token);
        zone.put("zone_is", "ksa");
        Resp z = request("POST", BASE + "/ar/change_zone", zone, cookie, token);
        cookie = mergeCookies(cookie, z.cookies);

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("_token", token);
        fields.put("get_date", date);
        fields.put("order_status", "1");
        fields.put("champs_view", "2");
        fields.put("clear_c", "yes");
        Resp r = request("POST", BASE + "/ar/match_date_to", fields, cookie, token);
        if (r.code == 403 || r.body.contains("Just a moment")) {
            throw new IOException("مصدر المباريات محجوب حاليًا من هذه الشبكة (Cloudflare)، جرّب إعادة المحاولة");
        }
        if (r.code < 200 || r.code >= 400) {
            throw new IOException("تعذر جلب المباريات (HTTP " + r.code + ")، جرّب إعادة المحاولة");
        }
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("date", date);
        o.put("matches", parse(r.body));
        return o;
    }
}
