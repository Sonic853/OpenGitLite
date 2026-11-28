package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.FontUtils;
import java.util.List;
import org.eclipse.jgit.lib.Ref;

public class BranchAdapter extends ArrayAdapter<Ref> {
    private String mCurrentBranch;

    public BranchAdapter(Context context, List<Ref> branches, String currentBranch) {
        super(context, 0, branches);
        this.mCurrentBranch = currentBranch;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_branch, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        Ref ref = getItem(position);
        String name = ref.getName();
        if (name.equals("HEAD")) {
            name = this.mCurrentBranch;
        }
        if (!name.startsWith("refs/")) {
            name = name.substring(0, 8);
        }
        if (name.startsWith("refs/heads/")) {
            name = name.substring(11);
        }
        if (name.startsWith("refs/remotes/")) {
            name = name.substring(13);
        }
        TextView branchName = (TextView) convertView.findViewById(R.id.branch_name);
        branchName.setText(name);
        if (ref.getName().equals(this.mCurrentBranch) || ref.getName().equals("HEAD")) {
            convertView.findViewById(R.id.current_branch).setVisibility(View.VISIBLE);
        } else {
            convertView.findViewById(R.id.current_branch).setVisibility(View.INVISIBLE);
        }
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    public void refill(List<Ref> branches, String currentBranch) {
        clear();
        addAll(branches);
        this.mCurrentBranch = currentBranch;
        notifyDataSetChanged();
    }
}
