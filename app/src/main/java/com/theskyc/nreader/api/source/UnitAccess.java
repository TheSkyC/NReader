// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source;

/** Provider-reported access state for a remote reading unit. */
public enum UnitAccess {
    UNKNOWN,
    AVAILABLE,
    SIGN_IN_REQUIRED,
    RESTRICTED,
    UNAVAILABLE
}
