package com.theskyc.nreader.settings.search;

import android.content.res.Resources;
import android.util.SparseArray;

import androidx.annotation.Nullable;

import com.theskyc.nreader.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class SettingsSearchPinyin {
    static final class Hit {
        final int rank;
        final int start;
        final int end;

        Hit(int rank, int start, int end) {
            this.rank = rank;
            this.start = start;
            this.end = end;
        }
    }

    static final class Run {
        final String[] syllables;
        final int[] offsets;
        final int textLength;

        Run(List<String> syllables, List<Integer> offsets, int end, int textLength) {
            this.syllables = syllables.toArray(new String[0]);
            this.offsets = new int[offsets.size() + 1];
            for (int index = 0; index < offsets.size(); index++) this.offsets[index] = offsets.get(index);
            this.offsets[offsets.size()] = end;
            this.textLength = textLength;
        }

        @Nullable Hit match(String query) {
            int length = query.length();
            if (length < 2) return null;
            Hit best = null;
            int[] states = new int[length + 1];
            int[] next = new int[length + 1];
            for (int first = 0; first < syllables.length; first++) {
                if (syllables[first].charAt(0) != query.charAt(0)) continue;
                Arrays.fill(states, -1);
                states[0] = 0;
                for (int last = first; last < syllables.length; last++) {
                    String syllable = syllables[last];
                    Arrays.fill(next, -1);
                    boolean advanced = false;
                    for (int offset = 0; offset < length; offset++) {
                        if (states[offset] < 0 || query.charAt(offset) != syllable.charAt(0)) continue;
                        int remaining = length - offset;
                        int shared = Math.min(remaining, syllable.length());
                        if (query.regionMatches(offset, syllable, 0, shared)) {
                            if (remaining < syllable.length()) {
                                int rank = states[offset] == 0 ? 36 : 27;
                                best = better(best, hit(rank, first, last));
                            } else {
                                advance(next, offset + shared, states[offset] + shared);
                                advanced = true;
                            }
                        }
                        advance(next, offset + 1, states[offset]);
                        advanced = true;
                        if (remaining >= 2 && isDigraph(syllable) && query.charAt(offset + 1) == 'h') {
                            advance(next, offset + 2, states[offset]);
                        }
                    }
                    if (!advanced) break;
                    if (next[length] >= 0) {
                        boolean whole = offsets[first] == 0 && offsets[last + 1] == textLength;
                        int rank = next[length] == length ? (whole ? 13 : 16)
                            : next[length] > 0 ? 28 : (whole ? 31 : 35);
                        best = better(best, hit(rank, first, last));
                    }
                    int[] previous = states;
                    states = next;
                    next = previous;
                }
            }
            return best;
        }

        private Hit hit(int rank, int first, int last) {
            return new Hit(rank, offsets[first], offsets[last + 1]);
        }

        private static void advance(int[] states, int offset, int spelled) {
            states[offset] = Math.max(states[offset], spelled);
        }

        private static boolean isDigraph(String syllable) {
            if (syllable.length() < 3 || syllable.charAt(1) != 'h') return false;
            char first = syllable.charAt(0);
            return first == 'z' || first == 'c' || first == 's';
        }
    }

    @Nullable private static SparseArray<String> dictionary;
    private final SparseArray<String> characters;
    private final Map<Integer, List<SettingsSearchTerms.Reading>> phrases = new HashMap<>();

    SettingsSearchPinyin(Resources resources, List<SettingsSearchTerms.Reading> overrides) {
        characters = dictionary(resources);
        for (SettingsSearchTerms.Reading reading : overrides) {
            phrases.computeIfAbsent(reading.text.codePointAt(0), ignored -> new ArrayList<>()).add(reading);
        }
        for (List<SettingsSearchTerms.Reading> readings : phrases.values()) {
            readings.sort(Comparator.comparingInt((SettingsSearchTerms.Reading reading) -> reading.text.length()).reversed());
        }
    }

    List<Run> runs(String text) {
        List<Run> runs = new ArrayList<>();
        List<String> syllables = new ArrayList<>();
        List<Integer> offsets = new ArrayList<>();
        for (int offset = 0; offset < text.length();) {
            int character = text.codePointAt(offset);
            SettingsSearchTerms.Reading phrase = phrase(text, offset, character);
            if (phrase != null) {
                for (String syllable : phrase.variants) {
                    offsets.add(offset);
                    syllables.add(syllable);
                    offset = text.offsetByCodePoints(offset, 1);
                }
                continue;
            }
            String syllable = characters.get(character);
            if (syllable != null) {
                offsets.add(offset);
                syllables.add(syllable);
            } else if (!syllables.isEmpty()) {
                runs.add(new Run(syllables, offsets, offset, text.length()));
                syllables.clear();
                offsets.clear();
            }
            offset += Character.charCount(character);
        }
        if (!syllables.isEmpty()) runs.add(new Run(syllables, offsets, text.length(), text.length()));
        return runs;
    }

    @Nullable private SettingsSearchTerms.Reading phrase(String text, int offset, int character) {
        for (SettingsSearchTerms.Reading reading : phrases.getOrDefault(character, List.of())) {
            if (text.startsWith(reading.text, offset)) return reading;
        }
        return null;
    }

    @Nullable private static Hit better(@Nullable Hit first, Hit next) {
        if (first == null || next.rank < first.rank || (next.rank == first.rank && next.start < first.start)) return next;
        return first;
    }

    private static synchronized SparseArray<String> dictionary(Resources resources) {
        if (dictionary != null) return dictionary;
        SparseArray<String> loaded = new SparseArray<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                resources.openRawResource(R.raw.settings_search_mandarin), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                int character = line.codePointAt(0);
                int separator = line.indexOf('\t');
                if (separator != Character.charCount(character) || separator == line.length() - 1) {
                    throw new IOException("Malformed Mandarin reading");
                }
                loaded.append(character, line.substring(separator + 1));
            }
        } catch (IOException error) {
            throw new IllegalStateException("Unable to read settings Mandarin data", error);
        }
        dictionary = loaded;
        return loaded;
    }
}
