package com.theskyc.nreader;

import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.view.MenuItem;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.FileProvider;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.theskyc.nreader.components.GlideX;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.reader.ReaderImageRequestPolicy;
import com.theskyc.nreader.components.reader.ReaderPageExport;
import com.theskyc.nreader.github.chrisbanes.photoview.PhotoView;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.utility.DebugImageMask;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class ImageViewerActivity extends GeneralActivity {
    private static final String PRIMARY = "primary";
    private static final String PREVIEW = "preview";
    private static final String TITLE = "title";
    private static final String AVATAR = "avatar";
    private static final String FULL_PAGE = "full_page";
    private static final String PENDING_FILE = "pending_file";
    private static final String PENDING_SOURCE = "pending_source";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private PhotoView image;
    private Toolbar toolbar;
    private TextView message;
    private Uri primary;
    private Uri preview;
    private Uri shown;
    private boolean avatar;
    private boolean fullPage;
    private boolean exporting;
    private int request;
    private Matrix restoreMatrix;
    private File pendingFile;
    private Uri pendingSource;
    private final ActivityResultLauncher<Intent> document = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> {
            File file = pendingFile;
            Uri source = pendingSource;
            pendingFile = null;
            pendingSource = null;
            Uri destination = result.getData() == null ? null : result.getData().getData();
            if (file == null) return;
            if (result.getResultCode() != RESULT_OK || destination == null) {
                file.delete();
                exporting = false;
                updateMenu();
                return;
            }
            worker.execute(() -> {
                try {
                    if (!canExport(source)) throw new IOException("Image source is unavailable");
                    copy(file, destination);
                    if (!canExport(source) || Thread.currentThread().isInterrupted())
                        throw new IOException("Image export was cancelled");
                    exportFinished(R.string.viewer_saved);
                } catch (IOException | RuntimeException error) {
                    try {
                        DocumentsContract.deleteDocument(getContentResolver(), destination);
                    } catch (IOException | RuntimeException cleanupError) {
                        error.addSuppressed(cleanupError);
                    }
                    exportFailed(error);
                } finally {
                    file.delete();
                }
            });
        });

    public static void open(Context context, @Nullable Uri primary, @Nullable Uri preview, CharSequence title) {
        launch(context, primary, preview, title, false, false);
    }

    public static void openPage(Context context, @Nullable Uri primary, @Nullable Uri preview, int page) {
        launch(context, primary, preview, context.getString(R.string.bookmark_page_format, page), false, true);
    }

    public static void openAvatar(Context context, @Nullable Uri source) {
        launch(context, source, null, context.getString(R.string.viewer_avatar), true, false);
    }

    private static void launch(Context context, Uri primary, Uri preview, CharSequence title,
                               boolean avatar, boolean fullPage) {
        if (primary == null && preview == null) return;
        context.startActivity(new Intent(context, ImageViewerActivity.class)
            .putExtra(PRIMARY, primary).putExtra(PREVIEW, preview).putExtra(TITLE, title)
            .putExtra(AVATAR, avatar).putExtra(FULL_PAGE, fullPage));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SystemBarStyle systemBars = SystemBarStyle.dark(Color.TRANSPARENT);
        EdgeToEdge.enable(this, systemBars, systemBars);
        primary = getIntent().getParcelableExtra(PRIMARY);
        preview = getIntent().getParcelableExtra(PREVIEW);
        avatar = getIntent().getBooleanExtra(AVATAR, false);
        fullPage = getIntent().getBooleanExtra(FULL_PAGE, false);
        if (state != null) {
            float[] values = state.getFloatArray("matrix");
            if (values != null) {
                restoreMatrix = new Matrix();
                restoreMatrix.setValues(values);
            }
            String pending = state.getString(PENDING_FILE);
            if (pending != null) {
                pendingFile = new File(exportDirectory(), pending);
                pendingSource = state.getParcelable(PENDING_SOURCE);
                exporting = true;
            }
        }
        setContentView(R.layout.activity_image_viewer);
        View root = findViewById(R.id.image_viewer);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        toolbar = findViewById(R.id.viewer_toolbar);
        toolbar.setTitle(getIntent().getCharSequenceExtra(TITLE));
        toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        DrawableCompat.setTint(toolbar.getNavigationIcon().mutate(), Color.WHITE);
        toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
        toolbar.setNavigationOnClickListener(view -> finish());
        toolbar.inflateMenu(R.menu.image_viewer);
        toolbar.setOnMenuItemClickListener(this::onAction);
        if (state != null && state.getBoolean("hide_controls")) toolbar.setVisibility(View.GONE);
        image = findViewById(R.id.viewer_image);
        image.setOnViewTapListener((view, x, y) ->
            toolbar.setVisibility(toolbar.isShown() ? View.GONE : View.VISIBLE));
        ViewCompat.addAccessibilityAction(image, getString(R.string.viewer_zoom_in), (view, args) -> zoom(1.5f));
        ViewCompat.addAccessibilityAction(image, getString(R.string.viewer_zoom_out), (view, args) -> zoom(1f / 1.5f));
        ViewCompat.addAccessibilityAction(image, getString(R.string.viewer_reset_zoom), (view, args) -> resetZoom());
        message = findViewById(R.id.viewer_message);
        findViewById(R.id.viewer_retry).setOnClickListener(view -> load());
        load();
    }

    private void load() {
        int generation = ++request;
        shown = null;
        updateMenu();
        showState(true, false);
        Uri source = sourceAllowed(primary) ? primary : preview;
        load(source, generation);
    }

    private void load(Uri source, int generation) {
        if (!sourceAllowed(source)) {
            showState(false, true);
            return;
        }
        com.bumptech.glide.RequestManager glide = GlideX.with(this);
        if (glide == null) {
            showState(false, true);
            return;
        }
        RequestBuilder<Drawable> builder = glide.load(source).diskCacheStrategy(DiskCacheStrategy.DATA)
            .onlyRetrieveFromCache(ReaderImageRequestPolicy.onlyUseCache(source, Global.getDownloadPolicy()))
            .dontTransform().listener(new RequestListener<Drawable>() {
                @Override public boolean onLoadFailed(@Nullable GlideException error, Object model,
                                                      Target<Drawable> target, boolean first) {
                    image.post(() -> {
                        if (generation != request || isFinishing() || isDestroyed()) return;
                        if (!source.equals(preview) && sourceAllowed(preview)) load(preview, generation);
                        else showState(false, true);
                    });
                    return true;
                }

                @Override public boolean onResourceReady(Drawable value, Object model, Target<Drawable> target,
                                                         DataSource dataSource, boolean first) {
                    image.post(() -> {
                        if (generation != request || isFinishing() || isDestroyed()) return;
                        shown = source;
                        showState(false, false);
                        toolbar.setSubtitle(source.equals(preview) ? getString(R.string.viewer_preview) : null);
                        if (restoreMatrix != null) {
                            image.setSuppMatrix(restoreMatrix);
                            restoreMatrix = null;
                        }
                        updateMenu();
                    });
                    return false;
                }
            });
        if (avatar) builder.into(image);
        else builder.into(DebugImageMask.target(image));
    }

    private boolean sourceAllowed(@Nullable Uri source) {
        if (source == null) return false;
        String scheme = source.getScheme();
        if ("file".equals(scheme) || "content".equals(scheme)) return !avatar;
        if (!"https".equals(scheme) && !"http".equals(scheme)) return false;
        Global.DataUsageType policy = Global.getDownloadPolicy();
        if (avatar) return policy == Global.DataUsageType.FULL;
        return !fullPage || !source.equals(primary) || policy != Global.DataUsageType.THUMBNAIL;
    }

    private void showState(boolean loading, boolean failed) {
        findViewById(R.id.viewer_state).setVisibility(loading || failed ? View.VISIBLE : View.GONE);
        findViewById(R.id.viewer_progress).setVisibility(loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.viewer_retry).setVisibility(failed ? View.VISIBLE : View.GONE);
        message.setText(loading ? R.string.viewer_loading : R.string.viewer_unavailable);
    }

    private boolean canExport(@Nullable Uri source) {
        return sourceAllowed(source) && (source.equals(primary) || source.equals(preview))
            && (avatar || !DebugImageMask.isEnabled(this));
    }

    private void updateMenu() {
        boolean ready = canExport(shown) && !exporting;
        boolean isPreview = shown != null && shown.equals(preview);
        toolbar.getMenu().findItem(R.id.viewer_save).setEnabled(ready)
            .setTitle(isPreview ? R.string.viewer_save_preview : R.string.viewer_save_image);
        toolbar.getMenu().findItem(R.id.viewer_share).setEnabled(ready)
            .setTitle(isPreview ? R.string.viewer_share_preview : R.string.viewer_share_image);
        toolbar.getMenu().findItem(R.id.viewer_zoom_in).setEnabled(shown != null);
        toolbar.getMenu().findItem(R.id.viewer_zoom_out).setEnabled(shown != null);
        toolbar.getMenu().findItem(R.id.viewer_reset).setEnabled(shown != null);
    }

    private boolean onAction(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.viewer_zoom_in) return zoom(1.5f);
        if (id == R.id.viewer_zoom_out) return zoom(1f / 1.5f);
        if (id == R.id.viewer_reset) return resetZoom();
        if (id != R.id.viewer_save && id != R.id.viewer_share) return false;
        Uri source = shown;
        if (canExport(source) && !exporting) export(source, id == R.id.viewer_share);
        return true;
    }

    private boolean zoom(float factor) {
        if (shown == null) return false;
        image.setScale(Math.max(image.getMinimumScale(), Math.min(image.getMaximumScale(),
            image.getScale() * factor)), true);
        return true;
    }

    private boolean resetZoom() {
        if (shown == null) return false;
        image.setScale(image.getMinimumScale(), true);
        return true;
    }

    private File exportDirectory() {
        return new File(getCacheDir(), "image-viewer-share");
    }

    private void export(Uri source, boolean share) {
        exporting = true;
        updateMenu();
        worker.execute(() -> {
            File staged = null;
            try {
                if (!canExport(source)) throw new IOException("Image source is unavailable");
                File directory = exportDirectory();
                File[] files = directory.listFiles();
                if (files != null) for (File file : files) {
                    if (file.lastModified() < System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)) file.delete();
                }
                ReaderPageExport.Result result = ReaderPageExport.prepare(this, source, directory, "image", true);
                staged = result.file;
                if (!canExport(source) || Thread.currentThread().isInterrupted())
                    throw new IOException("Image is no longer available");
                if (share || Build.VERSION.SDK_INT < 29) {
                    runOnUiThread(() -> presentExport(result, source, share));
                    staged = null;
                } else {
                    saveToPictures(result, source);
                    exportFinished(R.string.viewer_saved);
                }
            } catch (IOException | InterruptedException | RuntimeException error) {
                exportFailed(error);
            } finally {
                if (staged != null) staged.delete();
            }
        });
    }

    private void presentExport(ReaderPageExport.Result result, Uri source, boolean share) {
        if (isFinishing() || isDestroyed() || !source.equals(shown) || !canExport(source)) {
            result.file.delete();
            exportFinished(R.string.viewer_export_failed);
            return;
        }
        try {
            if (share) {
                Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".provider", result.file);
                Intent intent = new Intent(Intent.ACTION_SEND).setType(result.mimeType)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri(getString(R.string.image), uri));
                startActivity(Intent.createChooser(intent, getString(R.string.share)));
                exporting = false;
                updateMenu();
            } else {
                pendingFile = result.file;
                pendingSource = source;
                document.launch(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(result.mimeType).putExtra(Intent.EXTRA_TITLE, exportName(result.file)));
            }
        } catch (RuntimeException error) {
            pendingFile = null;
            pendingSource = null;
            result.file.delete();
            exportFailed(error);
        }
    }

    @androidx.annotation.RequiresApi(29)
    private void saveToPictures(ReaderPageExport.Result result, Uri source) throws IOException {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, exportName(result.file));
        values.put(MediaStore.Images.Media.MIME_TYPE, result.mimeType);
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/NReader");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri destination = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (destination == null) throw new IOException("Unable to allocate image destination");
        boolean published = false;
        try {
            copy(result.file, destination);
            if (!canExport(source) || Thread.currentThread().isInterrupted())
                throw new IOException("Image export was cancelled");
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            published = getContentResolver().update(destination, values, null, null) > 0;
            if (!published) throw new IOException("Unable to publish image");
        } finally {
            if (!published) getContentResolver().delete(destination, null, null);
        }
    }

    private static String exportName(File file) {
        return file.getName().replaceFirst("^reader-page-", "nreader-");
    }

    private void copy(File file, Uri destination) throws IOException {
        try (InputStream input = Files.newInputStream(file.toPath());
             OutputStream output = getContentResolver().openOutputStream(destination)) {
            if (output == null) throw new IOException("Unable to open image destination");
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("Image export was cancelled");
                output.write(buffer, 0, count);
            }
        }
    }

    private void exportFailed(Exception error) {
        LogUtility.w("Unable to export viewer image", error);
        exportFinished(R.string.viewer_export_failed);
    }

    private void exportFinished(int messageId) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            exporting = false;
            updateMenu();
            Toast.makeText(this, messageId, Toast.LENGTH_SHORT).show();
        });
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (shown != null) {
            Matrix matrix = new Matrix();
            image.getSuppMatrix(matrix);
            float[] values = new float[9];
            matrix.getValues(values);
            out.putFloatArray("matrix", values);
        }
        out.putBoolean("hide_controls", toolbar.getVisibility() == View.GONE);
        if (pendingFile != null) {
            out.putString(PENDING_FILE, pendingFile.getName());
            out.putParcelable(PENDING_SOURCE, pendingSource);
        }
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        if (isFinishing() && pendingFile != null) pendingFile.delete();
        super.onDestroy();
    }
}
