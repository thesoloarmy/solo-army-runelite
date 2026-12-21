package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class ManifestRefreshTrackerTest
{
    private static JsonObject tile(int id, boolean locked, int... items)
    {
        JsonObject tile = new JsonObject();
        tile.addProperty("id", id);
        tile.addProperty("locked", locked);
        JsonArray list = new JsonArray();
        for (int itemId : items)
        {
            JsonObject item = new JsonObject();
            item.addProperty("item_id", itemId);
            list.add(item);
        }
        tile.add("items", list);
        return tile;
    }

    private static JsonObject section(int id, JsonObject... tiles)
    {
        JsonObject section = new JsonObject();
        section.addProperty("id", id);
        JsonArray list = new JsonArray();
        for (JsonObject tile : tiles) list.add(tile);
        section.add("tiles", list);
        return section;
    }

    private static JsonObject state(JsonObject... sections)
    {
        JsonObject state = new JsonObject();
        state.addProperty("schema_version", 1);
        state.addProperty("active", true);
        JsonObject competition = new JsonObject();
        competition.addProperty("id", 1);
        state.add("competition", competition);
        JsonObject team = new JsonObject();
        team.addProperty("id", 2);
        state.add("my_team", team);
        JsonArray list = new JsonArray();
        for (JsonObject section : sections) list.add(section);
        state.add("sections", list);
        return state;
    }

    private static Set<String> fingerprint(JsonObject state)
    {
        Set<String> result = ManifestRefreshTracker.fingerprint(state);
        assertNotNull(result);
        return result;
    }

    @Test
    public void initialStateAndUnchangedStatesDoNotFetchAgain()
    {
        ManifestRefreshTracker tracker = new ManifestRefreshTracker();
        Set<String> initial = fingerprint(state(section(10, tile(1, false, 100))));
        tracker.observe(initial);
        assertFalse(tracker.hasPending());
        tracker.observe(initial);
        assertFalse(tracker.hasPending());
    }

    @Test
    public void boardUnlockAndRelockRequestManifest()
    {
        ManifestRefreshTracker tracker = new ManifestRefreshTracker();
        Set<String> easy = fingerprint(state(section(10, tile(1, false, 100))));
        Set<String> medium = fingerprint(state(section(10, tile(1, false, 100)),
            section(20, tile(2, false, 200))));
        tracker.observe(easy);
        tracker.observe(medium);
        assertTrue(tracker.hasPending());
        assertTrue(tracker.beginRequest());
        tracker.observe(medium);
        assertFalse(tracker.hasPending());
        tracker.observe(easy);
        assertTrue(tracker.hasPending());
    }

    @Test
    public void bonusTileUnlockAndItemEditsRequestManifest()
    {
        ManifestRefreshTracker tracker = new ManifestRefreshTracker();
        tracker.observe(fingerprint(state(section(10, tile(1, false, 100), tile(2, true, 200)))));
        tracker.observe(fingerprint(state(section(10, tile(1, false, 100), tile(2, false, 200)))));
        assertTrue(tracker.beginRequest());
        tracker.observe(fingerprint(state(section(10, tile(1, false, 100), tile(2, false, 201)))));
        assertTrue(tracker.beginRequest());
        // Relocking the tile removes its eligible IDs even in dimmed mode.
        tracker.observe(fingerprint(state(section(10, tile(1, false, 100), tile(2, true, 201)))));
        assertTrue(tracker.hasPending());
    }

    @Test
    public void progressRulesBountiesAndOrderingDoNotChangeFingerprint()
    {
        JsonObject first = state(section(10, tile(1, false, 100, 101), tile(2, true, 200)));
        JsonObject open = tile(1, false, 101, 100);
        open.addProperty("my_team_progress", 500);
        open.addProperty("points", 2);
        JsonObject second = state(section(10, tile(2, true, 299), open));
        second.addProperty("personal_points", 1000);
        second.addProperty("rules_text", "Updated rules");
        second.add("bounties", new JsonArray());
        assertEquals(fingerprint(first), fingerprint(second));
    }

    @Test
    public void teamAndCompetitionChangesRequestManifest()
    {
        ManifestRefreshTracker tracker = new ManifestRefreshTracker();
        JsonObject state = state(section(10, tile(1, false, 100)));
        tracker.observe(fingerprint(state));
        state.getAsJsonObject("my_team").addProperty("id", 3);
        tracker.observe(fingerprint(state));
        assertTrue(tracker.beginRequest());
        state.getAsJsonObject("competition").addProperty("id", 9);
        tracker.observe(fingerprint(state));
        assertTrue(tracker.hasPending());
    }

    @Test
    public void failureWaitsForNextStateAndChangesDuringRequestAreNotLost()
    {
        ManifestRefreshTracker tracker = new ManifestRefreshTracker();
        Set<String> first = fingerprint(state(section(10, tile(1, false, 100))));
        Set<String> second = fingerprint(state(section(10, tile(1, false, 200))));
        Set<String> third = fingerprint(state(section(10, tile(1, false, 300))));
        tracker.observe(first);
        tracker.observe(second);
        assertTrue(tracker.beginRequest());
        tracker.observe(third);
        assertTrue(tracker.hasPending());
        assertTrue(tracker.beginRequest());
        tracker.requestFailed(true);
        assertFalse(tracker.hasPending());
        tracker.observe(third);
        assertTrue(tracker.hasPending());
        assertTrue(tracker.beginRequest());
        tracker.observe(third);
        assertFalse(tracker.hasPending());
    }

    @Test
    public void inactiveAndLogoutClearPendingAndMalformedStateIsIgnored()
    {
        ManifestRefreshTracker tracker = new ManifestRefreshTracker();
        Set<String> active = fingerprint(state(section(10, tile(1, false, 100))));
        tracker.observe(active);
        JsonObject malformed = new JsonObject();
        malformed.addProperty("schema_version", 1);
        malformed.addProperty("active", true);
        assertNull(ManifestRefreshTracker.fingerprint(malformed));
        tracker.observe(null);
        assertFalse(tracker.hasPending());
        JsonObject inactive = state();
        inactive.addProperty("active", false);
        tracker.observe(fingerprint(inactive));
        assertFalse(tracker.hasPending());
        tracker.observe(active);
        assertTrue(tracker.hasPending());
        tracker.reset();
        assertFalse(tracker.hasPending());
        tracker.observe(active);
        assertFalse(tracker.hasPending());
    }

    @Test
    public void legacyStateWithoutLockMetadataIsSupported()
    {
        JsonObject open = tile(1, false, 100);
        open.remove("locked");
        assertEquals(fingerprint(state(section(10, tile(1, false, 100)))),
            fingerprint(state(section(10, open))));
    }
}
