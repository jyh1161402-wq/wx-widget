package kr.dispatch.wxwidget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** METAR 시각화: 바람 다이얼 + 활주로 + 정풍/측풍 + 시정·운고 */
final class WxViz {
    private WxViz() {}

    /** 활주로 자기방위(한쪽 끝, 도). 평행활주로는 한 번만. */
    private static final Map<String, int[]> RWY = new HashMap<>();
    private static final float VAR_W = 8f; // 한반도 자기편차 약 8°W (true = mag - 8)
    static {
        RWY.put("RKSI", new int[]{150, 160});
        RWY.put("RKSS", new int[]{140});
        RWY.put("RKPC", new int[]{70, 130});
        RWY.put("RKPK", new int[]{180});
        RWY.put("RKTU", new int[]{60});
        RWY.put("RKTN", new int[]{130});
        RWY.put("RKJJ", new int[]{40});
        RWY.put("RKJB", new int[]{10});
        RWY.put("RKNY", new int[]{150});
        RWY.put("RKPU", new int[]{180});
        RWY.put("RKTH", new int[]{100});
        RWY.put("RKJY", new int[]{170});
        RWY.put("RKPS", new int[]{60});
        RWY.put("RKNW", new int[]{30});
        RWY.put("RKJK", new int[]{180});
        RWY.put("RJTT", new int[]{40, 50, 160});
        RWY.put("RJAA", new int[]{160});
        RWY.put("RJBB", new int[]{60});
        RWY.put("RJFF", new int[]{160});
    }

    // ───────────── METAR 해석 ─────────────

    static final class M {
        int dir = -2;      // -1 VRB, -2 정보 없음
        int spd = -1, gust = -1;
        String vis = "", cig = "---", qnh = "";
    }

    private static final Pattern WIND = Pattern.compile("\\b(\\d{3}|VRB)(\\d{2,3})(?:G(\\d{2,3}))?(KT|MPS)\\b");
    private static final Pattern VIS_M = Pattern.compile("\\s(\\d{4})(?:NDV)?\\s");
    private static final Pattern VIS_SM = Pattern.compile("\\s((?:\\d+\\s)?\\d+(?:/\\d+)?)SM\\s");
    private static final Pattern CEIL = Pattern.compile("\\b(BKN|OVC|VV)(\\d{3})");
    private static final Pattern QNH = Pattern.compile("\\b([QA])(\\d{4})\\b");

    static M parse(String metar) {
        M m = new M();
        if (metar == null || metar.isEmpty()) return m;
        String s = " " + metar + " ";
        Matcher w = WIND.matcher(s);
        if (w.find()) {
            double k = "MPS".equals(w.group(4)) ? 1.944 : 1.0;
            m.dir = "VRB".equals(w.group(1)) ? -1 : Integer.parseInt(w.group(1));
            m.spd = (int) Math.round(Integer.parseInt(w.group(2)) * k);
            if (w.group(3) != null) m.gust = (int) Math.round(Integer.parseInt(w.group(3)) * k);
        }
        if (s.contains(" CAVOK ")) {
            m.vis = "CAVOK";
        } else {
            Matcher v = VIS_M.matcher(s);
            Matcher sm = VIS_SM.matcher(s);
            if (v.find()) {
                int meters = Integer.parseInt(v.group(1));
                m.vis = meters >= 9999 ? "10km+" : meters >= 5000 ? (meters / 1000) + "km" : meters + "m";
            } else if (sm.find()) {
                m.vis = sm.group(1).trim() + "SM";
            }
        }
        Matcher c = CEIL.matcher(s);
        int ceil = Integer.MAX_VALUE;
        while (c.find()) ceil = Math.min(ceil, Integer.parseInt(c.group(2)) * 100);
        if (ceil != Integer.MAX_VALUE) m.cig = ceil + "ft";
        Matcher q = QNH.matcher(s);
        if (q.find()) m.qnh = "Q".equals(q.group(1)) ? "Q" + q.group(2)
                : "A" + q.group(2).substring(0, 2) + "." + q.group(2).substring(2);
        return m;
    }

    /** 정풍이 가장 큰 활주로 끝: {번호, 정풍, 측풍, 측풍(돌풍)} — 없으면 null */
    static int[] bestRunway(String icao, M m) {
        int[] rw = RWY.get(icao);
        if (rw == null || m.dir < 0 || m.spd <= 0) return null;
        int[] best = null;
        double bestHw = -1e9;
        for (int mag : rw) {
            for (int end : new int[]{mag, (mag + 180) % 360}) {
                double rel = Math.toRadians(m.dir - (end - VAR_W));
                double hw = m.spd * Math.cos(rel);
                if (hw > bestHw) {
                    bestHw = hw;
                    int num = Math.round(end / 10f);
                    if (num == 0) num = 36;
                    int xw = (int) Math.round(Math.abs(m.spd * Math.sin(rel)));
                    int xg = m.gust > 0 ? (int) Math.round(Math.abs(m.gust * Math.sin(rel))) : -1;
                    best = new int[]{num, (int) Math.round(hw), xw, xg};
                }
            }
        }
        return best;
    }

    // ───────────── 그리기 ─────────────

    static Bitmap draw(Context ctx, Wx.Report r, int wDp, int hDp) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int W = Math.max(1, Math.round(wDp * d)), H = Math.max(1, Math.round(hDp * d));
        Bitmap bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        M m = parse(r.metar);
        int catColor = Wx.categoryColor(r.cat);

        float lineH = 11 * d;
        float dialH = H - lineH * 2 - 4 * d;
        float R = Math.min(W, dialH) / 2f - 3 * d;
        float cx = W / 2f, cy = R + 3 * d;

        // 다이얼
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(2.5f * d);
        ring.setColor(catColor);
        c.drawCircle(cx, cy, R, ring);

        Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
        card.setColor(0xFF8FA3B8);
        card.setTextSize(8 * d);
        card.setTextAlign(Paint.Align.CENTER);
        float in = R - 8 * d;
        c.drawText("N", cx, cy - in + 3 * d, card);
        c.drawText("S", cx, cy + in + 3 * d, card);
        c.drawText("E", cx + in, cy + 3 * d, card);
        c.drawText("W", cx - in, cy + 3 * d, card);

        // 활주로
        int[] rw = RWY.get(r.icao);
        if (rw != null) {
            Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
            rp.setColor(0x66FFFFFF);
            rp.setStrokeWidth(6 * d);
            rp.setStrokeCap(Paint.Cap.ROUND);
            float L = R * 0.62f;
            for (int mag : rw) {
                double a = Math.toRadians(mag - VAR_W);
                float dx = (float) (Math.sin(a) * L), dy = (float) (-Math.cos(a) * L);
                c.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, rp);
            }
        }

        // 바람 화살표 (바람이 불어오는 쪽 → 안쪽)
        if (m.dir >= 0 && m.spd > 0) {
            double a = Math.toRadians(m.dir);
            float sx = (float) (Math.sin(a)), sy = (float) (-Math.cos(a));
            float x0 = cx + sx * (R - 1 * d), y0 = cy + sy * (R - 1 * d);
            float x1 = cx + sx * (R * 0.42f), y1 = cy + sy * (R * 0.42f);
            Paint ap = new Paint(Paint.ANTI_ALIAS_FLAG);
            ap.setColor(0xFFFFFFFF);
            ap.setStrokeWidth(2.5f * d);
            ap.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(x0, y0, x1, y1, ap);
            float hs = 6 * d;
            float px = -sy, py = sx; // 수직 방향
            Path head = new Path();
            head.moveTo(x1, y1);
            head.lineTo(x1 + sx * hs + px * hs * 0.6f, y1 + sy * hs + py * hs * 0.6f);
            head.lineTo(x1 + sx * hs - px * hs * 0.6f, y1 + sy * hs - py * hs * 0.6f);
            head.close();
            ap.setStyle(Paint.Style.FILL);
            c.drawPath(head, ap);
        }

        // 가운데 풍속
        Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
        big.setColor(0xFFFFFFFF);
        big.setTextAlign(Paint.Align.CENTER);
        big.setFakeBoldText(true);
        String spd;
        if (m.spd < 0) spd = "--";
        else if (m.spd == 0) spd = "CALM";
        else spd = (m.dir == -1 ? "VRB " : "") + m.spd;
        big.setTextSize((spd.length() > 3 ? 10 : 15) * d);
        c.drawText(spd, cx, cy + 4 * d, big);
        Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
        small.setTextAlign(Paint.Align.CENTER);
        small.setTextSize(8 * d);
        if (m.gust > 0) {
            small.setColor(0xFFFFB74D);
            c.drawText("G" + m.gust + "kt", cx, cy + 14 * d, small);
        } else if (m.spd > 0) {
            small.setColor(0xFF8FA3B8);
            c.drawText("kt", cx, cy + 14 * d, small);
        }

        // 아래 두 줄
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setTextAlign(Paint.Align.CENTER);
        t.setTextSize(9 * d);
        float y1 = cy + R + lineH + 1 * d;
        int[] b = bestRunway(r.icao, m);
        String l1;
        if (b != null) {
            l1 = String.format(java.util.Locale.US, "RWY%02d %s%d X%d%s", b[0],
                    b[1] >= 0 ? "H" : "T", Math.abs(b[1]), b[2], b[3] > b[2] ? "(" + b[3] + ")" : "");
            t.setColor(b[2] >= 20 ? 0xFFFF5252 : b[2] >= 15 ? 0xFFFFB74D : 0xFFD0DCE8);
        } else {
            l1 = m.qnh.isEmpty() ? "" : m.qnh;
            t.setColor(0xFFD0DCE8);
        }
        c.drawText(l1, cx, y1, t);
        t.setColor(0xFFB8CCE0);
        String l2 = (m.vis.isEmpty() ? "" : m.vis) + ("---".equals(m.cig) ? "" : " · " + m.cig);
        c.drawText(l2, cx, y1 + lineH, t);
        return bm;
    }
}
