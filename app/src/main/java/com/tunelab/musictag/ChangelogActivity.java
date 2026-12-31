package com.tunelab.musictag;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 更新日志：按版本分组，最新在上。 */
public class ChangelogActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Util.applyTheme(this);
        setContentView(R.layout.activity_changelog);
        Util.systemBars(this);
        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout list = (LinearLayout) findViewById(R.id.log_list);
        int accent = getResources().getColor(R.color.primary);
        int primary = getResources().getColor(R.color.text_primary);
        int secondary = getResources().getColor(R.color.text_secondary);
        int hint = getResources().getColor(R.color.text_hint);
        float d = getResources().getDisplayMetrics().density;

        for (int i = 0; i < Changelog.ENTRIES.length; i++) {
            String[] e = Changelog.ENTRIES[i];

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(0, i == 0 ? (int) (10 * d) : (int) (22 * d), 0, (int) (6 * d));

            TextView ver = new TextView(this);
            ver.setText(i == 0 ? e[0] + "（当前）" : e[0]);
            ver.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            ver.setTextColor(i == 0 ? accent : primary);
            ver.setTypeface(Typeface.DEFAULT_BOLD);
            head.addView(ver);

            if (e[1] != null && e[1].length() > 0) {
                TextView date = new TextView(this);
                date.setText(e[1]);
                date.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                date.setTextColor(hint);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = (int) (10 * d);
                head.addView(date, lp);
            }
            list.addView(head);

            for (int k = 2; k < e.length; k++) {
                TextView line = new TextView(this);
                line.setText("· " + e[k]);
                line.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                line.setTextColor(secondary);
                line.setLineSpacing((int) (5 * d), 1f);
                line.setPadding(0, (int) (3 * d), 0, (int) (3 * d));
                list.addView(line);
            }

            View divider = new View(this);
            divider.setBackgroundColor(getResources().getColor(R.color.divider));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, (int) (0.6f * d)));
            dlp.topMargin = (int) (10 * d);
            list.addView(divider, dlp);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
    }

}
