package com.Sonic853.OpenGit.widgets;

import android.content.Context;
import android.content.ContextWrapper;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import com.Sonic853.OpenGit.R;

/** Keeps the platform's setError popup, adding a dismiss action to its message. */
public class ValidationEditText extends AppCompatEditText {
    public ValidationEditText(Context context, AttributeSet attrs) {
        this(new ErrorContext(context), attrs);
    }

    private ValidationEditText(ErrorContext context, AttributeSet attrs) {
        super(context, attrs);
        context.field = this;
    }

    @Override protected void onTextChanged(CharSequence text, int start, int before, int count) {
        super.onTextChanged(text, start, before, count);
        if (getError() != null) setError(null);
    }

    private static final class ErrorContext extends ContextWrapper {
        private ValidationEditText field;
        private LayoutInflater errorInflater;

        ErrorContext(Context base) { super(base); }

        @Override public Object getSystemService(String name) {
            if (!LAYOUT_INFLATER_SERVICE.equals(name) || field == null || field.getError() == null) {
                return super.getSystemService(name);
            }
            if (errorInflater == null) {
                LayoutInflater original = LayoutInflater.from(getBaseContext());
                errorInflater = new LayoutInflater(original, this) {
                    @Override public LayoutInflater cloneInContext(Context context) {
                        return original.cloneInContext(context);
                    }

                    @Override public View inflate(int resource, ViewGroup root, boolean attachToRoot) {
                        View view = original.inflate(resource, root, attachToRoot);
                        // TextView inflates its error label as a separate popup, then supplies the text and background.
                        if (root == null && view instanceof TextView label) {
                            label.post(() -> {
                                if (field.getError() == null || !TextUtils.equals(label.getText(), field.getError())) return;
                                label.setOnClickListener(v -> field.setError(null));
                                ViewCompat.replaceAccessibilityAction(label, AccessibilityActionCompat.ACTION_CLICK,
                                        getText(R.string.dismiss_field_error), (v, args) -> v.performClick());
                            });
                        }
                        return view;
                    }
                };
            }
            return errorInflater;
        }
    }
}
