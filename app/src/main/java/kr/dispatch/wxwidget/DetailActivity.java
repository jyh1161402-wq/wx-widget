package kr.dispatch.wxwidget;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 여러 공항의 METAR/TAF 전체 보기 */
public class DetailActivity extends Activity {

    static final String EXTRA_ICAO = "icao";

    private EditText input;
    private TextView out;
    private Button go;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int pad = dp(16);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(28), pad, pad);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("RKSI RKSS RKPC");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        row.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        go = new Button(this);
        go.setText("조회");
        row.addView(go);
        root.addView(row);

        ScrollView scroll = new ScrollView(this);
        out = new TextView(this);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextSize(13);
        out.setTextIsSelectable(true);
        out.setPadding(0, dp(12), 0, dp(24));
        scroll.addView(out);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        TextView foot = new TextView(this);
        foot.setText("맨 앞 공항이 홈 화면 위젯에 표시돼요 · 자료: NOAA AWC · 참고용");
        foot.setTextSize(11);
        foot.setAlpha(0.6f);
        root.addView(foot);

        setContentView(root);

        String saved = Wx.prefs(this).getString("detail_list", "RKSI RKSS");
        input.setText(saved);

        go.setOnClickListener(v -> load());
        input.setOnEditorActionListener((v, id, e) -> {
            load();
            return true;
        });
        load();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        load(); // 위젯에서 다시 열면 최신으로
    }

    private void load() {
        List<String> list = new ArrayList<>();
        for (String s : input.getText().toString().toUpperCase().split("[\\s,]+")) {
            if (Wx.validIcao(s) && !list.contains(s)) list.add(s);
        }
        if (list.isEmpty()) {
            out.setText("4자리 ICAO 코드를 입력하세요 (여러 개는 띄어쓰기)");
            return;
        }
        Wx.prefs(this).edit().putString("detail_list", String.join(" ", list)).apply();
        final android.content.Context app = getApplicationContext();
        go.setEnabled(false);
        out.setText("불러오는 중…");

        new Thread(() -> {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            for (String icao : list) {
                Wx.Report r;
                try {
                    r = Wx.fetch(icao);
                    Wx.save(this, r);
                } catch (Exception e) {
                    r = Wx.load(this, icao);
                    if (r == null) {
                        r = new Wx.Report();
                        r.icao = icao;
                    }
                    r.error = "갱신 실패 (" + e.getMessage() + ")";
                }
                append(sb, r);
                // 맨 앞 공항을 홈 화면 위젯에 표시 — METAR가 있는 공항일 때만 (RKRR 같은 FIR은 제외)
                if (icao.equals(list.get(0)) && !r.metar.isEmpty()) {
                    Wx.setCurrent(app, icao);
                    final Wx.Report wr = r;
                    try { WxWidget.renderAll(app, wr); } catch (Exception ignored) {}
                }
            }
            runOnUiThread(() -> {
                out.setText(sb);
                go.setEnabled(true);
            });
        }).start();
    }

    private void append(SpannableStringBuilder sb, Wx.Report r) {
        int s = sb.length();
        sb.append(r.icao);
        sb.setSpan(new StyleSpan(Typeface.BOLD), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(1.4f), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (r.cat != null && !r.cat.isEmpty()) {
            sb.append("  ");
            int c = sb.length();
            sb.append("● ").append(r.cat);
            sb.setSpan(new ForegroundColorSpan(Wx.categoryColor(r.cat)), c, sb.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new StyleSpan(Typeface.BOLD), c, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.append("\n");
        String obs = Wx.obsLabel(r.obsTime);
        if (!obs.isEmpty()) sb.append("관측 ").append(obs).append("\n");
        if (r.error != null) {
            int e = sb.length();
            sb.append(r.error).append("\n");
            sb.setSpan(new ForegroundColorSpan(0xFFFF6B6B), e, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.append("\n").append(r.metar.isEmpty() ? "METAR 없음" : r.metar).append("\n\n");
        sb.append(r.taf.isEmpty() ? "TAF 없음" : Wx.prettyTaf(r.taf)).append("\n");
        sb.append("\n────────────────────\n\n");
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
