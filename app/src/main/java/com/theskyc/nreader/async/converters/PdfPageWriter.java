package com.theskyc.nreader.async.converters;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.tom_roush.pdfbox.cos.COSName;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.function.BooleanSupplier;
import java.util.zip.DeflaterOutputStream;

final class PdfPageWriter {
    private PdfPageWriter() {}

    static void append(PDDocument document, File file, BooleanSupplier stopped) throws IOException {
        CreatePdfOrZip.checkStopped(stopped);
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bitmap == null) throw new IOException("Unable to decode export page");
        try {
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            PDImageXObject image = image(document, width, height, false);
            writePixels(image, bitmap, false, stopped);
            if (bitmap.hasAlpha()) {
                PDImageXObject mask = image(document, width, height, true);
                writePixels(mask, bitmap, true, stopped);
                image.getCOSObject().setItem(COSName.SMASK, mask);
            }
            CreatePdfOrZip.checkStopped(stopped);
            PDPage page = new PDPage(new PDRectangle(width, height));
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(image, 0, 0, width, height);
            }
        } finally {
            bitmap.recycle();
        }
    }

    private static PDImageXObject image(PDDocument document, int width, int height, boolean alpha)
        throws IOException {
        PDImageXObject image = new PDImageXObject(document);
        image.setWidth(width);
        image.setHeight(height);
        image.setBitsPerComponent(8);
        image.setColorSpace(alpha ? PDDeviceGray.INSTANCE : PDDeviceRGB.INSTANCE);
        image.getCOSObject().setItem(COSName.FILTER, COSName.FLATE_DECODE);
        return image;
    }

    private static void writePixels(PDImageXObject image, Bitmap bitmap, boolean alpha,
                                    BooleanSupplier stopped) throws IOException {
        int width = bitmap.getWidth();
        int[] pixels = new int[width];
        byte[] row = new byte[width * (alpha ? 1 : 3)];
        try (OutputStream output = new DeflaterOutputStream(image.getCOSObject().createRawOutputStream())) {
            for (int y = 0; y < bitmap.getHeight(); y++) {
                CreatePdfOrZip.checkStopped(stopped);
                bitmap.getPixels(pixels, 0, width, 0, y, width, 1);
                int offset = 0;
                for (int pixel : pixels) {
                    if (alpha) {
                        row[offset++] = (byte) (pixel >>> 24);
                    } else {
                        row[offset++] = (byte) (pixel >>> 16);
                        row[offset++] = (byte) (pixel >>> 8);
                        row[offset++] = (byte) pixel;
                    }
                }
                output.write(row);
            }
        }
    }
}
