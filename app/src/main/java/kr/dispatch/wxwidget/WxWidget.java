package kr.dispatch.wxwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** 홈 화면 위젯. 30분마다 자동 갱신 + ↻ 누르면 즉시 갱신, 본문 누르면 상세 화면. */
public class WxWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "kr.dispatch.wxwidget.REFRESH";

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        refreshAsync(ctx, ids);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget);
                rv.setTextViewText(R.id.tv_time, "갱신 중…");
                AppWidgetManager.getInstance(ctx).partiallyUpdateAppWidget(id, rv);
                refreshAsync(ctx, new int[]{id});
            }
        }
    }

    @Override
    public void onDeleted(Context ctx, int[] ids) {
        for (int id : ids) Wx.removeWidget(ctx, id);
    }

    private void refreshAsync(Context ctx, int[] ids) {
        final PendingResult pr = goAsync();
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                for (int id : ids) refresh(app, id);
            } finally {
                pr.finish();
            }
        }).start();
    }

    /** 네트워크 호출 포함 — 반드시 백그라운드 스레드에서 호출 */
    static void refresh(Context ctx, int id) {
        String icao = Wx.icaoFor(ctx, id);
        if (icao == null) {
            renderUnconfigured(ctx, id);
            return;
        }
        Wx.Report r;
        try {
            r = Wx.fetch(icao);
            Wx.save(ctx, r);
        } catch (Exception e) {
            r = Wx.load(ctx, icao);
            if (r == null) {
                r = new Wx.Report();
                r.icao = icao;
            }
            r.error = "갱신 실패 · 네트워크 확인";
        }
        render(ctx, id, r);
    }

    /** 공항이 아직 안 정해진 위젯: 누르면 설정창 */
    static void renderUnconfigured(Context ctx, int id) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        rv.setTextViewText(R.id.tv_icao, "----");
        rv.setTextViewText(R.id.tv_cat, "");
        rv.setTextViewText(R.id.tv_time, "");
        rv.setTextViewText(R.id.tv_metar, "눌러서 공항 코드를 설정하세요");
        rv.setTextViewText(R.id.tv_taf, "");
        rv.setOnClickPendingIntent(R.id.root, configIntent(ctx, id));
        AppWidgetManager.getInstance(ctx).updateAppWidget(id, rv);
    }

    static PendingIntent configIntent(Context ctx, int id) {
        Intent cfg = new Intent(ctx, ConfigActivity.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(ctx, 500000 + id, cfg,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void render(Context ctx, int id, Wx.Report r) {
        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget);
        rv.setTextViewText(R.id.tv_icao, r.icao);

        String cat = r.cat == null || r.cat.isEmpty() ? "" : "● " + r.cat;
        rv.setTextViewText(R.id.tv_cat, cat);
        rv.setTextColor(R.id.tv_cat, Wx.categoryColor(r.cat));

        String time = Wx.obsLabel(r.obsTime);
        String sub = r.error != null ? r.error
                : (r.fetchedAt > 0 ? "갱신 " + Wx.clock(r.fetchedAt) : "");
        rv.setTextViewText(R.id.tv_time, time.isEmpty() ? sub : time + "\n" + sub);

        rv.setTextViewText(R.id.tv_metar, r.metar.isEmpty() ? "METAR 없음" : r.metar);
        rv.setTextViewText(R.id.tv_taf, r.taf.isEmpty() ? "TAF 없음" : Wx.prettyTaf(r.taf));

        // ↻ → 이 위젯만 갱신
        Intent refresh = new Intent(ctx, WxWidget.class)
                .setAction(ACTION_REFRESH)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        rv.setOnClickPendingIntent(R.id.tv_refresh, PendingIntent.getBroadcast(ctx, id, refresh,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        // 본문 → 상세 화면 (TAF 전체 보기)
        Intent open = new Intent(ctx, DetailActivity.class)
                .putExtra(DetailActivity.EXTRA_ICAO, r.icao)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        rv.setOnClickPendingIntent(R.id.root, PendingIntent.getActivity(ctx, 100000 + id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        AppWidgetManager.getInstance(ctx).updateAppWidget(id, rv);
    }
}
