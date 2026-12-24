// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.content.Context;
import android.provider.Settings;
import android.util.AtomicFile;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

final class RetryClockIdentity {
    private static final String FILE_NAME = "download-retry-clock-id";

    private RetryClockIdentity() {}

    @Nullable
    static synchronized Identity read(Context context) {
        int boot;
        try {
            boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT);
        } catch (Settings.SettingNotFoundException | RuntimeException exception) {
            return null;
        }
        if (boot < 0) return null;
        try {
            AtomicFile file = new AtomicFile(new File(context.getNoBackupFilesDir(), FILE_NAME));
            File backup = new File(file.getBaseFile().getPath() + ".bak");
            if (!file.getBaseFile().exists() && !backup.exists()) {
                FileOutputStream stream = null;
                try {
                    stream = file.startWrite();
                    stream.write(UUID.randomUUID().toString().getBytes(StandardCharsets.US_ASCII));
                    file.finishWrite(stream);
                } catch (IOException exception) {
                    if (stream != null) file.failWrite(stream);
                    return null;
                }
            }
            byte[] bytes = new byte[36];
            try (FileInputStream stream = file.openRead()) {
                int offset = 0;
                while (offset < bytes.length) {
                    int count = stream.read(bytes, offset, bytes.length - offset);
                    if (count < 0) return null;
                    offset += count;
                }
                if (stream.read() != -1) return null;
            }
            String installation = new String(bytes, StandardCharsets.US_ASCII);
            if (!UUID.fromString(installation).toString().equals(installation)) return null;
            return new Identity(boot, installation);
        } catch (IOException | IllegalArgumentException | SecurityException exception) {
            return null;
        }
    }

    static final class Identity {
        final int boot;
        final String installation;

        Identity(int boot, String installation) {
            this.boot = boot;
            this.installation = installation;
        }
    }
}
