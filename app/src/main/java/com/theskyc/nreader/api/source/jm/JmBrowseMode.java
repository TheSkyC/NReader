// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

/** Initial JM Explore sections backed by the source's public catalogue order values. */
public enum JmBrowseMode {
    LATEST("mr"),
    POPULAR("mv");

    final String order;

    JmBrowseMode(String order) {
        this.order = order;
    }
}
