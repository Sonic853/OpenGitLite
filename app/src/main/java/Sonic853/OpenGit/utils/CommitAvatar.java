package com.Sonic853.OpenGit.utils;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.view.View;
import android.widget.ImageView;
import coil3.SingletonImageLoader;
import coil3.request.Disposable;
import coil3.request.ErrorResult;
import coil3.request.ImageRequest;
import coil3.request.ImageRequests_androidKt;
import coil3.target.ImageViewTarget;
import com.Sonic853.OpenGit.R;
import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.eclipse.jgit.revwalk.RevCommit;

public final class CommitAvatar {
    private static final String SHOW_AVATARS = "pref_gravatar";
    private static final int HISTORY_PAGE_SIZE = 40;
    private static final GitHubAvatars GITHUB = new GitHubAvatars(new OkHttpClient());
    private static final ExecutorService LOOKUPS = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final HttpUrl repository;
    private final boolean history;
    private final int placeholder;

    public CommitAvatar(String projectUrl, boolean history) {
        repository = GitHubAvatars.repository(projectUrl);
        this.history = history;
        placeholder = history || repository != null ? R.drawable.img_default_photo : 0;
    }

    public void load(ImageView photo, RevCommit commit) {
        boolean enabled = PreferenceManager.getDefaultSharedPreferences(photo.getContext())
                .getBoolean(SHOW_AVATARS, true);
        Binding old = (Binding) photo.getTag(R.id.commit_avatar_binding);
        if (old != null) {
            if (enabled && old.source() == this && old.sha.equals(commit.name())) return;
            photo.removeOnAttachStateChangeListener(old);
            old.cancel();
        }
        photo.setImageResource(enabled ? placeholder : 0);
        photo.setVisibility(enabled ? View.VISIBLE : history ? View.GONE : View.INVISIBLE);
        Binding binding = enabled ? new Binding(commit.name(), commit.getAuthorIdent().getEmailAddress()) : null;
        photo.setTag(R.id.commit_avatar_binding, binding);
        if (binding == null) return;
        photo.addOnAttachStateChangeListener(binding);
        if (photo.isAttachedToWindow()) binding.onViewAttachedToWindow(photo);
    }

    private final class Binding implements View.OnAttachStateChangeListener {
        private final String sha;
        private final String email;
        private Future<?> lookup;
        private Disposable image;
        private int generation;

        Binding(String sha, String email) {
            this.sha = sha;
            this.email = email == null ? "" : email;
        }

        CommitAvatar source() { return CommitAvatar.this; }

        @Override public void onViewAttachedToWindow(View view) {
            ImageView photo = (ImageView) view;
            int current = ++generation;
            if (repository == null) {
                loadImage(photo, gravatar(), null, current);
                return;
            }
            Context app = photo.getContext().getApplicationContext();
            WeakReference<ImageView> target = new WeakReference<>(photo);
            lookup = LOOKUPS.submit(() -> {
                String credential = GitHubToken.sealed(app);
                String avatar = GITHUB.find(repository, sha, credential, history ? HISTORY_PAGE_SIZE : 1);
                MAIN.post(() -> {
                    ImageView attached = target.get();
                    if (attached == null || !isCurrent(attached, current)) return;
                    if (!Objects.equals(credential, GitHubToken.sealed(app))) {
                        onViewAttachedToWindow(attached);
                        return;
                    }
                    String preferred = avatar == null ? GitHubAvatars.noReplyAvatar(email) : avatar;
                    String fallback = gravatar();
                    if (preferred == null) loadImage(attached, fallback, null, current);
                    else loadImage(attached, preferred, fallback, current);
                });
            });
        }

        @Override public void onViewDetachedFromWindow(View view) { cancel(); }

        void cancel() {
            generation++;
            // An active API request can still populate the shared cache for other rows.
            if (lookup != null) lookup.cancel(false);
            if (image != null) image.dispose();
            lookup = null;
            image = null;
        }

        private boolean isCurrent(ImageView photo, int current) {
            return generation == current && photo.isAttachedToWindow()
                    && photo.getTag(R.id.commit_avatar_binding) == this;
        }

        private String gravatar() {
            return email.isEmpty() ? null : "https://www.gravatar.com/avatar/" + MD5Util.md5Hex(email) + "?s=204&d=404";
        }

        private void loadImage(ImageView photo, String url, String fallback, int current) {
            if (url == null) return;
            Context context = photo.getContext();
            ImageRequest.Builder request = new ImageRequest.Builder(context)
                    .data(url).target(new ImageViewTarget(photo));
            if (placeholder != 0) {
                ImageRequests_androidKt.placeholder(request, placeholder);
                ImageRequests_androidKt.error(request, placeholder);
            }
            if (fallback != null) {
                request.listener(new ImageRequest.Listener() {
                    @Override public void onError(ImageRequest request, ErrorResult result) {
                        MAIN.post(() -> {
                            if (isCurrent(photo, current)) loadImage(photo, fallback, null, current);
                        });
                    }
                });
            }
            image = SingletonImageLoader.get(context).enqueue(request.build());
        }
    }
}
