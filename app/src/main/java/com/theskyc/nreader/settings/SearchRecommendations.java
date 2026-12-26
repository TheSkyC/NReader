package com.theskyc.nreader.settings;

import android.content.SharedPreferences;

import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TagStatus;
import com.theskyc.nreader.api.enums.TagType;
import com.theskyc.nreader.async.database.TagCatalog;
import com.theskyc.nreader.utility.LogUtility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class SearchRecommendations {
    private static final String KEY = "custom_suggestions_v1";
    private final SharedPreferences preferences;

    public SearchRecommendations(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    public List<Tag> read() {
        List<Tag> result = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(preferences.getString(KEY, "[]"));
            for (int index = 0; index < saved.length(); index++) {
                JSONObject entry = saved.optJSONObject(index);
                if (entry == null) continue;
                String name = entry.optString("name");
                TagType type = TagType.typeByName(entry.optString("type"));
                if (type.getId() < TagType.PARODY.getId() || type.getId() > TagType.GROUP.getId()
                    || !TagCatalog.isCanonicalName(name)) continue;
                Tag tag = new Tag(name, 0, entry.optInt("id", -1), type, TagStatus.DEFAULT);
                if (result.stream().noneMatch(existing -> matches(existing, tag))) result.add(tag);
            }
        } catch (JSONException error) {
            LogUtility.w("Unable to read custom search suggestions", error);
        }
        return result;
    }

    public boolean add(Tag tag, SharedPreferences.Editor editor) {
        List<Tag> saved = read();
        if (saved.stream().anyMatch(existing -> matches(existing, tag))) return false;
        saved.add(0, tag);
        write(saved, editor);
        return true;
    }

    public boolean insert(Tag tag, int position) {
        List<Tag> saved = read();
        if (saved.stream().anyMatch(existing -> matches(existing, tag))) return false;
        saved.add(Math.min(position, saved.size()), tag);
        SharedPreferences.Editor editor = preferences.edit();
        write(saved, editor);
        editor.apply();
        return true;
    }

    public int remove(Tag tag) {
        List<Tag> saved = read();
        for (int index = 0; index < saved.size(); index++) {
            if (!matches(saved.get(index), tag)) continue;
            saved.remove(index);
            SharedPreferences.Editor editor = preferences.edit();
            write(saved, editor);
            editor.apply();
            return index;
        }
        return -1;
    }

    public void resolve(Tag resolved) {
        if (resolved.getId() <= 0) return;
        List<Tag> saved = read();
        for (int index = 0; index < saved.size(); index++) {
            Tag stored = saved.get(index);
            if (!matches(stored, resolved)) continue;
            if (stored.getId() <= 0 || !stored.getName().equals(resolved.getName())) {
                saved.set(index, resolved);
                SharedPreferences.Editor editor = preferences.edit();
                write(saved, editor);
                editor.apply();
            }
            return;
        }
    }

    public static boolean matches(Tag first, Tag second) {
        if (!first.getType().equals(second.getType())) return false;
        if (first.getId() > 0 && second.getId() > 0) return first.getId() == second.getId();
        return canonical(first.getName()).equals(canonical(second.getName()));
    }

    private static String canonical(String value) {
        return value == null ? "" : Normalizer.normalize(value.trim(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private void write(List<Tag> saved, SharedPreferences.Editor editor) {
        JSONArray encoded = new JSONArray();
        try {
            for (Tag tag : saved) {
                encoded.put(new JSONObject().put("id", tag.getId())
                    .put("name", tag.getName()).put("type", tag.getType().getSingle()));
            }
        } catch (JSONException error) {
            throw new IllegalStateException("Unable to write custom search suggestions", error);
        }
        editor.putString(KEY, encoded.toString());
    }
}
