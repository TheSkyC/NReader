// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.feedback;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.theskyc.nreader.components.activities.GeneralActivity;

/** Immutable description of one foreground feedback event. */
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

    public FeedbackMessage(@NonNull String text, @NonNull Category category,
                           @NonNull Priority priority, @Nullable String deduplicationKey,
                           long lifetimeMillis, boolean deliverAfterNavigation,
                           @Nullable String actionLabel, @Nullable Action action) {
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
    }

    public boolean isActionable() {
        return action != null;
    }
}
