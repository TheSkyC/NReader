package com.theskyc.nreader.api;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;

import com.theskyc.nreader.api.components.GalleryData;
import com.theskyc.nreader.api.components.GenericGallery;
import com.theskyc.nreader.api.components.Tag;
import com.theskyc.nreader.api.enums.TitleType;
import com.theskyc.nreader.async.database.BlockingRules;
import com.theskyc.nreader.async.database.BlockingRules.Action;
import com.theskyc.nreader.settings.Login;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Evaluates one rule snapshot across the results on a page. */
public final class BlockingPolicy {
    private final List<BlockingRules.Rule> rules;
    private final Set<Integer> explicitTagIds;

    private BlockingPolicy(List<BlockingRules.Rule> rules, Set<Integer> explicitTagIds) {
        this.rules = rules;
        this.explicitTagIds = explicitTagIds;
    }

    @WorkerThread
    public static BlockingPolicy read(boolean useAccount, Set<Integer> explicitTagIds) {
        String identity = useAccount && Login.currentOnlineTagScope() != null ? Login.currentOnlineTagsIdentity() : null;
        return new BlockingPolicy(BlockingRules.read(identity), explicitTagIds);
    }

    @Nullable
    public Action actionFor(GenericGallery gallery) {
        Action action = null;
        List<String> titles = null;
        for (BlockingRules.Rule rule : rules) {
            if (rule.tag != null) {
                if (explicitTagIds.contains(rule.tag.getId()) || !matchesTag(gallery, rule.tag)) continue;
            } else {
                if (titles == null) titles = matchingTitles(gallery);
                String keyword = rule.keyword.toLowerCase(Locale.ROOT);
                if (titles.stream().noneMatch(title -> title.contains(keyword))) continue;
            }
            Action matched = rule.action();
            if (matched == Action.HIDE) return Action.HIDE;
            if (matched == Action.BLUR || action == null) action = matched;
        }
        return action;
    }

    public boolean hideOrMark(SimpleGallery gallery) {
        Action action = actionFor(gallery);
        gallery.setCoverBlurred(action == Action.BLUR || action == Action.QUERY);
        return action == Action.HIDE;
    }

    private static boolean matchesTag(GenericGallery gallery, Tag tag) {
        if (gallery instanceof SimpleGallery) return ((SimpleGallery) gallery).hasSiteTag(tag);
        return gallery.hasGalleryData() && gallery.getGalleryData().getTags().hasTag(tag);
    }

    private static List<String> matchingTitles(GenericGallery gallery) {
        List<String> titles = new ArrayList<>();
        titles.add(gallery.getTitle().toLowerCase(Locale.ROOT));
        if (gallery instanceof SimpleGallery) {
            ((SimpleGallery) gallery).addBlockingTitles(titles);
        } else if (gallery.hasGalleryData()) {
            GalleryData data = gallery.getGalleryData();
            for (TitleType type : TitleType.values()) {
                String title = data.getTitle(type);
                if (title != null && !title.isEmpty()) titles.add(title.toLowerCase(Locale.ROOT));
            }
        }
        return titles;
    }
}
