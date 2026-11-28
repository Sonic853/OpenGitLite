package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import androidx.appcompat.widget.AppCompatCheckBox;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CompoundButton;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.FontUtils;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TagAdapter extends ArrayAdapter<GitUtils.Tag> {
    private ItemSelectionChangedListener mListener;
    private Set<String> mSelectedTags;

    public interface ItemSelectionChangedListener {
        void itemSelectionChanged(Set<String> set);
    }

    public TagAdapter(Context context, List<GitUtils.Tag> tags) {
        super(context, 0, tags);
        this.mSelectedTags = new HashSet<>();
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_revtag, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        final GitUtils.Tag tag = getItem(position);
        TextView tagName = (TextView) convertView.findViewById(R.id.text_name);
        tagName.setText(tag.getName());
        TextView tagMessage = (TextView) convertView.findViewById(R.id.text_message);
        tagMessage.setText(tag.getMessage());
        if (tag.getMessage() == null || tag.getMessage().trim().equals("")) {
            tagMessage.setVisibility(View.GONE);
        } else {
            tagMessage.setVisibility(View.VISIBLE);
        }
        final AppCompatCheckBox checkTag = (AppCompatCheckBox) convertView.findViewById(R.id.check_tag);
        checkTag.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (isChecked) {
                    TagAdapter.this.mSelectedTags.add("refs/tags/" + tag.getName());
                } else {
                    TagAdapter.this.mSelectedTags.remove("refs/tags/" + tag.getName());
                }
                if (TagAdapter.this.mListener != null) {
                    TagAdapter.this.mListener.itemSelectionChanged(TagAdapter.this.mSelectedTags);
                }
            }
        });
        checkTag.setChecked(this.mSelectedTags.contains("refs/tags/" + tag.getName()));
        convertView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkTag.toggle();
            }
        });
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    public Set<String> getSelectedTags() {
        return this.mSelectedTags;
    }

    public void setOnItemSelectionChangedListener(ItemSelectionChangedListener listener) {
        this.mListener = listener;
    }
}
