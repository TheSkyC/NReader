package com.theskyc.nreader.utility;

import okhttp3.ResponseBody;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class CSRFGetTest {
    @Test public void readsSmallResponse() throws Exception {
        assertEquals("csrf_token=fixture", CSRFGet.readTokenResponse(
            ResponseBody.create("csrf_token=fixture", null)));
    }

    @Test public void rejectsOversizedResponse() throws Exception {
        StringBuilder oversized = new StringBuilder(64 * 1024 + 1);
        for (int index = 0; index <= 64 * 1024; index++) oversized.append('x');
        try {
            CSRFGet.readTokenResponse(ResponseBody.create(oversized.toString(), null));
            fail("Expected oversized response rejection");
        } catch (java.io.IOException expected) {
            // Expected bounded response failure.
        }
    }
}
