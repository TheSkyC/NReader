// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

enum JmApiEndpoint {
    SETTING("setting", false),
    LOGIN("login", false),
    CATALOGUE("categories/filter", false),
    SEARCH("search", false),
    ALBUM("album", false),
    CHAPTER("chapter", false),
    TEMPLATE("chapter_view_template", true);

    final String path;
    final boolean templateToken;

    JmApiEndpoint(String path, boolean templateToken) {
        this.path = path;
        this.templateToken = templateToken;
    }
}
