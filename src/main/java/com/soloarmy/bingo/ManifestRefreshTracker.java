package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/** Detect changes in server-reported eligibility, without deriving the manifest client-side. */
final class ManifestRefreshTracker
{
    private Set<String> previous;
    private boolean pending;
    private boolean retryOnNextState;

    /**
     * The only fields relevant here are competition/team, visible boards, unlocked
     * tiles and their item IDs. Sets make the comparison independent of ordering.
     * null means invalid/unsupported; an empty set means no active Bingo.
     */
    static Set<String> fingerprint(JsonObject state)
    {
        try
        {
            if (state == null || positiveId(state, "schema_version") != 1) return null;
            if (!booleanValue(state.get("active"))) return Collections.emptySet();

            Set<String> result = new HashSet<>();
            result.add("competition:" + positiveId(state.getAsJsonObject("competition"), "id"));
            JsonElement team = state.get("my_team");
            result.add("team:" + (team == null || team.isJsonNull()
                ? 0 : positiveId(team.getAsJsonObject(), "id")));

            for (JsonElement sectionElement : state.getAsJsonArray("sections"))
            {
                JsonObject section = sectionElement.getAsJsonObject();
                String sectionKey = "section:" + positiveId(section, "id");
                result.add(sectionKey);
                for (JsonElement tileElement : section.getAsJsonArray("tiles"))
                {
                    JsonObject tile = tileElement.getAsJsonObject();
                    // Missing lock metadata is compatible with older API versions.
                    if (tile.has("locked") && booleanValue(tile.get("locked"))) continue;
                    String tileKey = sectionKey + "/tile:" + positiveId(tile, "id");
                    result.add(tileKey);
                    JsonArray items = tile.getAsJsonArray("items");
                    for (JsonElement item : items)
                    {
                        result.add(tileKey + "/item:" + positiveId(item.getAsJsonObject(), "item_id"));
                    }
                }
            }
            return Collections.unmodifiableSet(result);
        }
        catch (RuntimeException ex)
        {
            // A partial/malformed state must not change the comparison baseline.
            return null;
        }
    }

    private static int positiveId(JsonObject object, String key)
    {
        JsonElement value = object.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Expected numeric ID");
        int id = value.getAsBigDecimal().intValueExact();
        if (id <= 0) throw new IllegalArgumentException("Expected positive ID");
        return id;
    }

    private static boolean booleanValue(JsonElement value)
    {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Expected boolean");
        return value.getAsBoolean();
    }

    synchronized void observe(Set<String> snapshot)
    {
        if (snapshot == null) return;
        // Initial login already requests a manifest. Establish a baseline; don't
        // send a second request just because the first state has arrived.
        if (snapshot.isEmpty())
        {
            pending = false;
            retryOnNextState = false;
        }
        else if (retryOnNextState || (previous != null && !snapshot.equals(previous)))
        {
            pending = true;
            retryOnNextState = false;
        }
        previous = snapshot;
    }

    synchronized boolean hasPending()
    {
        return pending;
    }

    /** Any actual manifest request (manual, timed, or change-driven) can satisfy pending work. */
    synchronized boolean beginRequest()
    {
        boolean requested = pending || retryOnNextState;
        pending = false;
        retryOnNextState = false;
        return requested;
    }

    synchronized void requestFailed(boolean wasRequested)
    {
        // Retry on a subsequent valid one-minute state, not in an immediate loop.
        if (wasRequested && previous != null && !previous.isEmpty()) retryOnNextState = true;
    }

    synchronized void reset()
    {
        previous = null;
        pending = false;
        retryOnNextState = false;
    }
}
