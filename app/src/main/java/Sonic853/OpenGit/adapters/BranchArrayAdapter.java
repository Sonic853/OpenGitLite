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

public class BranchArrayAdapter extends ArrayAdapter<Ref> {
    public BranchArrayAdapter(Context context, List<Ref> branches) {
        super(context, 0, branches);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_simple, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        Ref ref = getItem(position);
        String name = ref.getName();
        if (name.startsWith("refs/heads/")) {
            name = name.substring(11);
        }
        TextView branchName = (TextView) convertView.findViewById(android.R.id.text1);
        branchName.setText(name);
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
