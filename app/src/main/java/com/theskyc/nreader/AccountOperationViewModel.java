package com.theskyc.nreader;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.theskyc.nreader.settings.AccountRuntime;

public final class AccountOperationViewModel extends ViewModel {
    static final class State {
        final boolean busy;
        final int error;
        private boolean successPending;

        State(boolean busy, int error, boolean successPending) {
            this.busy = busy;
            this.error = error;
            this.successPending = successPending;
        }

        boolean consumeSuccess() {
            boolean pending = successPending;
            successPending = false;
            return pending;
        }
    }

    private final MutableLiveData<State> state = new MutableLiveData<>();

    LiveData<State> state() { return state; }

    void run(AccountRuntime.Operation operation) {
        State current = state.getValue();
        if (current != null && current.busy) return;
        state.setValue(new State(true, 0, false));
        AccountRuntime.execute(operation, error -> state.setValue(new State(false,
            error == null ? 0 : AccountRuntime.errorMessage(error), error == null)));
    }
}
