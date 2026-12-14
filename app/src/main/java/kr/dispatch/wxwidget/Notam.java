package kr.dispatch.wxwidget;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** NOTAM 조회·파싱·신규 감지·알림. 데이터: FAA NOTAM Search (국제 NOTAM 포함) */
final class Notam {
    private Notam() {}

    static final String URL_SEARCH = "https://notams.aim.faa.gov/notamSearch/search";
    static final long NEW_WINDOW = 24L * 3600 * 1000;   // 처음 본 뒤 24시간 동안 '새 NOTAM' 표시
    static final String CHANNEL = "notam";

    /** 범위: 인천 FIR(RKRR) + FIR 안의 민간 공항 */
    static final String[] SCOPE = {"RKRR", "RKSI", "RKSS", "RKPC", "RKPK", "RKTU", "RKTN", "RKJJ",
            "RKJB", "RKNY", "RKPU", "RKTH", "RKJY", "RKPS", "RKNW", "RKJK", "RKTL"};
    static final String KEY = "FIR";

    static final class Item {
        String id = "";      // A1234/26
        String loc = "";
        String text = "";    // 원문 전체
        String qcode = "";   // MRLC
        String tag = "";     // 활주로 · 폐쇄
        String e = "";       // E) 본문
        String b = "", c = "";
        long firstSeen;      // 0 = 처음 설치 때 이미 있던 것

        boolean isNew(long now) {
            return firstSeen > 0 && now - firstSeen < NEW_WINDOW;
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("loc", loc).put("text", text)
                    .put("fs", firstSeen);
        }

        static Item fromJson(JSONObject o) {
            Item it = parse(o.optString("loc"), o.optString("id"), o.optString("text"));
            it.firstSeen = o.optLong("fs");
            return it;
        }
    }

    static final class Result {
        List<Item> items = new ArrayList<>();
        List<Item> fresh = new ArrayList<>();
        long fetchedAt;
        String error;
    }

    // ───────────── 조회 ─────────────

    /** 범위 전체 조회: 한 번에 시도 → 안 되면 위치별로 */
    static List<Item> fetchAll() throws IOException {
        try {
            List<Item> l = fetch(String.join(",", SCOPE));
            if (l.size() > 0) return dedupe(l);
        } catch (IOException ignored) {}
        List<Item> all = new ArrayList<>();
        IOException last = null;
        int ok = 0;
        for (String loc : SCOPE) {
            try {
                all.addAll(fetch(loc));
                ok++;
            } catch (IOException e) {
                last = e;
            }
        }
        if (ok == 0 && last != null) throw last;
        return dedupe(all);
    }

    private static List<Item> dedupe(List<Item> in) {
        Map<String, Item> m = new java.util.LinkedHashMap<>();
        for (Item it : in) m.put(it.loc + ":" + it.id, it);
        return new ArrayList<>(m.values());
    }

    static Item find(Context ctx, String loc, String id) {
        for (Item it : loadCached(ctx).items) {
            if (it.id.equals(id) && (loc == null || loc.equals(it.loc))) return it;
        }
        return null;
    }

    static List<Item> fetch(String icao) throws IOException {
        List<Item> out = new ArrayList<>();
        int offset = 0;
        try {
            for (int page = 0; page < 40; page++) {
                String body = "searchType=0&designatorsForLocation=" + icao + "&offset=" + offset
                        + "&notamsOnly=false&sortColumns=5+false&sortDirection=true";
                JSONObject o = new JSONObject(post(URL_SEARCH, body));
                JSONArray a = o.optJSONArray("notamList");
                if (a == null || a.length() == 0) break;
                for (int i = 0; i < a.length(); i++) {
                    JSONObject n = a.getJSONObject(i);
                    String text = n.optString("icaoMessage", "").trim();
                    if (text.isEmpty()) text = n.optString("traditionalMessage", "").trim();
                    String loc = n.optString("icaoId", "");
                    if (loc.isEmpty()) loc = n.optString("facilityDesignator", icao.split(",")[0]);
                    out.add(parse(loc, n.optString("notamNumber", ""), text));
                }
                int total = o.optInt("totalNotamCount", 0);
                int end = o.optInt("endRecordCount", 0);
                if (end <= offset || end >= total) break;
                offset = end;
            }
        } catch (JSONException e) {
            throw new IOException("응답 형식 오류");
        }
        return out;
    }

    static String post(String url, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android; WxWidget personal use)");
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        try {
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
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

    // ───────────── 파싱 ─────────────

    private static final Pattern Q = Pattern.compile("Q\\)\\s*[A-Z0-9]+/Q([A-Z]{4})/");
    private static final Pattern E = Pattern.compile("E\\)\\s*(.*?)(?=\\s[FG]\\)\\s|$)", Pattern.DOTALL);
    private static final Pattern B = Pattern.compile("\\bB\\)\\s*(\\S+)");
    private static final Pattern C = Pattern.compile("\\bC\\)\\s*(\\S+(?:\\s?EST)?)");
    private static final Pattern NUM = Pattern.compile("([A-Z]\\d{4}/\\d{2})");

    static Item parse(String loc, String id, String text) {
        Item it = new Item();
        it.loc = loc == null ? "" : loc.toUpperCase();
        it.text = text == null ? "" : text;
        it.id = id == null || id.isEmpty() ? firstMatch(NUM, it.text) : id;
        it.qcode = firstMatch(Q, it.text);
        it.e = firstMatch(E, it.text).replaceAll("\\s+", " ").trim();
        if (it.e.isEmpty()) it.e = it.text.replaceAll("\\s+", " ").trim();
        it.b = firstMatch(B, it.text);
        it.c = firstMatch(C, it.text);
        it.tag = tag(it.qcode);
        return it;
    }

    private static String firstMatch(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1) : "";
    }

    private static final Map<String, String> SUBJ = new HashMap<>();
    private static final Map<String, String> COND = new HashMap<>();
    static {
        String[] s = {"MR", "활주로", "MX", "유도로", "MA", "이동지역", "MN", "계류장", "MS", "정지로",
                "FA", "비행장", "FU", "연료", "FF", "소방구조", "IC", "ILS", "IG", "GP", "IL", "LOC",
                "ID", "ILS DME", "NV", "VOR", "ND", "DME", "NT", "VORTAC", "NB", "NDB", "NM", "VOR/DME",
                "LA", "진입등", "LR", "활주로등", "LX", "유도로등", "LP", "PAPI", "PA", "STAR", "PD", "SID",
                "PI", "계기접근", "OB", "장애물", "OL", "장애물등", "RA", "공역예약", "RD", "위험구역",
                "RP", "금지구역", "RR", "제한구역", "RT", "임시제한", "AF", "FIR", "AT", "TMA", "AC", "관제권",
                "AR", "ATS 항로", "CA", "A/G 통신", "SA", "ATIS", "ST", "관제탑", "WA", "항공쇼",
                "WE", "훈련", "WM", "사격", "WU", "무인기", "WP", "낙하산", "GA", "GNSS", "GW", "GNSS"};
        for (int i = 0; i < s.length; i += 2) SUBJ.put(s[i], s[i + 1]);
        String[] c = {"LC", "폐쇄", "AS", "U/S", "AU", "이용불가", "AH", "운영시간", "CH", "변경",
                "CA", "활성", "CD", "비활성", "LT", "제한", "LW", "작업중", "HW", "공사중", "AK", "정상복귀",
                "AO", "운영중", "CS", "설치", "LH", "중량제한", "LB", "예약"};
        for (int i = 0; i < c.length; i += 2) COND.put(c[i], c[i + 1]);
    }

    static String tag(String q) {
        if (q == null || q.length() < 4) return "";
        String a = SUBJ.get(q.substring(0, 2)), b = COND.get(q.substring(2, 4));
        if (a == null && b == null) return "Q" + q;
        if (a == null) return b;
        return b == null ? a : a + " · " + b;
    }

    /** "2612151500" → "12-15 15:00Z" */
    static String shortTime(String t) {
        if (t == null) return "";
        if (t.startsWith("PERM")) return "PERM";
        Matcher m = Pattern.compile("^\\d{2}(\\d{2})(\\d{2})(\\d{2})(\\d{2})").matcher(t);
        return m.find() ? m.group(1) + "-" + m.group(2) + " " + m.group(3) + ":" + m.group(4) + "Z" : t;
    }

    // ───────────── 상태(캐시 + 처음 본 시각) ─────────────

    /** 조회 후 신규 감지·저장. 네트워크 호출 — 백그라운드에서. */
    static Result update(Context ctx) throws IOException {
        final String icao = KEY;
        List<Item> items = fetchAll();
        long now = System.currentTimeMillis();
        JSONObject seen = loadSeen(ctx, icao);
        boolean baseline = seen.length() == 0;
        Result r = new Result();
        try {
            for (Item it : items) {
                String key = it.loc + ":" + it.id;
                JSONArray v = seen.optJSONArray(key);
                if (v == null) {
                    it.firstSeen = baseline ? 0 : now;
                    v = new JSONArray().put(it.firstSeen).put(now);
                    if (!baseline) r.fresh.add(it);
                } else {
                    it.firstSeen = v.optLong(0);
                    v.put(1, now);
                }
                seen.put(key, v);
            }
            // 3일 넘게 안 보인 항목 정리
            List<String> drop = new ArrayList<>();
            for (Iterator<String> k = seen.keys(); k.hasNext(); ) {
                String key = k.next();
                JSONArray v = seen.optJSONArray(key);
                if (v == null || now - v.optLong(1) > 3L * 86400000) drop.add(key);
            }
            for (String k : drop) seen.remove(k);
        } catch (JSONException ignored) {}

        sort(items);
        r.items = items;
        r.fetchedAt = now;
        Wx.prefs(ctx).edit()
                .putString("seen_" + icao, seen.toString())
                .putString("n_" + icao, toJson(items, now))
                .apply();
        return r;
    }

    /** 새 NOTAM 먼저, 그다음 번호(연도·일련번호) 내림차순 */
    static void sort(List<Item> items) {
        items.sort((x, y) -> {
            if (x.firstSeen != y.firstSeen) return Long.compare(y.firstSeen, x.firstSeen);
            return sortKey(y.id).compareTo(sortKey(x.id));
        });
    }

    private static String sortKey(String id) {
        Matcher m = Pattern.compile("([A-Z])(\\d{4})/(\\d{2})").matcher(id == null ? "" : id);
        return m.find() ? m.group(3) + m.group(2) + m.group(1) : "";
    }

    private static String toJson(List<Item> items, long at) {
        try {
            JSONArray a = new JSONArray();
            for (Item it : items) a.put(it.toJson());
            return new JSONObject().put("at", at).put("items", a).toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    static Result loadCached(Context ctx) {
        final String icao = KEY;
        Result r = new Result();
        String s = Wx.prefs(ctx).getString("n_" + icao, null);
        if (s == null) return r;
        try {
            JSONObject o = new JSONObject(s);
            r.fetchedAt = o.optLong("at");
            JSONArray a = o.optJSONArray("items");
            if (a != null) for (int i = 0; i < a.length(); i++) r.items.add(Item.fromJson(a.getJSONObject(i)));
        } catch (JSONException ignored) {}
        return r;
    }

    private static JSONObject loadSeen(Context ctx, String icao) {
        try {
            return new JSONObject(Wx.prefs(ctx).getString("seen_" + icao, "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    static void setError(Context ctx, String err) {
        Wx.prefs(ctx).edit().putString("nerr_" + KEY, err).apply();
    }

    static String error(Context ctx) {
        return Wx.prefs(ctx).getString("nerr_" + KEY, null);
    }

    // ───────────── 알림 ─────────────

    static void notifyNew(Context ctx, List<Item> fresh) {
        final String icao = "RKRR";
        if (fresh.isEmpty()) return;
        if (Build.VERSION.SDK_INT >= 33
                && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;

        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "새 NOTAM",
                NotificationManager.IMPORTANCE_DEFAULT));

        StringBuilder big = new StringBuilder();
        for (int i = 0; i < Math.min(5, fresh.size()); i++) {
            Item it = fresh.get(i);
            big.append(it.loc).append(" ").append(it.id).append(it.tag.isEmpty() ? "" : " [" + it.tag + "]")
                    .append("\n").append(it.e).append("\n\n");
        }
        if (fresh.size() > 5) big.append("외 ").append(fresh.size() - 5).append("건");

        Item first = fresh.get(0);
        Intent open = new Intent(ctx, NotamActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, icao.hashCode(), open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_notam)
                .setContentTitle(icao + " 새 NOTAM " + fresh.size() + "건")
                .setContentText(first.loc + " " + first.id + " " + (first.tag.isEmpty() ? first.e : first.tag))
                .setStyle(new Notification.BigTextStyle().bigText(big.toString().trim()))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        nm.notify(icao.hashCode(), n);
    }
}
