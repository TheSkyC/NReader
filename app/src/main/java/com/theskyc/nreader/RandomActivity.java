// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader;

import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;

import com.theskyc.nreader.api.BlockingPolicy;
import com.theskyc.nreader.api.RandomLoader;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.TagRuleEdits;
import com.theskyc.nreader.components.activities.GeneralActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.settings.AuthStore;
import com.theskyc.nreader.settings.Favorites;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.Login;
import com.theskyc.nreader.utility.ImageDownloadUtility;
import com.theskyc.nreader.utility.LanguageFlag;
import com.theskyc.nreader.utility.LocalizedDateTime;
import com.theskyc.nreader.utility.LogUtility;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.util.Collections;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class RandomActivity extends GeneralActivity {
    private static final String RANDOM_LOAD_ERROR_KEY = "random-gallery-load";
    @Override
    protected int getBlackThemeStyle() {
        return R.style.AppTheme_Material3_Black;
    }

    public static Gallery loadedGallery = null;
    private ImageView language;
    private ImageButton thumbnail;
    private ImageButton favorite;
    private TextView title;
    private TextView page;
    private View censor;
    private TextView randomState;
    private FloatingActionButton shuffle;
    private ImageButton share;
    private RandomLoader loader = null;
    private boolean isFavorite;
    private final ExecutorService blockingReader = Executors.newSingleThreadExecutor();
    private long blockingVersion;
    private boolean galleryVisible;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        //Global.initActivity(this);
        setContentView(R.layout.activity_random);
        //init components id
        Toolbar toolbar = findViewById(R.id.toolbar);
        shuffle = findViewById(R.id.shuffle);
        share = findViewById(R.id.share);
        randomState = findViewById(R.id.random_state);
        censor = findViewById(R.id.censor);
        language = findViewById(R.id.language);
        thumbnail = findViewById(R.id.thumbnail);
        favorite = findViewById(R.id.favorite);
        title = findViewById(R.id.title);
        page = findViewById(R.id.pages);

        //init toolbar
        setSupportActionBar(toolbar);
        ActionBar actionBar = Objects.requireNonNull(getSupportActionBar());
        actionBar.setDisplayHomeAsUpEnabled(true);
        actionBar.setDisplayShowTitleEnabled(true);
        actionBar.setTitle(R.string.random_manga);


        if (loadedGallery != null) loadGallery(loadedGallery);
        else setGalleryActionsEnabled(false);

        loader = new RandomLoader(this);
        loader.start(loadedGallery == null);

        shuffle.setOnClickListener(v -> loader.requestGallery());

        thumbnail.setOnClickListener(v -> {
            if (loadedGallery != null) {
                Intent intent = new Intent(RandomActivity.this, GalleryActivity.class);
                intent.putExtra(RandomActivity.this.getPackageName() + ".GALLERY", loadedGallery);
                RandomActivity.this.startActivity(intent);
            }
        });
        share.setOnClickListener(v -> {
            if (loadedGallery != null) Global.shareGallery(RandomActivity.this, loadedGallery);
        });
        censor.setOnClickListener(v -> {
            if (loadedGallery != null && galleryVisible) bindCover(loadedGallery, false);
        });

        favorite.setOnClickListener(v -> {
            if (loadedGallery != null) {
                if (isFavorite) {
                    Favorites.removeFavorite(loadedGallery);
                    isFavorite = false;
                } else {
                    Favorites.addFavorite(loadedGallery);
                    isFavorite = true;
                }
            }
            favoriteUpdateButton();
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                loadedGallery = null;
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
                setEnabled(true);
            }
        });
        TagRuleEdits.changes().observe(this, ignored -> {
            if (loadedGallery != null) loadGallery(loadedGallery);
        });
    }

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        Gallery selected = loadedGallery;
        if (galleryVisible && selected != null && censor.getVisibility() != View.VISIBLE) {
            menu.add(R.string.viewer_view_cover).setOnMenuItemClickListener(item -> {
                if (galleryVisible && selected == loadedGallery && censor.getVisibility() != View.VISIBLE) {
                    ImageViewerActivity.open(this, selected.getCover(), selected.getThumbnail(),
                        getText(R.string.viewer_view_cover));
                }
                return true;
            });
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            getOnBackPressedDispatcher().onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }


    public void loadGallery(Gallery gallery) {
        if (Global.isDestroyed(this)) return;
        FeedbackCenter.cancel(this, RANDOM_LOAD_ERROR_KEY);
        loadedGallery = gallery;
        long version = ++blockingVersion;
        long deviceRevision = TagRuleEdits.revision();
        long accountRevision = Login.currentOnlineTagsRevision();
        long accountGeneration = AuthStore.identityGeneration();
        boolean accountRulesEnabled = Login.isAccountTagEnabled();
        galleryVisible = false;
        setGalleryActionsEnabled(false);
        shuffle.setEnabled(false);
        title.setText("");
        page.setText("");
        language.setVisibility(View.INVISIBLE);
        censor.setVisibility(View.GONE);
        ImageDownloadUtility.loadGalleryCover(this, null, thumbnail, false);
        randomState.setText(R.string.random_gallery_loading);
        randomState.setVisibility(View.VISIBLE);
        invalidateOptionsMenu();
        blockingReader.execute(() -> {
            BlockingRules.Action action;
            try {
                action = BlockingPolicy.read(true, Collections.emptySet()).actionFor(gallery);
            } catch (RuntimeException error) {
                LogUtility.w("Unable to apply blocking rules to the random gallery", error);
                runOnUiThread(() -> {
                    if (version != blockingVersion || loadedGallery != gallery || Global.isDestroyed(this)) return;
                    loadedGallery = null;
                    showRandomLoadFailure();
                });
                return;
            }
            runOnUiThread(() -> {
                if (version != blockingVersion || loadedGallery != gallery || Global.isDestroyed(this)) return;
                if (deviceRevision != TagRuleEdits.revision() || accountRevision != Login.currentOnlineTagsRevision()
                    || accountGeneration != AuthStore.identityGeneration() || accountRulesEnabled != Login.isAccountTagEnabled()) {
                    loadGallery(gallery);
                } else {
                    showGallery(gallery, action);
                }
            });
        });
    }

    private void showGallery(Gallery gallery, BlockingRules.Action action) {
        shuffle.setEnabled(true);
        if (action == BlockingRules.Action.HIDE) {
            randomState.setText(R.string.blocking_hidden_work);
            return;
        }
        randomState.setVisibility(View.GONE);
        galleryVisible = true;
        setGalleryActionsEnabled(true);
        LanguageFlag.bind(language, gallery.getLanguage());
        isFavorite = Favorites.isFavorite(loadedGallery);
        favoriteUpdateButton();
        page.setText(getResources().getQuantityString(R.plurals.page_count_format,
            gallery.getPageCount(), gallery.getPageCount()));
        bindCover(gallery, action != null);
    }

    private void bindCover(Gallery gallery, boolean covered) {
        censor.setVisibility(covered ? View.VISIBLE : View.GONE);
        thumbnail.setEnabled(!covered);
        thumbnail.setImportantForAccessibility(covered
            ? View.IMPORTANT_FOR_ACCESSIBILITY_NO : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        title.setText(covered ? getText(R.string.blocking_covered_title) : gallery.getTitle());
        ImageDownloadUtility.loadGalleryCover(this, gallery.getCover(), thumbnail, covered);
        invalidateOptionsMenu();
    }

    public void showRandomLoading() {
        FeedbackCenter.cancel(this, RANDOM_LOAD_ERROR_KEY);
        shuffle.setEnabled(false);
        if (loadedGallery == null) {
            randomState.setText(R.string.random_gallery_loading);
            randomState.setVisibility(View.VISIBLE);
        }
    }

    public void showRandomLoadFailure() {
        showRandomLoadFailure(null);
    }

    public void showRandomLoadFailure(Exception error) {
        shuffle.setEnabled(true);
        String message = getString(loadedGallery == null
            ? R.string.random_gallery_load_failed : R.string.random_gallery_retry);
        if (error instanceof com.theskyc.nreader.api.ApiRateLimitException) {
            long wait = ((com.theskyc.nreader.api.ApiRateLimitException) error).getRetryAfterMillis();
            if (wait > 0 && wait <= 7L * 24 * 60 * 60 * 1000) {
                String time = LocalizedDateTime.formatDeadline(this, System.currentTimeMillis() + wait);
                message = getString(R.string.api_rate_limited_until, time);
            } else message = getString(R.string.api_rate_limited);
        }
        if (loadedGallery == null) {
            randomState.setText(message);
            randomState.setVisibility(View.VISIBLE);
        } else {
            FeedbackCenter.show(this, new FeedbackMessage(message,
                FeedbackMessage.Category.ERROR, FeedbackMessage.Priority.NORMAL,
                RANDOM_LOAD_ERROR_KEY, 6000, false, getString(R.string.retry),
                activity -> ((RandomActivity) activity).retryGallery()));
        }
    }

    private void retryGallery() {
        if (loader != null) loader.requestGallery();
    }

    private void setGalleryActionsEnabled(boolean enabled) {
        thumbnail.setEnabled(enabled);
        favorite.setEnabled(enabled);
        share.setEnabled(enabled);
        favorite.setVisibility(enabled ? View.VISIBLE : View.INVISIBLE);
        share.setVisibility(enabled ? View.VISIBLE : View.INVISIBLE);
    }

    @Override
    protected void onDestroy() {
        if (loader != null) loader.close();
        blockingReader.shutdownNow();
        super.onDestroy();
    }

    private void favoriteUpdateButton() {
        runOnUiThread(() -> {
            ImageDownloadUtility.loadImage(isFavorite ? R.drawable.ic_favorite : R.drawable.ic_favorite_border, favorite);
        });
    }
}
