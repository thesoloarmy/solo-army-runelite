package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.HashSet;
import java.util.Set;

/** Item allow-list and timing capability from the SAME successful manifest. */
final class TrackingManifest
{
    static final TrackingManifest EMPTY = new TrackingManifest(Set.of(), false);
    final Set<Integer> itemIds;
    final boolean rewardTimingSupported;

    private TrackingManifest(Set<Integer> itemIds, boolean rewardTimingSupported)
    {
        this.itemIds = Set.copyOf(itemIds);
        this.rewardTimingSupported = rewardTimingSupported;
    }

    static TrackingManifest fromJson(JsonObject json)
    {
        JsonArray ids = json == null ? null : json.getAsJsonArray("tracked_item_ids");
        if (ids == null) return null;
        Set<Integer> next = new HashSet<>();
        ids.forEach(value -> next.add(value.getAsInt()));
        boolean timingSupported = json.has("reward_timing_version")
            && json.get("reward_timing_version").isJsonPrimitive()
            && json.get("reward_timing_version").getAsJsonPrimitive().isNumber()
            && Integer.toString(RewardTiming.SCHEMA_VERSION).equals(json.get("reward_timing_version").getAsString());
        return new TrackingManifest(next, timingSupported);
    }

    boolean permits(RewardTiming.Source source)
    {
        return source == null || rewardTimingSupported;
    }
}
