package com.Sonic853.OpenGit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.platform.view.inspector.WindowInspectorCompat;
import com.Sonic853.OpenGit.activities.CredentialActivity;
import com.Sonic853.OpenGit.activities.CredentialsActivity;
import com.Sonic853.OpenGit.adapters.CredentialListAdapter;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.Sonic853.OpenGit.database.ProjectsDataSource;
import com.Sonic853.OpenGit.utils.GpgKey;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import static org.junit.Assert.*;

public class CredentialManagementTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context app = instrumentation.getTargetContext();
    private static final int OK = com.afollestad.materialdialogs.R.id.md_button_positive;
    private static final int CANCEL = com.afollestad.materialdialogs.R.id.md_button_negative;

    @Test public void toolbarMenuAndEditModeAddressCredentialsById() throws Exception {
        try (ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            LocalCredential first = fixture(db), middle = fixture(db), last = fixture(db);
            CredentialsActivity manager = (CredentialsActivity) open(CredentialsActivity.class, 0);
            RecyclerView list = manager.findViewById(android.R.id.list);
            try {
                Instrumentation.ActivityMonitor add = instrumentation.addMonitor(CredentialActivity.class.getName(), null, false);
                try {
                    main(() -> {
                        assertTrue(manager.findViewById(R.id.credential_add_menu).isShown());
                        Toolbar toolbar = manager.findViewById(R.id.action_bar);
                        return toolbar.getMenu().findItem(R.id.credential_add_menu).getSubMenu()
                                .performIdentifierAction(R.id.add_credential, 0);
                    });
                    Activity editor = instrumentation.waitForMonitorWithTimeout(add, 10_000);
                    assertNotNull(editor);
                    assertEquals(app.getText(R.string.add_local_credential), editor.getTitle());
                    instrumentation.runOnMainSync(editor::finish);
                } finally {
                    instrumentation.removeMonitor(add);
                }
                instrumentation.waitForIdleSync();
                showRow(list, first.id);
                assertTrue(main(() -> {
                    TextView identity = row(list, first.id).findViewById(R.id.credential_identity);
                    return identity.isShown() && "Tester <tester@example.invalid>".contentEquals(identity.getText());
                }));
                main(() -> manager.findViewById(R.id.edit_credentials).performClick());
                showRow(list, first.id);
                assertTrue(main(() -> row(list, first.id).findViewById(R.id.credential_identity).isShown()));
                instrumentation.getUiAutomation().waitForIdle(300, 5_000);
                dragHandle(list, last.id, first.id);
                assertTrue(main(() -> indexOf(list, last.id) < indexOf(list, first.id)));
                List<LocalCredential> persisted = db.getCredentials();
                int end = persisted.size();
                assertEquals(last.id, persisted.get(end - 3).id);
                assertEquals(first.id, persisted.get(end - 2).id);
                assertEquals(middle.id, persisted.get(end - 1).id);
                clickControl(list, last.id, R.id.credential_label);
                main(() -> {
                    View dialog = windowWith(R.id.text_input);
                    EditText input = dialog.findViewById(R.id.text_input);
                    assertEquals(last.name, input.getText().toString());
                    input.setText("  renamed " + last.name + "  ");
                    return dialog.findViewById(OK).performClick();
                });
                LocalCredential renamed = db.getCredential(last.id);
                assertEquals("renamed " + last.name, renamed.name);
                assertEquals(last.gpgSigningKey.ciphertext, renamed.gpgSigningKey.ciphertext);
                checkDeleteSlide(list, first.id);
                for (int button : new int[]{CANCEL, OK}) {
                    clickControl(list, last.id, R.id.credential_minus);
                    showRow(list, first.id);
                    assertFalse(main(() -> row(list, first.id).findViewById(R.id.credential_delete).isEnabled()));
                    assertNotNull(db.getCredential(last.id));
                    clickControl(list, last.id, R.id.credential_delete);
                    main(() -> {
                        View dialog = windowWith(com.afollestad.materialdialogs.R.id.md_text_message);
                        TextView message = dialog.findViewById(com.afollestad.materialdialogs.R.id.md_text_message);
                        assertEquals(app.getString(R.string.delete_credential_confirm, renamed.name), message.getText().toString());
                        return dialog.findViewById(button).performClick();
                    });
                    assertEquals(button == CANCEL, db.getCredential(last.id) != null);
                }
                main(() -> manager.findViewById(R.id.edit_credentials).performClick());
                showRow(list, first.id);
                assertFalse(main(() -> row(list, first.id).findViewById(R.id.credential_drag).isShown()));
                assertTrue(main(() -> row(list, first.id).findViewById(R.id.credential_identity).isShown()));
            } finally {
                instrumentation.runOnMainSync(manager::finish);
                db.deleteCredential(first.id);
                db.deleteCredential(middle.id);
                db.deleteCredential(last.id);
            }
        }
    }

    @Test public void blankTapsRetractDeleteAndKeepEditing() throws Exception {
        try (ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            LocalCredential credential = new LocalCredential();
            credential.name = "A";
            credential.author = "B";
            credential.id = db.saveCredential(credential);
            CredentialsActivity manager = (CredentialsActivity) open(CredentialsActivity.class, 0);
            RecyclerView list = manager.findViewById(android.R.id.list);
            try {
                main(() -> {
                    // Keep real blank space below the row even if this device already has other credentials.
                    ((CredentialListAdapter) list.getAdapter()).replace(List.of(credential), 0);
                    return manager.findViewById(R.id.edit_credentials).performClick();
                });
                showRow(list, credential.id);
                View item = main(() -> row(list, credential.id));
                for (int target : new int[]{android.R.id.list, R.id.credential_label_area}) {
                    clickControl(list, credential.id, R.id.credential_minus);
                    waitForDeleteButton(item, true);
                    Rect blank = main(() -> {
                        if (target == android.R.id.list) {
                            Rect below = screenBounds(list);
                            below.top = screenBounds(item).bottom;
                            return below;
                        }
                        Rect area = screenBounds(item.findViewById(R.id.credential_label_area));
                        Rect text = screenBounds(item.findViewById(R.id.credential_label));
                        if (list.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) area.right = text.left;
                        else area.left = text.right;
                        return area;
                    });
                    assertFalse("Expected blank space for the tap", blank.isEmpty());
                    if (target == android.R.id.list) {
                        swipeVertically(blank.centerX(), blank.bottom - 2, blank.top + 2);
                        assertTrue(main(() -> row(list, credential.id).findViewById(R.id.credential_delete).isShown()));
                    }
                    tap(blank.centerX(), blank.centerY());
                    waitForDeleteButton(item, false);
                    assertTrue("Blank tap must leave the manager focused", main(manager::hasWindowFocus));
                }
                clickControl(list, credential.id, R.id.credential_minus);
                waitForDeleteButton(item, true);
                Rect name = main(() -> screenBounds(item.findViewById(R.id.credential_display_name)));
                tap(name.centerX(), name.centerY());
                main(() -> {
                    View rename = windowWith(R.id.text_input);
                    assertEquals(credential.name, ((EditText) rename.findViewById(R.id.text_input)).getText().toString());
                    return rename.findViewById(CANCEL).performClick();
                });
                assertEquals(credential.name, db.getCredential(credential.id).name);
            } finally {
                instrumentation.runOnMainSync(manager::finish);
                db.deleteCredential(credential.id);
            }
        }
    }

    @Test public void tappingVerificationErrorKeepsDialogAndInputAndStillValidates() throws Exception {
        try (ProjectsDataSource db = new ProjectsDataSource(app).open()) {
            LocalCredential key = fixture(db);
            Activity editor = open(CredentialActivity.class, key.id);
            try {
                main(() -> editor.findViewById(R.id.key_verify).performClick());
                View dialog = main(() -> windowWith(R.id.text_input));
                EditText input = dialog.findViewById(R.id.text_input);
                main(() -> {
                    input.requestFocus();
                    return app.getSystemService(InputMethodManager.class).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                });
                instrumentation.getUiAutomation().waitForIdle(300, 5_000);
                String invalid = "not a token";
                main(() -> {
                    input.setText(invalid);
                    input.setSelection(3);
                    return dialog.findViewById(OK).performClick();
                });
                instrumentation.getUiAutomation().waitForIdle(300, 5_000);
                int[] point = main(() -> {
                    assertEquals(app.getText(R.string.invalid_verification_token), input.getError());
                    TextView bubble = errorPopup(input);
                    assertTrue(bubble.isClickable());
                    assertNotNull(bubble.getBackground());
                    Rect visible = new Rect();
                    assertTrue(bubble.getLocalVisibleRect(visible));
                    int[] xy = new int[2];
                    bubble.getLocationOnScreen(xy);
                    visible.offset(xy[0], xy[1]);
                    Rect window = new Rect();
                    bubble.getWindowVisibleDisplayFrame(window);
                    assertTrue("Error must be visible above the keyboard", visible.intersect(window));
                    return new int[]{visible.centerX(), visible.centerY()};
                });
                tap(point[0], point[1]);
                main(() -> {
                    assertTrue(dialog.isShown());
                    assertNull(input.getError());
                    assertEquals(invalid, input.getText().toString());
                    assertEquals(3, input.getSelectionStart());
                    dialog.findViewById(OK).performClick();
                    assertNotNull(input.getError());
                    input.setText("corrected-token");
                    assertNull(input.getError());
                    return dialog.findViewById(CANCEL).performClick();
                });
            } finally {
                instrumentation.runOnMainSync(editor::finish);
                db.deleteCredential(key.id);
            }
        }
    }

    private LocalCredential fixture(ProjectsDataSource db) {
        LocalCredential c = new LocalCredential();
        c.name = "credential-ui-" + UUID.randomUUID();
        c.author = "Tester";
        c.email = "tester@example.invalid";
        c.signingMode = LocalCredential.SigningMode.GPG;
        c.gpgSigningKey = new GpgKey("signer.asc", "opaque-key-data");
        c.id = db.saveCredential(c);
        return c;
    }

    private Activity open(Class<? extends Activity> screen, long id) {
        Intent intent = new Intent(app, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (id != 0) intent.putExtra("id", id);
        return instrumentation.startActivitySync(intent);
    }

    private int indexOf(RecyclerView list, long id) {
        RecyclerView.Adapter<?> adapter = list.getAdapter();
        for (int i = 0; i < adapter.getItemCount(); i++) if (adapter.getItemId(i) == id) return i;
        throw new AssertionError("Missing credential " + id);
    }

    private View row(RecyclerView list, long id) {
        RecyclerView.ViewHolder holder = list.findViewHolderForItemId(id);
        assertNotNull("Visible row " + id, holder);
        return holder.itemView;
    }

    private void showRow(RecyclerView list, long id) throws Exception {
        CountDownLatch drawn = new CountDownLatch(1);
        main(() -> {
            OneShotPreDrawListener.add(list, drawn::countDown);
            ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(indexOf(list, id), 0);
            list.invalidate();
            return null;
        });
        assertTrue("List layout", drawn.await(5, TimeUnit.SECONDS));
    }

    private void clickControl(RecyclerView list, long id, int controlId) throws Exception {
        showRow(list, id);
        main(() -> {
            View control = row(list, id).findViewById(controlId);
            assertTrue(control.isShown());
            return control.performClick();
        });
    }

    private Rect screenBounds(View view) {
        int[] xy = new int[2];
        view.getLocationOnScreen(xy);
        return new Rect(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
    }

    private void tap(int x, int y) {
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
            instrumentation.sendPointerSync(event);
            event.recycle();
        }
    }

    private void waitForDeleteButton(View item, boolean open) throws Exception {
        View delete = item.findViewById(R.id.credential_delete);
        View minus = item.findViewById(R.id.credential_minus);
        View shown = open ? delete : minus, hidden = open ? minus : delete;
        long deadline = SystemClock.uptimeMillis() + 5_000;
        do {
            if (main(() -> delete.isEnabled() == open && shown.isShown() && !hidden.isShown()
                    && shown.getTranslationX() == 0 && shown.getAlpha() == 1f)) return;
            SystemClock.sleep(16);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("Delete button did not settle " + (open ? "open" : "closed") + main(() ->
                ": enabled=" + delete.isEnabled() + ", delete visible=" + delete.isShown() + ", minus visible=" + minus.isShown()));
    }

    private void checkDeleteSlide(RecyclerView list, long id) throws Exception {
        showRow(list, id);
        List<Integer> frames = new ArrayList<>();
        CountDownLatch shown = new CountDownLatch(1);
        View item = main(() -> row(list, id));
        View handle = item.findViewById(R.id.credential_drag);
        View delete = item.findViewById(R.id.credential_delete);
        ViewTreeObserver.OnDrawListener record = () -> {
            frames.add(handle.getLeft());
            if (delete.isShown() && delete.getAlpha() == 1f && delete.getTranslationX() == 0f
                    && handle.getLeft() != frames.get(0)) shown.countDown();
        };
        main(() -> {
            frames.add(handle.getLeft());
            item.getViewTreeObserver().addOnDrawListener(record);
            return item.findViewById(R.id.credential_minus).performClick();
        });
        try {
            assertTrue("Delete button reached its open position", shown.await(5, TimeUnit.SECONDS));
            main(() -> {
                int first = frames.get(0), last = handle.getLeft();
                if (Settings.Global.getFloat(app.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0) {
                    assertTrue("Handle should slide, not jump: " + frames, frames.stream().anyMatch(
                            x -> x > Math.min(first, last) && x < Math.max(first, last)));
                }
                return null;
            });
        } finally {
            instrumentation.runOnMainSync(() -> item.getViewTreeObserver().removeOnDrawListener(record));
        }
    }

    private void dragHandle(RecyclerView list, long fromId, long toId) throws Exception {
        int[] points = main(() -> {
            View handle = row(list, fromId).findViewById(R.id.credential_drag);
            int[] from = new int[2], to = new int[2];
            handle.getLocationOnScreen(from);
            row(list, toId).getLocationOnScreen(to);
            return new int[]{from[0] + handle.getWidth() / 2, from[1] + handle.getHeight() / 2, to[1] + 4};
        });
        swipeVertically(points[0], points[1], points[2]);
    }

    private void swipeVertically(int x, int fromY, int toY) throws Exception {
        long down = SystemClock.uptimeMillis();
        for (int step = 0; step <= 15; step++) {
            int action = step == 0 ? MotionEvent.ACTION_DOWN : step == 15 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            float y = fromY + (toY - fromY) * step / 15f;
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
            instrumentation.sendPointerSync(event);
            event.recycle();
            SystemClock.sleep(25);
        }
        instrumentation.getUiAutomation().waitForIdle(300, 5_000);
    }

    private View windowWith(int id) throws Exception {
        List<View> windows = WindowInspectorCompat.getGlobalWindowViews();
        for (int i = windows.size() - 1; i >= 0; i--) {
            View root = windows.get(i);
            View field = root.findViewById(id);
            if (field != null && field.isShown()) return root;
        }
        throw new AssertionError("Dialog not shown");
    }

    private TextView errorPopup(EditText input) throws Exception {
        for (View root : WindowInspectorCompat.getGlobalWindowViews()) {
            if (root == input.getRootView()) continue;
            ArrayList<View> matches = new ArrayList<>();
            root.findViewsWithText(matches, input.getError(), View.FIND_VIEWS_WITH_TEXT);
            for (View view : matches) {
                if (view instanceof TextView label && label.isShown() && input.getError().equals(label.getText())) return label;
            }
        }
        throw new AssertionError("Error message missing from popup window");
    }

    private <T> T main(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        instrumentation.runOnMainSync(task);
        T result = task.get();
        instrumentation.waitForIdleSync();
        return result;
    }
}
