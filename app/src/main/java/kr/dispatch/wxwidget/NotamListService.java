package kr.dispatch.wxwidget;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import java.util.ArrayList;
import java.util.List;

/** NOTAM 위젯의 스크롤 목록 데이터 */
public class NotamListService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        int id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID);
        return new Factory(getApplicationContext(), id);
    }

    static final class Factory implements RemoteViewsFactory {
        private final Context ctx;
        private final int widgetId;
        private List<Notam.Item> items = new ArrayList<>();
        private long now;

        Factory(Context ctx, int widgetId) {
            this.ctx = ctx;
            this.widgetId = widgetId;
        }

        @Override public void onCreate() { load(); }
        @Override public void onDataSetChanged() { load(); }
        @Override public void onDestroy() { items.clear(); }

        private void load() {
            now = System.currentTimeMillis();
            String icao = Wx.icaoFor(ctx, widgetId);
            items = icao == null ? new ArrayList<>() : Notam.loadCached(ctx, icao).items;
        }

        @Override public int getCount() { return items.size(); }

        @Override
        public RemoteViews getViewAt(int pos) {
            RemoteViews rv = new RemoteViews(ctx.getPackageName(), R.layout.notam_item);
            if (pos >= items.size()) return rv;
            Notam.Item it = items.get(pos);
            boolean isNew = it.isNew(now);

            rv.setTextViewText(R.id.i_num, (isNew ? "NEW  " : "") + it.id);
            rv.setTextColor(R.id.i_num, isNew ? 0xFFFFC940 : 0xFFFFFFFF);
            String until = it.c.isEmpty() ? "" : "~" + Notam.shortTime(it.c);
            rv.setTextViewText(R.id.i_tag, it.tag + (it.tag.isEmpty() || until.isEmpty() ? "" : "  ") + until);
            rv.setTextViewText(R.id.i_e, it.e);

            Intent fill = new Intent()
                    .putExtra(NotamActivity.EXTRA_ICAO, it.loc)
                    .putExtra(NotamActivity.EXTRA_ID, it.id);
            rv.setOnClickFillInIntent(R.id.i_root, fill);
            return rv;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public long getItemId(int pos) { return pos; }
        @Override public boolean hasStableIds() { return false; }
    }
}
