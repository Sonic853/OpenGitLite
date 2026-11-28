package com.Sonic853.OpenGit.widgets;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import com.Sonic853.OpenGit.R;
import com.google.android.material.color.MaterialColors;

public class FloatingActionButton extends View {
    Context context;
    Bitmap mBitmap;
    Paint mButtonPaint;
    Paint mDrawablePaint;
    boolean mHidden;

    public FloatingActionButton(Context context) {
        super(context);
        this.mHidden = false;
        this.context = context;
        init(MaterialColors.getColor(this, R.attr.appearanceFabBackground));
    }

    public void init(int color) {
        setWillNotDraw(false);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        this.mButtonPaint = new Paint(1);
        this.mButtonPaint.setColor(color);
        this.mButtonPaint.setStyle(Paint.Style.FILL);
        this.mButtonPaint.setShadowLayer(10.0f, 0.0f, 3.5f, Color.argb(100, 0, 0, 0));
        this.mDrawablePaint = new Paint(1);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        setClickable(true);
        canvas.drawCircle(getWidth() / 2, getHeight() / 2, (float) (getWidth() / 2.6d), this.mButtonPaint);
        canvas.drawBitmap(this.mBitmap, (getWidth() - this.mBitmap.getWidth()) / 2, (getHeight() - this.mBitmap.getHeight()) / 2, this.mDrawablePaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == 1) {
            setAlpha(1.0f);
        } else if (event.getAction() == 0) {
            setAlpha(0.6f);
        }
        return super.onTouchEvent(event);
    }

    public void setDrawable(Drawable drawable) {
        this.mBitmap = ((BitmapDrawable) drawable).getBitmap();
        invalidate();
    }

    public void hide() {
        if (!this.mHidden) {
            ObjectAnimator scaleX = ObjectAnimator.ofFloat(this, "scaleX", 1.0f, 0.0f);
            ObjectAnimator scaleY = ObjectAnimator.ofFloat(this, "scaleY", 1.0f, 0.0f);
            AnimatorSet animSetXY = new AnimatorSet();
            animSetXY.playTogether(scaleX, scaleY);
            animSetXY.setInterpolator(new AccelerateInterpolator());
            animSetXY.setDuration(100L);
            animSetXY.start();
            this.mHidden = true;
        }
    }

    public void show() {
        if (this.mHidden) {
            ObjectAnimator scaleX = ObjectAnimator.ofFloat(this, "scaleX", 0.0f, 1.0f);
            ObjectAnimator scaleY = ObjectAnimator.ofFloat(this, "scaleY", 0.0f, 1.0f);
            AnimatorSet animSetXY = new AnimatorSet();
            animSetXY.playTogether(scaleX, scaleY);
            animSetXY.setInterpolator(new OvershootInterpolator());
            animSetXY.setDuration(200L);
            animSetXY.start();
            this.mHidden = false;
        }
    }

    public boolean isHidden() {
        return this.mHidden;
    }

    public static class Builder {
        private final Activity activity;
        Drawable drawable;
        private FrameLayout.LayoutParams params;
        float scale;
        int size;
        int gravity = 85;

        public Builder(Activity context) {
            this.size = 0;
            this.scale = 0.0f;
            this.scale = context.getResources().getDisplayMetrics().density;
            this.size = (int) ((72.0f * this.scale) + 0.5f);
            this.params = new FrameLayout.LayoutParams(this.size, this.size);
            this.params.gravity = this.gravity;
            this.activity = context;
        }

        public Builder withGravity(int gravity) {
            this.gravity = gravity;
            return this;
        }

        public Builder withMargins(int left, int top, int right, int bottom) {
            this.params.setMargins((int) ((left * this.scale) + 0.5f), (int) ((top * this.scale) + 0.5f), (int) ((right * this.scale) + 0.5f), (int) ((bottom * this.scale) + 0.5f));
            return this;
        }

        public Builder withDrawable(Drawable drawable) {
            this.drawable = drawable;
            return this;
        }

        public Builder withButtonSize(int size) {
            int size2 = (int) ((size * this.scale) + 0.5f);
            this.params = new FrameLayout.LayoutParams(size2, size2);
            return this;
        }

        public FloatingActionButton create() {
            FloatingActionButton button = new FloatingActionButton(this.activity);
            button.setDrawable(this.drawable);
            this.params.gravity = this.gravity;
            ViewGroup root = (ViewGroup) this.activity.findViewById(android.R.id.content);
            root.addView(button, this.params);
            return button;
        }
    }
}
