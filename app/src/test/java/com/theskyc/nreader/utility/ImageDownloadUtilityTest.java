// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.utility;

import android.app.Application;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Looper;
import android.view.LayoutInflater;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.bumptech.glide.Priority;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.BaseRequestOptions;
import com.bumptech.glide.signature.ObjectKey;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.network.NetworkUtil;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ImageDownloadUtilityTest {
    @Test
    public void imagePlaceholderHasClearanceAroundItsArtworkInBothThemes() {
        Application application = RuntimeEnvironment.getApplication();
        for (int mode : new int[]{Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES}) {
            Configuration configuration = new Configuration(application.getResources().getConfiguration());
            configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | mode;
            Drawable placeholder = Global.getImagePlaceholder(application.createConfigurationContext(configuration).getResources());
            assertNotNull(placeholder);
            int width = 515;
            int height = Math.round(width * (float) placeholder.getIntrinsicHeight() / placeholder.getIntrinsicWidth());
            Bitmap rendered = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            placeholder.setBounds(0, 0, width, height);
            placeholder.draw(new Canvas(rendered));
            Rect artwork = new Rect(width, height, 0, 0);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (Color.alpha(rendered.getPixel(x, y)) > 0) {
                        artwork.left = Math.min(artwork.left, x);
                        artwork.top = Math.min(artwork.top, y);
                        artwork.right = Math.max(artwork.right, x + 1);
                        artwork.bottom = Math.max(artwork.bottom, y + 1);
                    }
                }
            }
            assertFalse(artwork.isEmpty());
            assertTrue(artwork.left >= 12);
            assertTrue(artwork.top >= 12);
            assertTrue(width - artwork.right >= 12);
            assertTrue(height - artwork.bottom >= 12);
        }
    }

    @Test
    public void coverPlaceholderStaysCenteredAndBoundedDuringLoadingAndFailure() {
        Application application = RuntimeEnvironment.getApplication();
        float density = application.getResources().getDisplayMetrics().density;
        for (int widthDp : new int[]{104, 200}) {
            ImageView image = new ImageView(application);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            int width = Math.round(widthDp * density);
            int height = width * 3 / 2;
            image.layout(0, 0, width, height);
            Drawable placeholder = ImageDownloadUtility.placeholder(image);
            DrawableImageViewTarget target = new DrawableImageViewTarget(image);
            target.onLoadStarted(placeholder);
            assertCenteredPlaceholder(image, width, height, density);
            target.onLoadFailed(placeholder);
            assertCenteredPlaceholder(image, width, height, density);
            assertEquals(ImageView.ScaleType.CENTER_CROP, image.getScaleType());
        }
    }

    @Test
    public void missingAvatarReplacesThePreviousImageWithACenteredPerson() {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            ImageView avatar = new ImageView(activity);
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setImageDrawable(new ColorDrawable(Color.RED));
            avatar.layout(0, 0, 96, 96);
            ImageDownloadUtility.loadAvatarImage(activity, null, avatar);

            LayerDrawable placeholder = (LayerDrawable) avatar.getDrawable();
            Bitmap rendered = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            avatar.draw(new Canvas(rendered));
            Rect icon = placeholder.getDrawable(0).getBounds();
            assertEquals(48f, icon.exactCenterX(), 1f);
            assertEquals(48f, icon.exactCenterY(), 1f);
            assertEquals(Color.TRANSPARENT, rendered.getPixel(0, 0));
            assertEquals(ImageView.ScaleType.CENTER_CROP, avatar.getScaleType());
        }
    }

    @Test
    public void blackThemeCoverPlaceholdersRemainDistinctFromThePage() {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3_Black);
            controller.setup();
            for (int layout : new int[]{R.layout.entry_layout, R.layout.entry_layout_single}) {
                MaterialCardView cover = LayoutInflater.from(activity).inflate(layout, null)
                    .findViewById(R.id.gallery_cover);
                int surface = MaterialColors.getColor(cover, com.google.android.material.R.attr.colorSurface);
                int placeholder = cover.getCardBackgroundColor().getDefaultColor();
                assertNotEquals(surface, placeholder);
                assertEquals(MaterialColors.getColor(cover,
                    com.google.android.material.R.attr.colorSurfaceContainerHigh), placeholder);
            }
        }
    }

    private void assertCenteredPlaceholder(ImageView image, int width, int height, float density) {
        Bitmap rendered = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        image.draw(new Canvas(rendered));
        LayerDrawable placeholder = (LayerDrawable) image.getDrawable();
        Rect logo = placeholder.getDrawable(0).getBounds();
        assertEquals(72 * density, logo.width(), 1);
        assertEquals(width / 2f, logo.exactCenterX(), 1);
        assertEquals(height / 2f, logo.exactCenterY(), 1);
        assertEquals(logo.width(), logo.height());
        assertTrue(logo.left > 0 && logo.right < width);
        assertEquals(Color.TRANSPARENT, rendered.getPixel(width / 2, height / 4));
        assertEquals(Color.TRANSPARENT, rendered.getPixel(width / 2, height * 3 / 4));
        boolean visible = false;
        for (int y = logo.top; y < logo.bottom && !visible; y++) {
            for (int x = logo.left; x < logo.right; x++) {
                if (Color.alpha(rendered.getPixel(x, y)) > 0) {
                    visible = true;
                    break;
                }
            }
        }
        assertTrue(visible);
    }

    @Test
    public void loadedCoverStillFillsItsViewAfterPlaceholder() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            ImageView image = new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.layout(0, 0, 120, 180);
            Bitmap cover = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
            cover.eraseColor(Color.RED);
            File file = File.createTempFile("cover", ".png", activity.getCacheDir());
            try (FileOutputStream output = new FileOutputStream(file)) {
                assertTrue(cover.compress(Bitmap.CompressFormat.PNG, 100, output));
            }
            ImageDownloadUtility.loadImageOp(activity, image, file, 0);
            awaitTerminal(image);
            Bitmap rendered = Bitmap.createBitmap(120, 180, Bitmap.Config.ARGB_8888);
            image.draw(new Canvas(rendered));
            assertEquals(Color.RED, rendered.getPixel(0, 0));
            assertEquals(Color.RED, rendered.getPixel(119, 179));
            assertEquals(ImageView.ScaleType.CENTER_CROP, image.getScaleType());
        }
    }

    @Test
    public void readerPlaceholderKeepsItsOriginalAspectRatio() {
        ImageView image = new ImageView(RuntimeEnvironment.getApplication());
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Drawable placeholder = ImageDownloadUtility.placeholder(image);
        assertEquals(placeholder.getIntrinsicWidth(), placeholder.getIntrinsicHeight());
        assertFalse(placeholder instanceof LayerDrawable);
    }

    @Test
    public void pageLayoutsUseTheImagePlaceholderBeforeRequestsStart() {
        try (ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity = controller.get();
            activity.setTheme(R.style.AppTheme_Material3);
            controller.setup();
            for (int layout : new int[]{R.layout.image_void_full, R.layout.image_void_static}) {
                ImageView image = LayoutInflater.from(activity).inflate(layout, null).findViewById(R.id.image);
                Drawable placeholder = ImageDownloadUtility.placeholder(image);
                assertNotNull(image.getDrawable());
                assertEquals(placeholder.getIntrinsicWidth(), image.getDrawable().getIntrinsicWidth());
                assertEquals(placeholder.getIntrinsicHeight(), image.getDrawable().getIntrinsicHeight());
                assertEquals(image.getDrawable().getIntrinsicWidth(), image.getDrawable().getIntrinsicHeight());
            }
        }
    }

    @Test
    public void failedFirstPageDoesNotBlockLaterPages() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            Gallery gallery = imageGallery(activity);
            ImageView first = imageView(activity);
            ImageDownloadUtility.loadImageOp(activity, first, gallery, 0, 0, true);
            awaitTerminal(first);
            assertFalse(new DrawableImageViewTarget(first).getRequest().isComplete());
            ImageView second = imageView(activity);
            ImageDownloadUtility.loadImageOp(activity, second, gallery, 1, 0, true);
            awaitTerminal(second);
            assertTrue(new DrawableImageViewTarget(second).getRequest().isComplete());
            assertTrue(gallery.getGalleryData().getCheckedExt());
        }
    }

    @Test
    public void replacingFirstPageAndDestroyingActivityClearRequests() throws Exception {
        ActivityController<AppCompatActivity> controller = imageActivity();
        AppCompatActivity activity = controller.get();
        Gallery gallery = imageGallery(activity);
        ImageView image = new ImageView(activity);
        // No measured size: the first request waits for layout until it is replaced.
        ImageDownloadUtility.loadImageOp(activity, image, gallery, 0, 0, true);
        Request previous = new DrawableImageViewTarget(image).getRequest();
        image.layout(0, 0, 100, 100);
        ImageDownloadUtility.loadImageOp(activity, image, gallery, 1, 0, true);
        assertTrue(previous.isCleared());
        awaitTerminal(image);
        Request current = new DrawableImageViewTarget(image).getRequest();
        assertTrue(current.isComplete());
        controller.pause().stop().destroy();
        assertTrue(current.isCleared());
        assertNull(new DrawableImageViewTarget(image).getRequest());
    }

    private ActivityController<AppCompatActivity> imageActivity() {
        ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class);
        controller.get().setTheme(R.style.AppTheme_Material3);
        Global.initFromShared(controller.get());
            NetworkUtil.setType(NetworkUtil.ConnectionType.WIFI);
        return controller.setup();
    }

    @Test
    public void disablingNetworkImagesStillLoadsLocalFilesAndClearsPreviousBinding() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            ImageView image = imageView(activity);
            Gallery gallery = imageGallery(activity);
            ImageDownloadUtility.loadImageOp(activity, image, gallery, 1, 0, true);
            awaitTerminal(image);
            Request previous = new DrawableImageViewTarget(image).getRequest();
            ReflectionHelpers.setStaticField(Global.class, "usageMobile", Global.DataUsageType.NONE);
            ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.NONE);
            try {
                ImageDownloadUtility.loadImageOp(activity, image, gallery, 1, 0, true);
                assertTrue(previous.isCleared());
                awaitTerminal(image);
                assertTrue(new DrawableImageViewTarget(image).getRequest().isComplete());
            } finally {
                Global.initFromShared(activity);
            }
        }
    }

    @Test
    public void disabledNetworkUsesCacheOnlyForRemoteImages() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity();
             java.net.ServerSocket server = new java.net.ServerSocket(0)) {
            AppCompatActivity activity = controller.get();
            ImageView image = imageView(activity);
            ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.NONE);
            try {
                Uri url = Uri.parse("http://127.0.0.1:" + server.getLocalPort() + "/uncached.png");
                ImageDownloadUtility.loadImage(activity, url, image);
                Request request = new DrawableImageViewTarget(image).getRequest();
                BaseRequestOptions<?> options = ReflectionHelpers.getField(request, "requestOptions");
                assertTrue((boolean) ReflectionHelpers.getField(options, "onlyRetrieveFromCache"));
                awaitTerminal(image);
                assertFalse(request.isComplete());
                server.setSoTimeout(300);
                try {
                    server.accept().close();
                    fail("Cache-only image request reached the network");
                } catch (java.net.SocketTimeoutException expected) {
                    // No network request was made.
                }
            } finally {
                Global.initFromShared(activity);
            }
        }
    }

    @Test
    public void disabledNetworkRestoresPreviouslyLoadedRemoteCover() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            Uri uri = Uri.parse("https://cache-test.invalid/" + java.util.UUID.randomUUID() + ".png");
            Uri missing = Uri.parse("https://cache-test.invalid/" + java.util.UUID.randomUUID() + ".png");
            java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, png);
            byte[] bytes = png.toByteArray();
            AtomicInteger fetches = new AtomicInteger();
            Glide.get(activity).getRegistry().prepend(Uri.class, InputStream.class, new ModelLoaderFactory<Uri, InputStream>() {
                @Override public ModelLoader<Uri, InputStream> build(MultiModelLoaderFactory factory) {
                    return new ModelLoader<Uri, InputStream>() {
                        @Override public boolean handles(Uri model) { return uri.equals(model) || missing.equals(model); }
                        @Override public LoadData<InputStream> buildLoadData(Uri model, int width, int height,
                                                                            com.bumptech.glide.load.Options options) {
                            return new LoadData<>(new ObjectKey(model), new DataFetcher<InputStream>() {
                                @Override public void loadData(Priority priority, DataCallback<? super InputStream> callback) {
                                    fetches.incrementAndGet();
                                    callback.onDataReady(new java.io.ByteArrayInputStream(bytes));
                                }
                                @Override public void cleanup() {}
                                @Override public void cancel() {}
                                @Override public Class<InputStream> getDataClass() { return InputStream.class; }
                                @Override public DataSource getDataSource() { return DataSource.REMOTE; }
                            });
                        }
                    };
                }
                @Override public void teardown() {}
            });
            ImageView first = imageView(activity);
            try {
                ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
                ImageDownloadUtility.loadImage(activity, uri, first);
                awaitTerminal(first);
                assertTrue(new DrawableImageViewTarget(first).getRequest().isComplete());
                assertEquals(1, fetches.get());

                Glide.with(activity).clear(first);
                Glide.get(activity).clearMemory();
                ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.NONE);
                ImageView second = imageView(activity);
                ImageDownloadUtility.loadImage(activity, uri, second);
                awaitTerminal(second);
                assertTrue(new DrawableImageViewTarget(second).getRequest().isComplete());
                assertEquals("Cache-only load must not fetch the remote image again", 1, fetches.get());

                Glide.with(activity).clear(second);
                Glide.get(activity).clearMemory();
                ImageView detail = imageView(activity);
                Drawable previous = new android.graphics.drawable.ColorDrawable(Color.MAGENTA);
                detail.setImageDrawable(previous);
                ImageDownloadUtility.loadImagePreservingCurrent(activity, uri, detail);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (detail.getDrawable() == previous && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertNotSame("Detail cover should be restored from cache", previous, detail.getDrawable());
                assertEquals("Detail cover must not fetch the remote image again", 1, fetches.get());

                Request displayedRequest = ((com.bumptech.glide.request.target.CustomTarget<?>) detail.getTag()).getRequest();
                Drawable displayedCover = detail.getDrawable();
                ImageView replacementView = imageView(activity);
                ImageDownloadUtility.transferDetailCover(detail, replacementView);
                assertNull(detail.getTag());
                assertNull(detail.getDrawable());
                assertSame(displayedCover, replacementView.getDrawable());
                assertFalse(displayedRequest.isCleared());
                detail = replacementView;
                ImageDownloadUtility.loadImagePreservingCurrent(activity, missing, detail);
                Request missingRequest = ((com.bumptech.glide.request.target.CustomTarget<?>) detail.getTag()).getRequest();
                long missingDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (missingRequest.isRunning() && System.nanoTime() < missingDeadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(missingRequest.isRunning());
                assertFalse(missingRequest.isComplete());
                assertSame("A failed replacement must retain the old cover", displayedCover, detail.getDrawable());
                assertFalse(displayedRequest.isCleared());

                ImageDownloadUtility.loadImagePreservingCurrent(activity, uri, detail);
                Request replacement = ((com.bumptech.glide.request.target.CustomTarget<?>) detail.getTag()).getRequest();
                long replacementDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (replacement.isRunning() && System.nanoTime() < replacementDeadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertTrue(replacement.isComplete());
                assertTrue("The old request must be released after replacement", displayedRequest.isCleared());
                assertNotNull(detail.getDrawable());

                ImageView missed = imageView(activity);
                ImageDownloadUtility.loadImage(activity, missing, missed);
                awaitTerminal(missed);
                Request stalePolicyRequest = new DrawableImageViewTarget(missed).getRequest();
                assertFalse(stalePolicyRequest.isComplete());
                ReflectionHelpers.setStaticField(Global.class, "usageWifi", Global.DataUsageType.FULL);
                stalePolicyRequest.begin();
                awaitTerminal(missed);
                assertFalse("Restart retains the original cache-only policy", stalePolicyRequest.isComplete());
                assertEquals(1, fetches.get());
                ImageDownloadUtility.loadImage(activity, missing, missed);
                awaitTerminal(missed);
                assertTrue(new DrawableImageViewTarget(missed).getRequest().isComplete());
                assertEquals(2, fetches.get());
            } finally {
                Global.initFromShared(activity);
            }
        }
    }

    @Test
    public void replacingOrdinaryGlideCoverDoesNotRetainReleasedDrawable() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            ImageView image = imageView(activity);
            File local = File.createTempFile("ordinary-cover", ".png", activity.getCacheDir());
            try (FileOutputStream output = new FileOutputStream(local)) {
                Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output);
            }
            ImageDownloadUtility.loadImageOp(activity, image, local, 0);
            awaitTerminal(image);
            Request ordinary = new DrawableImageViewTarget(image).getRequest();
            assertTrue(ordinary.isComplete());
            Drawable released = image.getDrawable();

            ImageDownloadUtility.loadImagePreservingCurrent(activity, Uri.parse("https://cache-test.invalid/new.png"), image);

            assertTrue(ordinary.isCleared());
            assertNotSame("A cleared Glide resource must not remain visible", released, image.getDrawable());
        }
    }

    @Test
    public void replacingPendingDetailCoverClearsItsGlideRequest() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            ImageView image = imageView(activity);
            ImageDownloadUtility.loadImagePreservingCurrent(activity, Uri.parse("https://cache-test.invalid/old.png"), image);
            com.bumptech.glide.request.target.CustomTarget<?> previous =
                (com.bumptech.glide.request.target.CustomTarget<?>) image.getTag();
            Request request = previous.getRequest();
            assertNotNull(request);
            ImageDownloadUtility.loadImagePreservingCurrent(activity, Uri.parse("https://cache-test.invalid/new.png"), image);
            assertTrue("The superseded request must be cleared", request.isCleared());
            assertNotSame(previous, image.getTag());
        }
    }

    @Test
    public void localCoverInvalidatesPreviousRemoteCoverBinding() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            ImageView image = imageView(activity);
            ImageDownloadUtility.loadImagePreservingCurrent(activity, Uri.parse("https://cache-test.invalid/old.png"), image);
            assertNotNull(image.getTag());
            Request previous = ((com.bumptech.glide.request.target.CustomTarget<?>) image.getTag()).getRequest();
            File local = File.createTempFile("local-cover", ".png", activity.getCacheDir());
            try (FileOutputStream output = new FileOutputStream(local)) {
                Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output);
            }
            ImageDownloadUtility.loadImageOp(activity, image, local, 0);
            assertNull("An older remote cover must no longer own the view", image.getTag());
            assertTrue("The pending remote request must be cleared", previous.isCleared());
            awaitTerminal(image);
            assertTrue(new DrawableImageViewTarget(image).getRequest().isComplete());
        }
    }

    @Test
    public void resourceCoverInvalidatesRemoteBindingAndClearsGlideRequest() throws Exception {
        try (ActivityController<AppCompatActivity> controller = imageActivity()) {
            AppCompatActivity activity = controller.get();
            ImageView image = imageView(activity);
            ImageDownloadUtility.loadImagePreservingCurrent(activity, Uri.parse("https://cache-test.invalid/old.png"), image);
            assertNotNull(image.getTag());
            ImageDownloadUtility.loadImage(R.drawable.ic_image_placeholder, image);
            assertNull("An older remote cover must no longer own the view", image.getTag());

            ImageDownloadUtility.loadImage(activity, Uri.parse("https://cache-test.invalid/other.png"), image);
            Request previous = new DrawableImageViewTarget(image).getRequest();
            assertNotNull(previous);
            ImageDownloadUtility.loadImage(R.drawable.ic_image_placeholder, image);
            assertTrue("A previous Glide request must not replace the resource", previous.isCleared());
        }
    }

    private ImageView imageView(AppCompatActivity activity) {
        ImageView image = new ImageView(activity);
        image.layout(0, 0, 100, 100);
        return image;
    }

    private Gallery imageGallery(AppCompatActivity activity) throws Exception {
        File valid = File.createTempFile("reader-image", ".png", activity.getCacheDir());
        try (FileOutputStream output = new FileOutputStream(valid)) {
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, output);
        }
        Gallery gallery = new Gallery(null, "{\"id\":123,\"num_pages\":2,\"pages\":[{\"path\":\"missing.png\"},{\"path\":\"valid.png\"}]}", null, false);
        gallery.getGalleryData().getPage(0).setImagePath(Uri.fromFile(new File(activity.getCacheDir(), "missing-reader-page.png")));
        gallery.getGalleryData().getPage(1).setImagePath(Uri.fromFile(valid));
        return gallery;
    }

    private void awaitTerminal(ImageView image) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        Request request = new DrawableImageViewTarget(image).getRequest();
        assertNotNull(request);
        while (request.isRunning() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse("Image request did not finish", request.isRunning());
    }
}
