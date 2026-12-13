// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.adapters;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.theskyc.nreader.WorkDetailHostActivity;
import com.theskyc.nreader.LocalActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.api.local.LocalSortType;
import com.theskyc.nreader.files.LocalDownloadState;
import com.theskyc.nreader.async.converters.CreatePdfOrZip;
import com.theskyc.nreader.async.database.Queries;
import com.theskyc.nreader.async.downloader.DownloadGalleryV2;
import com.theskyc.nreader.async.downloader.DownloadObserver;
import com.theskyc.nreader.async.downloader.DownloadQueue;
import com.theskyc.nreader.async.downloader.GalleryDownloaderV2;
import com.theskyc.nreader.components.classes.MultichoiceAdapter;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.components.status.StatusManager;
import com.theskyc.nreader.utility.ImageDownloadUtility;
import com.theskyc.nreader.utility.LogUtility;
import com.theskyc.nreader.utility.Utility;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

public class LocalAdapter extends MultichoiceAdapter<Object, LocalAdapter.ViewHolder> implements Filterable {
    public enum DownloadFilter { ALL, COMPLETE, PARTIAL, DAMAGED, UNVERIFIED, ABSENT }
    private final LocalActivity context;
    private final List<LocalGallery> dataset;
    private final List<GalleryDownloaderV2> galleryDownloaders;
    private final Comparator<Object> comparatorByName = (o1, o2) -> {
        if (o1 == o2) return 0;
        boolean b1 = o1 instanceof LocalGallery;
        boolean b2 = o2 instanceof LocalGallery;
        String s1 = b1 ? ((LocalGallery) o1).getTitle() : ((GalleryDownloaderV2) o1).getTitle();
        String s2 = b2 ? ((LocalGallery) o2).getTitle() : ((GalleryDownloaderV2) o2).getTitle();
        return s1.compareTo(s2);
    };
    private final Comparator<Object> comparatorBySize = (o1, o2) -> {
        if (o1 == o2) return 0;
        long page1 = o1 instanceof LocalGallery ? Global.recursiveSize(((LocalGallery) o1).getDirectory()) : 0;
        long page2 = o2 instanceof LocalGallery ? Global.recursiveSize(((LocalGallery) o2).getDirectory()) : 0;
        return Long.compare(page1, page2);
    };
    private final Comparator<Object> comparatorByPageCount = (o1, o2) -> {
        if (o1 == o2) return 0;
        int page1 = o1 instanceof LocalGallery ? ((LocalGallery) o1).getPageCount() : 0;
        int page2 = o2 instanceof LocalGallery ? ((LocalGallery) o2).getPageCount() : 0;
        return page1 - page2;
    };
    private final Comparator<Object> comparatorByDate = (o1, o2) -> {
        if (o1 == o2) return 0;
        boolean b1 = o1 instanceof LocalGallery;
        boolean b2 = o2 instanceof LocalGallery;
        //downloading manga are newer
        long d1 = b1 ? ((LocalGallery) o1).getDirectory().lastModified() : Long.MAX_VALUE;
        long d2 = b2 ? ((LocalGallery) o2).getDirectory().lastModified() : Long.MAX_VALUE;
        if (d1 != d2) return Long.compare(d1, d2);
        return comparatorByName.compare(o1, o2);
    };
    private final Comparator<Object> comparatorByArtist = (o1, o2) -> {
        if (o1 == o2) return 0;
        boolean b1 = o1 instanceof LocalGallery;
        boolean b2 = o2 instanceof LocalGallery;
        String s1 = (b1 && ((LocalGallery) o1).getGalleryData().getTags().getCount(TagType.ARTIST) > 0)
            ? ((LocalGallery) o1).getGalleryData().getTags().getTag(TagType.ARTIST, 0).getName()
            : "";
        String s2 = (b2 && ((LocalGallery) o2).getGalleryData().getTags().getCount(TagType.ARTIST) > 0)
            ? ((LocalGallery) o2).getGalleryData().getTags().getTag(TagType.ARTIST, 0).getName()
            : "";
        if (s1.isEmpty() && !s2.isEmpty())
            return 1;
        if (!s1.isEmpty() && s2.isEmpty())
            return -1;
        return s1.compareTo(s2);
    };

    private final Comparator<Object> comparatorByGroup = (o1, o2) -> {
        if (o1 == o2) return 0;
        boolean b1 = o1 instanceof LocalGallery;
        boolean b2 = o2 instanceof LocalGallery;
        String s1 = (b1 && ((LocalGallery) o1).getGalleryData().getTags().getCount(TagType.GROUP) > 0)
            ? ((LocalGallery) o1).getGalleryData().getTags().getTag(TagType.GROUP, 0).getName()
            : "";
        String s2 = (b2 && ((LocalGallery) o2).getGalleryData().getTags().getCount(TagType.GROUP) > 0)
            ? ((LocalGallery) o2).getGalleryData().getTags().getTag(TagType.GROUP, 0).getName()
            : "";
        if (s1.isEmpty() && !s2.isEmpty())
            return 1;
        if (!s1.isEmpty() && s2.isEmpty())
            return -1;
        return s1.compareTo(s2);
    };

    private List<Object> filter;
    private DownloadFilter downloadFilter = DownloadFilter.ALL;
    private boolean favoriteOnly;
    private int readingFilter;
    private boolean customStatusOnly;
    private boolean refreshAfterSelection;
    private final AtomicLong listRevision = new AtomicLong();
    private Filter galleryFilter;
    @NonNull
    private volatile String lastQuery;
    private final DownloadObserver observer = new DownloadObserver() {
        private void updatePosition(GalleryDownloaderV2 downloader) {
            context.runOnUiThread(() -> {
                int position = filter.indexOf(downloader);
                if (position >= 0) notifyItemChanged(position);
            });
        }

        @Override
        @SuppressLint("NotifyDataSetChanged")
        public void triggerStartDownload(GalleryDownloaderV2 downloader) {
            context.runOnUiThread(() -> {
                listRevision.incrementAndGet();
                if (getMode() == Mode.SELECTING) {
                    refreshAfterSelection = true;
                    updatePosition(downloader);
                    return;
                }
                sortElements();
                notifyDataSetChanged();
            });
        }

        @Override
        public void triggerUpdateProgress(GalleryDownloaderV2 downloader, int reach, int total) {
            updatePosition(downloader);
        }

        @Override
        public void triggerEndDownload(GalleryDownloaderV2 downloader) {
            LocalGallery l = downloader.localGallery();
            context.runOnUiThread(() -> {
                galleryDownloaders.remove(downloader);
                if (l != null) {
                    dataset.remove(l);
                    dataset.add(l);
                }
                listRevision.incrementAndGet();
                refreshAfterTaskEnded(downloader, l);
            });
        }

        @Override
        public void triggerCancelDownload(GalleryDownloaderV2 downloader) {
            LocalGallery local = downloader.localGallery();
            LocalGallery retained = local != null && local.getPageCount() > 0 ? local : null;
            File target = downloader.getFolder();
            boolean targetDeleted = target != null && !target.isDirectory();
            context.runOnUiThread(() -> {
                galleryDownloaders.remove(downloader);
                if (retained != null) {
                    dataset.remove(retained);
                    dataset.add(retained);
                } else if (targetDeleted) {
                    File deletedFolder = target.getAbsoluteFile();
                    dataset.removeIf(gallery -> deletedFolder.equals(gallery.getDirectory().getAbsoluteFile()));
                }
                listRevision.incrementAndGet();
                refreshAfterTaskEnded(downloader, retained);
            });
        }

        @Override
        public void triggerPauseDownload(GalleryDownloaderV2 downloader) {
            if (!downloader.isArchiveCancellationPending()) {
                updatePosition(downloader);
                return;
            }
            context.runOnUiThread(() -> {
                if (!galleryDownloaders.contains(downloader)) galleryDownloaders.add(downloader);
                listRevision.incrementAndGet();
                if (getMode() == Mode.SELECTING) {
                    refreshAfterSelection = true;
                    updatePosition(downloader);
                } else {
                    sortElements();
                    notifyDataSetChanged();
                }
            });
        }
    };

    public LocalAdapter(LocalActivity cont, ArrayList<LocalGallery> myDataset) {
        this.context = cont;
        dataset = new CopyOnWriteArrayList<>(myDataset);
        galleryDownloaders = DownloadQueue.getDownloaders();
        lastQuery = cont.getQuery().toLowerCase(Locale.US);
        filter = new ArrayList<>(myDataset);
        filter.addAll(galleryDownloaders);

        DownloadQueue.addObserver(observer);
        addListener(new DefaultMultichoiceListener() {
            @Override
            @SuppressLint("NotifyDataSetChanged")
            public void noMoreChoices() {
                if (!refreshAfterSelection) return;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (!refreshAfterSelection || getMode() == Mode.SELECTING) return;
                    refreshAfterSelection = false;
                    sortElements();
                    notifyDataSetChanged();
                });
            }
        });
        sortElements();
    }

    static void startGallery(Activity context, File directory) {
        if (!directory.isDirectory()) return;
        LocalGallery ent = new LocalGallery(directory);
        ent.calculateSizes();
        new Thread(() -> {
            Intent intent = new Intent(context, WorkDetailHostActivity.class);
            new WorkDetailRoute(new WorkKey(SourceId.NHENTAI, Integer.toString(ent.getId())), null, null)
                .writeTo(intent);
            intent.putExtra(context.getPackageName() + ".GALLERY", ent);
            intent.putExtra(context.getPackageName() + ".ISLOCAL", true);
            context.runOnUiThread(() -> context.startActivity(intent));
        }).start();
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView recycler) {
        super.onAttachedToRecyclerView(recycler);
        GenericAdapter.prepareGalleryGrid(recycler);
    }

    public void addGalleries(@Nullable List<LocalGallery> gallery) {
        if (gallery != null && !gallery.isEmpty()) {
            List<LocalGallery> additions = new ArrayList<>(gallery);
            context.runOnUiThread(() -> {
                dataset.removeAll(additions);
                dataset.addAll(additions);
                listRevision.incrementAndGet();
                getFilter().filter(lastQuery);
            });
        }
    }

    @Override
    protected ViewGroup getMaster(ViewHolder holder) {
        return holder.layout;
    }

    @Override
    protected Object getItemAt(int position) {
        return filter.get(position);
    }

    private CopyOnWriteArrayList<Object> createHash(List<GalleryDownloaderV2> galleryDownloaders, List<LocalGallery> dataset) {
        return createHash(galleryDownloaders, dataset, lastQuery);
    }

    private CopyOnWriteArrayList<Object> createHash(List<GalleryDownloaderV2> galleryDownloaders, List<LocalGallery> dataset, String query) {
        HashMap<Object, Object> hashMap = new HashMap<>(dataset.size() + galleryDownloaders.size());
        for (LocalGallery gall : dataset) {
            if (gall != null && matchesQuery(gall, query))
                hashMap.put(gall.getDirectory().getAbsoluteFile(), gall);
        }

        for (GalleryDownloaderV2 gall : galleryDownloaders) {
            if (gall != null && gall.getTitle().toLowerCase(Locale.US).contains(query)) {
                File target = gall.getFolder();
                if (target == null) target = gall.getRepairFolder();
                hashMap.put(target == null ? gall : target.getAbsoluteFile(), gall);
            }
        }

        ArrayList<Object> arr = new ArrayList<>(hashMap.values());

        sortItems(arr);

        return new CopyOnWriteArrayList<>(arr);
    }

    private boolean matchesQuery(LocalGallery gallery, String query) {
        if (!matchesDownloadFilter(gallery)) return false;
        if (!matchesPersonalFilters(gallery)) return false;
        if (query.isEmpty()) return true;
        if (gallery.getTitle().toLowerCase(Locale.US).contains(query)) return true;
        for (Tag tag : gallery.getGalleryData().getTags().getAllTagsList())
            if (tag.getName().toLowerCase(Locale.US).contains(query)) return true;
        return false;
    }

    public void setDownloadFilter(DownloadFilter value) {
        downloadFilter = value == null ? DownloadFilter.ALL : value;
        listRevision.incrementAndGet();
        getFilter().filter(lastQuery);
    }

    public DownloadFilter getDownloadFilter() { return downloadFilter; }

    private boolean matchesDownloadFilter(LocalGallery gallery) {
        if (downloadFilter == DownloadFilter.ALL) return true;
        LocalDownloadState state = LocalDownloadState.inspect(gallery.getDirectory());
        return state.name().equals(downloadFilter.name());
    }

    public void setPersonalFilters(boolean favoriteOnly, int readingFilter, boolean customStatusOnly) {
        this.favoriteOnly = favoriteOnly;
        this.readingFilter = readingFilter;
        this.customStatusOnly = customStatusOnly;
        listRevision.incrementAndGet();
        getFilter().filter(lastQuery);
    }

    public boolean isFavoriteOnly() { return favoriteOnly; }
    public int getReadingFilter() { return readingFilter; }
    public boolean isCustomStatusOnly() { return customStatusOnly; }

    private boolean matchesPersonalFilters(LocalGallery gallery) {
        int id = gallery.getId();
        if (favoriteOnly && !Queries.FavoriteTable.isFavorite(id)) return false;
        boolean reading = Queries.ReadingProgressTable.fromId(id) != null;
        if (readingFilter == 1 && !reading) return false;
        if (readingFilter == 2 && reading) return false;
        if (customStatusOnly && StatusManager.DEFAULT_STATUS.equals(Queries.StatusMangaTable.getStatus(id).name)) return false;
        return true;
    }

    private void sortItems(ArrayList<Object> arr) {
        LocalSortType type = Global.getLocalSortType();
        if (type.type == LocalSortType.Type.RANDOM) {
            Collections.shuffle(arr, Utility.RANDOM);
        } else {
            try {
                arr.sort(getComparator(type.type));
            } catch (IllegalArgumentException ignore) {
            }
            if (type.descending) Collections.reverse(arr);
        }
        if (Global.isLocalPinDownloads())
            arr.sort((left, right) -> Boolean.compare(right instanceof GalleryDownloaderV2,
                left instanceof GalleryDownloaderV2));
    }

    private Comparator<Object> getComparator(LocalSortType.Type type) {
        switch (type) {
            case DATE:
                return comparatorByDate;
            case TITLE:
                return comparatorByName;
            case PAGE_COUNT:
                return comparatorByPageCount;
            case ARTIST:
                return comparatorByArtist;
            case GROUP:
                return comparatorByGroup;
            //case SIZE:return comparatorBySize;
        }
        return comparatorByName;
    }

    private void sortElements() {
        filter = createHash(galleryDownloaders, dataset);
    }

    @SuppressLint("NotifyDataSetChanged")
    private void refreshAfterTaskEnded(GalleryDownloaderV2 task, @Nullable LocalGallery retained) {
        List<Object> selected = new ArrayList<>(getSelected());
        sortElements();
        if (!selected.isEmpty()) {
            Set<File> selectedFolders = new HashSet<>();
            Set<GalleryDownloaderV2> selectedTasks = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Object previous : selected) {
                Object target = previous == task ? retained : previous;
                if (target instanceof LocalGallery)
                    selectedFolders.add(((LocalGallery) target).getDirectory().getAbsoluteFile());
                else if (target instanceof GalleryDownloaderV2) selectedTasks.add((GalleryDownloaderV2) target);
            }
            Set<File> visibleFolders = new HashSet<>();
            Set<GalleryDownloaderV2> visibleTasks = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Object candidate : filter) {
                File folder = itemFolder(candidate);
                if (folder != null) visibleFolders.add(folder);
                if (candidate instanceof GalleryDownloaderV2) visibleTasks.add((GalleryDownloaderV2) candidate);
            }
            ArrayList<Object> visible = new ArrayList<>(filter);
            for (GalleryDownloaderV2 current : galleryDownloaders) {
                File folder = itemFolder(current);
                if ((selectedTasks.contains(current) || folder != null && selectedFolders.contains(folder))
                    && visibleTasks.add(current)) {
                    if (folder != null) visible.removeIf(item -> item instanceof LocalGallery && folder.equals(itemFolder(item)));
                    visible.add(current);
                    if (folder != null) visibleFolders.add(folder);
                }
            }
            for (LocalGallery gallery : dataset) {
                File folder = itemFolder(gallery);
                if (selectedFolders.contains(folder) && visibleFolders.add(folder)) visible.add(gallery);
            }
            boolean retainedOutsideFilter = !visible.equals(filter);
            if (retainedOutsideFilter) {
                sortItems(visible);
                filter = new CopyOnWriteArrayList<>(visible);
            }
            HashMap<Long, Object> selection = new HashMap<>();
            for (int position = 0; position < filter.size(); position++) {
                Object candidate = filter.get(position);
                if (selectedFolders.contains(itemFolder(candidate))
                    || candidate instanceof GalleryDownloaderV2 && selectedTasks.contains(candidate))
                    selection.put(getItemId(position), candidate);
            }
            refreshAfterSelection |= retainedOutsideFilter;
            replaceSelection(selection);
        }
        notifyDataSetChanged();
    }

    @Nullable
    private File itemFolder(Object item) {
        File folder;
        if (item instanceof LocalGallery) folder = ((LocalGallery) item).getDirectory();
        else if (item instanceof GalleryDownloaderV2) {
            GalleryDownloaderV2 task = (GalleryDownloaderV2) item;
            folder = task.getFolder();
            if (folder == null) folder = task.getRepairFolder();
        } else return null;
        return folder == null ? null : folder.getAbsoluteFile();
    }

    @NonNull
    @Override
    protected ViewHolder onCreateMultichoiceViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.entry_layout, parent, false));
    }

    @Override
    public int getItemViewType(int position) {
        return filter.get(position) instanceof LocalGallery ? 0 : 1;
    }

    private void bindGallery(@NonNull final ViewHolder holder, LocalGallery ent) {
        if (holder.flag != null) holder.flag.setVisibility(View.GONE);
        ImageDownloadUtility.loadImage(context, ent.getPage(ent.getMin()), holder.imgView);
        holder.title.setText(ent.getTitle());
        holder.pages.setText(holder.itemView.getContext().getString(R.string.display_integer, ent.getPageCount()));

        holder.title.setOnClickListener(v -> {
            Layout layout = holder.title.getLayout();
            if (layout.getEllipsisCount(layout.getLineCount() - 1) > 0)
                holder.title.setMaxLines(7);
            else if (holder.title.getMaxLines() == 7) holder.title.setMaxLines(3);
            else holder.layout.performClick();
        });

        /*holder.layout.setOnLongClickListener(v -> {
            createContextualMenu(position);
            return true;
        });*/
        holder.stateBadge.bind(ent);
    }

    public void updateColor(int id) {
        if (id < 0) return;
        for (int i = 0; i < filter.size(); i++) {
            Object o = filter.get(i);
            if (!(o instanceof LocalGallery)) continue;
            LocalGallery lg = (LocalGallery) o;
            if (lg.getId() == id) notifyItemChanged(i);
        }
    }

    @Override
    protected void defaultMasterAction(int position) {
        if (position < 0 || filter.size() <= position) return;
        if (filter.get(position) instanceof GalleryDownloaderV2) {
            GalleryCardActions.task(context, (GalleryDownloaderV2) filter.get(position));
            return;
        }
        if (!(filter.get(position) instanceof LocalGallery)) return;
        LocalGallery lg = (LocalGallery) filter.get(position);
        startGallery(context, lg.getDirectory());
        context.setIdGalleryPosition(lg.getId());
    }

    private void bindDownload(@NonNull final ViewHolder holder, int position, GalleryDownloaderV2 downloader) {
        if (holder.stateBadge != null) {
            ImageDownloadUtility.loadImage(context, downloader.getThumbnail(), holder.imgView);
            holder.title.setText(downloader.getTitle());
            if (holder.flag != null) holder.flag.setVisibility(View.GONE);
            holder.stateBadge.bindDownload(downloader);
            return;
        }
        int percentage = downloader.getPercentage();
        //if (!downloader.hasData())return;
        ImageDownloadUtility.loadImage(context, downloader.getThumbnail(), holder.imgView);
        holder.title.setText(downloader.getPathTitle());
        holder.cancelButton.setOnClickListener(v -> removeDownloader(downloader));
        switch (downloader.getStatus()) {
            case FAILED:
                holder.playButton.setImageResource(R.drawable.ic_play);
                holder.playButton.setOnClickListener(v -> showFailure(downloader));
                break;
            case PAUSED:
                holder.playButton.setImageResource(R.drawable.ic_play);
                holder.playButton.setOnClickListener(v -> {
                    downloader.retry();
                    DownloadGalleryV2.startWork(context);
                    notifyItemChanged(position);
                });
                break;
            case DOWNLOADING:
                holder.playButton.setImageResource(R.drawable.ic_pause);
                holder.playButton.setOnClickListener(v -> {
                    downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
                    notifyItemChanged(position);
                });
                break;
            case NOT_STARTED:
                holder.playButton.setImageResource(downloader.isWaitingForRetry() ? R.drawable.ic_pause : R.drawable.ic_play);
                holder.playButton.setOnClickListener(v -> {
                    if (downloader.isWaitingForRetry()) {
                        downloader.setStatus(GalleryDownloaderV2.Status.PAUSED);
                        notifyItemChanged(position);
                    } else DownloadQueue.givePriority(downloader);
                });
                break;
        }
        holder.progress.setText(context.getString(R.string.percentage_format, percentage));
        if (downloader.isWaitingForRetry()) holder.progress.setText(GalleryCardActions.retryDetail(context, downloader));
        else if (downloader.getStatus() == GalleryDownloaderV2.Status.DOWNLOADING
            && downloader.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP)
            holder.progress.setText(downloader.getArchivePhaseLabelResource());
        if (downloader.getStatus() == GalleryDownloaderV2.Status.FAILED) {
            holder.progress.setText(R.string.download_failed);
            holder.progress.setContentDescription(context.getString(failureMessage(downloader)));
            holder.progress.setOnClickListener(view -> showFailure(downloader));
        } else {
            holder.progress.setContentDescription(null);
            holder.progress.setOnClickListener(null);
        }
        holder.playButton.setContentDescription(context.getString(downloader.getStatus() == GalleryDownloaderV2.Status.DOWNLOADING
            || downloader.isWaitingForRetry()
            ? R.string.pause_download : R.string.start_download));
        holder.progress.setVisibility(downloader.getStatus() == GalleryDownloaderV2.Status.NOT_STARTED
            && !downloader.isWaitingForRetry() ? View.GONE : View.VISIBLE);
        holder.progressBar.setProgress(percentage);
        holder.progressBar.setIndeterminate(downloader.getStatus() == GalleryDownloaderV2.Status.NOT_STARTED);
        Global.setTint(context, holder.playButton.getDrawable());
        Global.setTint(context, holder.cancelButton.getDrawable());
    }

    private void removeDownloader(GalleryDownloaderV2 downloader) {
        GalleryCardActions.task(context, downloader);
    }

    private int failureMessage(GalleryDownloaderV2 downloader) {
        return GalleryCardActions.failureMessage(downloader);
    }

    private void showFailure(GalleryDownloaderV2 downloader) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
            .setTitle(R.string.download_failed)
            .setMessage(failureMessage(downloader));
        if (GalleryCardActions.canSwitchToPages(downloader)) {
            builder.setPositiveButton(R.string.download_switch_to_pages,
                (dialog, which) -> DownloadGalleryV2.switchRejectedArchiveToPages(context, downloader));
        } else if (downloader.isArchiveCancellationPending()) {
            builder.setPositiveButton(R.string.stop_download, (dialog, which) ->
                GalleryCardActions.stopDownload(context, downloader));
        } else if (!downloader.hasUnrepresentableRetry()) {
            builder.setPositiveButton(R.string.retry, (dialog, which) -> {
                downloader.retry();
                DownloadGalleryV2.startWork(context);
                notifyDataSetChanged();
            });
        }
        builder.setNegativeButton(R.string.cancel, null).show();
    }

    @Override
    public long getItemId(int position) {
        if (position == -1) return -1;
        Object item = filter.get(position);
        int identity = item instanceof GalleryDownloaderV2
            ? System.identityHashCode(item) : item.hashCode();
        return Objects.hash(identity, position);
    }

    @Override
    public void onBindMultichoiceViewHolder(@NonNull ViewHolder holder, int position) {
        View overflow = holder.itemView.findViewById(R.id.gallery_actions);
        Object item = filter.get(position);
        if (overflow.getTag() != item || getMode() == Mode.SELECTING) {
            GalleryActionSheet.clear(overflow);
            GalleryCardActions.clear(overflow);
        }
        overflow.setTag(item);
        overflow.setVisibility(View.VISIBLE);
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams titleParams =
            (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) holder.title.getLayoutParams();
        titleParams.endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET;
        titleParams.endToStart = R.id.gallery_actions;
        holder.title.setLayoutParams(titleParams);
        overflow.setOnClickListener(view -> {
            if (getMode() != Mode.NORMAL || filter.stream().noneMatch(candidate -> candidate == item)) return;
            if (item instanceof LocalGallery) GalleryActionSheet.show(view, (LocalGallery) item);
            else GalleryCardActions.task(view, (GalleryDownloaderV2) item);
        });
        if (filter.get(position) instanceof LocalGallery)
            bindGallery(holder, (LocalGallery) filter.get(position));
        else
            bindDownload(holder, position, (GalleryDownloaderV2) filter.get(position));
        holder.layout.setContentDescription(holder.title.getText());
    }

    private void showDialogDelete() {
        ArrayList<Object> selected = new ArrayList<>(getSelected());
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        builder.setTitle(R.string.delete_galleries).setMessage(getGalleryTitles(selected));
        builder.setPositiveButton(R.string.yes, (dialog, which) -> {
            deselectAll();
            Set<File> local = new HashSet<>();
            for (Object o : selected) {
                if (o instanceof LocalGallery) {
                    local.add(((LocalGallery) o).getDirectory().getAbsoluteFile());
                } else if (o instanceof GalleryDownloaderV2) {
                    GalleryDownloaderV2 task = (GalleryDownloaderV2) o;
                    DownloadQueue.remove(task, true);
                    if (task.getStatus() == GalleryDownloaderV2.Status.FINISHED) {
                        if (task.getDownloadMode() == GalleryDownloaderV2.DownloadMode.PAGES
                            && task.getFolder() != null) {
                            local.add(task.getFolder().getAbsoluteFile());
                        }
                    } else {
                        task.observeCancellation(completed -> {
                            if (!completed) showDeleteFailed();
                        });
                    }
                }
            }
            if (!local.isEmpty()) new Thread(() -> {
                Set<File> deleted = new HashSet<>();
                for (File folder : local)
                    if (Global.deleteLocalGallery(folder)) deleted.add(folder);
                com.theskyc.nreader.async.database.GalleryStateRepository.invalidateLocalFiles();
                context.runOnUiThread(() -> {
                    if (context.isFinishing() || context.isDestroyed()) return;
                    dataset.removeIf(gallery -> deleted.contains(gallery.getDirectory().getAbsoluteFile()));
                    filter.removeIf(item -> item instanceof LocalGallery
                        && deleted.contains(((LocalGallery) item).getDirectory().getAbsoluteFile()));
                    listRevision.incrementAndGet();
                    notifyDataSetChanged();
                    if (deleted.size() != local.size()) showDeleteFailed();
                });
            }, "delete-local-galleries").start();
        }).setNegativeButton(R.string.no, null).setCancelable(true);
        builder.show();
    }

    private void showDeleteFailed() {
        com.theskyc.nreader.components.feedback.FeedbackCenter.show(context,
            new com.theskyc.nreader.components.feedback.FeedbackMessage(context.getString(R.string.download_cleanup_failed),
                com.theskyc.nreader.components.feedback.FeedbackMessage.Category.ERROR,
                com.theskyc.nreader.components.feedback.FeedbackMessage.Priority.IMPORTANT,
                "delete-local-galleries", 5000, false, null, null));
    }

    private String getAllGalleries() {
        return getGalleryTitles(getSelected());
    }

    private String getGalleryTitles(Iterable<Object> galleries) {
        StringBuilder builder = new StringBuilder();
        for (Object o : galleries) {
            if (o instanceof LocalGallery) builder.append(((LocalGallery) o).getTitle());
            else builder.append(((GalleryDownloaderV2) o).getTitle());
            builder.append('\n');
        }
        return builder.toString();
    }

    private void showDialogPDF() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        builder.setTitle(R.string.create_pdf).setMessage(getAllGalleries());
        builder.setPositiveButton(R.string.yes, (dialog, which) -> {
            for (Object o : getSelected()) {
                if (!(o instanceof LocalGallery)) continue;
                CreatePdfOrZip.startWork(context, (LocalGallery) o, true);
            }
        }).setNegativeButton(R.string.no, null).setCancelable(true);
        builder.show();
    }


    private void showDialogZip() {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context);
        builder.setTitle(R.string.create_zip).setMessage(getAllGalleries());
        builder.setPositiveButton(R.string.yes, (dialog, which) -> {
            for (Object o : getSelected()) {
                if (!(o instanceof LocalGallery)) continue;
                CreatePdfOrZip.startWork(context, (LocalGallery) o, false);
            }
        }).setNegativeButton(R.string.no, null).setCancelable(true);
        builder.show();

    }

    public boolean hasSelectedClass(Class<?> c) {
        for (Object x : getSelected()) if (x.getClass() == c) return true;
        return false;
    }

    @Override
    public int getItemCount() {
        return filter.size();
    }

    public void filterQuery(@Nullable String query) {
        lastQuery = query == null ? "" : query.toLowerCase(Locale.US);
        getFilter().filter(lastQuery);
    }

    @Override
    public Filter getFilter() {
        if (galleryFilter != null) return galleryFilter;
        galleryFilter = new Filter() {
            class VersionedResults extends FilterResults {
                long revision;
                String query;
            }

            @Override
            protected FilterResults performFiltering(CharSequence constraint) {
                String query = constraint == null ? "" : constraint.toString().toLowerCase(Locale.US);
                VersionedResults results = new VersionedResults();
                results.revision = listRevision.get();
                results.query = query;
                results.values = createHash(galleryDownloaders, dataset, query);
                return results;
            }

            @SuppressLint("NotifyDataSetChanged")
            @SuppressWarnings("unchecked")
            @Override
            protected void publishResults(CharSequence constraint, FilterResults results) {
                if (results != null && results.values instanceof CopyOnWriteArrayList) {
                    if (!(results instanceof VersionedResults)
                        || !((VersionedResults) results).query.equals(lastQuery)) return;
                    if (getMode() == Mode.SELECTING) {
                        refreshAfterSelection = true;
                        return;
                    }
                    if (((VersionedResults) results).revision != listRevision.get()) {
                        getFilter().filter(lastQuery);
                        return;
                    }
                    filter = (CopyOnWriteArrayList<Object>) results.values;
                    context.runOnUiThread(() -> notifyDataSetChanged());
                }
            }
        };
        return galleryFilter;
    }

    public void removeObserver() {
        DownloadQueue.removeObserver(observer);
    }

    public void viewRandom() {
        if (dataset.isEmpty()) return;
        int x = Utility.RANDOM.nextInt(dataset.size());
        startGallery(context, dataset.get(x).getDirectory());
    }

    public void sortChanged() {
        listRevision.incrementAndGet();
        sortElements();
        context.runOnUiThread(() -> notifyItemRangeChanged(0, getItemCount()));
    }

    public void startSelected() {
        for (Object o : getSelected()) {
            if (!(o instanceof GalleryDownloaderV2)) continue;
            GalleryDownloaderV2 d = (GalleryDownloaderV2) o;
            if (d.getStatus() == GalleryDownloaderV2.Status.PAUSED || d.getStatus() == GalleryDownloaderV2.Status.FAILED)
                d.retry();
            DownloadGalleryV2.startWork(context);
        }
        context.runOnUiThread(this::notifyDataSetChanged);
    }

    public void pauseSelected() {
        for (Object o : getSelected()) {
            if (!(o instanceof GalleryDownloaderV2)) continue;
            GalleryDownloaderV2 d = (GalleryDownloaderV2) o;
            d.setStatus(GalleryDownloaderV2.Status.PAUSED);
        }
        context.runOnUiThread(this::notifyDataSetChanged);
    }

    public void deleteSelected() {
        showDialogDelete();
    }

    public void zipSelected() {
        showDialogZip();
    }

    public void pdfSelected() {
        showDialogPDF();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView imgView, flag;
        final View overlay;
        final TextView title, pages, progress;
        final ViewGroup layout;
        final ImageButton playButton, cancelButton;
        final ProgressBar progressBar;
        final GalleryStateBadge stateBadge;

        ViewHolder(View v) {
            super(v);
            //Both
            imgView = v.findViewById(R.id.image);
            title = v.findViewById(R.id.title);
            //Local
            pages = v.findViewById(R.id.pages);
            layout = v.findViewById(R.id.master_layout);
            flag = v.findViewById(R.id.flag);
            overlay = v.findViewById(R.id.overlay);
            //Downloader
            progress = itemView.findViewById(R.id.progress);
            progressBar = itemView.findViewById(R.id.progressBar);
            playButton = itemView.findViewById(R.id.playButton);
            cancelButton = itemView.findViewById(R.id.cancelButton);
            stateBadge = v.findViewById(R.id.gallery_state) == null ? null : new GalleryStateBadge(v);
        }
    }
}
