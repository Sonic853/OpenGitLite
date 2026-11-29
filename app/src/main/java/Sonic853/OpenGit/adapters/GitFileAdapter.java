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
import com.Sonic853.OpenGit.data.GitFile.LfsState;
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
        bindFileIcon(convertView, file);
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

    private void bindFileIcon(View row, GitFile file) {
        ImageView icon = row.findViewById(R.id.file_icon);
        ImageView badge = row.findViewById(R.id.file_lfs_state);
        LfsState lfs = file.getLfsState();
        icon.setImageResource(file.isDirectory() ? R.drawable.ic_folder : R.drawable.ic_file);
        int overlay = switch (lfs) {
            case LOCAL_CONTENT -> R.drawable.ic_lfs_local;
            case CACHED_POINTER -> R.drawable.ic_lfs_cached;
            case REMOTE_POINTER -> R.drawable.ic_lfs_download;
            case UNMATCHED_POINTER -> R.drawable.ic_lfs_badge;
            case NONE -> 0;
        };
        int description = switch (lfs) {
            case LOCAL_CONTENT -> R.string.lfs_state_local;
            case CACHED_POINTER -> R.string.lfs_state_cached;
            case REMOTE_POINTER -> R.string.lfs_state_download;
            case UNMATCHED_POINTER -> R.string.lfs_state_unmatched;
            case NONE -> 0;
        };
        badge.setImageResource(overlay);
        icon.setContentDescription(description == 0 ? null : getContext().getString(description));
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
