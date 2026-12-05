// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.components.activities.GeneralActivity;

/** Description of one foreground feedback event. Instances represent one delivery. */
public final class FeedbackMessage {
    public enum Category {
        NEUTRAL,
        SUCCESS,
        WARNING,
        ERROR
    }

    public enum Priority {
        ROUTINE,
        NORMAL,
        IMPORTANT
    }

    public interface Action {
        /** Uses the active host supplied at invocation; implementations must not capture an Activity or View. */
        void invoke(@NonNull GeneralActivity activity);
    }

    @NonNull public final String text;
    @NonNull public final Category category;
    @NonNull public final Priority priority;
    @Nullable public final String deduplicationKey;
    @Nullable public final String actionLabel;
    @Nullable public final Action action;
    public final long lifetimeMillis;
    public final boolean deliverAfterNavigation;
    public final boolean overlay;
    @Nullable private final Completion completion;

    public FeedbackMessage(@NonNull String text, @NonNull Category category,
                           @NonNull Priority priority, @Nullable String deduplicationKey,
                           long lifetimeMillis, boolean deliverAfterNavigation,
                           @Nullable String actionLabel, @Nullable Action action) {
        this(text, category, priority, deduplicationKey, lifetimeMillis, deliverAfterNavigation,
            actionLabel, action, null, false);
    }

    /** The dismissal callback must not capture an Activity or View. */
    public FeedbackMessage(@NonNull String text, @NonNull Category category,
                           @NonNull Priority priority, @Nullable String deduplicationKey,
                           long lifetimeMillis, boolean deliverAfterNavigation,
                           @Nullable String actionLabel, @Nullable Action action,
                           @Nullable Runnable onDismissWithoutAction) {
        this(text, category, priority, deduplicationKey, lifetimeMillis, deliverAfterNavigation,
            actionLabel, action, onDismissWithoutAction, false);
    }

    /** Creates feedback that floats over the current screen instead of using a reserved slot. */
    public FeedbackMessage(@NonNull String text, @NonNull Category category,
                           @NonNull Priority priority, @Nullable String deduplicationKey,
                           long lifetimeMillis, boolean deliverAfterNavigation,
                           @Nullable String actionLabel, @Nullable Action action,
                           boolean overlay) {
        this(text, category, priority, deduplicationKey, lifetimeMillis, deliverAfterNavigation,
            actionLabel, action, null, overlay);
    }

    private FeedbackMessage(@NonNull String text, @NonNull Category category,
                            @NonNull Priority priority, @Nullable String deduplicationKey,
                            long lifetimeMillis, boolean deliverAfterNavigation,
                            @Nullable String actionLabel, @Nullable Action action,
                            @Nullable Runnable onDismissWithoutAction, boolean overlay) {
        if (text.trim().isEmpty()) throw new IllegalArgumentException("Feedback text must not be empty");
        if (lifetimeMillis <= 0) throw new IllegalArgumentException("Feedback lifetime must be positive");
        if ((actionLabel == null) != (action == null)) {
            throw new IllegalArgumentException("Feedback action label and callback must be provided together");
        }
        if (actionLabel != null && actionLabel.trim().isEmpty()) {
            throw new IllegalArgumentException("Feedback action label must not be empty");
        }
        this.text = text;
        this.category = category;
        this.priority = priority;
        this.deduplicationKey = deduplicationKey == null || deduplicationKey.trim().isEmpty()
            ? null : deduplicationKey;
        this.lifetimeMillis = lifetimeMillis;
        this.deliverAfterNavigation = deliverAfterNavigation;
        this.actionLabel = actionLabel;
        this.action = action;
        this.completion = onDismissWithoutAction == null ? null : new Completion(onDismissWithoutAction);
        this.overlay = overlay;
    }

    public boolean isActionable() {
        return action != null;
    }

    void beginAction() {
        if (completion != null) completion.beginAction();
    }

    @Nullable Runnable endAction(boolean succeeded) {
        return completion == null ? null : completion.endAction(succeeded);
    }

    @Nullable Runnable dismissWithoutAction() {
        return completion == null ? null : completion.dismiss();
    }

    private static final class Completion {
        private final Runnable callback;
        private boolean invoking;
        private boolean dismissed;
        private boolean finished;

        Completion(Runnable callback) {
            this.callback = callback;
        }

        synchronized void beginAction() {
            if (!finished) invoking = true;
        }

        synchronized Runnable endAction(boolean succeeded) {
            if (finished) return null;
            invoking = false;
            if (succeeded) {
                finished = true;
                return null;
            }
            return dismissed ? dismiss() : null;
        }

        synchronized Runnable dismiss() {
            if (finished) return null;
            if (invoking) {
                dismissed = true;
                return null;
            }
            finished = true;
            return callback;
        }
    }
}
