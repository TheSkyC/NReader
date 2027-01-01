package com.theskyc.nreader.settings;

import java.io.IOException;

public final class AccountSessionException extends IOException {
    public enum Reason { EXPIRED, TEMPORARY, STALE }

    private final Reason reason;

    AccountSessionException(Reason reason) {
        super("Account session " + (reason == Reason.EXPIRED ? "expired"
            : reason == Reason.STALE ? "changed" : "could not be renewed"));
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
