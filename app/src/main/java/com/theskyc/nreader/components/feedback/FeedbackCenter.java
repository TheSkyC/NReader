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
import com.theskyc.nreader.utility.LogUtility;

import java.lang.ref.WeakReference;

/** Coordinates foreground feedback with the currently resumed application screen. */
public final class FeedbackCenter {
    private static final FeedbackQueue QUEUE = new FeedbackQueue();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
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
    }

    public static void show(@NonNull GeneralActivity origin, @NonNull FeedbackMessage message) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> show(origin, message));
            return;
        }
        if (background || origin.isFinishing() || origin.isDestroyed()) return;
        GeneralActivity previous = lastActivity.get();
        if (activeActivity != origin && previous != origin && !message.deliverAfterNavigation) return;
        long now = SystemClock.elapsedRealtime();
        if (activeMessage != null && hasSameKey(activeMessage.message, message)) {
            host.dismissSilently();
            activeMessage = new ScheduledMessage(message, saturatedAdd(now, message.lifetimeMillis));
            showActiveMessage(activeMessage);
            return;
        }
        QUEUE.offer(message, now);
        drain();
    }

    public static void attach(@NonNull GeneralActivity activity, boolean enabled) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> attach(activity, enabled));
            return;
        }
        background = false;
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
        host = new FeedbackHostView(activity, reservedSlot != null);
        hostParent.addView(host, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
            activeMessage = null;
            drain();
        }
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
            long remaining = showing.remainingLifetime(now);
            if (remaining > 0) {
                FeedbackMessage message = showing.message;
                QUEUE.offer(new FeedbackMessage(message.text, message.category, message.priority,
                    message.deduplicationKey, remaining, true, message.actionLabel, message.action), now);
            }
        }
        QUEUE.removeNavigationBoundMessages();
        detachActiveHost();
    }

    public static void onProcessBackground() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(FeedbackCenter::onProcessBackground);
            return;
        }
        background = true;
        QUEUE.clear();
        detachActiveHost();
    }

    private static void detachActiveHost() {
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

    private static void drain() {
        if (host == null || activeActivity == null || activeMessage != null) return;
        ScheduledMessage next = QUEUE.poll(SystemClock.elapsedRealtime());
        if (next == null) {
            if (reservedSlot != null) reservedSlot.setVisibility(View.GONE);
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
        try {
            scheduled.message.action.invoke(activeActivity);
        } catch (RuntimeException exception) {
            LogUtility.w("Unable to perform feedback action", exception);
        }
    }

    private static void onDismissed(ScheduledMessage scheduled) {
        if (activeMessage != scheduled) return;
        activeMessage = null;
        drain();
        if (activeMessage == null && reservedSlot != null) reservedSlot.setVisibility(View.GONE);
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
