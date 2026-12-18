package com.termux.app.terminal;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.termux.R;
import com.termux.app.TermuxActivity;
import com.termux.shared.termux.shell.command.runner.terminal.TermuxSession;
import com.termux.terminal.TerminalSession;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Horizontal session tabs displayed above the terminal viewport. */
public final class TerminalSessionBarAdapter extends RecyclerView.Adapter<TerminalSessionBarAdapter.TabHolder> {
    private static final Object CONTENT_CHANGED = new Object();
    private static final long SUMMARY_IDLE_DELAY_MS = 2000;

    private final TermuxActivity activity;
    private final TerminalSessionBarRecyclerView list;
    private final Handler summaryHandler = new Handler(Looper.getMainLooper());
    private final Map<TerminalSession, Runnable> summaryIdleCallbacks = new HashMap<>();
    private final Map<Object, Long> itemIds = new HashMap<>();
    private long nextItemId = 1;
    private List<TermuxSession> sessions = Collections.emptyList();
    private List<Tab> tabs = Collections.emptyList();
    private boolean disposed;

    public TerminalSessionBarAdapter(TermuxActivity activity) {
        this.activity = activity;
        setHasStableIds(true);
        list = activity.findViewById(R.id.terminal_session_list);
        list.setAdapter(this);
    }

    public void setSessions(List<TermuxSession> sessions) {
        this.sessions = sessions == null ? Collections.emptyList() : sessions;
        refreshSessions();
    }

    public void refreshSessions() {
        Set<TerminalSession> running = new HashSet<>();
        for (TermuxSession session : sessions) {
            TerminalSession terminal = session.getTerminalSession();
            if (terminal != null && terminal.isRunning()) running.add(terminal);
        }
        Iterator<Map.Entry<TerminalSession, Runnable>> iterator = summaryIdleCallbacks.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<TerminalSession, Runnable> entry = iterator.next();
            if (!running.contains(entry.getKey())) {
                summaryHandler.removeCallbacks(entry.getValue());
                iterator.remove();
            }
        }
        submitTabs();
        activity.updateSessionBarActions();
    }

    public int findSessionPosition(TerminalSession session) {
        if (session == null) return RecyclerView.NO_POSITION;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).session == session) return i;
        }
        return RecyclerView.NO_POSITION;
    }

    public void revealSession(TerminalSession session) {
        list.revealItem(() -> findSessionPosition(session));
    }

    /** Output and title changes pause only this session's title scrolling until it stays quiet. */
    public void onSessionActivity(TerminalSession session) {
        if (disposed || session == null || !session.isRunning()) return;
        Runnable idle = summaryIdleCallbacks.get(session);
        if (idle == null) {
            idle = () -> {
                summaryIdleCallbacks.remove(session);
                updateSummaryScrolling(session);
            };
            summaryIdleCallbacks.put(session, idle);
            updateSummaryScrolling(session);
        } else {
            summaryHandler.removeCallbacks(idle);
        }
        summaryHandler.postDelayed(idle, SUMMARY_IDLE_DELAY_MS);
    }

    public void dispose() {
        disposed = true;
        summaryHandler.removeCallbacksAndMessages(null);
        summaryIdleCallbacks.clear();
        list.cancelPendingReveal();
    }

    private void updateSummaryScrolling(TerminalSession session) {
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child.getTag() == session) {
                bindSummaryScrolling(child.findViewById(R.id.session_tab_title), session);
            }
        }
    }

    private void bindSummaryScrolling(TextView title, TerminalSession session) {
        if (disposed) return;
        boolean scroll = session != null && (!session.isRunning() || !summaryIdleCallbacks.containsKey(session));
        TextUtils.TruncateAt ellipsize = scroll ? TextUtils.TruncateAt.MARQUEE : TextUtils.TruncateAt.END;
        if (!scroll && title.isSelected()) title.setSelected(false);
        if (title.getEllipsize() != ellipsize) title.setEllipsize(ellipsize);
        if (scroll && !title.isSelected()) title.setSelected(true);
    }

    private List<Tab> snapshotTabs() {
        List<Tab> result = new ArrayList<>(sessions.size());
        Set<Object> retainedIds = new HashSet<>();
        TerminalSession currentSession = activity.getCurrentSession();
        for (int i = 0; i < sessions.size(); i++) {
            TermuxSession item = sessions.get(i);
            retainedIds.add(item);
            TerminalSession session = item.getTerminalSession();
            result.add(new Tab(itemId(item), session, i + 1,
                session == null ? null : session.mSessionName,
                session == null ? null : session.getTitle(),
                session != null && session == currentSession,
                session != null && session.isRunning()));
        }
        itemIds.keySet().retainAll(retainedIds);
        return result;
    }

    private long itemId(Object key) {
        Long id = itemIds.get(key);
        if (id == null) {
            id = nextItemId++;
            itemIds.put(key, id);
        }
        return id;
    }

    private void submitTabs() {
        List<Tab> previous = tabs;
        List<Tab> updated = snapshotTabs();
        DiffUtil.DiffResult changes = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return previous.size(); }
            @Override public int getNewListSize() { return updated.size(); }
            @Override public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).id == updated.get(newPosition).id;
            }
            @Override public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return previous.get(oldPosition).sameContent(updated.get(newPosition))
                    && (oldPosition + 1 < previous.size()) == (newPosition + 1 < updated.size());
            }
            @Override public Object getChangePayload(int oldPosition, int newPosition) {
                return CONTENT_CHANGED;
            }
        }, false);
        tabs = updated;
        changes.dispatchUpdatesTo(this);
    }

    @Override public int getItemCount() { return tabs.size(); }
    @Override public long getItemId(int position) { return tabs.get(position).id; }

    @NonNull
    @Override
    public TabHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new TabHolder(activity.getLayoutInflater().inflate(
            R.layout.item_terminal_session_tab, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull TabHolder holder, int position) {
        Tab tab = tabs.get(position);
        if (holder.boundId != tab.id) holder.itemView.cancelPendingInputEvents();
        holder.boundId = tab.id;
        holder.itemView.setTag(tab.session);
        holder.itemView.setActivated(tab.current);
        holder.title.setActivated(tab.current);
        holder.number.setText(String.valueOf(tab.number));
        holder.number.setContentDescription(activity.getString(R.string.session_number_description, tab.number));

        String label = !TextUtils.isEmpty(tab.name) ? tab.name : tab.title;
        if (!TextUtils.equals(holder.title.getText(), label)) holder.title.setText(label);
        holder.title.setVisibility(TextUtils.isEmpty(label) ? View.GONE : View.VISIBLE);
        bindSummaryScrolling(holder.title, tab.session);

        holder.itemView.setStateDescription(tab.session == null ? null : activity.getString(
            !tab.running ? R.string.session_status_finished
                : tab.current ? R.string.session_status_current : R.string.session_status_running));
    }

    @Override
    public void onViewRecycled(@NonNull TabHolder holder) {
        holder.boundId = RecyclerView.NO_ID;
        holder.itemView.cancelPendingInputEvents();
        holder.itemView.setTag(null);
        holder.title.setActivated(false);
        holder.title.setSelected(false);
        super.onViewRecycled(holder);
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
        dispose();
        super.onDetachedFromRecyclerView(recyclerView);
    }

    private Tab clickedTab(TabHolder holder) {
        int position = holder.getAdapterPosition();
        if (disposed || position == RecyclerView.NO_POSITION || position >= tabs.size()) return null;
        Tab tab = tabs.get(position);
        // A removal can arrive between ACTION_DOWN and the next layout pass.
        return tab.id == holder.boundId ? tab : null;
    }

    private void openTab(TabHolder holder) {
        Tab tab = clickedTab(holder);
        if (tab == null || tab.session == null) return;
        activity.getTermuxTerminalSessionClient().setCurrentSession(tab.session);
    }

    private boolean showMenu(TabHolder holder) {
        Tab tab = clickedTab(holder);
        if (tab == null || tab.session == null) return false;
        PopupMenu menu = new PopupMenu(activity, holder.itemView);
        menu.inflate(R.menu.menu_session);
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_rename_session) {
                activity.getTermuxTerminalSessionClient().renameSession(tab.session);
                return true;
            } else if (item.getItemId() == R.id.action_close_session) {
                activity.showCloseSessionDialog(tab.session);
                return true;
            }
            return false;
        });
        menu.show();
        return true;
    }

    public final class TabHolder extends RecyclerView.ViewHolder {
        final TextView number;
        final TextView title;
        long boundId = RecyclerView.NO_ID;

        TabHolder(View view) {
            super(view);
            number = view.findViewById(R.id.session_tab_number);
            title = view.findViewById(R.id.session_tab_title);
            view.setOnClickListener(ignored -> openTab(this));
            view.setOnLongClickListener(ignored -> showMenu(this));
        }
    }

    /** Capture mutable session labels before diffing, so output changes remain detectable. */
    private static final class Tab {
        final long id;
        final TerminalSession session;
        final int number;
        final String name;
        final String title;
        final boolean current;
        final boolean running;

        Tab(long id, TerminalSession session, int number, String name, String title,
            boolean current, boolean running) {
            this.id = id;
            this.session = session;
            this.number = number;
            this.name = name;
            this.title = title;
            this.current = current;
            this.running = running;
        }

        boolean sameContent(Tab other) {
            return number == other.number && current == other.current && running == other.running
                && TextUtils.equals(name, other.name) && TextUtils.equals(title, other.title);
        }
    }
}
