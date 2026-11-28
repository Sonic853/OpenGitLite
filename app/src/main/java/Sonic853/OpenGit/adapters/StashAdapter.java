package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.FontUtils;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.util.List;
import org.eclipse.jgit.revwalk.RevCommit;

public class StashAdapter extends ArrayAdapter<RevCommit> {
    public StashAdapter(Context context, List<RevCommit> revCommits) {
        super(context, 0, revCommits);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_revcommit, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        RevCommit revCommit = getItem(position);
        TextView textRefspec = (TextView) convertView.findViewById(R.id.text_message);
        textRefspec.setText(revCommit.getShortMessage());
        TextView textName = (TextView) convertView.findViewById(R.id.text_date);
        textName.setText(GitUtils.formatDate(revCommit.getCommitTime()));
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
