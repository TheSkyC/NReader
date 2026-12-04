// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.theskyc.nreader.settings.Global;

import java.io.File;
import java.io.IOException;

final class ArchiveImageValidator {
    private ArchiveImageValidator() { }

    static void validate(File file) throws IOException {
        if (file == null || !file.isFile() || file.length() <= 0) throw new IOException("Archive page is invalid");
        String name = file.getName().toLowerCase(java.util.Locale.US);
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) {
            if (Global.isJPEGCorrupted(file.getAbsolutePath())) throw new IOException("Archive page is invalid");
            return;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0) throw new IOException("Archive page is invalid");
        options.inJustDecodeBounds = false;
        options.inSampleSize = 256;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
        if (bitmap == null) throw new IOException("Archive page is invalid");
        bitmap.recycle();
    }
}
