package com.theskyc.nreader.settings.search;

import android.content.res.Resources;
import android.content.res.XmlResourceParser;

import androidx.annotation.Nullable;

import com.theskyc.nreader.R;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

public final class SettingsSearchCatalog {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final String APP = "http://schemas.android.com/apk/res-auto";

    public enum Source { MAIN, COLUMN, DATA }

    public static final class Entry {
        public final Source source;
        public final String key;
        @Nullable public final String screenKey;
        public final boolean opensScreen;
        public final boolean initiallyVisible;
        public final int icon;
        public final int titleResource;
        public final String title;
        public final String path;
        public final String summary;

        Entry(Source source, String key, @Nullable String screenKey, boolean opensScreen,
              boolean initiallyVisible, int icon, int titleResource, String title, String path, String summary) {
            this.source = source;
            this.key = key;
            this.screenKey = screenKey;
            this.opensScreen = opensScreen;
            this.initiallyVisible = initiallyVisible;
            this.icon = icon;
            this.titleResource = titleResource;
            this.title = title;
            this.path = path;
            this.summary = summary;
        }

        public String id() {
            return source.name() + "/" + key;
        }
    }

    private static final class Group {
        final int depth;
        @Nullable final String screenKey;
        final String path;
        final int icon;
        final boolean visible;

        Group(int depth, @Nullable String screenKey, String path, int icon, boolean visible) {
            this.depth = depth;
            this.screenKey = screenKey;
            this.path = path;
            this.icon = icon;
            this.visible = visible;
        }
    }

    private SettingsSearchCatalog() {}

    public static List<Entry> load(Resources resources) {
        List<Entry> result = new ArrayList<>();
        read(resources, R.xml.settings, Source.MAIN, new Group(1, null, "", 0, true), result);
        addLinkedPage(resources, result, R.string.preference_key_col_screen, R.xml.settings_column, Source.COLUMN);
        addLinkedPage(resources, result, R.string.preference_key_data_screen, R.xml.settings_data, Source.DATA);
        return Collections.unmodifiableList(result);
    }

    private static void addLinkedPage(Resources resources, List<Entry> entries, int linkKey, int xml, Source source) {
        String key = resources.getString(linkKey);
        for (int index = 0; index < entries.size(); index++) {
            Entry link = entries.get(index);
            if (key.equals(link.key)) {
                Group root = new Group(1, null, append(link.path, link.title), link.icon, link.initiallyVisible);
                List<Entry> children = new ArrayList<>();
                read(resources, xml, source, root, children);
                entries.addAll(index + 1, children);
                return;
            }
        }
    }

    private static void read(Resources resources, int xml, Source source, Group root, List<Entry> result) {
        Deque<Group> parents = new ArrayDeque<>();
        parents.push(root);
        try (XmlResourceParser parser = resources.getXml(xml)) {
            for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                if (event == XmlPullParser.END_TAG && parents.peek().depth == parser.getDepth()
                    && parents.size() > 1) {
                    parents.pop();
                }
                if (event != XmlPullParser.START_TAG || parser.getDepth() != parents.peek().depth + 1) continue;
                Group parent = parents.peek();
                String name = parser.getName();
                boolean screen = "PreferenceScreen".equals(name);
                boolean category = "PreferenceCategory".equals(name);
                String key = text(resources, parser, "key");
                String title = text(resources, parser, "title");
                boolean visible = parent.visible && parser.getAttributeBooleanValue(APP, "isPreferenceVisible", true);
                int icon = parent.icon;
                if (screen && icon == 0) icon = parser.getAttributeResourceValue(ANDROID, "icon", 0);
                if (!category && !key.isEmpty() && !title.isEmpty()) {
                    int titleResource = parser.getAttributeResourceValue(ANDROID, "title", 0);
                    String summary = text(resources, parser, "summary");
                    result.add(new Entry(source, key, screen ? key : parent.screenKey, screen, visible, icon,
                        titleResource, title, parent.path, summary));
                }
                if (screen || category) {
                    parents.push(new Group(parser.getDepth(), screen && !key.isEmpty() ? key : parent.screenKey,
                        append(parent.path, title), icon, visible));
                }
            }
        } catch (IOException | XmlPullParserException exception) {
            throw new IllegalStateException("Unable to read settings search resources", exception);
        }
    }

    private static String text(Resources resources, XmlResourceParser parser, String attribute) {
        int resource = parser.getAttributeResourceValue(ANDROID, attribute, 0);
        if (resource != 0) return resources.getString(resource);
        String value = parser.getAttributeValue(ANDROID, attribute);
        return value == null ? "" : value;
    }

    private static String append(String path, String title) {
        if (title.isEmpty()) return path;
        return path.isEmpty() ? title : path + " › " + title;
    }
}
