package com.theskyc.nreader.settings.search;

import android.icu.lang.UCharacter;
import android.icu.text.BreakIterator;

import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

public final class SettingsSearchIndex {
    public static final int MAX_QUERY_LENGTH = 128;

    public static final class Range {
        public final int start;
        public final int end;

        Range(int start, int end) {
            this.start = start;
            this.end = end;
        }
    }

    public static final class Match {
        public final SettingsSearchCatalog.Entry entry;
        public final List<Range> titleRanges;
        public final List<Range> pathRanges;
        public final boolean related;
        private final int rank;
        private final int position;

        Match(SettingsSearchCatalog.Entry entry, int rank, int position, List<Range> titleRanges,
              List<Range> pathRanges) {
            this.entry = entry;
            this.rank = rank;
            this.position = position;
            this.titleRanges = titleRanges;
            this.pathRanges = pathRanges;
            this.related = rank >= 50;
        }
    }

    private static final class Text {
        final String value;
        final int[] starts;
        final int[] ends;

        Text(String text, BreakIterator boundaries) {
            StringBuilder normalized = new StringBuilder();
            List<Integer> starts = new ArrayList<>();
            List<Integer> ends = new ArrayList<>();
            boundaries.setText(text);
            int start = boundaries.first();
            for (int end = boundaries.next(); end != BreakIterator.DONE; end = boundaries.next()) {
                String part = normalize(text.substring(start, end));
                for (int index = 0; index < part.length(); index++) {
                    normalized.append(part.charAt(index));
                    starts.add(start);
                    ends.add(end);
                }
                start = end;
            }
            value = normalized.toString();
            this.starts = new int[starts.size()];
            this.ends = new int[ends.size()];
            for (int index = 0; index < starts.size(); index++) {
                this.starts[index] = starts.get(index);
                this.ends[index] = ends.get(index);
            }
        }

        Range range(int start, int length) {
            return new Range(starts[start], ends[start + length - 1]);
        }
    }

    private static final class Document {
        final SettingsSearchCatalog.Entry entry;
        final Text title;
        final Text path;
        final String summary;

        Document(SettingsSearchCatalog.Entry entry, BreakIterator boundaries) {
            this.entry = entry;
            title = new Text(entry.title, boundaries);
            path = new Text(entry.path, boundaries);
            summary = normalize(entry.summary);
        }
    }

    private final List<Document> documents = new ArrayList<>();

    public SettingsSearchIndex(List<SettingsSearchCatalog.Entry> entries) {
        BreakIterator boundaries = BreakIterator.getCharacterInstance(Locale.ROOT);
        for (SettingsSearchCatalog.Entry entry : entries) documents.add(new Document(entry, boundaries));
    }

    public List<Match> search(String input, Predicate<SettingsSearchCatalog.Entry> visible) {
        if (input.length() > MAX_QUERY_LENGTH) return Collections.emptyList();
        String query = normalize(input).trim();
        if (query.isEmpty()) return Collections.emptyList();
        List<Match> matches = new ArrayList<>();
        for (Document document : documents) {
            if (!visible.test(document.entry)) continue;
            Match match = match(document, query);
            if (match != null) matches.add(match);
        }
        matches.sort(Comparator.comparingInt((Match match) -> match.rank).thenComparingInt(match -> match.position));
        return matches;
    }

    @Nullable
    private static Match match(Document document, String query) {
        int titlePosition = document.title.value.indexOf(query);
        if (titlePosition >= 0) {
            int rank = document.title.value.equals(query) ? 0 : titlePosition == 0 ? 10 : 20;
            return new Match(document.entry, rank, titlePosition,
                Collections.singletonList(document.title.range(titlePosition, query.length())), Collections.emptyList());
        }
        if (query.length() >= 2 && document.summary.contains(query)) {
            return new Match(document.entry, 50, 0, Collections.emptyList(), Collections.emptyList());
        }
        return null;
    }

    static String normalize(String text) {
        return UCharacter.foldCase(Normalizer.normalize(text, Normalizer.Form.NFKC), true);
    }
}
