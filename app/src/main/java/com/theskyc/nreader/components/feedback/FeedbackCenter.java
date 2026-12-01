// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.theskyc.nreader.R;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackQueue.ScheduledMessage;
import com.theskyc.nreader.components.widgets.ResultsSearchView;
import com.theskyc.nreader.utility.LogUtility;

import java.lang.ref.WeakReference;

/** Coordinates foreground feedback with the currently resumed application screen. */
public final class FeedbackCenter {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final FeedbackQueue QUEUE = new FeedbackQueue(FeedbackQueue.DEFAULT_CAPACITY, FeedbackCenter::retire);
    private static final Runnable EXPIRE_PENDING = FeedbackCenter::schedulePendingExpiry;
    private static WeakReference<GeneralActivity> lastActivity = new WeakReference<>(null);
    private static GeneralActivity activeActivity;
    private static FeedbackHostView host;
    private static ViewGroup hostParent;
    private static FrameLayout reservedSlot;
    private static ScheduledMessage activeMessage;
    private static boolean background = true;

    private FeedbackCenter() {}

    public static void show(@NonNull Context context, @NonNull FeedbackMessage message) {
        while (context instanceof ContextWrapper && !(context instanceof GeneralActivity)) {
            context = ((ContextWrapper) context).getBaseContext();
        }
        if (context instanceof GeneralActivity) show((GeneralActivity) context, message);
        else retire(message);
    }

    public static void show(@NonNull GeneralActivity origin, @NonNull FeedbackMessage message) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> show(origin, message));
            return;
        }
        if (background || origin.isFinishing() || origin.isDestroyed()) {
            retire(message);
            return;
        }
        GeneralActivity previous = lastActivity.get();
        if (activeActivity != origin && previous != origin && !message.deliverAfterNavigation) {
            retire(message);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (activeMessage != null && hasSameKey(activeMessage.message, message)) {
            host.dismissSilently();
            if (activeMessage.message != message) retire(activeMessage.message);
            activeMessage = new ScheduledMessage(message, saturatedAdd(now, message.lifetimeMillis));
            showActiveMessage(activeMessage);
            return;
        }
        QUEUE.offer(message, now);
        drain();
        schedulePendingExpiry();
    }

    public static void attach(@NonNull GeneralActivity activity, boolean enabled) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> attach(activity, enabled));
            return;
        }
        background = false;
        // Handler delays use uptime; recheck elapsed-time deadlines after device sleep.
        schedulePendingExpiry();
        GeneralActivity previous = lastActivity.get();
        if (previous != null && previous != activity) QUEUE.removeNavigationBoundMessages();
        lastActivity = new WeakReference<>(activity);
        if (activeActivity == activity) return;
        detachActiveHost();
        if (!enabled || activity.isFinishing() || activity.isDestroyed()) return;
        FrameLayout content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        activeActivity = activity;
        reservedSlot = activity.findViewById(R.id.feedback_host_slot);
        hostParent = reservedSlot == null ? content : reservedSlot;
        host = new FeedbackHostView(activity, reservedSlot != null, () -> finishExit(activity));
        hostParent.addView(host, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        refreshSearchAccessibility(activity, false);
        drain();
    }

    public static void cancel(@NonNull GeneralActivity origin, @NonNull String key) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> cancel(origin, key));
            return;
        }
        if (activeActivity != origin && lastActivity.get() != origin) return;
        QUEUE.removeByKey(key);
        if (activeActivity == origin && activeMessage != null
            && key.equals(activeMessage.message.deduplicationKey)) {
            host.dismissSilently();
            retire(activeMessage.message);
            activeMessage = null;
            drain();
        }
        schedulePendingExpiry();
    }

    public static void detach(@NonNull GeneralActivity activity) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> detach(activity));
            return;
        }
        if (activeActivity != activity) return;
        ScheduledMessage showing = activeMessage;
        if (showing != null && showing.message.deliverAfterNavigation) {
            long now = SystemClock.elapsedRealtime();
            activeMessage = null;
            QUEUE.offer(showing, now);
        }
        QUEUE.removeNavigationBoundMessages();
        detachActiveHost();
        schedulePendingExpiry();
    }

    public static void onProcessBackground() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(FeedbackCenter::onProcessBackground);
            return;
        }
        background = true;
        QUEUE.clear();
        detachActiveHost();
        schedulePendingExpiry();
    }

    private static void detachActiveHost() {
        if (activeActivity != null) refreshSearchAccessibility(activeActivity, true);
        if (activeMessage != null) retire(activeMessage.message);
        if (host != null) {
            host.dismissSilently();
            if (hostParent != null && host.getParent() == hostParent) hostParent.removeView(host);
        }
        if (reservedSlot != null) reservedSlot.setVisibility(View.GONE);
        host = null;
        hostParent = null;
        reservedSlot = null;
        activeActivity = null;
        activeMessage = null;
    }

    public static View accessibilityHostFor(@NonNull View view) {
        return activeActivity != null && view.getRootView() == activeActivity.getWindow().getDecorView()
            ? host : null;
    }

    private static void refreshSearchAccessibility(GeneralActivity activity, boolean clear) {
        int[] ids = {R.id.search_view, R.id.favorite_search_view};
        for (int id : ids) {
            View view = activity.findViewById(id);
            if (view instanceof ResultsSearchView) {
                ResultsSearchView search = (ResultsSearchView) view;
                if (clear) search.clearFeedbackAccessibility();
                else search.refreshFeedbackAccessibility();
            }
        }
    }

    private static void drain() {
        if (host == null || activeActivity == null || activeMessage != null) return;
        ScheduledMessage next = QUEUE.poll(SystemClock.elapsedRealtime());
        schedulePendingExpiry();
        if (next == null) {
            hideIdleSlot();
            return;
        }
        if (reservedSlot != null) reservedSlot.setVisibility(View.VISIBLE);
        activeMessage = next;
        showActiveMessage(next);
    }

    private static void showActiveMessage(ScheduledMessage scheduled) {
        host.show(scheduled, () -> invokeAction(scheduled), () -> onDismissed(scheduled));
    }

    private static void invokeAction(ScheduledMessage scheduled) {
        if (activeMessage != scheduled || activeActivity == null || scheduled.message.action == null) return;
        scheduled.message.beginAction();
        boolean succeeded = false;
        try {
            scheduled.message.action.invoke(activeActivity);
            succeeded = true;
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to perform feedback action", exception);
        } finally {
            dispatch(scheduled.message.endAction(succeeded));
        }
    }

    private static void onDismissed(ScheduledMessage scheduled) {
        if (activeMessage != scheduled) return;
        retire(scheduled.message);
        activeMessage = null;
        drain();
        hideIdleSlot();
    }

    private static void finishExit(GeneralActivity activity) {
        if (activeActivity == activity) hideIdleSlot();
    }

    private static void hideIdleSlot() {
        if (activeMessage == null && reservedSlot != null && host != null && !host.isExiting()) {
            reservedSlot.setVisibility(View.GONE);
        }
    }

    private static void retire(FeedbackMessage message) {
        dispatch(message.dismissWithoutAction());
    }

    private static void dispatch(Runnable callback) {
        if (callback == null) return;
        MAIN.post(() -> {
            try {
                callback.run();
            } catch (RuntimeException exception) {
                LogUtility.w("Unable to complete dismissed feedback", exception);
            }
        });
    }

    private static void schedulePendingExpiry() {
        MAIN.removeCallbacks(EXPIRE_PENDING);
        long now = SystemClock.elapsedRealtime();
        long expiry = QUEUE.nextExpiry(now);
        if (expiry != Long.MAX_VALUE) MAIN.postDelayed(EXPIRE_PENDING, Math.max(0, expiry - now));
    }

    private static boolean hasSameKey(FeedbackMessage first, FeedbackMessage second) {
        return first.deduplicationKey != null
            && first.deduplicationKey.equals(second.deduplicationKey);
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0 && left > Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return left + right;
    }
}
