package com.termux.app.terminal;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.function.IntSupplier;

/** Horizontal scrolling strip for active terminal session tabs above the terminal viewport. */
public final class TerminalSessionBarRecyclerView extends RecyclerView {
    private IntSupplier positionToReveal;
    private final Runnable revealAfterLayout = this::revealPendingItem;

    public TerminalSessionBarRecyclerView(Context context) {
        this(context, null);
    }

    public TerminalSessionBarRecyclerView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public TerminalSessionBarRecyclerView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false));
        setHasFixedSize(true);
        // Frequent terminal output must not animate or detach a tab being tapped.
        setItemAnimator(null);
        setNestedScrollingEnabled(false);
        setHorizontalScrollBarEnabled(false);
        int spacing = Math.round(4 * getResources().getDisplayMetrics().density);
        addItemDecoration(new ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                                       @NonNull RecyclerView parent, @NonNull State state) {
                int position = parent.getChildAdapterPosition(view);
                Adapter<?> adapter = parent.getAdapter();
                boolean hasNext = adapter != null && position >= 0 && position + 1 < adapter.getItemCount();
                if (!hasNext) {
                    outRect.set(0, 0, 0, 0);
                } else if (parent.getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
                    outRect.set(spacing, 0, 0, 0);
                } else {
                    outRect.set(0, 0, spacing, 0);
                }
            }
        });
    }

    /** Resolve the position after updates, so insertions cannot redirect a pending reveal. */
    public void revealItem(IntSupplier position) {
        positionToReveal = position;
        scheduleReveal();
    }

    public void cancelPendingReveal() {
        positionToReveal = null;
        removeCallbacks(revealAfterLayout);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        scheduleReveal();
    }

    @Override
    public void onScrollStateChanged(int state) {
        super.onScrollStateChanged(state);
        if (state == SCROLL_STATE_DRAGGING) cancelPendingReveal();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelPendingReveal();
        super.onDetachedFromWindow();
    }

    private void scheduleReveal() {
        removeCallbacks(revealAfterLayout);
        if (positionToReveal != null) post(revealAfterLayout);
    }

    private void revealPendingItem() {
        if (positionToReveal == null || getVisibility() != VISIBLE || isLayoutRequested()
            || isComputingLayout() || getWidth() == 0) return;
        int position = positionToReveal.getAsInt();
        if (position < 0 || getAdapter() == null || position >= getAdapter().getItemCount()) {
            cancelPendingReveal();
            return;
        }
        LinearLayoutManager layout = (LinearLayoutManager) getLayoutManager();
        if (layout == null) return;
        View tab = layout.findViewByPosition(position);
        if (tab == null) {
            layout.scrollToPosition(position);
            return;
        }
        if (tab.isLayoutRequested() || tab.getWidth() == 0) return;

        int delta = 0;
        if (tab.getLeft() < getPaddingLeft()) {
            delta = tab.getLeft() - getPaddingLeft();
        } else if (tab.getRight() > getWidth() - getPaddingRight()) {
            delta = tab.getRight() - getWidth() + getPaddingRight();
        }
        cancelPendingReveal();
        if (delta != 0) scrollBy(delta, 0);
    }
}
