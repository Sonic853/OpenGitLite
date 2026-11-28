package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.DiffLine;
import com.Sonic853.OpenGit.utils.FontUtils;
import java.util.List;

public class DiffLineAdapter extends ArrayAdapter<DiffLine> {
    public DiffLineAdapter(Context context, List<DiffLine> diffLines) {
        super(context, 0, diffLines);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_diff_line, parent, false);
        }
        if (position == 0) {
            convertView.setLayoutParams(new AbsListView.LayoutParams(-1, 1));
        } else {
            convertView.setLayoutParams(new AbsListView.LayoutParams(-1, -2));
        }
        DiffLine diff = getItem(position);
        TextView lineText = (TextView) convertView.findViewById(R.id.text_line_text);
        lineText.setTypeface(FontUtils.getSourceCodeTypeface(getContext()));
        int color;
        if (diff.isHeader()) {
            color = R.color.code_header;
        } else if (diff.isAddition()) {
            color = R.color.code_added;
        } else if (diff.isDeletion()) {
            color = R.color.code_removed;
        } else {
            color = R.color.code_text;
        }
        lineText.setTextColor(getContext().getColor(color));
        lineText.setText(diff.getLineText());
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
