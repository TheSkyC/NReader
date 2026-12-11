// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.files;

import android.graphics.BitmapFactory;

import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class DownloadIntegrity {
    private DownloadIntegrity() {}

    public static Result inspect(File directory) {
        List<Integer> missing = new ArrayList<>();
        List<Integer> damaged = new ArrayList<>();
        if (directory == null || !directory.isDirectory() || !directory.canRead())
            return new Result(LocalDownloadState.UNVERIFIED, missing, damaged, 0);
        int expected = LocalDownloadState.expectedPages(directory);
        if (expected <= 0) return new Result(LocalDownloadState.UNVERIFIED, missing, damaged, 0);
        GalleryFolder folder;
        try {
            folder = new GalleryFolder(directory);
        } catch (RuntimeException exception) {
            return new Result(LocalDownloadState.UNVERIFIED, missing, damaged, expected);
        }
        for (int page = 1; page <= expected; page++) {
            if (Thread.currentThread().isInterrupted())
                return new Result(LocalDownloadState.UNVERIFIED, new ArrayList<>(), new ArrayList<>(), expected);
            File file = folder.getPage(page);
            if (file == null) { missing.add(page); continue; }
            if (!isReadablePage(file)) damaged.add(page);
        }
        LocalDownloadState state = missing.isEmpty() && damaged.isEmpty()
            ? LocalDownloadState.COMPLETE : damaged.isEmpty() ? LocalDownloadState.PARTIAL : LocalDownloadState.DAMAGED;
        return new Result(state, missing, damaged, expected);
    }

    @androidx.annotation.WorkerThread
    public static boolean isReadablePage(File file) {
        return dimensions(file) != null;
    }

    @androidx.annotation.WorkerThread
    public static boolean isVerifiedPage(File file) {
        BitmapFactory.Options bounds = dimensions(file);
        if (bounds == null) return false;
        long decodedPixels = (long) bounds.outWidth * bounds.outHeight;
        int sampleSize = 1;
        while (decodedPixels / ((long) sampleSize * sampleSize) > 4_000_000L
            && sampleSize < (1 << 30)) {
            sampleSize *= 2;
        }
        BitmapFactory.Options verification = new BitmapFactory.Options();
        verification.inSampleSize = sampleSize;
        android.graphics.Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), verification);
        if (decoded == null) return false;
        decoded.recycle();
        return true;
    }

    @Nullable
    private static BitmapFactory.Options dimensions(File file) {
        if (file == null || !file.isFile() || !file.canRead() || file.length() == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        return bounds.outWidth > 0 && bounds.outHeight > 0 ? bounds : null;
    }

    public static final class Result {
        public final LocalDownloadState state;
        public final List<Integer> missing;
        public final List<Integer> damaged;
        public final int expectedPages;

        Result(LocalDownloadState state, List<Integer> missing, List<Integer> damaged, int expectedPages) {
            this.state = state;
            this.missing = missing;
            this.damaged = damaged;
            this.expectedPages = expectedPages;
        }

        public boolean needsRepair() { return !missing.isEmpty() || !damaged.isEmpty(); }
    }
}
