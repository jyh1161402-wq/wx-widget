package kr.dispatch.wxwidget;

import android.Manifest;
import android.app.Activity;
import android.appwidget.AppWidgetProviderInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 위젯을 홈 화면에 놓을 때 뜨는 공항 코드 입력창 */
public class ConfigActivity extends Activity {

    private int widgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private boolean isNotam;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setResult(RESULT_CANCELED);

        Bundle extras = getIntent().getExtras();
        if (extras != null) {
            widgetId = extras.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID,
                    AppWidgetManager.INVALID_APPWIDGET_ID);
        }
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }

        AppWidgetProviderInfo info = AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId);
        isNotam = info != null && info.provider != null
                && NotamWidget.class.getName().equals(info.provider.getClassName());
        if (isNotam && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        int pad = dp(20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView label = new TextView(this);
        label.setText(isNotam ? "NOTAM 볼 공항/FIR ICAO 코드 (예: RKSI, RKRR)" : "공항 ICAO 코드 (예: RKSI, RKSS, RJTT)");
        label.setTextSize(15);
        root.addView(label);

        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(22);
        input.setGravity(Gravity.CENTER);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        input.setFilters(new InputFilter[]{new InputFilter.AllCaps(), new InputFilter.LengthFilter(4)});
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        String prev = Wx.icaoFor(this, widgetId);
        input.setText(prev != null ? prev : "RKSI");
        input.setSelection(input.getText().length());
        root.addView(input);

        TextView err = new TextView(this);
        err.setTextColor(0xFFFF6B6B);
        root.addView(err);

        Button ok = new Button(this);
        ok.setText("위젯 추가");
        root.addView(ok);

        Runnable done = () -> {
            String icao = input.getText().toString().trim().toUpperCase();
            if (!Wx.validIcao(icao)) {
                err.setText("4자리 ICAO 코드를 입력하세요");
                return;
            }
            Wx.setIcao(this, widgetId, icao);
            final int id = widgetId;
            final android.content.Context app = getApplicationContext();
            if (isNotam) {
                NotamJob.schedulePeriodic(app);
                NotamJob.runNow(app);
                NotamWidget.render(app, AppWidgetManager.getInstance(app), id);
            } else {
                sendBroadcast(new Intent(app, WxWidget.class)
                        .setAction(WxWidget.ACTION_REFRESH)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
            }
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId));
            finish();
        };
        ok.setOnClickListener(v -> done.run());
        input.setOnEditorActionListener((v, actionId, e) -> {
            done.run();
            return true;
        });

        setContentView(root);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
