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
import org.eclipse.jgit.transport.RemoteConfig;

public class RemoteAdapter extends ArrayAdapter<RemoteConfig> {
    public RemoteAdapter(Context context, List<RemoteConfig> remotes) {
        super(context, 0, remotes);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_remote, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        RemoteConfig remote = getItem(position);
        TextView remoteName = (TextView) convertView.findViewById(R.id.remote_name);
        remoteName.setText(remote.getName());
        TextView remoteUrl = (TextView) convertView.findViewById(R.id.remote_url);
        if (remote.getURIs().size() == 0) {
            remoteUrl.setText("");
        } else {
            remoteUrl.setText(remote.getURIs().get(0).toASCIIString());
        }
        return convertView;
    }

    @Override
    public View getDropDownView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(android.R.layout.simple_spinner_dropdown_item, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        RemoteConfig remote = getItem(position);
        TextView remoteName = (TextView) convertView.findViewById(android.R.id.text1);
        remoteName.setText(remote.getName());
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
