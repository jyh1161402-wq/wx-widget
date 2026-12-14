package kr.dispatch.wxwidget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** METAR/TAF 조회·파싱·캐시. 데이터: NOAA Aviation Weather Center (aviationweather.gov) */
final class Wx {
    private Wx() {}

    static final String BASE = "https://aviationweather.gov/api/data/";

    static final class Report {
        String icao = "";
        String metar = "";
        String taf = "";
        String cat = "";      // VFR / MVFR / IFR / LIFR
        long obsTime;         // epoch ms
        long fetchedAt;       // epoch ms
        String error;         // 갱신 실패 시 메시지 (캐시를 보여줄 때)

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("icao", icao).put("metar", metar).put("taf", taf)
                    .put("cat", cat).put("obs", obsTime).put("at", fetchedAt);
        }

        static Report fromJson(JSONObject o) {
            Report r = new Report();
            r.icao = o.optString("icao");
            r.metar = o.optString("metar");
            r.taf = o.optString("taf");
            r.cat = o.optString("cat");
            r.obsTime = o.optLong("obs");
            r.fetchedAt = o.optLong("at");
            return r;
        }
    }

    // ───────────── 조회 ─────────────

    static Report fetch(String icao) throws IOException {
        Report r = new Report();
        r.icao = icao;

        String mj = get(BASE + "metar?format=json&ids=" + icao);
        try {
            JSONArray a = new JSONArray(mj);
            if (a.length() > 0) {
                JSONObject o = a.getJSONObject(0);
                r.metar = o.optString("rawOb", o.optString("raw_text", ""));
                r.cat = o.optString("fltCat", "");
                long t = o.optLong("obsTime", 0);
                if (t > 0) r.obsTime = t * 1000L;
            }
        } catch (JSONException e) {
            r.metar = get(BASE + "metar?format=raw&ids=" + icao).trim();
        }
        if (r.cat == null || r.cat.isEmpty() || "null".equals(r.cat)) r.cat = calcCategory(r.metar);
        if (r.obsTime == 0) r.obsTime = obsFromRaw(r.metar);

        String tj = get(BASE + "taf?format=json&ids=" + icao);
        try {
            JSONArray a = new JSONArray(tj);
            if (a.length() > 0) r.taf = a.getJSONObject(0).optString("rawTAF", "");
        } catch (JSONException e) {
            r.taf = get(BASE + "taf?format=raw&ids=" + icao).trim();
        }

        r.fetchedAt = System.currentTimeMillis();
        return r;
    }

    static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "WxWidget-Android/1.0 (personal use)");
        try {
            int code = c.getResponseCode();
            if (code == 204) return "";
            if (code >= 400) throw new IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            c.disconnect();
        }
    }

    // ───────────── 비행 카테고리 (API가 안 줄 때 직접 계산) ─────────────

    private static final Pattern VIS_M = Pattern.compile("\\s(\\d{4})(?:NDV)?\\s");
    private static final Pattern VIS_SM = Pattern.compile("\\s(?:(\\d+)\\s)?(?:(\\d+)/(\\d+)|(\\d+))SM\\s");
    private static final Pattern CEIL = Pattern.compile("\\b(BKN|OVC|VV)(\\d{3})");

    static String calcCategory(String metar) {
        if (metar == null || metar.isEmpty()) return "";
        String m = " " + metar + " ";
        double visSm = 99;
        int ceilFt = 99999;
        if (m.contains(" CAVOK ")) return "VFR";
        Matcher v = VIS_M.matcher(m);
        if (v.find()) visSm = Integer.parseInt(v.group(1)) / 1609.0;
        Matcher s = VIS_SM.matcher(m);
        if (s.find()) {
            double whole = s.group(1) != null ? Double.parseDouble(s.group(1)) : 0;
            if (s.group(4) != null) visSm = Double.parseDouble(s.group(4));
            else visSm = whole + Double.parseDouble(s.group(2)) / Double.parseDouble(s.group(3));
        }
        Matcher c = CEIL.matcher(m);
        while (c.find()) ceilFt = Math.min(ceilFt, Integer.parseInt(c.group(2)) * 100);
        if (ceilFt < 500 || visSm < 1) return "LIFR";
        if (ceilFt < 1000 || visSm < 3) return "IFR";
        if (ceilFt <= 3000 || visSm <= 5) return "MVFR";
        return "VFR";
    }

    static int categoryColor(String cat) {
        switch (cat == null ? "" : cat) {
            case "VFR": return 0xFF3DDC84;
            case "MVFR": return 0xFF4FA3FF;
            case "IFR": return 0xFFFF5252;
            case "LIFR": return 0xFFE040FB;
            default: return 0xFF8FA3B8;
        }
    }

    // ───────────── 표시용 포맷 ─────────────

    private static final Pattern OBS_RAW = Pattern.compile("\\b(\\d{2})(\\d{2})(\\d{2})Z\\b");

    /** 원문 METAR의 DDHHMMZ에서 관측시각 추정 (이번 달 기준) */
    static long obsFromRaw(String metar) {
        if (metar == null) return 0;
        Matcher m = OBS_RAW.matcher(metar);
        if (!m.find()) return 0;
        java.util.Calendar cal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        int day = Integer.parseInt(m.group(1));
        if (day > cal.get(java.util.Calendar.DAY_OF_MONTH)) cal.add(java.util.Calendar.MONTH, -1);
        cal.set(java.util.Calendar.DAY_OF_MONTH, day);
        cal.set(java.util.Calendar.HOUR_OF_DAY, Integer.parseInt(m.group(2)));
        cal.set(java.util.Calendar.MINUTE, Integer.parseInt(m.group(3)));
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** 예: "0130Z (KST 10:30)" */
    static String obsLabel(long ms) {
        if (ms <= 0) return "";
        SimpleDateFormat z = new SimpleDateFormat("HHmm'Z'", Locale.US);
        z.setTimeZone(TimeZone.getTimeZone("UTC"));
        SimpleDateFormat k = new SimpleDateFormat("HH:mm", Locale.US);
        k.setTimeZone(TimeZone.getTimeZone("Asia/Seoul"));
        Date d = new Date(ms);
        return z.format(d) + " (KST " + k.format(d) + ")";
    }

    static String clock(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(ms));
    }

    /** TAF를 변화군(FM/BECMG/TEMPO/PROB)마다 줄바꿈 */
    static String prettyTaf(String taf) {
        if (taf == null) return "";
        return taf.trim()
                .replaceAll("\\s+", " ")
                .replaceAll("(?<!PROB\\d\\d) (?=(FM\\d{6}|BECMG |TEMPO |PROB\\d\\d ))", "\n  ");
    }

    // ───────────── 캐시 / 설정 ─────────────

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("wx", Context.MODE_PRIVATE);
    }

    static void save(Context c, Report r) {
        try {
            prefs(c).edit().putString("r_" + r.icao, r.toJson().toString()).apply();
        } catch (JSONException ignored) {}
    }

    static Report load(Context c, String icao) {
        String s = prefs(c).getString("r_" + icao, null);
        if (s == null) return null;
        try {
            return Report.fromJson(new JSONObject(s));
        } catch (JSONException e) {
            return null;
        }
    }

    /** METAR 위젯에 표시할 공항 (조회 화면에서 마지막으로 조회한 첫 공항) */
    static String current(Context c) {
        String s = prefs(c).getString("current", null);
        if (s != null) return s;
        String list = prefs(c).getString("detail_list", "RKSI");
        String first = list.trim().split("\\s+")[0];
        return validIcao(first) ? first : "RKSI";
    }

    static void setCurrent(Context c, String icao) {
        prefs(c).edit().putString("current", icao).apply();
    }

    static String icaoFor(Context c, int widgetId) {
        return prefs(c).getString("w_" + widgetId, null);
    }

    static void setIcao(Context c, int widgetId, String icao) {
        prefs(c).edit().putString("w_" + widgetId, icao).apply();
    }

    static void removeWidget(Context c, int widgetId) {
        prefs(c).edit().remove("w_" + widgetId).apply();
    }

    static boolean validIcao(String s) {
        return s != null && s.matches("[A-Z0-9]{4}");
    }
}
