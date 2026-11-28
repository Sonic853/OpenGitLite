package com.Sonic853.OpenGit.activities;

import android.os.Bundle;
import androidx.appcompat.widget.Toolbar;
import android.view.MenuItem;
import android.widget.ListAdapter;
import android.widget.ListView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.DiffLineAdapter;
import com.Sonic853.OpenGit.data.DiffLine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class DiffActivity extends UpdatableActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_diff);
        Toolbar toolbar = (Toolbar) findViewById(R.id.action_bar);
        setSupportActionBar(toolbar);
        String diff = getIntent().getStringExtra("diff");
        ListView listView = (ListView) findViewById(R.id.list_diff);
        List<DiffLine> lineList = new ArrayList<>();
        String[] lines = diff.split("\n");
        boolean started = false;
        int max = 0;
        for (String text : lines) {
            max = Math.max(max, text.length());
            DiffLine line = new DiffLine(text);
            if (!started && line.isHeader()) {
                started = true;
            }
            if (started) {
                lineList.add(line);
            }
        }
        char[] charArray = new char[max];
        Arrays.fill(charArray, ' ');
        String str = new String(charArray);
        lineList.add(0, new DiffLine(str));
        listView.setAdapter((ListAdapter) new DiffLineAdapter(this, lineList));
        getSupportActionBar().setDisplayHomeAsUpEnabled(true);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
        }
        return super.onOptionsItemSelected(item);
    }
}
