package com.Sonic853.OpenGit.dialogs;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ListView;
import android.widget.Toast;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.TagAdapter;
import com.Sonic853.OpenGit.utils.GitUtils;
import com.afollestad.materialdialogs.MaterialDialog;
import com.afollestad.materialdialogs.WhichButton;
import java.util.List;
import java.util.Set;
import org.eclipse.jgit.lib.Repository;
import static com.afollestad.materialdialogs.actions.DialogActionExtKt.setActionButtonEnabled;

public class TagListDialog {
    private final Context mContext;
    private TagListListener mListener;

    public interface TagListListener {
        void checkout(String str);

        void deleteBranch(Set<String> set);
    }

    public TagListDialog(Context context) {
        this.mContext = context;
    }

    public TagListDialog showDialog(Repository repository) {
        LayoutInflater inflater = LayoutInflater.from(this.mContext);
        View dialogList = inflater.inflate(R.layout.dialog_tag_list, null);
        try {
            List<GitUtils.Tag> tags = new GitUtils().getTags(repository);
            if (tags.size() == 0) {
                Toast.makeText(this.mContext, R.string.message_no_tags, Toast.LENGTH_SHORT).show();
            } else {
                TagAdapter adapter = new TagAdapter(mContext, tags);
                ListView listTags = dialogList.findViewById(R.id.list_tags);
                listTags.setAdapter(adapter);
                MaterialDialog dialog = new AppDialog(mContext)
                        .title(R.string.title_tag_list)
                        .icon(R.drawable.ic_action_tag_list)
                        .customView(dialogList, false)
                        .positiveButton(R.string.button_close)
                        .negativeButton(R.string.button_checkout,
                                () -> mListener.checkout(adapter.getSelectedTags().iterator().next()))
                        .neutralButton(R.string.button_delete, () -> mListener.deleteBranch(adapter.getSelectedTags()))
                        .show();
                setActionButtonEnabled(dialog, WhichButton.NEGATIVE, false);
                setActionButtonEnabled(dialog, WhichButton.NEUTRAL, false);
                adapter.setOnItemSelectionChangedListener(selected -> {
                    setActionButtonEnabled(dialog, WhichButton.NEGATIVE, selected.size() == 1);
                    setActionButtonEnabled(dialog, WhichButton.NEUTRAL, !selected.isEmpty());
                });
            }
        } catch (Exception e) {
            Toast.makeText(this.mContext, R.string.error_tag_list, Toast.LENGTH_SHORT).show();
        }
        return this;
    }

    public void setTagListListener(TagListListener listener) {
        this.mListener = listener;
    }
}
