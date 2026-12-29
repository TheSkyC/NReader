package com.theskyc.nreader.settings.search;

import android.content.Context;
import android.icu.lang.UCharacter;
import android.icu.text.BreakIterator;

import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;

public final class SettingsSearchIndex {
    public static final int MAX_QUERY_LENGTH = 128;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern PINYIN = Pattern.compile("[a-z]+");
    private static final Pattern SPELLING_WORD = Pattern.compile("[a-z]{5,32}");
    private static final int CROSS_RANK = 38;

    public static final class Range {
        public final int start;
        public final int end;

        Range(int start, int end) {
            this.start = start;
            this.end = end;
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Range)) return false;
            Range range = (Range) other;
            return start == range.start && end == range.end;
        }

        @Override public int hashCode() {
            return 31 * start + end;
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
        final List<String> aliases;
        final List<String> alternateTitles;
        final List<Pronunciation> pronunciations = new ArrayList<>();
        final List<SettingsSearchPinyin.Run> titlePinyin;
        final List<SettingsSearchPinyin.Run> pathPinyin;
        final List<SettingsSearchPinyin.Run> alternatePinyin = new ArrayList<>();

        Document(SettingsSearchCatalog.Entry entry, BreakIterator boundaries, SettingsSearchTerms terms) {
            this.entry = entry;
            title = new Text(entry.title, boundaries);
            path = new Text(entry.path, boundaries);
            summary = normalize(entry.summary);
            aliases = new ArrayList<>();
            for (String alias : SettingsSearchTerms.aliases(entry.titleResource)) aliases.add(normalize(alias));
            alternateTitles = terms.alternateTitles(entry);
            titlePinyin = terms.pinyinRuns(title.value);
            pathPinyin = terms.pinyinRuns(path.value);
            for (String alternate : alternateTitles) alternatePinyin.addAll(terms.pinyinRuns(alternate));
            for (String alias : aliases) alternatePinyin.addAll(terms.pinyinRuns(alias));
            for (SettingsSearchTerms.Reading reading : terms.readings) {
                for (int start = title.value.indexOf(reading.text); start >= 0;
                     start = title.value.indexOf(reading.text, start + reading.text.length())) {
                    pronunciations.add(new Pronunciation(reading, title, start));
                }
            }
        }
    }

    private static final class Pronunciation {
        final SettingsSearchTerms.Reading reading;
        final Text title;
        final int start;

        Pronunciation(SettingsSearchTerms.Reading reading, Text title, int start) {
            this.reading = reading;
            this.title = title;
            this.start = start;
        }

        @Nullable WordHit match(String query, String romanized) {
            for (String variant : reading.variants) {
                if (variant.equals(query) || variant.equals(romanized)) {
                    return new WordHit(16, start, List.of(title.range(start, reading.text.length())));
                }
            }
            return null;
        }
    }

    private static final class WordHit {
        final int rank;
        final int position;
        final List<Range> ranges;

        WordHit(int rank, int position, List<Range> ranges) {
            this.rank = rank;
            this.position = position;
            this.ranges = ranges;
        }
    }

    private final List<Document> documents = new ArrayList<>();
    private final Map<String, SettingsSearchCatalog.Entry> byId = new HashMap<>();

    public SettingsSearchIndex(List<SettingsSearchCatalog.Entry> entries) {
        this(entries, SettingsSearchTerms.EMPTY);
    }

    private SettingsSearchIndex(List<SettingsSearchCatalog.Entry> entries, SettingsSearchTerms terms) {
        BreakIterator boundaries = BreakIterator.getCharacterInstance(Locale.ROOT);
        for (SettingsSearchCatalog.Entry entry : entries) {
            documents.add(new Document(entry, boundaries, terms));
            byId.put(entry.id(), entry);
        }
    }

    public static SettingsSearchIndex load(Context context) {
        return new SettingsSearchIndex(SettingsSearchCatalog.load(context.getResources()), SettingsSearchTerms.load(context));
    }

    @Nullable public Match lookup(String id, Predicate<SettingsSearchCatalog.Entry> visible) {
        SettingsSearchCatalog.Entry entry = byId.get(id);
        return entry != null && visible.test(entry) ? new Match(entry, 0, 0, List.of(), List.of()) : null;
    }

    public static boolean isBlankQuery(String input) {
        return normalize(input).trim().isEmpty();
    }

    @Nullable
    public String suggest(String input, Predicate<SettingsSearchCatalog.Entry> visible) {
        String query = normalize(input).trim();
        if (!SPELLING_WORD.matcher(query).matches()) return null;
        String candidate = null;
        SettingsSearchCatalog.Entry destination = null;
        for (Document document : documents) {
            if (!visible.test(document.entry)) continue;
            List<String> variants = new ArrayList<>(document.aliases);
            variants.add(document.title.value);
            for (Pronunciation pronunciation : document.pronunciations) {
                Collections.addAll(variants, pronunciation.reading.variants);
            }
            for (String variant : variants) {
                if (!SPELLING_WORD.matcher(variant).matches() || !oneEdit(query, variant)) continue;
                if (candidate != null && (!candidate.equals(variant) || destination != document.entry)) return null;
                candidate = variant;
                destination = document.entry;
            }
        }
        return candidate;
    }

    private static boolean oneEdit(String query, String candidate) {
        if (query.equals(candidate) || Math.abs(query.length() - candidate.length()) > 1) return false;
        String shorter = query.length() <= candidate.length() ? query : candidate;
        String longer = shorter == query ? candidate : query;
        int offset = 0;
        while (offset < shorter.length() && shorter.charAt(offset) == longer.charAt(offset)) offset++;
        if (shorter.length() < longer.length()) return shorter.regionMatches(offset, longer, offset + 1, shorter.length() - offset);
        if (shorter.regionMatches(offset + 1, longer, offset + 1, shorter.length() - offset - 1)) return true;
        return offset + 1 < shorter.length() && shorter.charAt(offset) == longer.charAt(offset + 1)
            && shorter.charAt(offset + 1) == longer.charAt(offset)
            && shorter.regionMatches(offset + 2, longer, offset + 2, shorter.length() - offset - 2);
    }

    public List<Match> search(String input, Predicate<SettingsSearchCatalog.Entry> visible) {
        if (input.length() > MAX_QUERY_LENGTH) return Collections.emptyList();
        String query = WHITESPACE.matcher(normalize(input).trim()).replaceAll(" ");
        if (query.isEmpty()) return Collections.emptyList();
        String[] words = query.split(" ");
        String romanized = romanize(query);
        String[] romanizedWords = new String[words.length];
        for (int index = 0; index < words.length; index++) romanizedWords[index] = romanize(words[index]);
        List<Match> matches = new ArrayList<>();
        for (Document document : documents) {
            if (!visible.test(document.entry)) continue;
            Match match = match(document, query, romanized, words, romanizedWords);
            if (match != null) matches.add(match);
        }
        matches.sort(Comparator.comparingInt((Match match) -> match.rank).thenComparingInt(match -> match.position));
        return matches;
    }

    @Nullable
    private static Match match(Document document, String query, String romanized, String[] words, String[] romanizedWords) {
        WordHit direct = titleHit(document, query, romanized);
        Match multi = words.length > 1 ? matchWords(document, words, romanizedWords) : null;
        WordHit cross = words.length == 1 && (direct == null || direct.rank >= CROSS_RANK)
            ? cross(document, query) : null;
        WordHit best = better(direct, cross);
        if (multi != null && (best == null || multi.rank < best.rank)) return multi;
        if (best != null) {
            return new Match(document.entry, best.rank, best.position, best.ranges, List.of());
        }
        int minimumSummaryLength = PINYIN.matcher(query).matches() ? 3 : 2;
        if (query.codePointCount(0, query.length()) >= minimumSummaryLength && document.summary.contains(query)) {
            return new Match(document.entry, 50, 0, List.of(), List.of());
        }
        return null;
    }

    @Nullable
    private static WordHit titleHit(Document document, String query, String romanized) {
        WordHit best = null;
        int position = document.title.value.indexOf(query);
        if (position >= 0) {
            best = new WordHit(contiguousRank(document.title.value, query, position), position,
                List.of(document.title.range(position, query.length())));
            if (best.rank <= 10) return best;
        }
        for (String alternate : document.alternateTitles) {
            int alternatePosition = alternate.indexOf(query);
            if (alternatePosition >= 0) {
                best = better(best, new WordHit(contiguousRank(alternate, query, alternatePosition) + 1,
                    alternatePosition, List.of()));
            }
        }
        if (position < 0 && document.aliases.contains(query)) best = better(best, new WordHit(15, 0, List.of()));
        for (Pronunciation pronunciation : document.pronunciations) {
            best = better(best, pronunciation.match(query, romanized));
        }
        if (romanized.length() >= 2 && PINYIN.matcher(romanized).matches()) {
            best = better(best, pinyinHit(document.titlePinyin, document.title, romanized, 0));
            best = better(best, pinyinHit(document.alternatePinyin, null, romanized, 3));
        }
        return best;
    }

    @Nullable
    private static WordHit pinyinHit(List<SettingsSearchPinyin.Run> runs, @Nullable Text displayed,
                                    String query, int penalty) {
        WordHit best = null;
        for (SettingsSearchPinyin.Run run : runs) {
            SettingsSearchPinyin.Hit hit = run.match(query);
            if (hit == null) continue;
            List<Range> ranges = displayed == null ? List.of() : List.of(displayed.range(hit.start, hit.end - hit.start));
            best = better(best, new WordHit(hit.rank + penalty, hit.start, ranges));
        }
        return best;
    }

    private static int contiguousRank(String title, String query, int position) {
        if (title.equals(query)) return 0;
        if (position == 0) return 10;
        return Character.isLetterOrDigit(title.codePointBefore(position)) ? 24 : 12;
    }

    @Nullable
    private static Match matchWords(Document document, String[] words, String[] romanizedWords) {
        List<Range> titleRanges = new ArrayList<>();
        List<Range> pathRanges = new ArrayList<>();
        int position = 0;
        int rank = 18;
        for (int index = 0; index < words.length; index++) {
            String word = words[index];
            WordHit title = titleHit(document, word, romanizedWords[index]);
            if (title != null) {
                titleRanges.addAll(title.ranges);
                rank = Math.max(rank, title.rank >= 30 ? title.rank : 18);
                position += title.position;
            } else {
                int pathPosition = document.path.value.indexOf(word);
                if (pathPosition >= 0) {
                    pathRanges.add(document.path.range(pathPosition, word.length()));
                    position += pathPosition;
                } else {
                    String reading = romanizedWords[index];
                    WordHit path = PINYIN.matcher(reading).matches()
                        ? pinyinHit(document.pathPinyin, document.path, reading, 0) : null;
                    if (path == null) return null;
                    pathRanges.addAll(path.ranges);
                    position += path.position;
                    rank = Math.max(rank, path.rank);
                }
            }
        }
        if (pathRanges.size() == words.length) return null;
        if (!pathRanges.isEmpty()) rank = Math.max(30 + pathRanges.size(), rank);
        return new Match(document.entry, rank, position, titleRanges, pathRanges);
    }

    @Nullable
    private static WordHit cross(Document document, String query) {
        int[] letters = query.codePoints().toArray();
        if (letters.length < 3) return null;
        WordHit best = cross(document.title.value, letters, document.title);
        for (String alias : document.aliases) best = better(best, cross(alias, letters, null));
        return best;
    }

    @Nullable
    private static WordHit cross(String candidate, int[] letters, @Nullable Text title) {
        if (candidate.length() < letters.length || candidate.indexOf(letters[0]) < 0
            || candidate.indexOf(letters[letters.length - 1]) < 0) return null;
        int[] points = candidate.codePoints().toArray();
        if (points.length < letters.length) return null;
        int[][] ends = new int[letters.length][points.length];
        int last = letters.length - 1;
        for (int position = last; position < points.length; position++) {
            if (points[position] == letters[last]) ends[last][position] = position + 1;
        }
        // Each cell is the earliest exclusive end of a complete suffix from this position.
        for (int letter = last - 1; letter >= 0; letter--) {
            for (int position = letter; position < points.length - (last - letter); position++) {
                if (points[position] != letters[letter]) continue;
                for (int next = position + 1; next < points.length && next <= position + 3; next++) {
                    int end = ends[letter + 1][next];
                    if (end > 0 && (ends[letter][position] == 0 || end < ends[letter][position])) {
                        ends[letter][position] = end;
                    }
                }
            }
        }
        int first = -1;
        int shortest = Integer.MAX_VALUE;
        for (int position = 0; position < points.length; position++) {
            int end = ends[0][position];
            if (end > 0 && end - position < shortest) {
                first = position;
                shortest = end - position;
            }
        }
        if (first < 0) return null;
        if (title == null) return new WordHit(CROSS_RANK, shortest, List.of());

        List<Range> ranges = new ArrayList<>(letters.length);
        int position = first;
        int end = ends[0][first];
        int offset = candidate.offsetByCodePoints(0, first);
        for (int letter = 0; letter < letters.length; letter++) {
            ranges.add(title.range(offset, Character.charCount(points[position])));
            if (letter < last) {
                int next = position + 1;
                while (ends[letter + 1][next] != end) next++;
                offset = candidate.offsetByCodePoints(offset, next - position);
                position = next;
            }
        }
        return new WordHit(CROSS_RANK, shortest, ranges);
    }

    @Nullable
    private static WordHit better(@Nullable WordHit first, @Nullable WordHit next) {
        if (next == null) return first;
        if (first == null || next.rank < first.rank || (next.rank == first.rank && next.position < first.position)) {
            return next;
        }
        return first;
    }

    static String normalize(String text) {
        String normalized = UCharacter.foldCase(Normalizer.normalize(text, Normalizer.Form.NFKC), true);
        StringBuilder kana = new StringBuilder(normalized.length());
        for (int offset = 0; offset < normalized.length(); offset++) {
            char value = normalized.charAt(offset);
            kana.append(value >= 'ァ' && value <= 'ヶ' ? (char) (value - 0x60) : value);
        }
        return kana.toString();
    }

    private static String romanize(String query) {
        String decomposed = Normalizer.normalize(query, Normalizer.Form.NFD)
            .replace("u\u0308", "v").replace("u:", "v").replace(" ", "").replace("'", "").replace("’", "");
        return MARKS.matcher(decomposed).replaceAll("");
    }
}
