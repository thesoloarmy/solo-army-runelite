package com.soloarmy.bingo;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.Map;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Item;
import net.runelite.api.gameval.InventoryID;
import org.junit.Test;
import static org.junit.Assert.*;

public class RewardTimingTest
{
    private static final Instant START = Instant.parse("2026-12-28T22:55:05Z");
    private static final Map<Integer, Integer> LOOT = Map.of(1603, 16, 3138, 19, 5295, 1);

    private static Instant after(long seconds) { return START.plusSeconds(seconds); }

    private static RewardTiming raid(RewardTiming.Source source, int completionRegion)
    {
        RewardTiming timing = new RewardTiming();
        timing.session("Player one", true, START, 100);
        timing.completion(source, true, completionRegion, 100, START);
        return timing;
    }

    @Test
    public void normalRewardsHaveOneObservedCompletionForEveryItem()
    {
        RewardTiming.Source[] sources = {RewardTiming.Source.COX, RewardTiming.Source.TOB,
            RewardTiming.Source.TOA, RewardTiming.Source.TFA};
        int[] completionRegions = {12889, 12611, 15696, 16472};
        int[] rewardRegions = {12889, 12867, 14672, 16474};
        for (int i = 0; i < sources.length; i++)
        {
            RewardTiming timing = raid(sources[i], completionRegions[i]);
            RewardTiming.Reward reward = timing.reward(sources[i], true, rewardRegions[i], 180, after(50), LOOT, null);
            assertFalse(reward.duplicate);
            for (int id : LOOT.keySet())
            {
                RewardTiming.Evidence evidence = reward.forItem(id);
                assertEquals("observed_completion", evidence.confidence);
                assertEquals("instance", evidence.location);
                assertEquals(START, evidence.earliest);
                assertEquals(START, evidence.latest);
            }
        }
    }

    @Test
    public void observedCompletionSurvivesLeavingTheRaid()
    {
        RewardTiming.Source[] sources = {RewardTiming.Source.TOB, RewardTiming.Source.TOA, RewardTiming.Source.TFA};
        int[] completionRegions = {12611, 15696, 16472};
        int[] outside = {14642, 13454, 16470};
        for (int i = 0; i < sources.length; i++)
        {
            RewardTiming timing = raid(sources[i], completionRegions[i]);
            timing.session("Player one", false, after(39), 165);
            RewardTiming.Evidence evidence = timing.reward(sources[i], false, outside[i], 166, after(40), LOOT, null).forItem(1603);
            assertEquals("recovery", evidence.location);
            assertEquals("observed_completion", evidence.confidence);
            assertEquals(START, evidence.earliest);
        }
    }

    @Test
    public void lobbyLootWithoutObservedCompletionIsUnknown()
    {
        RewardTiming timing = new RewardTiming();
        timing.session("Player one", false, START, 100);
        RewardTiming.Evidence evidence = timing.reward(RewardTiming.Source.TOA, false, 13454, 101, after(1), LOOT, null).forItem(1603);
        assertEquals("recovery", evidence.location);
        assertEquals("unknown", evidence.confidence);
        assertNull(evidence.earliest);
        assertFalse(evidence.toJson().has("earned_not_before"));
    }

    @Test
    public void completionConsumedEvenWhenCallerDoesNotSubmitAnyItems()
    {
        RewardTiming timing = raid(RewardTiming.Source.TOA, 15696);
        timing.reward(RewardTiming.Source.TOA, true, 14672, 150, after(30), LOOT, null);
        RewardTiming.Evidence later = timing.reward(RewardTiming.Source.TOA, false, 13454, 180, after(50), Map.of(42, 1), null).forItem(42);
        assertEquals("unknown", later.confidence);
    }

    @Test
    public void identicalEventIsNotSubmittedTwiceAndNewEventCanStillBeReviewed()
    {
        RewardTiming timing = raid(RewardTiming.Source.TOA, 15696);
        assertFalse(timing.reward(RewardTiming.Source.TOA, true, 14672, 180, after(50), LOOT, null).duplicate);
        assertTrue(timing.reward(RewardTiming.Source.TOA, true, 14672, 180, after(50), LOOT, null).duplicate);
        assertTrue(timing.reward(RewardTiming.Source.TOA, true, 14672, 182, after(51), LOOT, null).duplicate);
        RewardTiming.Reward later = timing.reward(RewardTiming.Source.TOA, true, 14672, 184, after(52), LOOT, null);
        assertFalse(later.duplicate);
        assertEquals("unknown", later.forItem(1603).confidence);
    }

    @Test
    public void repeatedCompletionMessagesOnSameTickDoNotReplaceOrReviveRecord()
    {
        RewardTiming timing = raid(RewardTiming.Source.TFA, 16472);
        timing.completion(RewardTiming.Source.TFA, true, 16472, 100, START.plusMillis(5));
        assertEquals(START, timing.reward(RewardTiming.Source.TFA, true, 16474, 100, START.plusMillis(10), LOOT, null).forItem(1603).earliest);
        timing.completion(RewardTiming.Source.TFA, true, 16472, 100, START.plusMillis(20));
        assertEquals("unknown", timing.reward(RewardTiming.Source.TFA, true, 16474, 104, after(3), Map.of(1, 1), null).forItem(1).confidence);
    }

    @Test
    public void expiryAtThirtyMinutesAndBackwardClockAreFailClosed()
    {
        RewardTiming timing = raid(RewardTiming.Source.TOA, 15696);
        timing.session("Player one", false, after(1800), 3100);
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, false, 13454, 3100, after(1800), LOOT, null).forItem(1603).confidence);
        timing = raid(RewardTiming.Source.TOA, 15696);
        assertEquals("observed_completion", timing.reward(RewardTiming.Source.TOA, false, 13454, 3099, after(1799), LOOT, null).forItem(1603).confidence);
        timing = raid(RewardTiming.Source.TOA, 15696);
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, false, 13454, 110, after(-1), LOOT, null).forItem(1603).confidence);
    }

    @Test
    public void sameRaidMultipleOutstandingCompletionsMakeRecoveryAmbiguous()
    {
        RewardTiming timing = raid(RewardTiming.Source.TOA, 15696);
        timing.completion(RewardTiming.Source.TOA, true, 15696, 1500, after(900));
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, false, 13454, 1600, after(960), LOOT, null).forItem(1603).confidence);
        timing = raid(RewardTiming.Source.TOA, 15696);
        timing.completion(RewardTiming.Source.TOA, true, 15696, 1500, after(900));
        assertEquals(after(900), timing.reward(RewardTiming.Source.TOA, true, 14672, 1600, after(960), LOOT, null).forItem(1603).earliest);
    }

    @Test
    public void expiredUnclaimedCompletionCannotBeReplacedWithNewLobbyTimestamp()
    {
        RewardTiming timing = raid(RewardTiming.Source.TOA, 15696);
        timing.session("Player one", true, after(1900), 3200);
        timing.completion(RewardTiming.Source.TOA, true, 15696, 3200, after(1900));
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, false, 13454, 3250, after(1930), LOOT, null).forItem(1603).confidence);
    }

    @Test
    public void accountSwitchLogoutDisableAndRestartDoNotCarryTiming()
    {
        RewardTiming timing = raid(RewardTiming.Source.TOA, 15696);
        timing.session("Player two", true, after(1), 101);
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, true, 14672, 180, after(50), LOOT, null).forItem(1603).confidence);
        timing = raid(RewardTiming.Source.TOA, 15696);
        timing.reset();
        timing.session("Player one", false, after(30), 150);
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, false, 13454, 180, after(50), LOOT, null).forItem(1603).confidence);
    }

    @Test
    public void differentRaidAndUnexpectedLocationNeverBorrowTiming()
    {
        RewardTiming timing = raid(RewardTiming.Source.TOA, 15696);
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOB, true, 12867, 180, after(50), LOOT, null).forItem(1603).confidence);
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, false, 9999, 180, after(50), LOOT, null).forItem(1603).confidence);
        timing = raid(RewardTiming.Source.TOA, 9999);
        assertEquals("unknown", timing.reward(RewardTiming.Source.TOA, true, 14672, 180, after(50), LOOT, null).forItem(1603).confidence);
        timing = raid(RewardTiming.Source.COX, 12889);
        assertEquals("unknown", timing.reward(RewardTiming.Source.COX, false, 4919, 180, after(50), LOOT, null).forItem(1603).confidence);
    }

    private static RewardTiming doom()
    {
        RewardTiming timing = new RewardTiming();
        timing.session("Player one", false, START, 100);
        timing.session("Player one", true, after(1), 101);
        return timing;
    }

    @Test
    public void doomClaimUsesIntervalsAndPreservesEarlierItemTiming()
    {
        RewardTiming timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        timing.doomSnapshot(2, Map.of(11232, 38, 1150, 1), true, after(125));
        RewardTiming.Reward reward = timing.reward(RewardTiming.Source.DOOM, true, 13668, 315, after(128), Map.of(11232, 38, 1150, 1), 2);
        assertEquals(after(1), reward.forItem(11232).earliest);
        assertEquals(after(60), reward.forItem(11232).latest);
        assertEquals(after(60), reward.forItem(1150).earliest);
        assertEquals(after(125), reward.forItem(1150).latest);
        assertEquals("observed_interval", reward.forItem(1150).confidence);
        assertEquals(Integer.valueOf(2), reward.forItem(1150).firstDelve);
        assertEquals(Integer.valueOf(2), reward.forItem(1150).lastDelve);
    }

    @Test
    public void skippedDelvesAndSameItemAcrossDelvesUseConservativeInterval()
    {
        RewardTiming timing = doom();
        timing.doomSnapshot(1, Map.of(454, 16, 31111, 20), true, after(60));
        timing.doomSnapshot(3, Map.of(454, 16, 31111, 50, 31099, 1), true, after(180));
        RewardTiming.Reward reward = timing.reward(RewardTiming.Source.DOOM, true, 13668, 410, after(185), Map.of(454, 16, 31111, 50, 31099, 1), 3);
        assertEquals(after(60), reward.forItem(31099).earliest);
        assertEquals(after(180), reward.forItem(31099).latest);
        assertEquals(Integer.valueOf(2), reward.forItem(31099).firstDelve);
        assertEquals(Integer.valueOf(3), reward.forItem(31099).lastDelve);
        assertEquals(after(1), reward.forItem(31111).earliest);
        assertEquals(after(180), reward.forItem(31111).latest);
    }

    @Test
    public void midRunEnableHasUnknownBaselineButLaterNewItemsCanBeTimed()
    {
        RewardTiming timing = new RewardTiming();
        timing.session("Player one", true, START, 100);
        timing.doomSnapshot(3, Map.of(11232, 55), true, after(20));
        timing.doomSnapshot(4, Map.of(11232, 55, 1408, 1), true, after(80));
        RewardTiming.Reward reward = timing.reward(RewardTiming.Source.DOOM, true, 13668, 240, after(85), Map.of(11232, 55, 1408, 1), 4);
        assertEquals("unknown", reward.forItem(11232).confidence);
        assertNull(reward.forItem(11232).earliest);
        assertEquals(after(20), reward.forItem(1408).earliest);
    }

    @Test
    public void doomDeathExitOrAccountSwitchDiscardsTheOldPile()
    {
        RewardTiming timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        timing.doomDeath();
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 230, after(80), Map.of(11232, 38), 1).forItem(11232).confidence);
        timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        timing.session("Player one", false, after(80), 230);
        timing.session("Player one", true, after(90), 245);
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 250, after(95), Map.of(11232, 38), 1).forItem(11232).confidence);
        timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        timing.session("Player two", true, after(61), 202);
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 230, after(80), Map.of(11232, 38), 1).forItem(11232).confidence);
    }

    @Test
    public void doomMismatchedQuantityOrClaimLevelCannotUseOldEvidence()
    {
        RewardTiming timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 230, after(80), Map.of(11232, 40), 2).forItem(11232).confidence);
        timing = doom();
        timing.doomSnapshot(2, Map.of(11232, 38), true, after(60));
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 230, after(80), Map.of(11232, 38), 1).forItem(11232).confidence);
        timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 230, after(80), Map.of(11232, 38), null).forItem(11232).confidence);
    }

    @Test
    public void shrinkingDoomSnapshotInvalidatesRatherThanReusesTiming()
    {
        RewardTiming timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 55), true, after(60));
        timing.doomSnapshot(2, Map.of(11232, 38), true, after(120));
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 310, after(125), Map.of(11232, 38), 2).forItem(11232).confidence);
    }

    @Test
    public void emptiedDoomPileCannotAuthorizeALaterClaim()
    {
        RewardTiming timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        timing.doomSnapshot(-1, Map.of(), true, after(61));
        timing.doomSnapshot(2, Map.of(11232, 38), true, after(120));
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 310, after(125), Map.of(11232, 38), 2).forItem(11232).confidence);
    }

    @Test
    public void doomClaimIsConsumedAndDuplicateIsSuppressed()
    {
        RewardTiming timing = doom();
        timing.doomSnapshot(1, Map.of(11232, 38), true, after(60));
        assertFalse(timing.reward(RewardTiming.Source.DOOM, true, 13668, 230, after(80), Map.of(11232, 38), 1).duplicate);
        assertTrue(timing.reward(RewardTiming.Source.DOOM, true, 13668, 230, after(80), Map.of(11232, 38), 1).duplicate);
        assertEquals("unknown", timing.reward(RewardTiming.Source.DOOM, true, 13668, 240, after(86), Map.of(11232, 38), 1).forItem(11232).confidence);
    }

    @Test
    public void primaryCompletionMessagesOnlyAndNotCountsOrPublicChat()
    {
        assertEquals(RewardTiming.Source.COX, signal("<col=ef20ff>Congratulations - your raid is complete!</col><br>Team size: 3 players Duration: 41:10"));
        assertEquals(RewardTiming.Source.TOB, signal("Theatre of Blood total completion time: <col=ff0000>24:40.20</col>"));
        assertEquals(RewardTiming.Source.TOA, signal("Tombs of Amascut total completion time: 23:01"));
        assertEquals(RewardTiming.Source.TFA, signal("The Fractured Archive: Total completion time: 2:54.60"));
        assertNull(signal("Challenge complete: The Wardens. Duration: 9:40"));
        assertNull(signal("Your completed Tombs of Amascut count is: 4."));
        assertNull(signal("Challenge complete: Ocellus. Duration: 2:54.60"));
        assertNull(RewardTimingEvents.completionSource(ChatMessageType.PUBLICCHAT, "The Fractured Archive: Total completion time: 2:54.60"));
    }

    private static RewardTiming.Source signal(String text)
    {
        return RewardTimingEvents.completionSource(ChatMessageType.GAMEMESSAGE, text);
    }

    @Test
    public void onlyDoomDuringContainerAndPositiveRawItemIdsAreObserved()
    {
        assertTrue(RewardTimingEvents.isDoomDuringContainer(InventoryID.DOM_LOOTPILE_DURING));
        assertFalse(RewardTimingEvents.isDoomDuringContainer(InventoryID.DOM_LOOTPILE));
        assertFalse(RewardTimingEvents.isDoomDuringContainer(InventoryID.RAIDS_PRIVATESTORAGE));
        assertEquals(3, RewardTimingEvents.parseLevel("<col=fff000>Level 3 complete</col>"));
        assertEquals(-1, RewardTimingEvents.parseLevel("unknown"));
        assertEquals(Map.of(100, 5), RewardTimingEvents.items(new Item[]{new Item(100, 2), new Item(100, 3), new Item(-1, 0), new Item(200, 0)}));
    }

    @Test
    public void payloadAddsOnlyTimingEvidenceAndCurrentNameToSensitiveDrops()
    {
        JsonObject body = new JsonObject();
        body.addProperty("occurred_at", after(50).toString());
        RewardTiming.addToDrop(body, "Player one", null);
        assertEquals(1, body.size());
        RewardTiming.addToDrop(body, "Player one", RewardTiming.Evidence.raid(RewardTiming.Source.TOA, "recovery", START));
        assertEquals(after(50).toString(), body.get("occurred_at").getAsString());
        assertEquals("Player one", body.get("rsn").getAsString());
        JsonObject timing = body.getAsJsonObject("reward_timing");
        assertEquals(1, timing.get("version").getAsInt());
        assertEquals("toa", timing.get("activity").getAsString());
        assertEquals(START.toString(), timing.get("earned_not_before").getAsString());
        assertEquals(START.toString(), timing.get("earned_not_after").getAsString());
    }

    @Test
    public void timingSupportIsOptInByServerAndOldManifestStillAllowsOrdinaryLoot()
    {
        JsonObject manifest = new JsonObject();
        manifest.add("tracked_item_ids", new com.google.gson.JsonArray());
        manifest.getAsJsonArray("tracked_item_ids").add(42);
        TrackingManifest old = TrackingManifest.fromJson(manifest);
        assertEquals(java.util.Set.of(42), old.itemIds);
        assertTrue(old.permits(null));
        assertFalse(old.permits(RewardTiming.Source.TOA));
        manifest.addProperty("reward_timing_version", 1);
        assertTrue(TrackingManifest.fromJson(manifest).permits(RewardTiming.Source.TOA));
        manifest.addProperty("reward_timing_version", 2);
        assertFalse(TrackingManifest.fromJson(manifest).permits(RewardTiming.Source.TOA));
        manifest.addProperty("reward_timing_version", "1");
        assertFalse(TrackingManifest.fromJson(manifest).permits(RewardTiming.Source.TOA));
    }
}
