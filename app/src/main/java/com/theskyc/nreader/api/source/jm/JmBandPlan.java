// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.api.source.jm;

import androidx.annotation.NonNull;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Calculates the JM strip count and source-to-display row ranges. */
final class JmBandPlan {
    private static final long FIRST_DYNAMIC_PHOTO_ID = 268_850L;
    private static final long SECOND_DYNAMIC_PHOTO_ID = 421_926L;

    private JmBandPlan() { }

    static int count(int scrambleId, long photoId, @NonNull String filename) {
        if (scrambleId < 0 || photoId < 0 || filename.isEmpty()) {
            throw new IllegalArgumentException("Invalid JM scramble inputs");
        }
        if (photoId < scrambleId) return 0;
        if (photoId < FIRST_DYNAMIC_PHOTO_ID) return 10;
        String digest = md5Hex(photoId + filenameWithoutExtension(filename));
        int modulus = photoId < SECOND_DYNAMIC_PHOTO_ID ? 10 : 8;
        return 2 * (digest.charAt(digest.length() - 1) % modulus) + 2;
    }

    @NonNull
    static List<Band> rows(int imageHeight, int bandCount) {
        if (imageHeight < 1 || bandCount < 1 || bandCount > 20) {
            throw new IllegalArgumentException("Invalid JM image dimensions or strip count");
        }
        int baseHeight = imageHeight / bandCount;
        int remainder = imageHeight % bandCount;
        List<Band> bands = new ArrayList<>(bandCount);
        for (int index = 0; index < bandCount; index++) {
            int height = baseHeight + (index == 0 ? remainder : 0);
            if (height == 0) continue;
            int sourceStart = imageHeight - baseHeight * (index + 1) - remainder;
            int destinationStart = baseHeight * index + (index == 0 ? 0 : remainder);
            bands.add(new Band(sourceStart, destinationStart, height));
        }
        return Collections.unmodifiableList(bands);
    }

    private static String filenameWithoutExtension(String filename) {
        int extension = filename.lastIndexOf('.');
        return extension > 0 ? filename.substring(0, extension) : filename;
    }

    private static String md5Hex(String input) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(input.getBytes(StandardCharsets.UTF_8));
            char[] hex = new char[digest.length * 2];
            char[] digits = "0123456789abcdef".toCharArray();
            for (int index = 0; index < digest.length; index++) {
                int value = digest[index] & 0xff;
                hex[index * 2] = digits[value >>> 4];
                hex[index * 2 + 1] = digits[value & 0x0f];
            }
            return new String(hex);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("MD5 is unavailable", impossible);
        }
    }

    static final class Band {
        final int sourceStart;
        final int destinationStart;
        final int height;

        Band(int sourceStart, int destinationStart, int height) {
            this.sourceStart = sourceStart;
            this.destinationStart = destinationStart;
            this.height = height;
        }
    }
}
