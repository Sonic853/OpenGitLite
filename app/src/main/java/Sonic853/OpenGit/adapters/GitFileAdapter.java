package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.GitFile;
import com.Sonic853.OpenGit.utils.FontUtils;
import java.util.List;

public class GitFileAdapter extends ArrayAdapter<GitFile> {
    public GitFileAdapter(Context context, List<GitFile> folders) {
        super(context, 0, folders);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_git_file, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        GitFile file = getItem(position);
        TextView folderName = (TextView) convertView.findViewById(R.id.file_name);
        folderName.setText(file.getName());
        if (file.isDirectory()) {
            ((ImageView) convertView.findViewById(R.id.file_icon)).setImageResource(R.drawable.ic_folder);
        } else {
            ((ImageView) convertView.findViewById(R.id.file_icon)).setImageResource(R.drawable.ic_file);
        }
        ImageView state = (ImageView) convertView.findViewById(R.id.file_state);
        state.setImageResource(R.drawable.ic_commited);
        if (file.hasState("untracked")) {
            state.setImageResource(R.drawable.ic_untracked);
        }
        if (file.hasState("uncommited")) {
            state.setImageResource(R.drawable.ic_changed);
        }
        if (file.hasState("ignored")) {
            state.setImageResource(R.drawable.ic_ignored);
        }
        if (file.hasState("added")) {
            state.setImageResource(R.drawable.ic_added);
        }
        if (file.hasState("changed")) {
            state.setImageResource(R.drawable.ic_changed);
        }
        if (file.hasState("modified")) {
            state.setImageResource(R.drawable.ic_modified);
        }
        if (file.hasState("changed") && file.hasState("modified")) {
            state.setImageResource(R.drawable.ic_changed_modified);
        }
        if (file.hasState("removed")) {
            state.setImageResource(R.drawable.ic_removed);
        }
        if (file.hasState("conflicting")) {
            state.setImageResource(R.drawable.ic_conflicting);
        }
        if (file.hasState("missing")) {
            state.setImageResource(R.drawable.ic_missing);
        }
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    public void refill(List<GitFile> files) {
        clear();
        addAll(files);
        notifyDataSetChanged();
    }
}
