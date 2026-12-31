package com.tunelab.musictag;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** 标签历史：最近编辑过标签或歌词的文件，按时间列出，点开继续编辑。 */
public class HistoryActivity extends Activity {

    private LinearLayout box;
    private TextView empty;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Util.applyTheme(this);
        setContentView(R.layout.activity_history);
        Util.systemBars(this);

        box = (LinearLayout) findViewById(R.id.history_box);
        empty = (TextView) findViewById(R.id.history_empty);
        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        render();
    }

    private void render() {
        List<RecentStore.Item> all = RecentStore.load(this);
        box.removeAllViews();
        if (all.isEmpty()) {
            empty.setVisibility(View.VISIBLE);
            return;
        }
        empty.setVisibility(View.GONE);
        for (final RecentStore.Item it : all) {
            View row = getLayoutInflater().inflate(R.layout.item_recent, box, false);
            TextView name = (TextView) row.findViewById(R.id.item_name);
            TextView meta = (TextView) row.findViewById(R.id.item_meta);
            name.setText(it.name);
            meta.setText((it.kind == 1 ? "歌词" : "标签") + " · " + Util.friendlyTime(it.time));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    open(it);
                }
            });
            box.addView(row);
        }
    }

    private void open(RecentStore.Item it) {
        Intent i = new Intent(this, it.kind == 1 ? LyricActivity.class : EditorActivity.class);
        i.setData(Uri.parse(it.uri));
        i.putExtra("name", it.name);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, "打不开：" + e.getClass().getSimpleName(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Util.syncTheme(this);
    }
}
