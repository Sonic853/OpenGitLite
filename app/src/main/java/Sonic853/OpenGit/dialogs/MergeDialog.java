package com.Sonic853.OpenGit.dialogs;

import android.content.Context;
import android.util.Log;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.BranchArrayAdapter;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ListBranchCommand;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;

public class MergeDialog {
    private final Context mContext;
    private MergeListener mListener;
    private int mSortDirection;
    private int mSortType;

    public interface MergeListener {
        void mergeFailed(Exception exc);

        void mergeResult(MergeResult mergeResult);
    }

    public MergeDialog(Context context) {
        this.mContext = context;
    }

    public MergeDialog showDialog(final Repository repository) {
        try {
            String currentBranch = repository.getFullBranch();
            ListBranchCommand branchList = new Git(repository).branchList();
            branchList.setListMode(ListBranchCommand.ListMode.ALL);
            List<Ref> branches = branchList.call();
            List<Ref> selectableBranches = new ArrayList<>();
            for (Ref ref : branches) {
                if (!ref.getName().equals("HEAD") && !ref.getName().equals(currentBranch)) {
                    selectableBranches.add(ref);
                }
            }
            BranchArrayAdapter adapter = new BranchArrayAdapter(mContext, selectableBranches);
            new AppDialog(mContext)
                    .title(R.string.title_select_merge_branch)
                    .icon(R.drawable.ic_action_merge)
                    .list(adapter, position -> {
                        try {
                            MergeCommand merge = new Git(repository).merge();
                            merge.include(adapter.getItem(position));
                            MergeResult result = merge.call();
                            mListener.mergeResult(result);
                        } catch (Exception e) {
                            Log.e("Pocket Git", "", e);
                            mListener.mergeFailed(e);
                        }
                    })
                    .negativeButton(R.string.button_cancel)
                    .show();
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
        }
        return this;
    }

    public void setMergeListener(MergeListener listener) {
        this.mListener = listener;
    }
}
