package com.soloarmy.bingo;

import java.util.Map;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Item;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import org.junit.Test;
import static org.junit.Assert.*;

public class RewardDiagnosticsTest
{
    @Test
    public void diagnosticsAreOptInAndDoNotEnableAutomaticTracking()
    {
        SoloArmyBingoConfig defaults = new SoloArmyBingoConfig() {};
        assertFalse(defaults.rewardDiagnostics());
        assertFalse(defaults.enabled());
        SoloArmyBingoConfig diagnosticOnly = new SoloArmyBingoConfig()
        {
            @Override
            public boolean rewardDiagnostics() { return true; }
        };
        assertTrue(diagnosticOnly.rewardDiagnostics());
        assertFalse(diagnosticOnly.enabled());
    }

    @Test
    public void recognisesCompletionSignalsForAllRaids()
    {
        assertEquals("cox_completion", RewardDiagnostics.completionSignal(ChatMessageType.FRIENDSCHATNOTIFICATION,
            "<col=ef20ff>Congratulations - your raid is complete!</col><br>Team size: <col=ff0000>3 players</col> Duration:</col> <col=ff0000>41:10</col> Personal best: </col><col=ff0000>40:03</col>"));
        assertEquals("tob_completion", game("Theatre of Blood completion time: <col=ff0000>17:00</col> (new personal best)"));
        assertEquals("tob_total_completion", game("Theatre of Blood total completion time: <col=ff0000>24:40.20</col>. Personal best: 20:45.00"));
        assertEquals("toa_completion", game("Challenge complete: The Wardens. Duration: <col=ef1020>9:40</col><br>Tombs of Amascut: Expert Mode challenge completion time: <col=ef1020>9:40</col>. Personal best: 8:31"));
        assertEquals("toa_total_completion", game("Tombs of Amascut total completion time: <col=ef1020>0:01</col> (new personal best)"));
        assertEquals("tfa_ocellus", game("Challenge complete: Ocellus. Duration: <col=ef1020>2:54.60</col>. Total: <col=ef1020>2:54.60</col>. Personal best: 2:25.80"));
        assertEquals("tfa_total_completion", game("The Fractured Archive: Total completion time: <col=ef1020>2:54.60</col>. Personal best: 0:00.60"));
        assertEquals("tfa_total_completion", game("The Fractured Archive: Total completion time: <col=ef1020>2:25.80</col> (new personal best)"));
    }

    @Test
    public void completionCountsAreSeparateSignals()
    {
        assertEquals("cox_count", game("Your completed Chambers of Xeric Challenge Mode count is: <col=ff0000>13</col>."));
        assertEquals("tob_count", game("Your completed Theatre of Blood: Hard Mode count is: <col=ff0000>51</col>."));
        assertEquals("toa_count", game("Your completed Tombs of Amascut: Expert Mode count is: <col=ff0000>1</col>."));
        assertEquals("tfa_count", game("Your completed Fractured Archive count is: <col=ff0000>3</col>."));
    }

    @Test
    public void ignoresUnrelatedChatAndPlayerMessages()
    {
        assertNull(game("Your completed Barrows count is: 1."));
        assertNull(game("Challenge complete: Zebak. Duration: 2:00."));
        assertNull(game("A player sent a personal best"));
        assertNull(game(null));
        assertNull(game("x".repeat(1025)));
        assertNull(RewardDiagnostics.completionSignal(ChatMessageType.PUBLICCHAT,
            "The Fractured Archive: Total completion time: 2:54.60"));
    }

    @Test
    public void acceptsOnlyRecognisedLootSources()
    {
        assertEquals("cox", RewardDiagnostics.trackedSource("Chambers of Xeric"));
        assertEquals("tob", RewardDiagnostics.trackedSource("Theatre of Blood"));
        assertEquals("toa", RewardDiagnostics.trackedSource("Tombs of Amascut"));
        assertEquals("tfa", RewardDiagnostics.trackedSource("Fractured Archive"));
        assertEquals("tfa", RewardDiagnostics.trackedSource("The Fractured Archive"));
        assertEquals("doom", RewardDiagnostics.trackedSource("Doom of Mokhaiotl"));
        assertNull(RewardDiagnostics.trackedSource("Goblin"));
        assertNull(RewardDiagnostics.trackedSource(null));
    }

    @Test
    public void rewardContainerAllowlistExcludesPrivateStorage()
    {
        assertEquals(InventoryID.RAIDS_REWARDS, RewardDiagnostics.rewardContainerForWidget(InterfaceID.RAIDS_REWARDS));
        assertEquals(InventoryID.TOB_CHESTS, RewardDiagnostics.rewardContainerForWidget(InterfaceID.TOB_CHESTS));
        assertEquals(InventoryID.TOA_CHESTS, RewardDiagnostics.rewardContainerForWidget(InterfaceID.TOA_CHESTS));
        assertEquals(InventoryID.TFA_CHESTS, RewardDiagnostics.rewardContainerForWidget(InterfaceID.TFA_CHESTS));
        assertEquals("DOM_LOOTPILE", RewardDiagnostics.containerName(InventoryID.DOM_LOOTPILE));
        assertEquals("DOM_LOOTPILE_DURING", RewardDiagnostics.containerName(InventoryID.DOM_LOOTPILE_DURING));
        assertEquals("RAIDS_STORAGE_PRIVATE", RewardDiagnostics.widgetName(InterfaceID.RAIDS_STORAGE_PRIVATE));
        assertEquals(-1, RewardDiagnostics.rewardContainerForWidget(InterfaceID.RAIDS_STORAGE_PRIVATE));
        assertNull(RewardDiagnostics.containerName(InventoryID.RAIDS_PRIVATESTORAGE));
        assertNull(RewardDiagnostics.containerName(InventoryID.RAIDS_SHAREDSTORAGE));
    }

    @Test
    public void snapshotsAggregateStacksExcludeEmptySlotsAndKeepRawIds()
    {
        assertEquals(Map.of(100, 5, 200, 1), RewardDiagnostics.items(new Item[]{
            new Item(100, 2), new Item(100, 3), new Item(200, 1),
            new Item(-1, 0), new Item(300, 0), null
        }));
        assertEquals(Map.of(), RewardDiagnostics.items(null));
    }

    @Test
    public void differencesReportOnlyChangesIncludingRemovedItems()
    {
        assertEquals(Map.of(10, 2, 20, -1, 30, 1), RewardDiagnostics.differences(
            Map.of(10, 3, 20, 1, 40, 4), Map.of(10, 5, 30, 1, 40, 4)));
        assertEquals(Map.of(), RewardDiagnostics.differences(Map.of(1, 2), Map.of(1, 2)));
        assertEquals(Map.of(1, -2), RewardDiagnostics.differences(Map.of(1, 2), Map.of()));
    }

    @Test
    public void diagnosticFailureIsContained()
    {
        RewardDiagnostics.safely(() -> { throw new IllegalStateException("dummy test error"); });
    }

    private static String game(String message)
    {
        return RewardDiagnostics.completionSignal(ChatMessageType.GAMEMESSAGE, message);
    }
}
