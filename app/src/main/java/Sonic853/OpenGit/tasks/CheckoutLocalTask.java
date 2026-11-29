package com.Sonic853.OpenGit.tasks;

import android.os.AsyncTask;
import android.util.Log;
import com.Sonic853.OpenGit.utils.GitUtils;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.lib.Repository;

public class CheckoutLocalTask extends AsyncTask<Object, Void, Exception> {
    private String mDisplayName;
    private CheckoutTaskListener mListener;

    public interface CheckoutTaskListener {
        void checkedOut(String str);

        void conflict(String str);

        void error(String str);
    }

    @Override
    protected Exception doInBackground(Object... params) {
        Repository repository = (Repository) params[0];
        String name = (String) params[1];
        this.mDisplayName = name.substring(0, 8);
        if (name.startsWith("refs/heads/")) {
            this.mDisplayName = name.substring(11);
        }
        if (name.startsWith("refs/tags/")) {
            this.mDisplayName = name.substring(10);
        }
        try {
            GitUtils.useLfsCheckoutRemote(repository, name);
            new Git(repository).checkout().setName(name).call();
            return null;
        } catch (Exception e) {
            Log.e("Pocket Git", "", e);
            return e;
        } finally {
            repository.close();
        }
    }

    @Override
    protected void onPostExecute(Exception e) {
        if (this.mListener != null) {
            if (e == null) {
                this.mListener.checkedOut(this.mDisplayName);
            } else if (e instanceof CheckoutConflictException) {
                this.mListener.conflict(this.mDisplayName);
            } else {
                this.mListener.error(this.mDisplayName);
            }
        }
    }

    public CheckoutLocalTask setListener(CheckoutTaskListener listener) {
        this.mListener = listener;
        return this;
    }
}
