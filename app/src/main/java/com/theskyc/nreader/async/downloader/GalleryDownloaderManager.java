// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.theskyc.nreader.WorkDetailHostActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.api.local.LocalGallery;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.WorkDetailRoute;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.NotificationSettings;

import java.util.ConcurrentModificationException;

public class GalleryDownloaderManager {
    private final int notificationId = NotificationSettings.getNotificationId();
    private final GalleryDownloaderV2 downloaderV2;
    private final Context context;
    private NotificationCompat.Builder notification;
    private int archivePhaseLabel;
    private Gallery gallery;

    private final DownloadObserver observer = new DownloadObserver() {
        @Override
        public void triggerStartDownload(GalleryDownloaderV2 downloader) {
            gallery = downloader.getGallery();
            prepareNotification();
            notificationUpdate();
        }

        @Override
        public void triggerUpdateProgress(GalleryDownloaderV2 downloader, int reach, int total) {
            setPercentage(reach, total);
            if (downloader.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP) {
                int label = downloader.getArchivePhaseLabelResource();
                if (label != archivePhaseLabel) {
                    Context languageContext = ContextCompat.getContextForLanguage(context);
                    notification.setContentTitle(languageContext.getString(R.string.downloading_format, gallery.getTitle()))
                        .setContentText(languageContext.getString(label));
                    archivePhaseLabel = label;
                }
            }
            notificationUpdate();
        }

        @Override
        public void triggerEndDownload(GalleryDownloaderV2 downloader) {
            // Android can throttle updates to the progress notification during archive publishing.
            cancelNotification();
            int completionId = NotificationSettings.getNotificationId();
            NotificationCompat.Builder completion = new NotificationCompat.Builder(context, Global.CHANNEL_ID1)
                .setSilent(true)
                .setAutoCancel(true)
                .setSmallIcon(R.drawable.ic_check)
                .setContentTitle(ContextCompat.getContextForLanguage(context)
                    .getString(R.string.completed_format, gallery.getTitle()))
                .setContentIntent(createCompletionIntent(completionId));
            NotificationSettings.notify(context, completionId, completion.build());
            DownloadQueue.remove(downloader, false);
        }

        @Override
        public void triggerCancelDownload(GalleryDownloaderV2 downloader) {
            cancelNotification();
        }

        @Override
        public void triggerPauseDownload(GalleryDownloaderV2 downloader) {
            cancelNotification();
        }
    };

    public GalleryDownloaderManager(Context context, Gallery gallery, int start, int end) {
        this(context, gallery, start, end, false);
    }

    public GalleryDownloaderManager(Context context, Gallery gallery, int start, int end, boolean archive) {
        this.context = context.getApplicationContext();
        this.gallery = gallery;
        this.downloaderV2 = new GalleryDownloaderV2(context, gallery, start, end);
        if (archive) this.downloaderV2.configureArchiveDownload();
        this.downloaderV2.addObserver(observer);
    }

    public GalleryDownloaderManager(Context context, String title, Uri thumbnail, int id) {
        this.context = context.getApplicationContext();
        this.downloaderV2 = new GalleryDownloaderV2(context, title, thumbnail, id);
        this.downloaderV2.addObserver(observer);
    }

    private GalleryDownloaderManager(Context context, GalleryDownloaderV2 downloader) {
        this.context = context.getApplicationContext();
        this.downloaderV2 = downloader;
        this.gallery = downloader.getGallery();
        downloader.addObserver(observer);
    }

    public static GalleryDownloaderManager restore(Context context, Cursor cursor) {
        return new GalleryDownloaderManager(context, GalleryDownloaderV2.restore(context, cursor));
    }

    private void cancelNotification() {
        NotificationSettings.cancel(notificationId);
    }

    private PendingIntent createCompletionIntent(int completionId) {
        LocalGallery localGallery = downloaderV2.localGallery();
        Intent notifyIntent = new Intent(context, WorkDetailHostActivity.class);
        new WorkDetailRoute(new WorkKey(SourceId.NHENTAI,
            Integer.toString(localGallery.getId())), null, null).writeTo(notifyIntent);
        notifyIntent.putExtra(context.getPackageName() + ".GALLERY", localGallery);
        notifyIntent.putExtra(context.getPackageName() + ".ISLOCAL", true);
        notifyIntent.setAction(context.getPackageName() + ".DOWNLOAD_COMPLETE." + downloaderV2.getId());
        return PendingIntent.getActivity(
            context, completionId, notifyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
    }

    public GalleryDownloaderV2 downloader() {
        return downloaderV2;
    }

    private void setPercentage(int reach, int total) {
        boolean indeterminate = downloaderV2.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP
            && downloaderV2.getArchivePhase() != GalleryDownloaderV2.ArchivePhase.PUBLISHING;
        notification.setProgress(total, reach, indeterminate);
    }

    private void prepareNotification() {
        archivePhaseLabel = 0;
        notification = new NotificationCompat.Builder(context.getApplicationContext(), Global.CHANNEL_ID1);
        notification.setOnlyAlertOnce(true)

            .setContentTitle(ContextCompat.getContextForLanguage(context)
                .getString(R.string.downloading_format, gallery.getTitle()))
            .setProgress(gallery.getPageCount(), 0, false)
            .setSmallIcon(R.drawable.ic_file);
        setPercentage(0, 1);
    }


    private synchronized void notificationUpdate() {
        try {
            NotificationSettings.notify(context, notificationId, notification.build());
        } catch (NullPointerException | ConcurrentModificationException ignore) {
        }
    }

}
