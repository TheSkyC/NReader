// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.CancellationSignal;

import androidx.annotation.NonNull;

import com.theskyc.nreader.api.source.PageReference;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Validates and reconstructs downloaded JM page strips using bounded bitmap memory. */
final class JmPageImageProcessor {
    private static final long MAX_TRANSFORM_BYTES = 64L * 1024 * 1024;
    private static final int MAX_DIMENSION = 16_384;
    private static final Semaphore TRANSFORM_GATE = new Semaphore(1, true);

    private JmPageImageProcessor() { }

    static void process(@NonNull Path source, @NonNull Path destination,
                        @NonNull JmChapterAccessPlan plan, @NonNull PageReference page,
                        long maxBytes, @NonNull CancellationSignal cancellationSignal) throws IOException {
        if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
        ImageFormat format = imageFormat(source);
        int bands = format == ImageFormat.GIF ? 0
            : JmBandPlan.count(plan.scrambleId(), Long.parseLong(plan.manifest().unitKey().nativeId()), page.stableId());
        if (bands == 0) {
            publish(source, destination);
            return;
        }
        Path parent = destination.toAbsolutePath().getParent();
        if (parent == null) throw new IOException("JM image destination is invalid");
        Path output = Files.createTempFile(parent, "nreader-jm-decoded-", ".part");
        boolean acquired = false;
        Bitmap decoded = null;
        Bitmap restored = null;
        try {
            while (!TRANSFORM_GATE.tryAcquire(100, TimeUnit.MILLISECONDS)) {
                if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
            }
            acquired = true;
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(source.toString(), bounds);
            checkBounds(bounds.outWidth, bounds.outHeight);
            checkMemoryBudget(bounds.outWidth, bounds.outHeight);
            checkCancelled(cancellationSignal);

            BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
            decodeOptions.inPreferredConfig = Bitmap.Config.ARGB_8888;
            decodeOptions.inScaled = false;
            decodeOptions.inMutable = true;
            decoded = BitmapFactory.decodeFile(source.toString(), decodeOptions);
            if (decoded == null || decoded.getWidth() != bounds.outWidth || decoded.getHeight() != bounds.outHeight) {
                throw new IOException("JM image could not be decoded consistently");
            }
            restored = Bitmap.createBitmap(bounds.outWidth, bounds.outHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(restored);
            Paint paint = new Paint();
            paint.setFilterBitmap(false);
            paint.setAntiAlias(false);
            paint.setDither(false);
            for (JmBandPlan.Band band : JmBandPlan.rows(bounds.outHeight, bands)) {
                checkCancelled(cancellationSignal);
                canvas.drawBitmap(decoded,
                    new Rect(0, band.sourceStart, bounds.outWidth, band.sourceStart + band.height),
                    new Rect(0, band.destinationStart, bounds.outWidth, band.destinationStart + band.height),
                    paint);
            }
            try (java.io.OutputStream encoded = Files.newOutputStream(output)) {
                if (!restored.compress(format.compressFormat, 95, encoded)) {
                    throw new IOException("JM image could not be encoded");
                }
            }
            checkCancelled(cancellationSignal);
            long outputBytes = Files.size(output);
            if (outputBytes < 1 || outputBytes > maxBytes) throw new IOException("JM image output exceeds its size limit");
            publish(output, destination);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("JM image processing was interrupted", interrupted);
        } finally {
            if (restored != null) restored.recycle();
            if (decoded != null) decoded.recycle();
            if (acquired) TRANSFORM_GATE.release();
            Files.deleteIfExists(output);
        }
    }

    private static void checkBounds(int width, int height) throws IOException {
        if (width < 1 || height < 1 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw new IOException("JM image dimensions are invalid");
        }
    }

    private static void checkMemoryBudget(int width, int height) throws IOException {
        long pixels;
        long estimate;
        try {
            pixels = Math.multiplyExact((long) width, height);
            estimate = Math.addExact(Math.multiplyExact(pixels, 8L), Math.multiplyExact((long) width, 16L));
        } catch (ArithmeticException overflow) {
            throw new IOException("JM image exceeds its memory budget", overflow);
        }
        long heapLimit = Math.min(MAX_TRANSFORM_BYTES, Runtime.getRuntime().maxMemory() / 4);
        long headroom = Runtime.getRuntime().maxMemory()
            - (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory());
        if (estimate > heapLimit || estimate > headroom) throw new IOException("JM image exceeds its memory budget");
    }

    private static ImageFormat imageFormat(Path source) throws IOException {
        byte[] prefix = new byte[12];
        int length;
        try (InputStream input = Files.newInputStream(source)) {
            length = input.read(prefix);
        }
        if (length >= 6) {
            String signature = new String(prefix, 0, 6, StandardCharsets.US_ASCII);
            if ("GIF87a".equals(signature) || "GIF89a".equals(signature)) return ImageFormat.GIF;
        }
        if (length >= 8 && prefix[0] == (byte) 137 && prefix[1] == 80 && prefix[2] == 78 && prefix[3] == 71
            && prefix[4] == 13 && prefix[5] == 10 && prefix[6] == 26 && prefix[7] == 10) return ImageFormat.PNG;
        if (length >= 3 && prefix[0] == (byte) 255 && prefix[1] == (byte) 216 && prefix[2] == (byte) 255) {
            return ImageFormat.JPEG;
        }
        if (length >= 12 && "RIFF".equals(new String(prefix, 0, 4, StandardCharsets.US_ASCII))
            && "WEBP".equals(new String(prefix, 8, 4, StandardCharsets.US_ASCII))) return ImageFormat.WEBP;
        throw new IOException("JM image response is invalid");
    }

    private static void checkCancelled(CancellationSignal cancellationSignal) throws IOException {
        if (cancellationSignal.isCanceled()) throw new IOException("JM request was cancelled");
    }

    private static void publish(Path source, Path destination) throws IOException {
        Files.move(source, destination);
    }

    private enum ImageFormat {
        GIF(null),
        JPEG(Bitmap.CompressFormat.JPEG),
        PNG(Bitmap.CompressFormat.PNG),
        WEBP(Bitmap.CompressFormat.WEBP);

        final Bitmap.CompressFormat compressFormat;

        ImageFormat(Bitmap.CompressFormat compressFormat) {
            this.compressFormat = compressFormat;
        }
    }
}
