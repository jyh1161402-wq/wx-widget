package kr.dispatch.wxwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.RemoteViews;

/** NOTAM 목록 위젯 (스크롤 가능). 새 NOTAM은 위에, 노란 표시. */
public class NotamWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "kr.dispatch.wxwidget.NOTAM_REFRESH";

    @Override
    public void onEnabled(Context ctx) {
        NotamJob.schedulePeriodic(ctx);
    }

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids) render(ctx, mgr, id);   // 캐시로 먼저 그림
        NotamJob.schedulePeriodic(ctx);
        NotamJob.runNow(ctx);
    }

    @Override
    public void onReceive(Context ctx, Intent intent) {
        super.onReceive(ctx, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) {
            int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
                RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_notam);
                rv.setTextViewText(R.id.n_time, "갱신 중…");
                AppWidgetManager.getInstance(ctx).partiallyUpdateAppWidget(id, rv);
            }
            NotamJob.runNow(ctx);
        }
    }

    @Override
    public void onDeleted(Context ctx, int[] ids) {
        for (int id : ids) Wx.removeWidget(ctx, id);
    }

    @Override
    public void onDisabled(Context ctx) {
        NotamJob.cancelAll(ctx);
    }

    static void render(Context ctx, AppWidgetManager mgr, int id) {
        String icao = Wx.icaoFor(ctx, id);
        if (icao == null) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_notam);
            rv.setTextViewText(R.id.n_icao, "----");
            rv.setTextViewText(R.id.n_time, "눌러서 공항 코드 설정");
            rv.setOnClickPendingIntent(R.id.n_header, WxWidget.configIntent(ctx, id));
            mgr.updateAppWidget(id, rv);
            return;
        }
        Notam.Result r = Notam.loadCached(ctx, icao);
        long now = System.currentTimeMillis();
        int fresh = 0;
        for (Notam.Item it : r.items) if (it.isNew(now)) fresh++;

        RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.widget_notam);
        rv.setTextViewText(R.id.n_icao, icao);
        rv.setTextViewText(R.id.n_count, r.fetchedAt == 0 ? "NOTAM"
                : "NOTAM " + r.items.size() + (fresh > 0 ? " · 새 " + fresh : ""));
        rv.setTextColor(R.id.n_count, fresh > 0 ? 0xFFFFC940 : 0xFFB8CCE0);
        String err = Notam.error(ctx, icao);
        rv.setTextViewText(R.id.n_time, err != null ? err
                : (r.fetchedAt > 0 ? "갱신 " + Wx.clock(r.fetchedAt) : "불러오는 중…"));

        // 목록 어댑터 — 위젯마다 다른 Intent가 되도록 data를 다르게
        Intent svc = new Intent(ctx, NotamListService.class)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
        rv.setRemoteAdapter(R.id.n_list, svc);
        rv.setEmptyView(R.id.n_list, R.id.n_empty);

        // 항목 누르면 상세 화면 (fill-in으로 NOTAM 번호 전달 → MUTABLE 필요)
        Intent open = new Intent(ctx, NotamActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        rv.setPendingIntentTemplate(R.id.n_list, PendingIntent.getActivity(ctx, 200000 + id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE));

        Intent openAll = new Intent(ctx, NotamActivity.class)
                .putExtra(NotamActivity.EXTRA_ICAO, icao)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        rv.setOnClickPendingIntent(R.id.n_header, PendingIntent.getActivity(ctx, 300000 + id, openAll,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        Intent refresh = new Intent(ctx, NotamWidget.class)
                .setAction(ACTION_REFRESH)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        rv.setOnClickPendingIntent(R.id.n_refresh, PendingIntent.getBroadcast(ctx, 400000 + id, refresh,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        mgr.updateAppWidget(id, rv);
        mgr.notifyAppWidgetViewDataChanged(id, R.id.n_list);
    }
}
