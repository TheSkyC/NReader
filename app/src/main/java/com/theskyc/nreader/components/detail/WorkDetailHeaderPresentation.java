// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.components.detail;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Source-neutral data and host commands for the shared work-detail header. */
public final class WorkDetailHeaderPresentation {
    @NonNull private final CharSequence title;
    @Nullable private final CharSequence facts;
    @Nullable private final Action primaryAction;
    @Nullable private final Action secondaryAction;
    private final boolean primaryLoading;

    public WorkDetailHeaderPresentation(@NonNull CharSequence title, @Nullable CharSequence facts,
                                        @Nullable Action primaryAction,
                                        @Nullable Action secondaryAction,
                                        boolean primaryLoading) {
        this.title = title;
        this.facts = facts;
        this.primaryAction = primaryAction;
        this.secondaryAction = secondaryAction;
        this.primaryLoading = primaryLoading;
    }

    @NonNull public CharSequence title() {
        return title;
    }

    @Nullable public CharSequence facts() {
        return facts;
    }

    @Nullable public Action primaryAction() {
        return primaryAction;
    }

    @Nullable public Action secondaryAction() {
        return secondaryAction;
    }

    public boolean primaryLoading() {
        return primaryLoading;
    }

    public static final class Action {
        @NonNull private final CharSequence label;
        @Nullable private final CharSequence contentDescription;
        private final boolean enabled;
        @NonNull private final View.OnClickListener listener;

        public Action(@NonNull CharSequence label, @Nullable CharSequence contentDescription,
                      boolean enabled, @NonNull View.OnClickListener listener) {
            this.label = label;
            this.contentDescription = contentDescription;
            this.enabled = enabled;
            this.listener = listener;
        }

        @NonNull public CharSequence label() {
            return label;
        }

        @Nullable public CharSequence contentDescription() {
            return contentDescription;
        }

        public boolean enabled() {
            return enabled;
        }

        @NonNull public View.OnClickListener listener() {
            return listener;
        }
    }
}
