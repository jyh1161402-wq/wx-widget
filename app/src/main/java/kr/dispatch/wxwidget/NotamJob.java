package kr.dispatch.wxwidget;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;

import java.util.LinkedHashMap;
import java.util.Map;

/** NOTAM 위젯 백그라운드 갱신 — 15분마다 (+ ↻ 누르면 즉시) */
public class NotamJob extends JobService {

    static final int PERIODIC_ID = 7001;
    static final int NOW_ID = 7002;

    static void schedulePeriodic(Context ctx) {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        if (js == null || js.getPendingJob(PERIODIC_ID) != null) return;
        js.schedule(new JobInfo.Builder(PERIODIC_ID, new ComponentName(ctx, NotamJob.class))
                .setPeriodic(15 * 60 * 1000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build());
    }

    static void runNow(Context ctx) {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        if (js == null) return;
        js.schedule(new JobInfo.Builder(NOW_ID, new ComponentName(ctx, NotamJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .build());
    }

    static void cancelAll(Context ctx) {
        JobScheduler js = ctx.getSystemService(JobScheduler.class);
        if (js != null) {
            js.cancel(PERIODIC_ID);
            js.cancel(NOW_ID);
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        final Context app = getApplicationContext();
        new Thread(() -> {
            try {
                refreshAll(app);
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true; // 중간에 끊기면 다시 시도
    }

    /** 모든 NOTAM 위젯을 공항별로 한 번씩만 조회해서 갱신 */
    static void refreshAll(Context ctx) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, NotamWidget.class));
        if (ids.length == 0) {
            cancelAll(ctx);
            return;
        }
        Map<String, Boolean> done = new LinkedHashMap<>();
        for (int id : ids) {
            String icao = Wx.icaoFor(ctx, id);
            if (icao == null || done.containsKey(icao)) continue;
            try {
                Notam.Result r = Notam.update(ctx, icao);
                Notam.setError(ctx, icao, null);
                Notam.notifyNew(ctx, icao, r.fresh);
                done.put(icao, true);
            } catch (Exception e) {
                Notam.setError(ctx, icao, "갱신 실패 · 네트워크 확인");
                done.put(icao, false);
            }
        }
        for (int id : ids) NotamWidget.render(ctx, mgr, id);
    }
}
