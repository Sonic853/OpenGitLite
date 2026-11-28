package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.CommitAvatar;
import com.Sonic853.OpenGit.utils.FontUtils;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.Sonic853.OpenGit.widgets.FlowLayout;
import com.Sonic853.OpenGit.widgets.PlotLaneView;
import java.util.ArrayList;
import org.eclipse.jgit.revplot.PlotCommit;
import org.eclipse.jgit.revplot.PlotCommitList;
import org.eclipse.jgit.revplot.PlotLane;

public class CommitAdapter extends BaseAdapter {
    private Context mContext;
    private final boolean mGravatar;
    private PlotCommitList<PlotLane> mPlotCommitList;
    private float mWidth;

    public CommitAdapter(Context context, PlotCommitList<PlotLane> plotCommitList) {
        this.mContext = context;
        this.mPlotCommitList = plotCommitList;
        int maxLanes = 0;
        for (PlotCommit<PlotLane> plotCommit : plotCommitList) {
            maxLanes = Math.max(maxLanes, plotCommit.getLane().getPosition());
        }
        this.mWidth = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, ((maxLanes + 1) * PlotLaneView.RADIUS * 2) + 4, this.mContext.getResources().getDisplayMetrics());
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        this.mGravatar = preferences.getBoolean("pref_gravatar", true);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(this.mContext).inflate(R.layout.item_commit, parent, false);
            FontUtils.setRobotoFont(this.mContext, convertView);
        }
        // This adapter's backing list contains only commits with PlotLane lanes.
        @SuppressWarnings("unchecked")
        PlotCommit<PlotLane> plotCommit = (PlotCommit<PlotLane>) getItem(position);
        PlotLaneView plotLane = (PlotLaneView) convertView.findViewById(R.id.plot_lane);
        plotLane.getLayoutParams().width = (int) this.mWidth;
        plotLane.setLane(plotCommit.getLane().getPosition());
        plotLane.clearLines();
        ArrayList<PlotLane> passing = new ArrayList<>();
        this.mPlotCommitList.findPassingThrough(plotCommit, passing);
        plotLane.setPassing(passing);
        for (int c = 0; c < plotCommit.getChildCount(); c++) {
            plotLane.addChildLane(plotCommit.getChild(c).getLane().getPosition());
        }
        for (int p = 0; p < plotCommit.getParentCount(); p++) {
            plotLane.addParentLane(((PlotCommit<?>) plotCommit.getParent(p)).getLane().getPosition());
        }
        TextView commitSha = (TextView) convertView.findViewById(R.id.text_sha);
        commitSha.setText(mContext.getString(R.string.commit_id, plotCommit.getName().substring(0, 8)));
        TextView commitMessage = (TextView) convertView.findViewById(R.id.text_message);
        commitMessage.setText(plotCommit.getShortMessage());
        TextView commitAuthorAndDate = (TextView) convertView.findViewById(R.id.text_author_and_date);
        commitAuthorAndDate.setText(mContext.getString(R.string.commit_author_date,
                plotCommit.getAuthorIdent().getName(), GitUtils.formatDateShort(plotCommit.getCommitTime())));
        FlowLayout layoutRef = (FlowLayout) convertView.findViewById(R.id.layout_ref);
        layoutRef.removeAllViews();
        for (int r = 0; r < plotCommit.getRefCount(); r++) {
            String name = plotCommit.getRef(r).getName();
            if (!name.equals("HEAD")) {
                TextView refView = (TextView) LayoutInflater.from(this.mContext).inflate(R.layout.item_ref, parent, false);
                if (name.startsWith("refs/")) {
                    name = name.substring(5);
                    refView.setBackgroundColor(mContext.getColor(R.color.ref_tag));
                }
                if (name.startsWith("heads/")) {
                    name = name.substring(6);
                    refView.setBackgroundColor(mContext.getColor(R.color.ref_branch));
                }
                if (name.startsWith("remotes/")) {
                    name = name.substring(8);
                    refView.setBackgroundColor(mContext.getColor(R.color.ref_remote));
                }
                refView.setText(name);
                layoutRef.addView(refView);
            }
        }
        plotLane.invalidate();
        ImageView photo = convertView.findViewById(R.id.image_photo);
        if (this.mGravatar) {
            photo.setVisibility(View.VISIBLE);
            CommitAvatar.load(photo, plotCommit.getAuthorIdent().getEmailAddress(), R.drawable.img_default_photo);
        } else {
            photo.setVisibility(View.GONE);
        }
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public int getCount() {
        return this.mPlotCommitList.size();
    }

    @Override
    public Object getItem(int position) {
        return this.mPlotCommitList.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }
}
