// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import android.os.CancellationSignal;

import com.theskyc.nreader.api.source.PageReference;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import okhttp3.HttpUrl;

interface JmApiAccess {
    default JmAccountSession login(String username, String password, CancellationSignal cancellationSignal)
        throws IOException {
        throw new IOException("JM login is unavailable for this API adapter");
    }

    JmApiResult get(JmApiEndpoint endpoint, Map<String, String> parameters,
                    CancellationSignal cancellationSignal) throws IOException;

    String template(Map<String, String> parameters, CancellationSignal cancellationSignal) throws IOException;

    long downloadPage(JmChapterAccessPlan plan, PageReference page, Path destination,
                      long maxBytes, CancellationSignal cancellationSignal) throws IOException;

    HttpUrl imageOrigin(CancellationSignal cancellationSignal) throws IOException;
}
