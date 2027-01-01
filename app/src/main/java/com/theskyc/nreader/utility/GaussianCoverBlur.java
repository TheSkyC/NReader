package com.theskyc.nreader.utility;

import android.graphics.Bitmap;
import android.graphics.Color;

import androidx.annotation.NonNull;

import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

final class GaussianCoverBlur extends BitmapTransformation {
    private static final byte[] KEY = "com.theskyc.nreader.GaussianCoverBlur.v1".getBytes(StandardCharsets.UTF_8);
    private static final int RADIUS = 6;
    private static final int SIZE = 72;
    private static final double[] KERNEL = kernel();

    @Override
    protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap input, int outWidth, int outHeight) {
        float scale = Math.min(1f, (float) SIZE / Math.max(input.getWidth(), input.getHeight()));
        int width = Math.max(1, Math.round(input.getWidth() * scale));
        int height = Math.max(1, Math.round(input.getHeight() * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(input, width, height, true);
        int[] pixels = new int[width * height];
        int[] horizontal = new int[pixels.length];
        scaled.getPixels(pixels, 0, width, 0, 0, width, height);
        if (scaled != input) scaled.recycle();
        convolve(pixels, horizontal, width, height, true);
        convolve(horizontal, pixels, width, height, false);
        Bitmap output = pool.get(width, height, Bitmap.Config.ARGB_8888);
        output.setHasAlpha(false);
        output.setPixels(pixels, 0, width, 0, 0, width, height);
        return output;
    }

    private static void convolve(int[] input, int[] output, int width, int height, boolean horizontal) {
        int lines = horizontal ? height : width;
        int length = horizontal ? width : height;
        int lineStride = horizontal ? width : 1;
        int pixelStride = horizontal ? 1 : width;
        for (int line = 0; line < lines; line++) {
            int base = line * lineStride;
            for (int pixel = 0; pixel < length; pixel++) {
                double red = 0;
                double green = 0;
                double blue = 0;
                for (int offset = -RADIUS; offset <= RADIUS; offset++) {
                    int sample = Math.max(0, Math.min(length - 1, pixel + offset));
                    int color = input[base + sample * pixelStride];
                    double weight = KERNEL[offset + RADIUS];
                    red += Color.red(color) * weight;
                    green += Color.green(color) * weight;
                    blue += Color.blue(color) * weight;
                }
                output[base + pixel * pixelStride] = Color.rgb((int) Math.round(red),
                    (int) Math.round(green), (int) Math.round(blue));
            }
        }
    }

    private static double[] kernel() {
        double[] weights = new double[RADIUS * 2 + 1];
        double total = 0;
        for (int offset = -RADIUS; offset <= RADIUS; offset++) {
            double weight = Math.exp(-(offset * offset) / 18d);
            weights[offset + RADIUS] = weight;
            total += weight;
        }
        for (int index = 0; index < weights.length; index++) weights[index] /= total;
        return weights;
    }

    @Override public boolean equals(Object other) { return other instanceof GaussianCoverBlur; }
    @Override public int hashCode() { return GaussianCoverBlur.class.hashCode(); }
    @Override public void updateDiskCacheKey(@NonNull MessageDigest digest) { digest.update(KEY); }
}
