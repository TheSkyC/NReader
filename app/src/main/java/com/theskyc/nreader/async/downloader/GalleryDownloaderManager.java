// Modified for NReader by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.downloader;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;

import androidx.core.app.NotificationCompat;

import com.theskyc.nreader.GalleryActivity;
import com.theskyc.nreader.R;
import com.theskyc.nreader.api.components.Gallery;
import com.theskyc.nreader.settings.Global;
import com.theskyc.nreader.settings.NotificationSettings;

import java.util.ConcurrentModificationException;
import java.util.Locale;

public class GalleryDownloaderManager {
    private final int notificationId = NotificationSettings.getNotificationId();
    private final GalleryDownloaderV2 downloaderV2;
    private final Context context;
    private NotificationCompat.Builder notification;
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
            if (downloader.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP)
                notification.setContentText(context.getString(downloader.getArchivePhaseLabelResource()));
            notificationUpdate();
        }

        @Override
        public void triggerEndDownload(GalleryDownloaderV2 downloader) {
            endNotification();
            addClickListener();
            notificationUpdate();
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

    private void addClickListener() {
        Intent notifyIntent = new Intent(context, GalleryActivity.class);
        notifyIntent.putExtra(context.getPackageName() + ".GALLERY", downloaderV2.localGallery());
        notifyIntent.putExtra(context.getPackageName() + ".ISLOCAL", true);
        notifyIntent.setAction(context.getPackageName() + ".DOWNLOAD_COMPLETE." + downloaderV2.getId());
        // Create the PendingIntent

        PendingIntent notifyPendingIntent = PendingIntent.getActivity(
            context, notificationId, notifyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        notification.setContentIntent(notifyPendingIntent);
    }

    public GalleryDownloaderV2 downloader() {
        return downloaderV2;
    }

    private void endNotification() {
        //notification=new NotificationCompat.Builder(context.getApplicationContext(), Global.CHANNEL_ID1);
        //notification.setOnlyAlertOnce(true).setSmallIcon(R.drawable.ic_check).setAutoCancel(true);
        hidePercentage();
        if (downloaderV2.getStatus() != GalleryDownloaderV2.Status.CANCELED) {
            notification.setSmallIcon(R.drawable.ic_check);
            notification.setContentTitle(String.format(Locale.US, context.getString(R.string.completed_format), gallery.getTitle()));
        } else {
            notification.setSmallIcon(R.drawable.ic_close);
            notification.setContentTitle(String.format(Locale.US, context.getString(R.string.cancelled_format), gallery.getTitle()));
        }
    }

    private void hidePercentage() {
        setPercentage(0, 0);
    }

    private void setPercentage(int reach, int total) {
        boolean indeterminate = downloaderV2.getDownloadMode() == GalleryDownloaderV2.DownloadMode.ARCHIVE_ZIP
            && downloaderV2.getArchivePhase() != GalleryDownloaderV2.ArchivePhase.PUBLISHING;
        notification.setProgress(total, reach, indeterminate);
    }

    private void prepareNotification() {
        notification = new NotificationCompat.Builder(context.getApplicationContext(), Global.CHANNEL_ID1);
        notification.setOnlyAlertOnce(true)

            .setContentTitle(String.format(Locale.US, context.getString(R.string.downloading_format), gallery.getTitle()))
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
