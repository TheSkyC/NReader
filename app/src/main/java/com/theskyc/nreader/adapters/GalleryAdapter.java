// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.net.Uri;

import android.content.Intent;
import android.util.SparseIntArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.request.Request;
import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.theskyc.nreader.CopyToClipboardActivity;
import com.theskyc.nreader.GalleryActivity;
import com.theskyc.nreader.MainActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.ImageViewerActivity;
import com.theskyc.nreader.ZoomActivity;
import com.theskyc.nreader.components.feedback.FeedbackCenter;
import com.theskyc.nreader.components.feedback.FeedbackMessage;
import com.theskyc.nreader.api.SimpleGallery;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.components.GalleryData;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.components.TagList;
import com.theskyc.nreader.api.enums.SpecialTagIds;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.components.views.GalleryTitleView;
import com.theskyc.nreader.components.widgets.CustomGridLayoutManager;
import com.theskyc.nreader.components.widgets.CollapsibleTagGroup;
import com.theskyc.nreader.components.reader.PageActions;
import com.theskyc.nreader.components.reader.PageActionTarget;
import com.theskyc.nreader.components.reader.ReaderPageLoadState;
import com.theskyc.nreader.files.GalleryFolder;
import com.theskyc.nreader.github.chrisbanes.photoview.PhotoView;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.ui.TagLabel;
import com.theskyc.nreader.utility.ImageDownloadUtility;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.LanguageFlag;
import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class GalleryAdapter extends RecyclerView.Adapter<GalleryAdapter.ViewHolder> {
    private static final Object READING_ACTIONS_CHANGED = new Object();
    private static final int[] TAG_NAMES = {
        R.string.unknown,
        R.string.tag_parody_gallery,
        R.string.tag_character_gallery,
        R.string.tag_tag_gallery,
        R.string.tag_artist_gallery,
        R.string.tag_group_gallery,
        R.string.tag_language_gallery,
        R.string.tag_category_gallery,
    };
    private final SparseIntArray angles = new SparseIntArray();
    private final GalleryActivity context;
    private GenericGallery gallery;
    private GalleryFolder directory = null;
    private Policy policy;
    private int colCount;
    private final boolean details;
    @Nullable private ImageView initialCover;
    private final boolean[] expandedTags = new boolean[TagType.values.length];
    private Map<Integer, String> tagDisplayNames = Collections.emptyMap();
    private boolean tagNamesLoading;
    private boolean tagNamesResolved;

    public GalleryAdapter(GalleryActivity cont, GenericGallery gallery, int colCount) {
        this(cont, gallery, colCount, false);
    }

    public GalleryAdapter(GalleryActivity cont, GenericGallery gallery, int colCount, boolean details) {
        this.context = cont;
        this.gallery = gallery;
        this.details = details;
        setColCount(colCount);
        try {
            if (gallery instanceof LocalGallery) {
                directory = gallery.getGalleryFolder();
            } else if (Global.hasStoragePermission(cont)) {
                if (gallery.getId() != -1) {
                    File f = Global.findGalleryFolder(context, gallery.getId());
                    if (f != null) directory = new GalleryFolder(f);
                } else {
                    directory = new GalleryFolder(gallery.getTitle());
                }
            }
        } catch (IllegalArgumentException ignore) {
            directory = null;
        }
        LogUtility.d("Max maxSize: " + gallery.getMaxSize() + ", min maxSize: " + gallery.getMinSize());
    }

    public void setInitialCover(@Nullable ImageView initialCover) {
        this.initialCover = initialCover;
    }

    public void updateGallery(@NonNull GenericGallery updated) {
        int oldCount = getItemCount();
        gallery = updated;
        if (details) {
            notifyItemRangeChanged(0, getItemCount());
        } else {
            int newCount = getItemCount();
            int shared = Math.min(oldCount, newCount);
            if (shared > 0) notifyItemRangeChanged(0, shared);
            if (newCount > oldCount) notifyItemRangeInserted(oldCount, newCount - oldCount);
            else if (oldCount > newCount) notifyItemRangeRemoved(newCount, oldCount - newCount);
        }
    }

    public void beginTagDisplayNames() {
        if (details && !tagNamesResolved) tagNamesLoading = true;
    }

    public void setTagDisplayNames(Map<Integer, String> names) {
        if (!details) return;
        tagDisplayNames = names;
        tagNamesLoading = false;
        tagNamesResolved = true;
        notifyItemChanged(1);
    }

    public Type positionToType(int pos) {
        if (details) return pos == 0 ? Type.HEADER : pos == 1 ? Type.TAG : Type.RELATED;
        if (pos == 0) return Type.TAG;
        if (pos > gallery.getPageCount()) return Type.RELATED;
        return Type.PAGE;
    }

    public void setColCount(int colCount) {
        this.colCount = colCount;
        applyProportionPolicy();
    }

    private void applyProportionPolicy() {
        if (colCount == 1) policy = Policy.FULL;
        else policy = Policy.PROPORTION;
        LogUtility.d("NEW POLICY: " + policy);
    }

    public GalleryFolder getDirectory() {
        return directory;
    }

    @NonNull
    @Override
    public GalleryAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int id = 0;
        switch (Type.values()[viewType]) {
            case HEADER:
                id = R.layout.gallery_detail_header;
                break;
            case TAG:
                id = R.layout.tags_layout;
                break;
            case PAGE:
                switch (policy) {
                    case FULL:
                        id = R.layout.image_void_full;
                        break;
                    case PROPORTION:
                        id = R.layout.image_void_static;
                        break;
                }
                break;
            case RELATED:
                id = R.layout.related_recycler;
                break;
        }
        return new GalleryAdapter.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(id, parent, false), Type.values()[viewType]);
    }

    @Override
    public void onBindViewHolder(@NonNull final GalleryAdapter.ViewHolder holder, int position) {

        switch (positionToType(holder.getBindingAdapterPosition())) {
            case HEADER:
                loadHeader(holder);
                break;
            case TAG:
                if (!details) {
                    holder.itemView.setVisibility(View.GONE);
                    holder.itemView.getLayoutParams().height = 0;
                    break;
                }
                loadTagLayout(holder);
                break;
            case PAGE:
                loadPageLayout(holder);
                break;
            case RELATED:
                loadRelatedLayout(holder);
                break;
        }
    }

    public void updateReadingActions() {
        notifyItemChanged(0, READING_ACTIONS_CHANGED);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.stream().allMatch(payload -> payload == READING_ACTIONS_CHANGED)) {
            bindReadingActions(holder);
        } else {
            super.onBindViewHolder(holder, position, payloads);
        }
    }

    private void loadHeader(ViewHolder holder) {
        GalleryTitleView title = holder.master.findViewById(R.id.gallery_title);
        title.bindTitle(context.getDisplayTitle());
        ImageView language = holder.master.findViewById(R.id.gallery_shell_language);
        if (gallery instanceof SimpleGallery) {
            LanguageFlag.bind(language, ((SimpleGallery) gallery).getLanguage());
            language.setVisibility(View.VISIBLE);
        } else if (gallery instanceof Gallery) {
            LanguageFlag.bind(language, ((Gallery) gallery).getLanguage());
            language.setVisibility(View.VISIBLE);
        } else if (gallery.hasGalleryData()) {
            LanguageFlag.bindTags(language, gallery.getGalleryData().getTags());
            language.setVisibility(View.VISIBLE);
        } else language.setVisibility(View.GONE);
        initializeIdContainer(holder.master.findViewById(R.id.id_num));
        loadHeaderCover(holder);
        bindReadingActions(holder);
    }

    private void bindReadingActions(ViewHolder holder) {
        context.bindReadingActions(holder.master.findViewById(R.id.gallery_reading_actions));
    }

    private void loadHeaderCover(ViewHolder holder) {
        ImageView cover = holder.master.findViewById(R.id.gallery_cover);
        if (initialCover != null) {
            ImageDownloadUtility.transferDetailCover(initialCover, cover);
            initialCover = null;
        }
        File firstPage = directory == null ? null : directory.getPage(1);
        Uri source = null;
        Uri preview = null;
        if (firstPage != null && firstPage.exists()) {
            source = Uri.fromFile(firstPage);
            ImageDownloadUtility.loadImageOp(context, cover, firstPage, 0);
        } else if (gallery instanceof Gallery && gallery.hasGalleryData()) {
            source = ((Gallery) gallery).getCover();
            preview = ((Gallery) gallery).getThumbnail();
            ImageDownloadUtility.loadImagePreservingCurrent(context, source, cover);
        } else if (gallery instanceof SimpleGallery) {
            preview = ((SimpleGallery) gallery).getThumbnail();
            ImageDownloadUtility.loadImagePreservingCurrent(context, preview, cover);
        } else {
            ImageDownloadUtility.loadImage(R.drawable.ic_image_placeholder, cover);
        }
        Uri fullCover = source;
        Uri coverPreview = preview;
        boolean canOpen = fullCover != null || coverPreview != null;
        cover.setOnClickListener(canOpen ? view -> ImageViewerActivity.open(context, fullCover,
            coverPreview, context.getText(R.string.viewer_view_cover)) : null);
        cover.setClickable(canOpen);
        cover.setFocusable(canOpen);
        cover.setContentDescription(context.getText(canOpen ? R.string.viewer_view_cover : R.string.image));
    }

    public void reloadAttachedImages(@Nullable RecyclerView recycler) {
        if (gallery.isLocal() || recycler == null || recycler.getAdapter() != this) return;
        for (int index = 0; index < recycler.getChildCount(); index++) {
            RecyclerView.ViewHolder child = recycler.getChildViewHolder(recycler.getChildAt(index));
            if (!(child instanceof ViewHolder) || child.getBindingAdapter() != this) continue;
            int position = child.getBindingAdapterPosition();
            if (position < 0 || position >= getItemCount()) continue;
            ViewHolder holder = (ViewHolder) child;
            switch (positionToType(position)) {
                case HEADER:
                    File firstPage = directory == null ? null : directory.getPage(1);
                    if (firstPage == null || !firstPage.exists()) loadHeaderCover(holder);
                    break;
                case PAGE:
                    File localPage = directory == null ? null : directory.getPage(position);
                    ImageView pageImage = holder.master.findViewById(R.id.image);
                    Request pageRequest = new DrawableImageViewTarget(pageImage).getRequest();
                    if ((localPage == null || !localPage.exists())
                        && (pageRequest == null || !pageRequest.isComplete()))
                        loadImageOnPolicy(pageImage, position);
                    break;
                case RELATED:
                    RecyclerView related = holder.master.findViewById(R.id.recycler);
                    if (related.getAdapter() instanceof ListAdapter)
                        ((ListAdapter) related.getAdapter()).reloadAttachedCovers();
                    break;
                default:
                    break;
            }
        }
    }

    public void copyExpandedTagsFrom(@NonNull GalleryAdapter previous) {
        System.arraycopy(previous.expandedTags, 0, expandedTags, 0, expandedTags.length);
    }

    private void loadRelatedLayout(ViewHolder holder) {
        LogUtility.d("Called RElated");
        final RecyclerView recyclerView = holder.master.findViewById(R.id.recycler);
        if (gallery.isLocal() || !(this.gallery instanceof Gallery)) {
            holder.master.setVisibility(View.GONE);
            return;
        }
        final Gallery gallery = (Gallery) this.gallery;
        if (!gallery.isRelatedLoaded() || gallery.getRelated().isEmpty()) {
            holder.master.setVisibility(View.GONE);
            return;
        } else holder.master.setVisibility(View.VISIBLE);
        if (recyclerView.getLayoutManager() == null)
            recyclerView.setLayoutManager(new CustomGridLayoutManager(context, 1, RecyclerView.HORIZONTAL, false));
        if (gallery.isRelatedLoaded()) {
            if (recyclerView.getAdapter() instanceof ListAdapter) {
                ((ListAdapter) recyclerView.getAdapter()).restartDataset(new ArrayList<>(gallery.getRelated()));
            } else {
                ListAdapter adapter = new ListAdapter(context);
                adapter.addGalleries(new ArrayList<>(gallery.getRelated()));
                recyclerView.setAdapter(adapter);
            }
        }
    }

    private void loadTagLayout(ViewHolder holder) {
        final ViewGroup vg = holder.master.findViewById(R.id.tag_master);
        boolean hasPageCount = gallery instanceof SimpleGallery && gallery.getPageCount() > 0;
        holder.master.findViewById(R.id.gallery_metadata).setVisibility(hasTags() || hasPageCount ? View.VISIBLE : View.GONE);
        holder.master.findViewById(R.id.favorite_stat).setVisibility(hasTags() ? View.VISIBLE : View.GONE);
        holder.master.findViewById(R.id.upload_stat).setVisibility(hasTags() ? View.VISIBLE : View.GONE);
        holder.master.findViewById(R.id.gallery_tag_loading)
            .setVisibility(hasTags() && tagNamesLoading ? View.VISIBLE : View.GONE);
        vg.setVisibility(tagNamesLoading ? View.GONE : View.VISIBLE);
        if (hasPageCount) ((TextView) holder.master.findViewById(R.id.page_stat))
            .setText(context.getResources().getQuantityString(R.plurals.page_count_format,
                gallery.getPageCount(), gallery.getPageCount()));
        if (!hasTags()) {
            ViewGroup.LayoutParams layoutParams = vg.getLayoutParams();
            layoutParams.height = 0;
            vg.setLayoutParams(layoutParams);
            return;
        }
        addInfoLayout(holder, gallery.getGalleryData());
        if (tagNamesLoading) return;
        final LayoutInflater inflater = context.getLayoutInflater();

        int tagCount, idStringTagName;
        ViewGroup lay;
        CollapsibleTagGroup cg;
        TagList tagList = this.gallery.getGalleryData().getTags();
        for (TagType type : TagType.values) {
            idStringTagName = TAG_NAMES[type.getId()];
            List<Tag> displayTags = getDisplayTags(tagList, type);
            tagCount = displayTags.size();
            lay = (ViewGroup) vg.getChildAt(type.getId());
            cg = lay.findViewById(R.id.chip_group);
            lay.setVisibility(tagCount == 0 ? View.GONE : View.VISIBLE);
            ((TextView) lay.findViewById(R.id.title)).setText(idStringTagName);
            while (cg.getChildCount() > tagCount) cg.removeViewAt(cg.getChildCount() - 1);
            for (int a = cg.getChildCount(); a < tagCount; a++) {
                MaterialButton action = (MaterialButton) inflater.inflate(R.layout.gallery_tag_action, cg, false);
                cg.addView(action);
            }
            for (int index = 0; index < cg.getChildCount(); index++) {
                MaterialButton action = (MaterialButton) cg.getChildAt(index);
                Tag tag = displayTags.get(index);
                action.setOnClickListener(v -> {
                    Intent intent = new Intent(context, MainActivity.class);
                    intent.putExtra(context.getPackageName() + ".TAG", tag);
                    intent.putExtra(context.getPackageName() + ".ISBYTAG", true);
                    context.startActivity(intent);
                });
                String translation = tagDisplayNames.get(tag.getId());
                action.setText(TagLabel.format(cg, tag.getName(), translation));
                TagActionMenu.bind(action, tag, translation, false, false);
                boolean hasName = tag.getName() != null && !tag.getName().isEmpty();
                cg.setTagAvailable(action, hasName);
            }
            TextView expand = lay.findViewById(R.id.gallery_expand_category);
            cg.configure(expand, expandedTags[type.getId()]);
            expand.setText(expandedTags[type.getId()] ? R.string.gallery_collapse_tags : R.string.gallery_expand_tags);
            expand.setOnClickListener(v -> {
                expandedTags[type.getId()] = !expandedTags[type.getId()];
                notifyItemChanged(1);
            });
        }
    }

    private static List<Tag> getDisplayTags(TagList tagList, TagType type) {
        List<Tag> displayTags = new ArrayList<>();
        for (Tag tag : tagList.retrieveForType(type)) {
            if (tag.getId() != SpecialTagIds.HIDDEN_LANGUAGE_TAG) displayTags.add(tag);
        }
        return displayTags;
    }

    private void initializeIdContainer(TextView idContainer) {
        if (gallery.getId() <= 0) {
            idContainer.setVisibility(View.GONE);
            return;
        }
        String id = Integer.toString(gallery.getId());
        String label = context.getString(R.string.id_tag, id);
        idContainer.setText(label);
        idContainer.setTooltipText(label);
        idContainer.setVisibility(gallery.getId() != SpecialTagIds.INVALID_ID ? View.VISIBLE : View.GONE);
        idContainer.setOnClickListener(v -> {
            CopyToClipboardActivity.copyTextToClipboard(context, id);
            context.runOnUiThread(() -> FeedbackCenter.show(context, new FeedbackMessage(
                context.getString(R.string.id_copied_to_clipboard), FeedbackMessage.Category.SUCCESS,
                FeedbackMessage.Priority.ROUTINE, "clipboard-copy", 2800, false, null, null)));
        });
        ViewCompat.replaceAccessibilityAction(idContainer,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            context.getString(android.R.string.copy), null);
    }

    private void addInfoLayout(ViewHolder holder, GalleryData gallery) {
        TextView text = holder.master.findViewById(R.id.page_stat);
        text.setText(context.getResources().getQuantityString(R.plurals.page_count_format,
            gallery.getPageCount(), gallery.getPageCount()));
        text = holder.master.findViewById(R.id.upload_stat);
        String date = android.text.format.DateFormat.getDateFormat(context).format(gallery.getUploadDate());
        text.setText(date);
        text.setContentDescription(context.getString(R.string.upload_date_format, date,
            android.text.format.DateFormat.getTimeFormat(context).format(gallery.getUploadDate())));
        text = holder.master.findViewById(R.id.favorite_stat);
        text.setText(context.getResources().getQuantityString(R.plurals.favorite_count_format,
            gallery.getFavoriteCount(), gallery.getFavoriteCount()));

    }

    private void loadPageLayout(ViewHolder holder) {
        final int pos = holder.getBindingAdapterPosition();
        final ImageView imgView = holder.master.findViewById(R.id.image);
        context.pageActions().clear(holder.master);
        context.pageActions().clear(imgView);
        imgView.setOnClickListener(v -> startGallery(holder.getBindingAdapterPosition()));
        holder.master.setOnClickListener(v -> startGallery(holder.getBindingAdapterPosition()));
        View.OnLongClickListener open = view -> {
            if (holder.getBindingAdapterPosition() != pos || pos < 1) return false;
            showPageActions(view, holder, imgView, pos);
            return true;
        };
        imgView.setOnLongClickListener(open);
        holder.master.setOnLongClickListener(open);
        String actionLabel = context.getString(R.string.context_page_actions, pos);
        ViewCompat.replaceAccessibilityAction(imgView, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
            actionLabel, (view, arguments) -> open.onLongClick(view));
        ViewCompat.replaceAccessibilityAction(holder.master, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
            actionLabel, (view, arguments) -> open.onLongClick(view));
        holder.pageNumber.setText(holder.itemView.getContext().getString(R.string.display_integer, pos));

        if (policy == Policy.FULL) {
            PhotoView photoView = (PhotoView) imgView;
            photoView.setZoomable(Global.isZoomOneColumn());
            photoView.setOnMatrixChangeListener(rect -> photoView.setAllowParentInterceptOnEdge(photoView.getScale() <= 1f));
            photoView.setOnClickListener(v -> {
                if (photoView.getScale() <= 1f)
                    startGallery(holder.getBindingAdapterPosition());
            });
        }

        loadImageOnPolicy(imgView, pos);


    }

    private void showPageActions(View anchor, ViewHolder holder, ImageView image, int page) {
        PageActionTarget target = new PageActionTarget(gallery, directory, page);
        context.pageActions().show(anchor, target, new PageActions.Renderer() {
            @Override public ReaderPageLoadState state(int selected) {
                if (holder.getBindingAdapterPosition() != selected || !image.isAttachedToWindow())
                    return ReaderPageLoadState.LOADING;
                if (gallery.isLocal() && (directory == null || directory.getPage(selected) == null))
                    return ReaderPageLoadState.FAILED;
                Request request = new DrawableImageViewTarget(image).getRequest();
                return request != null && request.isComplete() ? ReaderPageLoadState.READY
                    : request != null && request.isRunning() ? ReaderPageLoadState.LOADING : ReaderPageLoadState.FAILED;
            }
            @Override public boolean rotate(int selected) {
                if (state(selected) != ReaderPageLoadState.READY) return false;
                GalleryAdapter.this.rotate(selected);
                return true;
            }
            @Override public void retry(int selected) {
                if (holder.getBindingAdapterPosition() == selected) loadImageOnPolicy(image, selected);
            }
        }, null, () -> {
            if (!target.isCurrent() || holder.getBindingAdapterPosition() != page) return;
            Uri localOrFull = target.source instanceof File ? Uri.fromFile((File) target.source)
                : (Uri) target.source;
            Uri pagePreview = gallery instanceof Gallery && !gallery.isLocal()
                ? ((Gallery) gallery).getLowPage(page - 1) : null;
            ImageViewerActivity.openPage(context, localOrFull, pagePreview, page);
        });
    }

    private void rotate(int pos) {
        angles.append(pos, (angles.get(pos) + 270) % 360);
        context.runOnUiThread(() -> notifyItemChanged(pos));
    }

    private void startGallery(int page) {
        if (page < 1 || page > gallery.getPageCount()) return;
        Intent intent = new Intent(context, ZoomActivity.class);
        intent.putExtra(context.getPackageName() + ".GALLERY", gallery);
        intent.putExtra(context.getPackageName() + ".DIRECTORY", directory);
        intent.putExtra(context.getPackageName() + ".PAGE", page);
        context.startActivity(intent);
    }

    private void loadImageOnPolicy(ImageView imgView, int pos) {
        final File file = directory == null ? null : directory.getPage(pos);
        int angle = angles.get(pos);

        if (policy == Policy.FULL) {
            if (file != null && file.exists())
                ImageDownloadUtility.loadImageOp(context, imgView, file, angle);
            else if (!gallery.isLocal()) {
                Gallery ent = (Gallery) gallery;
                ImageDownloadUtility.loadImageOp(context, imgView, ent, pos - 1, angle);
            } else ImageDownloadUtility.loadImage(R.drawable.ic_image_placeholder, imgView);
        } else {
            if (file != null && file.exists())
                ImageDownloadUtility.loadImageOp(context, imgView, file, angle);
            else if (!gallery.isLocal()) {
                Gallery ent = (Gallery) gallery;
                ImageDownloadUtility.loadImageOp(context, imgView, ent, pos - 1, angle,
                    ent.getHighPage(pos - 1).toString().endsWith("gif"));
            } else ImageDownloadUtility.loadImage(R.drawable.ic_image_placeholder, imgView);
        }
    }


    private boolean hasTags() {
        return gallery.hasGalleryData();
    }

    @Override
    public int getItemViewType(int position) {
        return positionToType(position).ordinal();
    }

    @Override
    public int getItemCount() {
        return details ? 3 : gallery.getPageCount() + 1;
    }

    public enum Type {TAG, PAGE, RELATED, HEADER}

    public enum Policy {PROPORTION, FULL}

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final View master;
        final TextView pageNumber;

        ViewHolder(View v, Type type) {
            super(v);
            master = v.findViewById(R.id.master);
            pageNumber = v.findViewById(R.id.page_number);
            if (Global.useRtl()) v.setRotationY(180);
            if (type == Type.RELATED) Global.applyFastScroller(master.findViewById(R.id.recycler));
        }
    }

}
