package com.Sonic853.OpenGit.dialogs;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ListAdapter;
import android.widget.ListView;
import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.utils.FontUtils;
import com.afollestad.materialdialogs.MaterialDialog;
import com.afollestad.materialdialogs.ModalDialog;
import com.afollestad.materialdialogs.customview.DialogCustomViewExtKt;
import com.afollestad.materialdialogs.list.DialogListExtKt;
import com.afollestad.materialdialogs.list.DialogSingleChoiceExtKt;
import java.util.List;
import java.util.function.IntConsumer;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/** Builds Material Dialogs with the app's existing form layouts and font preference. */
public final class AppDialog {
    private final MaterialDialog dialog;

    public AppDialog(Context context) {
        dialog = new MaterialDialog(context, ModalDialog.INSTANCE);
    }

    public AppDialog title(@StringRes int title) {
        dialog.title(title, null);
        return this;
    }

    public AppDialog title(String title) {
        dialog.title(null, title);
        return this;
    }

    public AppDialog icon(@DrawableRes int icon) {
        Context context = dialog.getWindowContext();
        Drawable drawable = context.getDrawable(icon).mutate();
        drawable.setTint(context.getColor(R.color.appearance_icon));
        dialog.icon(null, drawable);
        return this;
    }

    public AppDialog message(@StringRes int message) {
        dialog.message(message, null, null);
        return this;
    }

    public AppDialog message(CharSequence message) {
        dialog.message(null, message, null);
        return this;
    }

    public AppDialog customView(View view, boolean scrollable) {
        // The existing layouts supply their own padding.
        DialogCustomViewExtKt.customView(dialog, null, view, scrollable, true, false, false);
        return this;
    }

    public AppDialog list(ListAdapter adapter, IntConsumer onSelection) {
        // Keep the existing branch row layout, which is backed by an ArrayAdapter.
        ListView list = new ListView(dialog.getWindowContext());
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, row, position, id) -> {
            onSelection.accept(position);
            dialog.dismiss();
        });
        return customView(list, false);
    }

    public MaterialDialog showItems(List<CharSequence> items, IntConsumer onSelection) {
        MaterialDialog listDialog = DialogListExtKt.listItems(dialog, null, items, null, false, (selectedDialog, position, text) -> {
            onSelection.accept(position);
            return Unit.INSTANCE;
        });
        return show(listDialog);
    }

    public MaterialDialog showSingleChoice(List<CharSequence> items, int selected, IntConsumer onSelection) {
        return show(DialogSingleChoiceExtKt.listItemsSingleChoice(dialog, null, items, null, selected, false, -1, -1,
                (selectedDialog, position, text) -> {
                    onSelection.accept(position);
                    selectedDialog.dismiss();
                    return Unit.INSTANCE;
                }));
    }

    public AppDialog positiveButton(@StringRes int text) {
        return positiveButton(text, null);
    }

    public AppDialog positiveButton(@StringRes int text, Runnable action) {
        dialog.positiveButton(text, null, click(action));
        return this;
    }

    public AppDialog negativeButton(@StringRes int text) {
        return negativeButton(text, null);
    }

    public AppDialog negativeButton(@StringRes int text, Runnable action) {
        dialog.negativeButton(text, null, click(action));
        return this;
    }

    @SuppressWarnings("deprecation")
    public AppDialog neutralButton(@StringRes int text, Runnable action) {
        dialog.neutralButton(text, null, click(action));
        return this;
    }

    public AppDialog cancelable(boolean cancelable) {
        dialog.cancelable(cancelable);
        return this;
    }

    public MaterialDialog show() {
        return show(dialog);
    }

    private static MaterialDialog show(MaterialDialog dialog) {
        dialog.show();
        FontUtils.setRobotoFont(dialog.getWindowContext(), dialog.getView());
        return dialog;
    }

    private static Function1<MaterialDialog, Unit> click(Runnable action) {
        if (action == null) {
            return null;
        }
        return clickedDialog -> {
            action.run();
            return Unit.INSTANCE;
        };
    }
}
