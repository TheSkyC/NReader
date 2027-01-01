// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.utility;

import android.app.Activity;
import android.content.Context;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;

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
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.reader.ReaderImageRequestPolicy;
import com.theskyc.nreader.settings.Global;
import com.google.android.material.color.MaterialColors;

import java.io.File;

public class ImageDownloadUtility {

    public static void preloadImage(Context context, Uri url) {
        if (Global.getDownloadPolicy() == Global.DataUsageType.NONE) return;
        RequestManager manager = GlideX.with(context);
        LogUtility.d("Requested image preload");
        if (manager != null) manager.load(url).preload();
    }

    public static void loadImageOp(Context context, ImageView view, File file, int angle) {
        releaseDetailCover(view, false);
        RequestManager glide = GlideX.with(context);
        if (glide == null) return;
        Drawable logo = placeholder(view);
        glide.load(file).transform(new Rotate(angle)).error(logo).placeholder(logo).into(DebugImageMask.target(view));
        LogUtility.d("Requested local image");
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
        loadImageOp(context, view, gallery, url, angle, placeholder(view));
    }

    private static void loadImageOp(Context context, ImageView view, @Nullable Gallery gallery, Uri url, int angle,
                                    @Nullable Drawable placeholder) {
        loadImageOp(context, view, gallery, url, angle, placeholder, false);
    }

    private static void loadImageOp(Context context, ImageView view, @Nullable Gallery gallery, Uri url, int angle,
                                    @Nullable Drawable placeholder, boolean blur) {
        if (context instanceof Activity && (((Activity) context).isDestroyed() || ((Activity) context).isFinishing())) {
            view.setImageDrawable(placeholder);
            return;
        }
        RequestManager glide = GlideX.with(context);
        if (glide == null) {
            view.setImageDrawable(placeholder);
            return;
        }
        releaseDetailCover(view, false);
        // Clear the previous binding even when network loading has been disabled.
        glide.clear(view);
        view.setImageDrawable(placeholder);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) applyCoverEffect(view, blur);
        if (url == null) return;
        RequestBuilder<Drawable> request = glide.load(url);
        if (ReaderImageRequestPolicy.onlyUseCache(url, Global.getDownloadPolicy()))
            request = request.onlyRetrieveFromCache(true);
        if (angle != 0) request = request.transform(new Rotate(angle));
        if (blur && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            request = request.override(96, 144).transform(new GaussianCoverBlur());
        }
        request.error(placeholder).placeholder(placeholder).addListener(new RequestListener<>() {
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

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private static void applyCoverEffect(ImageView view, boolean blur) {
        if (!blur) {
            view.setRenderEffect(null);
            return;
        }
        float radius = 30f * view.getResources().getDisplayMetrics().density;
        view.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
    }

    /** Keeps an already visible detail cover until the replacement is ready. */
    public static void loadImagePreservingCurrent(Context context, Uri url, ImageView view) {
        if (context instanceof Activity && (((Activity) context).isDestroyed() || ((Activity) context).isFinishing())) return;
        RequestManager glide = GlideX.with(context);
        if (glide == null) return;

        // Clearing an ordinary view request releases its drawable, so it cannot be retained.
        Drawable current = DebugImageMask.target(view).getRequest() == null ? view.getDrawable() : null;
        DetailCoverTarget previous = releaseDetailCover(view, true);
        glide.clear(view);
        if (current == null) loadPlaceholder(view);
        else view.setImageDrawable(current);
        RequestBuilder<Drawable> request = glide.load(url);
        if (ReaderImageRequestPolicy.onlyUseCache(url, Global.getDownloadPolicy()))
            request = request.onlyRetrieveFromCache(true);
        DetailCoverTarget target = new DetailCoverTarget(context, view, glide, previous);
        view.setTag(target);
        request.into(target);
    }

    @Nullable
    private static DetailCoverTarget releaseDetailCover(ImageView view, boolean preserveDisplayed) {
        Object binding = view.getTag();
        view.setTag(null);
        if (!(binding instanceof DetailCoverTarget)) return null;
        DetailCoverTarget target = (DetailCoverTarget) binding;
        Request request = target.getRequest();
        boolean completed = request != null && request.isComplete();
        DetailCoverTarget displayed = completed ? target : target.previous;
        target.previous = null;
        if (!completed) target.manager.clear(target);
        if (!preserveDisplayed && displayed != null) {
            displayed.manager.clear(displayed);
            return null;
        }
        return displayed;
    }

    public static void transferDetailCover(@Nullable ImageView from, ImageView to) {
        if (from == null || from == to || !(from.getTag() instanceof DetailCoverTarget)) return;
        releaseDetailCover(to, false);
        RequestManager manager = GlideX.with(to);
        if (manager != null) manager.clear(to);
        DetailCoverTarget target = (DetailCoverTarget) from.getTag();
        Drawable drawable = from.getDrawable();
        from.setTag(null);
        from.setImageDrawable(null);
        target.view = to;
        if (target.previous != null) target.previous.view = to;
        to.setTag(target);
        to.setImageDrawable(drawable);
    }

    private static final class DetailCoverTarget extends CustomTarget<Drawable> {
        private final Context context;
        private ImageView view;
        private final RequestManager manager;
        @Nullable private DetailCoverTarget previous;
        @Nullable private Drawable displayed;

        DetailCoverTarget(Context context, ImageView view, RequestManager manager,
                          @Nullable DetailCoverTarget previous) {
            this.context = context;
            this.view = view;
            this.manager = manager;
            this.previous = previous;
        }

        @Override
        public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
            if (view.getTag() != this) return;
            displayed = DebugImageMask.wrap(context, resource);
            view.setImageDrawable(displayed);
            if (previous != null) {
                DetailCoverTarget replaced = previous;
                previous = null;
                replaced.manager.clear(replaced);
            }
        }

        @Override
        public void onLoadCleared(@Nullable Drawable placeholder) {
            if (displayed != null && view.getDrawable() == displayed) view.setImageDrawable(null);
            displayed = null;
        }
    }

    private static Uri getUrlForGallery(Gallery gallery, int page, boolean shouldFull) {
        return shouldFull ? gallery.getPageUrl(page) : gallery.getLowPage(page);
    }

    private static void loadPlaceholder(ImageView imageView) {
        imageView.setImageDrawable(placeholder(imageView));
    }

    static Drawable placeholder(ImageView imageView) {
        Drawable placeholder = Global.getImagePlaceholder(imageView.getResources());
        if (placeholder == null || imageView.getScaleType() != ImageView.ScaleType.CENTER_CROP) return placeholder;
        int width = Math.round(72 * imageView.getResources().getDisplayMetrics().density);
        return centeredPlaceholder(placeholder, width);
    }

    private static Drawable centeredPlaceholder(@NonNull Drawable placeholder, int width) {
        int height = Math.round(width * (float) placeholder.getIntrinsicHeight() / placeholder.getIntrinsicWidth());
        // Unspecified intrinsic dimensions keep ImageView from cropping the placeholder.
        LayerDrawable centeredPlaceholder = new LayerDrawable(new Drawable[]{placeholder}) {
            @Override public int getIntrinsicWidth() { return -1; }
            @Override public int getIntrinsicHeight() { return -1; }
        };
        centeredPlaceholder.setLayerSize(0, width, height);
        centeredPlaceholder.setLayerGravity(0, Gravity.CENTER);
        return centeredPlaceholder;
    }

    public static void loadImage(Activity activity, Uri url, ImageView imageView) {
        loadImageOp(activity, imageView, null, url, 0);
    }

    public static void loadGalleryCover(Activity activity, @Nullable Uri url, ImageView view, boolean blur) {
        Drawable loading = blur
            ? new ColorDrawable(MaterialColors.getColor(view, com.google.android.material.R.attr.colorSurfaceContainerHigh))
            : placeholder(view);
        loadImageOp(activity, view, null, url, 0, loading, blur);
    }

    public static void loadAvatarImage(Activity activity, @Nullable Uri url, ImageView imageView) {
        Drawable person = AppCompatResources.getDrawable(imageView.getContext(), R.drawable.ic_person).mutate();
        Global.setTint(imageView.getContext(), person);
        Drawable placeholder = centeredPlaceholder(person, person.getIntrinsicWidth());
        loadImageOp(activity, imageView, null, url, 0, placeholder);
    }

    public static void loadImage(Activity activity, File file, ImageView imageView) {
        loadImage(activity, file == null ? null : Uri.fromFile(file), imageView);
    }

    /**
     * Load Resource using id
     */
    public static void loadImage(@DrawableRes int resource, ImageView imageView) {
        releaseDetailCover(imageView, false);
        RequestManager glide = GlideX.with(imageView);
        if (glide != null) glide.clear(imageView);
        imageView.setImageResource(resource);
    }
}
