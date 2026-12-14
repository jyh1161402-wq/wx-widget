package kr.dispatch.wxwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.widget.RemoteViews;

/**
 * METAR/TAF 위젯. 공항은 앱(METAR 조회 화면)에서 마지막으로 조회한 공항을 따라감.
 * 30분마다 자동 갱신 + ↻ 즉시 갱신, 누르면 조회 화면.
 */
public class WxWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "kr.dispatch.wxwidget.REFRESH";

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        renderAll(ctx, cachedOrEmpty(ctx));
        refreshAsync(ctx);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            for (int id : ids(ctx)) {
                RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget);
                rv.setTextViewText(R.id.tv_time, "갱신 중…");
                mgr.partiallyUpdateAppWidget(id, rv);
            }
            refreshAsync(ctx);
        }
    }

    private void refreshAsync(Context ctx) {
        final PendingResult pr = goAsync();
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                refreshAll(app);
            } catch (Exception ignored) {
            } finally {
                pr.finish();
            }
        }).start();
    }

    static int[] ids(Context ctx) {
        return AppWidgetManager.getInstance(ctx).getAppWidgetIds(new ComponentName(ctx, WxWidget.class));
    }

    static Wx.Report cachedOrEmpty(Context ctx) {
        String icao = Wx.current(ctx);
        Wx.Report r = Wx.load(ctx, icao);
        if (r == null) {
            r = new Wx.Report();
            r.icao = icao;
        }
        return r;
    }

    /** 네트워크 호출 포함 — 백그라운드 스레드에서 */
    static void refreshAll(Context ctx) {
        String icao = Wx.current(ctx);
        Wx.Report r;
        try {
            r = Wx.fetch(icao);
            Wx.save(ctx, r);
        } catch (Exception e) {
            r = cachedOrEmpty(ctx);
            r.error = "갱신 실패 · 네트워크 확인";
        }
        renderAll(ctx, r);
    }

    static void renderAll(Context ctx, Wx.Report r) {
        int[] ids = ids(ctx);
        if (ids.length == 0) return;
        Bitmap viz = null;
        try {
            viz = WxViz.draw(ctx, r, 112, 116);
        } catch (Exception ignored) {}
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        for (int id : ids) {
            try {
                mgr.updateAppWidget(id, build(ctx, id, r, viz));
            } catch (Exception ignored) {}
        }
    }

    static RemoteViews build(Context ctx, int id, Wx.Report r, Bitmap viz) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        rv.setTextViewText(R.id.tv_icao, r.icao);

        String cat = r.cat == null || r.cat.isEmpty() ? "" : "● " + r.cat;
        rv.setTextViewText(R.id.tv_cat, cat);
        rv.setTextColor(R.id.tv_cat, Wx.categoryColor(r.cat));

        String time = Wx.obsLabel(r.obsTime);
        String sub = r.error != null ? r.error
                : (r.fetchedAt > 0 ? "갱신 " + Wx.clock(r.fetchedAt) : "불러오는 중…");
        rv.setTextViewText(R.id.tv_time, time.isEmpty() ? sub : time + "\n" + sub);

        rv.setTextViewText(R.id.tv_metar, r.metar.isEmpty() ? "METAR 불러오는 중…" : r.metar);
        rv.setTextViewText(R.id.tv_taf, r.taf.isEmpty() ? "" : Wx.prettyTaf(r.taf));
        if (viz != null) rv.setImageViewBitmap(R.id.iv_viz, viz);

        Intent refresh = new Intent(ctx, WxWidget.class).setAction(ACTION_REFRESH);
        rv.setOnClickPendingIntent(R.id.tv_refresh, PendingIntent.getBroadcast(ctx, 1, refresh,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        Intent open = new Intent(ctx, DetailActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        rv.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(ctx, 2, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return rv;
    }
}
