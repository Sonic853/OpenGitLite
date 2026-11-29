package com.Sonic853.OpenGit.tasks;

import android.os.AsyncTask;
import com.Sonic853.OpenGit.utils.GitUtils;
import org.eclipse.jgit.api.CreateBranchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.RefAlreadyExistsException;
import org.eclipse.jgit.lib.Repository;

public class CheckoutRemoteTask extends AsyncTask<Object, Void, Exception> {
    private CheckoutRemoteListener mListener;
    private String mName;

    public interface CheckoutRemoteListener {
        void checkoutFailed(Exception exc);

        void checkoutStarted();

        void conflictDetected();

        void refAlreadyExists();

        void remoteCheckedOut(String str);
    }

    @Override
    protected void onPreExecute() {
        this.mListener.checkoutStarted();
    }

    @Override
    protected Exception doInBackground(Object... params) {
        Repository repository = (Repository) params[0];
        this.mName = (String) params[1];
        String remote = (String) params[2];
        try {
            GitUtils.useLfsCheckoutRemote(repository, remote);
            new Git(repository).checkout().setCreateBranch(true).setName(this.mName).setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK).setStartPoint(remote).call();
            return null;
        } catch (Exception e) {
            return e;
        } finally {
            repository.close();
        }
    }

    @Override
    protected void onPostExecute(Exception e) {
        if (this.mListener != null) {
            if (e != null) {
                if (!(e instanceof RefAlreadyExistsException)) {
                    if (!(e instanceof CheckoutConflictException)) {
                        this.mListener.checkoutFailed(e);
                        return;
                    } else {
                        this.mListener.conflictDetected();
                        return;
                    }
                }
                this.mListener.refAlreadyExists();
                return;
            }
            this.mListener.remoteCheckedOut(this.mName);
        }
    }

    public CheckoutRemoteTask setListener(CheckoutRemoteListener listener) {
        this.mListener = listener;
        return this;
    }
}
