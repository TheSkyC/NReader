package com.theskyc.nreader.api.local;

import com.theskyc.nreader.LocalActivity;
import com.theskyc.nreader.adapters.LocalAdapter;
import com.theskyc.nreader.components.ThreadAsyncTask;
import com.theskyc.nreader.utility.LogUtility;

import java.io.File;
import java.util.ArrayList;

public class FakeInspector extends ThreadAsyncTask<LocalActivity, LocalActivity, LocalActivity> {
    private final ArrayList<LocalGallery> galleries;
    private final ArrayList<String> invalidPaths;
    private LocalAdapter localAdapter;
    private final File folder;
    private boolean readFailed;

    public FakeInspector(LocalActivity activity, File folder) {
        super(activity);
        this.folder = new File(folder, "Download");
        galleries = new ArrayList<>();
        invalidPaths = new ArrayList<>();
    }


    @Override
    protected LocalActivity doInBackground(LocalActivity activity) {
        localAdapter = new LocalAdapter(activity, new ArrayList<>());
        activity.setScannedAdapter(this, localAdapter);
        if (!this.folder.exists()) return activity;
        File[] files = folder.listFiles();
        if (files == null) {
            readFailed = true;
            return activity;
        }
        for (File f : files) if (f.isDirectory()) createGallery(f);
        for (String x : invalidPaths) LogUtility.d("Invalid path: " + x);
        localAdapter.addGalleries(galleries);
        galleries.clear();
        return activity;
    }

    @Override
    protected void onPostExecute(LocalActivity activity) {
        activity.onDownloadsScanned(this, readFailed);
    }

    private void createGallery(final File file) {
        LocalGallery lg = new LocalGallery(file, false);
        if (lg.isValid()) {
            galleries.add(lg);
            if (galleries.size() == 50){
                localAdapter.addGalleries(galleries);
                galleries.clear();
            }
        } else {
            LogUtility.e(lg);
            invalidPaths.add(file.getAbsolutePath());
        }
    }
}
