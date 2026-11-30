// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.utility;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.resource.bitmap.Rotate;
import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.bumptech.glide.request.transition.Transition;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.reader.ReaderImageRequestPolicy;
import com.theskyc.nreader.settings.Global;

import java.io.File;

public class ImageDownloadUtility {

    public static void preloadImage(Context context, Uri url) {
        if (Global.getDownloadPolicy() == Global.DataUsageType.NONE) return;
        RequestManager manager = GlideX.with(context);
        LogUtility.d("Requested url glide: " + url);
        if (manager != null) manager.load(url).preload();
    }

    public static void loadImageOp(Context context, ImageView view, File file, int angle) {
        cancelPendingDetailCover(view);
        RequestManager glide = GlideX.with(context);
        if (glide == null) return;
        Drawable logo = placeholder(view);
        glide.load(file).transform(new Rotate(angle)).error(logo).placeholder(logo).into(DebugImageMask.target(view));
        LogUtility.d("Requested file glide: " + file);
    }

    public static void loadImageOp(Context context, ImageView view, Gallery gallery, int page, int angle) {
        loadImageOp(context, view, gallery, page, angle, true);
    }

    public static void downloadPage(Activity activity, ImageView imageView, Gallery gallery, int page, boolean shouldFull) {
        shouldFull = gallery.getHighPage(page).toString().endsWith("gif") || shouldFull;
        loadImageOp(activity, imageView, gallery, page, 0, shouldFull);
    }

    public static void loadImageOp(Context context, ImageView imageView, Gallery gallery, int page, int angle, boolean shouldFull) {
        loadImageOp(context, imageView, gallery, getUrlForGallery(gallery, page, shouldFull), angle);
    }

    private static void loadImageOp(Context context, ImageView view, @Nullable Gallery gallery, Uri url, int angle) {
        loadImageOp(context, view, gallery, url, angle, 0);
    }

    private static void loadImageOp(Context context, ImageView view, @Nullable Gallery gallery, Uri url, int angle,
                                    int placeholderWidthDp) {
        if (context instanceof Activity && (((Activity) context).isDestroyed() || ((Activity) context).isFinishing())) {
            loadLogo(view, placeholderWidthDp);
            return;
        }
        RequestManager glide = GlideX.with(context);
        if (glide == null) {
            loadLogo(view, placeholderWidthDp);
            return;
        }
        cancelPendingDetailCover(view);
        // Clear the previous binding even when network loading has been disabled.
        glide.clear(view);
        loadLogo(view, placeholderWidthDp);
        Drawable logo = placeholder(view, placeholderWidthDp);
        RequestBuilder<Drawable> request = glide.load(url);
        if (ReaderImageRequestPolicy.onlyUseCache(url, Global.getDownloadPolicy()))
            request = request.onlyRetrieveFromCache(true);
        if (angle != 0) request = request.transform(new Rotate(angle));
        request.error(logo).placeholder(logo).addListener(new RequestListener<>() {
            @Override
            public boolean onLoadFailed(@Nullable GlideException exception, Object model, @NonNull Target<Drawable> target, boolean firstResource) {
                return false;
            }

            @Override
            public boolean onResourceReady(@NonNull Drawable resource, @NonNull Object model, Target<Drawable> target, @NonNull DataSource source, boolean firstResource) {
                if (gallery != null) gallery.getGalleryData().setCheckedExt();
                return false;
            }
        }).into(DebugImageMask.target(view));
    }

    /** Keeps an already visible detail cover until the replacement is ready. */
    public static void loadImagePreservingCurrent(Context context, Uri url, ImageView view) {
        if (context instanceof Activity && (((Activity) context).isDestroyed() || ((Activity) context).isFinishing())) return;
        RequestManager glide = GlideX.with(context);
        if (glide == null) return;

        Drawable current = view.getDrawable();
        cancelPendingDetailCover(view);
        glide.clear(view);
        if (current == null) loadLogo(view);
        else view.setImageDrawable(current);
        RequestBuilder<Drawable> request = glide.load(url);
        if (ReaderImageRequestPolicy.onlyUseCache(url, Global.getDownloadPolicy()))
            request = request.onlyRetrieveFromCache(true);
        CustomTarget<Drawable> target = new CustomTarget<>() {
            @Override
            public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
                if (view.getTag() == this)
                    view.setImageDrawable(DebugImageMask.wrap(context, resource));
            }

            @Override
            public void onLoadCleared(@Nullable Drawable placeholder) {
            }
        };
        view.setTag(target);
        request.into(target);
    }

    private static void cancelPendingDetailCover(ImageView view) {
        Object binding = view.getTag();
        view.setTag(null);
        if (!(binding instanceof CustomTarget<?>)) return;
        CustomTarget<?> target = (CustomTarget<?>) binding;
        Request request = target.getRequest();
        if (request == null || request.isComplete()) return;
        RequestManager glide = GlideX.with(view);
        if (glide != null) glide.clear(target);
    }

    private static Uri getUrlForGallery(Gallery gallery, int page, boolean shouldFull) {
        return shouldFull ? gallery.getPageUrl(page) : gallery.getLowPage(page);
    }

    private static void loadLogo(ImageView imageView) {
        imageView.setImageDrawable(placeholder(imageView));
    }

    private static void loadLogo(ImageView imageView, int placeholderWidthDp) {
        imageView.setImageDrawable(placeholder(imageView, placeholderWidthDp));
    }

    static Drawable placeholder(ImageView imageView) {
        return placeholder(imageView, 0);
    }

    private static Drawable placeholder(ImageView imageView, int placeholderWidthDp) {
        Drawable logo = Global.getLogo(imageView.getResources());
        if (logo == null) return null;
        if (placeholderWidthDp <= 0 && imageView.getScaleType() != ImageView.ScaleType.CENTER_CROP) return logo;
        int width = Math.round((placeholderWidthDp > 0 ? placeholderWidthDp : 72)
            * imageView.getResources().getDisplayMetrics().density);
        int height = Math.round(width * (float) logo.getIntrinsicHeight() / logo.getIntrinsicWidth());
        // Unspecified intrinsic dimensions keep ImageView from cropping the placeholder.
        LayerDrawable placeholder = new LayerDrawable(new Drawable[]{logo}) {
            @Override public int getIntrinsicWidth() { return -1; }
            @Override public int getIntrinsicHeight() { return -1; }
        };
        placeholder.setLayerSize(0, width, height);
        placeholder.setLayerGravity(0, Gravity.CENTER);
        return placeholder;
    }

    public static void loadImage(Activity activity, Uri url, ImageView imageView) {
        loadImageOp(activity, imageView, null, url, 0);
    }

    public static void loadAvatarImage(Activity activity, Uri url, ImageView imageView) {
        loadImageOp(activity, imageView, null, url, 0, 24);
    }

    public static void loadImage(Activity activity, File file, ImageView imageView) {
        loadImage(activity, file == null ? null : Uri.fromFile(file), imageView);
    }

    /**
     * Load Resource using id
     */
    public static void loadImage(@DrawableRes int resource, ImageView imageView) {
        cancelPendingDetailCover(imageView);
        RequestManager glide = GlideX.with(imageView);
        if (glide != null) glide.clear(imageView);
        imageView.setImageResource(resource);
    }
}
