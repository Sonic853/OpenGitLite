package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.RotateAnimation;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.services.GitClone;
import com.Sonic853.OpenGit.utils.FontUtils;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.util.List;

public class ProjectAdapter extends ArrayAdapter<Project> {
    public ProjectAdapter(Context context, List<Project> projects) {
        super(context, 0, projects);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_project, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        TextView projectName = (TextView) convertView.findViewById(R.id.project_name);
        projectName.setText(getItem(position).getName());
        TextView projectUrl = (TextView) convertView.findViewById(R.id.project_url);
        projectUrl.setText(getItem(position).getUrl());
        Project project = getItem(position);
        ImageView icon = (ImageView) convertView.findViewById(R.id.image_state);
        RotateAnimation rotateAnimation = new RotateAnimation(0.0f, 360.0f, 1, 0.5f, 1, 0.5f);
        rotateAnimation.setRepeatCount(-1);
        rotateAnimation.setDuration(3000L);
        if (project.getState().equals("FAILED")) {
            icon.clearAnimation();
            icon.setImageResource(R.drawable.ic_failed);
        } else if (project.getState().equals("UNKNOWN") || project.getState().equals("CLONED")) {
            if (GitUtils.repositoryCloned(project)) {
                icon.clearAnimation();
                icon.setImageResource(R.drawable.ic_cloned);
            } else {
                icon.clearAnimation();
                icon.setImageResource(R.drawable.ic_action_clone);
                icon.setVisibility(View.VISIBLE);
            }
        } else if (project.getState().equals("CLONED")) {
            icon.setVisibility(View.GONE);
        } else if (project.getState().equals("CLONING")) {
            if (GitClone.isCloning(project.getId())) {
                icon.setImageResource(R.drawable.ic_cloning);
                icon.setVisibility(View.VISIBLE);
                icon.startAnimation(rotateAnimation);
            } else {
                icon.clearAnimation();
                icon.setImageResource(R.drawable.ic_failed);
                icon.setVisibility(View.VISIBLE);
            }
        }
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
