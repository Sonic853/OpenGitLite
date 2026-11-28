package com.Sonic853.OpenGit.dialogs;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.tasks.CheckoutRemoteTask;
import org.eclipse.jgit.lib.Repository;

public class CheckoutRemoteDialog {
    private final Context mContext;
    private CheckoutRemoteTask.CheckoutRemoteListener mListener;
    private int mSortDirection;
    private int mSortType;

    public CheckoutRemoteDialog(Context context) {
        this.mContext = context;
    }

    public CheckoutRemoteDialog showDialog(final Repository repository, final String remote) {
        LayoutInflater inflater = LayoutInflater.from(this.mContext);
        View dialogBranchName = inflater.inflate(R.layout.dialog_single_input, null);
        final EditText input = (EditText) dialogBranchName.findViewById(R.id.text_input);
        input.setText(remote.substring(remote.lastIndexOf(47) + 1));
        input.setInputType(145);
        TextView content = (TextView) dialogBranchName.findViewById(R.id.text_content);
        content.setText(R.string.hint_new_branch);
        new AppDialog(mContext)
                .title(R.string.title_checkout_remote)
                .icon(R.drawable.ic_action_create_branch)
                .customView(dialogBranchName, true)
                .negativeButton(R.string.button_cancel)
                .positiveButton(R.string.button_ok, () -> {
                    String name = input.getText().toString().trim();
                    new CheckoutRemoteTask().setListener(mListener).execute(repository, name, remote);
                })
                .show();
        return this;
    }

    public void setCheckoutListener(CheckoutRemoteTask.CheckoutRemoteListener listener) {
        this.mListener = listener;
    }
}
