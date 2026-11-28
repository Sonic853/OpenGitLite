package com.Sonic853.OpenGit.utils;

import android.content.Context;
import android.widget.ImageView;
import androidx.annotation.DrawableRes;
import coil3.SingletonImageLoader;
import coil3.request.ImageRequest;
import coil3.request.ImageRequests_androidKt;
import coil3.target.ImageViewTarget;

public final class CommitAvatar {
    private CommitAvatar() {}

    public static void load(ImageView photo, String email, @DrawableRes int placeholder) {
        Context context = photo.getContext();
        String url = "https://www.gravatar.com/avatar/" + MD5Util.md5Hex(email) + "?s=204&d=404";
        ImageRequest.Builder request = new ImageRequest.Builder(context)
                .data(url)
                .target(new ImageViewTarget(photo));
        if (placeholder != 0) {
            ImageRequests_androidKt.placeholder(request, placeholder);
            ImageRequests_androidKt.error(request, placeholder);
        }
        SingletonImageLoader.get(context).enqueue(request.build());
    }
}
