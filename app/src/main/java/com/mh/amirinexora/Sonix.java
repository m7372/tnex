package com.mh.amirinexora;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;

/**
 * إضافة SONIX VIDEO (Stremio): قنوات مباشرة فقط، مصنفة بالدولة والنوع.
 * كتالوجاتها كلها type=tv؛ تصنيفات Movies/VOD/Film - Serie TV قنوات سينما
 * ومسلسلات تبث مباشرة (مع دليل برامج EPG)، وليست أفلامًا عند الطلب.
 */
public final class Sonix {
    public static final String BASE = "https://28f6c7afa502-sonix-video-docker.baby-beamup.club";

    // code, Arabic label — Arabia and Turkey first for the user
    private static final String[][] COUNTRIES = {
            {"ar", "العربية"}, {"tr", "تركيا"}, {"it", "إيطاليا"}, {"uk", "بريطانيا"},
            {"fr", "فرنسا"}, {"de", "ألمانيا"}, {"pt", "البرتغال"}, {"es", "إسبانيا"},
            {"al", "ألبانيا"}, {"nl", "هولندا"}, {"bk", "البلقان"}, {"ru", "روسيا"},
            {"ro", "رومانيا"}, {"pl", "بولندا"}, {"bg", "بلغاريا"},
    };

    private Sonix() { }

    private static boolean isCountry(String code) {
        for (String[] c : COUNTRIES) if (c[0].equals(code)) return true;
        return false;
    }

    /** أقسام SONIX: دولة كاملة، وقنوات الأفلام العربية وحدها. */
    public static JSONObject cats() throws Exception {
        JSONArray cats = new JSONArray();
        for (String[] c : COUNTRIES) {
            JSONObject o = new JSONObject();
            o.put("c", c[0]);
            o.put("title", "SONIX · " + c[1]);
            cats.put(o);
            if ("ar".equals(c[0])) {
                JSONObject m = new JSONObject();
                m.put("c", "ar|Movies");
                m.put("title", "SONIX · قنوات أفلام عربية");
                cats.put(m);
            }
        }
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("package", "sonix");
        o.put("cats", cats);
        o.put("error", "");
        return o;
    }

    private static JSONArray metasToItems(JSONArray metas) throws Exception {
        JSONArray items = new JSONArray();
        if (metas == null) return items;
        for (int i = 0; i < metas.length(); i++) {
            JSONObject m = metas.optJSONObject(i);
            if (m == null) continue;
            String id = m.optString("id", "");
            String name = m.optString("name", "");
            if (id.isEmpty() || name.isEmpty()) continue;
            JSONObject it = new JSONObject();
            it.put("title", name);
            it.put("img", m.optString("poster", m.optString("logo", "")));
            it.put("ch", id);
            it.put("c", "");
            items.put(it);
        }
        return items;
    }

    /** c = country code, optionally country|genre. */
    public static JSONObject items(String c) throws Exception {
        String[] parts = (c == null ? "" : c).split("\\|", 2);
        String code = parts[0];
        if (!isCountry(code)) throw new java.io.IOException("قسم SONIX غير صالح");
        String url = BASE + "/catalog/tv/snxvid_tv_" + code;
        if (parts.length > 1 && !parts[1].isEmpty()) url += "/genre=" + Core.enc(parts[1]);
        url += ".json";
        JSONObject d = Api.obj(Api.fetch(url, null));
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("items", metasToItems(d.optJSONArray("metas")));
        o.put("error", "");
        return o;
    }

    public static JSONObject search(String c, String q) throws Exception {
        String code = (c == null ? "" : c).split("\\|", 2)[0];
        if (!isCountry(code)) code = "ar";
        if (q == null || q.trim().isEmpty()) return items(code);
        String url = BASE + "/catalog/tv/snxvid_search_" + code + "/search=" + Core.enc(q.trim()) + ".json";
        JSONObject d = Api.obj(Api.fetch(url, null));
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("items", metasToItems(d.optJSONArray("metas")));
        o.put("error", "");
        return o;
    }

    /** سيرفرات القناة كما ترسلها الإضافة، بهيدرز proxyHeaders نفسها. */
    public static JSONObject channel(String id) throws Exception {
        if (id == null || id.isEmpty()) throw new java.io.IOException("قناة SONIX غير صالحة");
        String url = BASE + "/stream/tv/" + Core.enc(id) + ".json";
        JSONObject d = Api.obj(Api.fetch(url, null));
        JSONArray streams = d.optJSONArray("streams");
        JSONArray servers = new JSONArray();
        if (streams != null) {
            for (int i = 0; i < streams.length(); i++) {
                JSONObject st = streams.optJSONObject(i);
                if (st == null) continue;
                String u = st.optString("url", "");
                if (!Core.isHttp(u)) continue;
                JSONObject headers = new JSONObject();
                JSONObject bh = st.optJSONObject("behaviorHints");
                JSONObject ph = bh == null ? null : bh.optJSONObject("proxyHeaders");
                JSONObject req = ph == null ? null : ph.optJSONObject("request");
                if (req != null) {
                    Iterator<String> keys = req.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        headers.put(k, req.optString(k, ""));
                    }
                }
                if (headers.optString("User-Agent", "").isEmpty()) headers.put("User-Agent", Core.DESKTOP_UA);
                JSONObject s = new JSONObject();
                String label = st.optString("name", "SONIX");
                s.put("label", label);
                s.put("url", u);
                s.put("direct", true);
                s.put("directPlay", true);
                s.put("kind", "hls");
                s.put("headers", headers);
                s.put("h", Core.b64Url(headers.toString()));
                servers.put(s);
            }
        }
        JSONObject o = new JSONObject();
        o.put("ok", true);
        o.put("servers", servers);
        return o;
    }
}
