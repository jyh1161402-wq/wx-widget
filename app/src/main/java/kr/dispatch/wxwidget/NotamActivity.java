package kr.dispatch.wxwidget;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** NOTAM 전체 보기 + 검색 */
public class NotamActivity extends Activity {

    static final String EXTRA_ICAO = "icao";
    static final String EXTRA_ID = "notam_id";

    private EditText icaoIn, filterIn;
    private TextView out, status;
    private ScrollView scroll;
    private Button go;
    private List<Notam.Item> items = new ArrayList<>();
    private String pinnedId;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(16);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(28), pad, pad);

        LinearLayout row = new LinearLayout(this);
        icaoIn = new EditText(this);
        icaoIn.setSingleLine(true);
        icaoIn.setHint("RKSI");
        icaoIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        icaoIn.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        row.addView(icaoIn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        go = new Button(this);
        go.setText("조회");
        row.addView(go);
        root.addView(row);

        filterIn = new EditText(this);
        filterIn.setSingleLine(true);
        filterIn.setHint("검색 (예: RWY, CLSD, ILS)");
        filterIn.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        root.addView(filterIn);

        status = new TextView(this);
        status.setTextSize(12);
        status.setAlpha(0.7f);
        root.addView(status);

        scroll = new ScrollView(this);
        out = new TextView(this);
        out.setTextSize(13);
        out.setTextIsSelectable(true);
        out.setPadding(0, dp(8), 0, dp(24));
        scroll.addView(out);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        TextView foot = new TextView(this);
        foot.setText("자료: FAA NOTAM Search · 참고용 (공식 브리핑으로 확인)");
        foot.setTextSize(11);
        foot.setAlpha(0.6f);
        root.addView(foot);
        setContentView(root);

        String icao = getIntent().getStringExtra(EXTRA_ICAO);
        pinnedId = getIntent().getStringExtra(EXTRA_ID);
        icaoIn.setText(icao != null ? icao : Wx.prefs(this).getString("notam_last", "RKSI"));

        go.setOnClickListener(v -> load());
        icaoIn.setOnEditorActionListener((v, id, e) -> {
            load();
            return true;
        });
        filterIn.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int c, int d) {}
            @Override public void afterTextChanged(Editable s) { show(); }
        });

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        load();
    }

    private void load() {
        String icao = icaoIn.getText().toString().trim().toUpperCase();
        if (!Wx.validIcao(icao)) {
            status.setText("4자리 ICAO 코드를 입력하세요");
            return;
        }
        Wx.prefs(this).edit().putString("notam_last", icao).apply();

        Notam.Result cached = Notam.loadCached(this, icao);
        if (!cached.items.isEmpty()) {
            items = cached.items;
            show();
        }
        status.setText("불러오는 중…");
        go.setEnabled(false);

        new Thread(() -> {
            Notam.Result r;
            String err = null;
            try {
                r = Notam.update(this, icao);
            } catch (Exception e) {
                r = cached;
                err = "갱신 실패 (" + e.getMessage() + ") · 저장된 목록 표시";
            }
            final Notam.Result fr = r;
            final String ferr = err;
            runOnUiThread(() -> {
                items = fr.items;
                go.setEnabled(true);
                show();
                if (ferr != null) status.setText(ferr);
            });
        }).start();
    }

    private void show() {
        String q = filterIn.getText().toString().trim().toUpperCase();
        long now = System.currentTimeMillis();
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int shown = 0, fresh = 0;

        if (pinnedId != null) {
            for (Notam.Item it : items) {
                if (pinnedId.equals(it.id)) {
                    label(sb, "선택한 NOTAM");
                    append(sb, it, now);
                    sb.append("\n");
                    label(sb, "전체 목록");
                    break;
                }
            }
        }
        for (Notam.Item it : items) {
            if (it.isNew(now)) fresh++;
            if (!q.isEmpty() && !(it.text.toUpperCase().contains(q) || it.tag.contains(q))) continue;
            append(sb, it, now);
            shown++;
        }
        status.setText("NOTAM " + items.size() + "건" + (fresh > 0 ? " · 새 " + fresh + "건" : "")
                + (q.isEmpty() ? "" : " · 검색 결과 " + shown + "건"));
        out.setText(sb);
        if (pinnedId != null) scroll.scrollTo(0, 0);
    }

    private void label(SpannableStringBuilder sb, String s) {
        int st = sb.length();
        sb.append(s).append("\n\n");
        sb.setSpan(new StyleSpan(Typeface.BOLD), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(0xFF4FA3FF), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void append(SpannableStringBuilder sb, Notam.Item it, long now) {
        int st = sb.length();
        if (it.isNew(now)) {
            sb.append(" NEW ");
            sb.setSpan(new BackgroundColorSpan(0xFFFFC940), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(0xFF101820), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append(" ");
        }
        int h = sb.length();
        sb.append(it.id);
        sb.setSpan(new StyleSpan(Typeface.BOLD), h, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(1.2f), h, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!it.tag.isEmpty()) {
            sb.append("  ");
            int t = sb.length();
            sb.append(it.tag);
            sb.setSpan(new ForegroundColorSpan(0xFF4FA3FF), t, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.append("\n");
        if (!it.b.isEmpty() || !it.c.isEmpty()) {
            sb.append(Notam.shortTime(it.b)).append(" → ").append(Notam.shortTime(it.c)).append("\n");
        }
        int body = sb.length();
        sb.append(it.text).append("\n");
        sb.setSpan(new TypefaceSpan("monospace"), body, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("────────────────\n");
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
