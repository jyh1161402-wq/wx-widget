package kr.dispatch.wxwidget;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 인천 FIR(RKRR) 전체 NOTAM.
 * 목록: 제목(공항+번호)을 누르면 그 NOTAM 전문. 위젯 항목을 눌러 들어오면 바로 전문.
 */
public class NotamActivity extends Activity {

    static final String EXTRA_ID = "notam_id";
    static final String EXTRA_LOC = "notam_loc";

    private EditText filterIn;
    private TextView out, status;
    private ScrollView scroll;
    private Button refresh, back;
    private List<Notam.Item> items = new ArrayList<>();
    private Notam.Item selected;
    private int listScrollY;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(28), pad, pad);

        LinearLayout top = new LinearLayout(this);
        TextView title = new TextView(this);
        title.setText("RKRR NOTAM");
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        back = new Button(this);
        back.setText("← 목록");
        back.setVisibility(View.GONE);
        top.addView(back);
        refresh = new Button(this);
        refresh.setText("갱신");
        top.addView(refresh);
        root.addView(top);

        filterIn = new EditText(this);
        filterIn.setSingleLine(true);
        filterIn.setHint("검색 (예: RKSI, RWY, CLSD, ILS)");
        filterIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        root.addView(filterIn);

        status = new TextView(this);
        status.setTextSize(12);
        status.setAlpha(0.7f);
        root.addView(status);

        scroll = new ScrollView(this);
        out = new TextView(this);
        out.setTextSize(13);
        out.setPadding(0, dp(8), 0, dp(24));
        scroll.addView(out);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        TextView foot = new TextView(this);
        foot.setText("범위: 국내 유효 NOTAM(인천 FIR, RKRR) · 출처: 국토교통부 항공정보통합관리(AIM) · 참고용");
        foot.setTextSize(11);
        foot.setAlpha(0.6f);
        root.addView(foot);
        setContentView(root);

        refresh.setOnClickListener(v -> load());
        back.setOnClickListener(v -> showList());
        filterIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { if (selected == null) showList(); }
        });

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        items = Notam.loadCached(this).items;
        openFromIntent(getIntent());
        if (selected == null) showList();
        load();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openFromIntent(intent);
    }

    private void openFromIntent(Intent intent) {
        String id = intent.getStringExtra(EXTRA_ID);
        if (id == null) return;
        Notam.Item it = Notam.find(this, intent.getStringExtra(EXTRA_LOC), id);
        if (it != null) showOne(it);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (selected != null) showList();
        else super.onBackPressed();
    }

    private void load() {
        status.setText("불러오는 중… (RKRR 전체라 조금 걸릴 수 있어요)");
        refresh.setEnabled(false);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            Notam.Result r = null;
            String err = null;
            try {
                r = Notam.update(app);
                Notam.setError(app, null);
            } catch (Exception e) {
                err = "갱신 실패 (" + e.getMessage() + ") · 저장된 목록 표시 · 출처: 국토교통부 AIM";
            }
            final Notam.Result fr = r;
            final String ferr = err;
            // 위젯도 같이 갱신
            try {
                android.appwidget.AppWidgetManager mgr = android.appwidget.AppWidgetManager.getInstance(app);
                for (int id : mgr.getAppWidgetIds(new android.content.ComponentName(app, NotamWidget.class))) {
                    NotamWidget.render(app, mgr, id);
                }
            } catch (Exception ignored) {}
            runOnUiThread(() -> {
                refresh.setEnabled(true);
                if (fr != null) items = fr.items;
                if (selected == null) showList();
                if (ferr != null) status.setText(ferr);
            });
        }).start();
    }

    // ───────────── 목록 ─────────────

    private void showList() {
        boolean wasOne = selected != null;
        selected = null;
        back.setVisibility(View.GONE);
        filterIn.setVisibility(View.VISIBLE);
        out.setTextIsSelectable(false);
        out.setMovementMethod(LinkMovementMethod.getInstance());

        String q = filterIn.getText().toString().trim().toUpperCase();
        long now = System.currentTimeMillis();
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int shown = 0, fresh = 0;
        for (Notam.Item it : items) {
            if (it.isNew(now)) fresh++;
            if (!q.isEmpty() && !(it.text.toUpperCase().contains(q) || it.loc.contains(q) || it.tag.contains(q))) continue;
            appendCompact(sb, it, now);
            shown++;
        }
        status.setText("NOTAM " + items.size() + "건" + (fresh > 0 ? " · 새 " + fresh + "건" : "")
                + (q.isEmpty() ? "" : " · 검색 " + shown + "건") + " · 제목을 누르면 전문");
        out.setText(sb);
        if (wasOne) scroll.post(() -> scroll.scrollTo(0, listScrollY));
    }

    private void appendCompact(SpannableStringBuilder sb, Notam.Item it, long now) {
        if (it.isNew(now)) {
            int st = sb.length();
            sb.append(" NEW ");
            sb.setSpan(new BackgroundColorSpan(0xFFFFC940), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(0xFF101820), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        int h = sb.length();
        sb.append(it.loc).append(" ").append(it.id);
        final Notam.Item target = it;
        sb.setSpan(new ClickableSpan() {
            @Override public void onClick(View v) {
                listScrollY = scroll.getScrollY();
                showOne(target);
            }
            @Override public void updateDrawState(TextPaint ds) {
                ds.setColor(0xFF4FA3FF);
                ds.setUnderlineText(true);
                ds.setFakeBoldText(true);
            }
        }, h, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(1.15f), h, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!it.tag.isEmpty()) sb.append("  ").append(it.tag);
        sb.append("\n");
        if (!it.b.isEmpty() || !it.c.isEmpty()) {
            sb.append(Notam.shortTime(it.b)).append(" → ").append(Notam.shortTime(it.c)).append("\n");
        }
        String e = it.e.length() > 160 ? it.e.substring(0, 160) + "…" : it.e;
        int body = sb.length();
        sb.append(e).append("\n");
        sb.setSpan(new TypefaceSpan("monospace"), body, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("────────────────\n");
    }

    // ───────────── 전문 한 건 ─────────────

    private void showOne(Notam.Item it) {
        selected = it;
        back.setVisibility(View.VISIBLE);
        filterIn.setVisibility(View.GONE);
        out.setMovementMethod(null);
        out.setTextIsSelectable(true);

        SpannableStringBuilder sb = new SpannableStringBuilder();
        int h = sb.length();
        sb.append(it.loc).append(" ").append(it.id);
        sb.setSpan(new StyleSpan(Typeface.BOLD), h, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(1.4f), h, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("\n");
        if (!it.tag.isEmpty()) {
            int t = sb.length();
            sb.append(it.tag).append("\n");
            sb.setSpan(new ForegroundColorSpan(0xFF4FA3FF), t, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (!it.b.isEmpty() || !it.c.isEmpty()) {
            sb.append(Notam.shortTime(it.b)).append(" → ").append(Notam.shortTime(it.c)).append("\n");
        }
        sb.append("\n");
        int body = sb.length();
        sb.append(it.text).append("\n");
        sb.setSpan(new TypefaceSpan("monospace"), body, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        status.setText("전문 · 길게 눌러 복사");
        out.setText(sb);
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
