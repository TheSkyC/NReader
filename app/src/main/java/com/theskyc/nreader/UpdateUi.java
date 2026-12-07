package com.theskyc.nreader;

import androidx.annotation.StringRes;

final class UpdateUi {
    private UpdateUi() {}

    @StringRes
    static int errorMessage(String errorCode) {
        if ("metadata".equals(errorCode) || "background_metadata".equals(errorCode)) {
            return R.string.update_error_metadata;
        }
        if ("download".equals(errorCode) || "interrupted_download".equals(errorCode)) {
            return R.string.update_error_download;
        }
        if ("missing_file".equals(errorCode)) return R.string.update_error_missing_file;
        if ("install_validation".equals(errorCode)) return R.string.update_error_install_validation;
        return R.string.update_error_retry_hint;
    }
}
