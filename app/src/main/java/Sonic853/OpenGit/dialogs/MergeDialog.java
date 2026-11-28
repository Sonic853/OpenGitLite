package com.Sonic853.OpenGit.dialogs;

import android.app.Activity;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.adapters.BranchArrayAdapter;
import com.Sonic853.OpenGit.data.Project;
import com.Sonic853.OpenGit.utils.GitUtils;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ListBranchCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;

public class MergeDialog {
    private final Activity activity;

    public interface MergeListener {
        void mergeFailed(Exception exc);

        void mergeResult(MergeResult mergeResult);
    }

    public MergeDialog(Activity activity) {
        this.activity = activity;
    }

    public void showDialog(Project project, MergeListener listener) {
        try (Repository repository = GitUtils.getRepository(project)) {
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
            BranchArrayAdapter adapter = new BranchArrayAdapter(activity, selectableBranches);
            new AppDialog(activity)
                    .title(R.string.title_select_merge_branch)
                    .icon(R.drawable.ic_action_merge)
                    .list(adapter, position -> merge(project, adapter.getItem(position), listener))
                    .negativeButton(R.string.button_cancel)
                    .show();
        } catch (Exception e) {
            listener.mergeFailed(e);
        }
    }

    private void merge(Project project, Ref branch, MergeListener listener) {
        new Thread(() -> {
            try (Repository repo = GitUtils.getRepository(project)) {
                GitUtils.applyCommitIdentity(project, repo);
                MergeResult result = Git.wrap(repo).merge().include(branch).call();
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && !activity.isFinishing()) listener.mergeResult(result);
                });
            } catch (Exception e) {
                activity.runOnUiThread(() -> {
                    if (!activity.isDestroyed() && !activity.isFinishing()) listener.mergeFailed(e);
                });
            }
        }, "Git merge").start();
    }
}
