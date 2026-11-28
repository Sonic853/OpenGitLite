package com.Sonic853.OpenGit.adapters;

import android.annotation.SuppressLint;
import android.content.Context;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.LocalCredential;
import com.google.android.material.transition.platform.MaterialSharedAxis;
import java.util.ArrayList;
import java.util.List;

public final class CredentialListAdapter extends RecyclerView.Adapter<CredentialListAdapter.Row> {
    private static final Object DELETE_REVEAL = new Object();
    public interface Listener {
        void selectCredential(LocalCredential credential);
        void confirmDelete(LocalCredential credential);
        void saveMove(long id, long previousId);
    }

    private final Listener listener;
    private final List<LocalCredential> credentials = new ArrayList<>();
    private final ItemTouchHelper drag = new ItemTouchHelper(new DragCallback());
    private long defaultId, revealedId = RecyclerView.NO_ID;
    private boolean editing;

    public CredentialListAdapter(RecyclerView list, Listener listener) {
        this.listener = listener;
        setHasStableIds(true);
        drag.attachToRecyclerView(list);
    }

    public void replace(List<LocalCredential> rows, long defaultId) {
        this.defaultId = defaultId;
        revealedId = RecyclerView.NO_ID;
        credentials.clear();
        credentials.addAll(rows);
        notifyDataSetChanged();
    }

    public void setEditing(boolean editing) {
        if (this.editing == editing) return;
        this.editing = editing;
        revealedId = RecyclerView.NO_ID;
        notifyItemRangeChanged(0, getItemCount());
    }

    private int positionOf(long id) {
        for (int i = 0; i < credentials.size(); i++) if (getItemId(i) == id) return i;
        return RecyclerView.NO_POSITION;
    }

    private void reveal(long id) {
        int old = positionOf(revealedId);
        int next = positionOf(id);
        revealedId = id;
        if (old != RecyclerView.NO_POSITION) notifyItemChanged(old, DELETE_REVEAL);
        if (next != RecyclerView.NO_POSITION) notifyItemChanged(next, DELETE_REVEAL);
    }

    public boolean closeDelete() {
        if (revealedId == RecyclerView.NO_ID) return false;
        reveal(RecyclerView.NO_ID);
        return true;
    }

    @Override public int getItemCount() { return credentials.size(); }
    @Override public long getItemId(int position) { return credentials.get(position).id; }

    @Override public Row onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.row_credential, parent, false);
        return new Row(view);
    }

    @Override public void onBindViewHolder(Row row, int position) {
        LocalCredential c = credentials.get(position);
        row.credential = c;
        Context context = row.itemView.getContext();
        row.name.setText(c.id == defaultId ? context.getString(R.string.marked_default, c.name) : c.name);
        String identity = c.author.isEmpty() ? c.email : c.email.isEmpty() ? c.author
                : context.getString(R.string.gpg_user_id_format, c.author, c.email);
        row.identity.setText(identity);
        row.identity.setVisibility(identity.isEmpty() ? View.GONE : View.VISIBLE);
        TransitionManager.endTransitions((ViewGroup) row.itemView);
        row.showDelete(editing && c.id == revealedId);
        row.handle.setVisibility(editing ? View.VISIBLE : View.GONE);
        row.minus.setContentDescription(context.getString(R.string.show_credential_delete, c.name));
        row.handle.setContentDescription(context.getString(R.string.drag_credential, c.name));
    }

    @Override public void onBindViewHolder(Row row, int position, List<Object> payloads) {
        if (!payloads.contains(DELETE_REVEAL)) {
            onBindViewHolder(row, position);
            return;
        }
        boolean show = editing && getItemId(position) == revealedId;
        ViewGroup line = (ViewGroup) row.itemView;
        MaterialSharedAxis slide = new MaterialSharedAxis(MaterialSharedAxis.X, show);
        slide.addTarget(row.minus).addTarget(row.delete);
        TransitionSet transition = new TransitionSet()
                .addTransition(new ChangeBounds().addTarget(R.id.credential_label_area).addTarget(row.handle))
                .addTransition(slide)
                .setDuration(line.getResources().getInteger(android.R.integer.config_shortAnimTime));
        TransitionManager.beginDelayedTransition(line, transition);
        row.showDelete(show);
    }

    @Override public void onViewRecycled(Row row) {
        TransitionManager.endTransitions((ViewGroup) row.itemView);
        super.onViewRecycled(row);
    }

    final class Row extends RecyclerView.ViewHolder {
        final TextView name, identity;
        final View minus, handle, delete;
        LocalCredential credential;

        void showDelete(boolean show) {
            delete.setEnabled(show);
            minus.setVisibility(editing && !show ? View.VISIBLE : View.GONE);
            delete.setVisibility(show ? View.VISIBLE : View.GONE);
        }

        @SuppressLint("ClickableViewAccessibility") // Touch starts a drag; TalkBack exposes equivalent move actions.
        Row(View item) {
            super(item);
            name = item.findViewById(R.id.credential_display_name);
            identity = item.findViewById(R.id.credential_identity);
            minus = item.findViewById(R.id.credential_minus);
            handle = item.findViewById(R.id.credential_drag);
            delete = item.findViewById(R.id.credential_delete);
            item.setOnClickListener(v -> {
                if (!closeDelete()) listener.selectCredential(credential);
            });
            item.findViewById(R.id.credential_label).setOnClickListener(v -> {
                closeDelete();
                listener.selectCredential(credential);
            });
            minus.setOnClickListener(v -> reveal(credential.id));
            delete.setOnClickListener(v -> {
                closeDelete();
                listener.confirmDelete(credential);
            });
            handle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && editing && getItemCount() > 1) {
                    closeDelete();
                    drag.startDrag(this);
                }
                return true;
            });
            ViewCompat.addAccessibilityAction(handle, item.getResources().getText(R.string.move_up),
                    (v, args) -> moveOne(this, -1));
            ViewCompat.addAccessibilityAction(handle, item.getResources().getText(R.string.move_down),
                    (v, args) -> moveOne(this, 1));
        }
    }

    private boolean moveOne(Row row, int offset) {
        int from = row.getBindingAdapterPosition();
        int to = from + offset;
        if (!editing || from == RecyclerView.NO_POSITION || to < 0 || to >= getItemCount()) return false;
        closeDelete();
        move(from, to);
        savePosition(to);
        return true;
    }

    private void move(int from, int to) {
        credentials.add(to, credentials.remove(from));
        notifyItemMoved(from, to);
    }

    private void savePosition(int position) {
        listener.saveMove(getItemId(position), position == 0 ? 0 : getItemId(position - 1));
    }

    private final class DragCallback extends ItemTouchHelper.SimpleCallback {
        private int start = RecyclerView.NO_POSITION;
        private long draggedId = RecyclerView.NO_ID;

        DragCallback() { super(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0); }
        @Override public boolean isLongPressDragEnabled() { return false; }
        @Override public void onSwiped(RecyclerView.ViewHolder row, int direction) {}

        @Override public boolean onMove(RecyclerView list, RecyclerView.ViewHolder source, RecyclerView.ViewHolder target) {
            int from = source.getBindingAdapterPosition(), to = target.getBindingAdapterPosition();
            if (!editing || from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
            move(from, to);
            return true;
        }

        @Override public void onSelectedChanged(RecyclerView.ViewHolder row, int state) {
            super.onSelectedChanged(row, state);
            if (state == ItemTouchHelper.ACTION_STATE_DRAG) {
                start = row.getBindingAdapterPosition();
                draggedId = row.getItemId();
            } else if (state == ItemTouchHelper.ACTION_STATE_IDLE && draggedId != RecyclerView.NO_ID) {
                int end = positionOf(draggedId);
                draggedId = RecyclerView.NO_ID;
                if (end != RecyclerView.NO_POSITION && end != start) savePosition(end);
            }
        }
    }
}
