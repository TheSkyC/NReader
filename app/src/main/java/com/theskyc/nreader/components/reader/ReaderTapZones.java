package com.theskyc.nreader.components.reader;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class ReaderTapZones {
    public static final int READER_TAP_CONTROLS = 0;
    public static final int READER_TAP_EDGE = 1;
    public static final int READER_TAP_NONE = 2;

    private static final float LEFT_EDGE_END = .2f;
    private static final float RIGHT_EDGE_START = 1f - LEFT_EDGE_END;
    private static final List<Region> CONTROLS = Collections.singletonList(new Region(0f, 1f, Action.CONTROLS));
    private static final List<Region> NO_ACTION = Collections.singletonList(new Region(0f, 1f, Action.NONE));
    private static final List<Region> CENTER_ONLY = split(Action.NONE, Action.NONE);
    private static final List<Region> LEFT_TO_RIGHT = split(Action.PREVIOUS, Action.NEXT);
    private static final List<Region> RIGHT_TO_LEFT = split(Action.NEXT, Action.PREVIOUS);

    private ReaderTapZones() {}

    public enum Action { PREVIOUS, CONTROLS, NEXT, NONE }

    public static final class Region {
        public final float start;
        public final float end;
        public final Action action;

        private Region(float start, float end, Action action) {
            this.start = start;
            this.end = end;
            this.action = action;
        }
    }

    private static List<Region> split(Action left, Action right) {
        return Collections.unmodifiableList(Arrays.asList(new Region(0f, LEFT_EDGE_END, left),
            new Region(LEFT_EDGE_END, RIGHT_EDGE_START, Action.CONTROLS), new Region(RIGHT_EDGE_START, 1f, right)));
    }

    public static List<Region> regions(int mode, boolean controlsHidden, boolean autoScrolling, boolean rtl) {
        if (autoScrolling) return CONTROLS;
        if (mode == READER_TAP_EDGE) return rtl ? RIGHT_TO_LEFT : LEFT_TO_RIGHT;
        if (mode == READER_TAP_NONE) return controlsHidden ? CENTER_ONLY : NO_ACTION;
        return CONTROLS;
    }

    public static Action actionAt(int mode, boolean controlsHidden, boolean autoScrolling, boolean rtl, float x) {
        List<Region> regions = regions(mode, controlsHidden, autoScrolling, rtl);
        Region first = regions.get(0);
        if (regions.size() == 1 || x < first.end) return first.action;
        Region last = regions.get(2);
        return x > last.start ? last.action : regions.get(1).action;
    }
}
