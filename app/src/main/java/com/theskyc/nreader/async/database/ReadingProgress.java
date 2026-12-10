// NReader modifications by TheSkyC (2026); see NOTICE.
package com.theskyc.nreader.async.database;

import com.theskyc.nreader.components.classes.ReadingPosition;
import com.theskyc.nreader.api.source.SourceId;
import com.theskyc.nreader.api.source.UnitKey;
import com.theskyc.nreader.api.source.WorkKey;
import com.theskyc.nreader.utility.LogUtility;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.io.IOException;
import java.util.Collections;
import java.util.List;

public final class ReadingProgress {
    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Object storageLock = new Object();
    private static final AtomicLong generation = new AtomicLong();

    private ReadingProgress() {}

    public static final class Snapshot {
        public final ReadingPosition position;
        public final boolean available;
        private final long version;

        private Snapshot(ReadingPosition position, boolean available, long version) {
            this.position = position;
            this.available = available;
            this.version = version;
        }

        public boolean isCurrent() {
            return version == generation.get();
        }
    }

    public static final class UnitSnapshot {
        public final UnitKey unitKey;
        public final ReadingPosition position;
        public final long updatedAt;

        UnitSnapshot(UnitKey unitKey, ReadingPosition position, long updatedAt) {
            this.unitKey = unitKey;
            this.position = position;
            this.updatedAt = updatedAt;
        }
    }

    public static void save(int id, ReadingPosition position) {
        if (id <= 0) return;
        save(UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, Integer.toString(id))), position);
    }

    public static void save(UnitKey unitKey, ReadingPosition position) {
        final long scheduledGeneration = generation.get();
        executor.execute(() -> {
            synchronized (storageLock) {
                if (scheduledGeneration != generation.get()) return;
                try {
                    Queries.ReadingProgressTable.insert(unitKey, position);
                } catch (RuntimeException exception) {
                    LogUtility.e("Unable to save reading position", exception);
                }
            }
        });
    }

    public static void load(int id, Consumer<ReadingPosition> result) {
        loadSnapshot(id, snapshot -> result.accept(snapshot.position));
    }

    public static void loadSnapshot(int id, Consumer<Snapshot> result) {
        if (id <= 0) {
            loadSnapshot(null, result);
            return;
        }
        loadSnapshot(UnitKey.defaultUnit(new WorkKey(SourceId.NHENTAI, Integer.toString(id))), result);
    }

    public static void loadSnapshot(UnitKey unitKey, Consumer<Snapshot> result) {
        long requestedGeneration = generation.get();
        executor.execute(() -> {
            ReadingPosition position = null;
            boolean available = false;
            try {
                synchronized (storageLock) {
                    if (requestedGeneration == generation.get()) {
                        if (unitKey != null) position = Queries.ReadingProgressTable.fromUnit(unitKey);
                        available = true;
                    }
                }
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to load reading position", exception);
            }
            result.accept(new Snapshot(position, available, requestedGeneration));
        });
    }

    public static void loadForWork(WorkKey workKey, Consumer<List<UnitSnapshot>> result) {
        long requestedGeneration = generation.get();
        executor.execute(() -> {
            List<UnitSnapshot> positions = Collections.emptyList();
            try {
                synchronized (storageLock) {
                    if (requestedGeneration == generation.get())
                        positions = Queries.ReadingProgressTable.forWork(workKey);
                }
            } catch (RuntimeException exception) {
                LogUtility.e("Unable to load reading positions for work", exception);
            }
            result.accept(positions);
        });
    }

    public static void restore(RestoreAction action) throws IOException {
        synchronized (storageLock) {
            generation.incrementAndGet();
            try {
                action.run();
            } finally {
                generation.incrementAndGet();
            }
        }
    }

    public interface RestoreAction {
        void run() throws IOException;
    }
}
