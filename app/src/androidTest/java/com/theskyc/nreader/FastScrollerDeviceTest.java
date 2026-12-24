package com.theskyc.nreader;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.theskyc.nreader.async.database.DatabaseHelper;
import com.theskyc.nreader.settings.Database;
import com.theskyc.nreader.settings.Global;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(AndroidJUnit4.class)
public class FastScrollerDeviceTest {
    @Test public void rowActionAndEdgeDragBothWorkWhenThumbOverlapsRow() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        assertTrue(context.getPackageName().endsWith(".tagbenchmark"));
        Database.setDatabase(new DatabaseHelper(context).getWritableDatabase());
        Global.initFromShared(context);
        SearchActivity activity = (SearchActivity) instrumentation.startActivitySync(
            new Intent(context, SearchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicInteger clicks = new AtomicInteger();
        AtomicReference<RecyclerView> recyclerRef = new AtomicReference<>();
        try {
            instrumentation.runOnMainSync(() -> {
                RecyclerView recycler = new RecyclerView(activity);
                recyclerRef.set(recycler);
                recycler.setLayoutManager(new LinearLayoutManager(activity));
                recycler.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                    @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
                        View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.entry_history, parent, false);
                        row.findViewById(R.id.edit).setOnClickListener(view -> clicks.incrementAndGet());
                        return new RecyclerView.ViewHolder(row) { };
                    }
                    @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) { }
                    @Override public int getItemCount() { return 100; }
                });
                activity.setContentView(recycler);
                Global.applyFastScroller(recycler);
            });
            RecyclerView recycler = recyclerRef.get();
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> recycler.scrollBy(0, 1));
            SystemClock.sleep(300);
            int[] actionPosition = new int[2];
            int[] recyclerPosition = new int[2];
            int[] actionSize = new int[2];
            instrumentation.runOnMainSync(() -> {
                View action = recycler.getChildAt(0).findViewById(R.id.edit);
                action.getLocationOnScreen(actionPosition);
                actionSize[0] = action.getWidth();
                actionSize[1] = action.getHeight();
                recycler.getLocationOnScreen(recyclerPosition);
            });
            float y = actionPosition[1] + actionSize[1] / 2f;
            tap(instrumentation, actionPosition[0] + actionSize[0] / 2f, y);
            assertEquals("The row action must receive a tap beside the thumb", 1, clicks.get());
            int before = recycler.computeVerticalScrollOffset();
            float edgeX = recyclerPosition[0] + recycler.getWidth() - 2;
            long now = SystemClock.uptimeMillis();
            send(instrumentation, now, now, MotionEvent.ACTION_DOWN, edgeX, y);
            send(instrumentation, now, now + 100, MotionEvent.ACTION_MOVE, edgeX, y + 300);
            send(instrumentation, now, now + 150, MotionEvent.ACTION_UP, edgeX, y + 300);
            instrumentation.waitForIdleSync();
            assertTrue("Dragging the edge must still scroll", recycler.computeVerticalScrollOffset() > before);
        } finally {
            instrumentation.runOnMainSync(activity::finishAndRemoveTask);
        }
    }

    private static void tap(Instrumentation instrumentation, float x, float y) {
        long now = SystemClock.uptimeMillis();
        send(instrumentation, now, now, MotionEvent.ACTION_DOWN, x, y);
        send(instrumentation, now, now + 20, MotionEvent.ACTION_UP, x, y);
        instrumentation.waitForIdleSync();
    }

    private static void send(Instrumentation instrumentation, long down, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
        try {
            instrumentation.sendPointerSync(event);
        } finally {
            event.recycle();
        }
    }
}
