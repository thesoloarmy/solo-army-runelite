package com.soloarmy.bingo;

import com.google.gson.JsonObject;
import java.awt.Color;
import java.time.Instant;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class SidebarDetailsTest
{
    @Test
    public void capIsTheProgressDenominatorNotTheCompletionTarget()
    {
        JsonObject tile = new JsonObject();
        tile.addProperty("required_count", 1);
        tile.addProperty("max_claims", 50);
        assertEquals("31/50", SoloArmyBingoPanel.tileProgressText(tile, 31));
    }

    @Test
    public void uncappedTileDoesNotInventAMaximum()
    {
        JsonObject tile = new JsonObject();
        tile.addProperty("required_count", 1);
        assertEquals("31", SoloArmyBingoPanel.tileProgressText(tile, 31));
    }

    @Test
    public void upcomingBountyUsesEntireWindowIncludingLongDurations()
    {
        Instant start = Instant.parse("2026-12-20T18:00:00Z");
        assertEquals("02:30:15", SoloArmyBingoPanel.bountyDuration(start, start.plusSeconds(9015)));
        assertEquals("26:00:00", SoloArmyBingoPanel.bountyDuration(start, start.plusSeconds(93600)));
    }

    @Test
    public void personalPointsAndTeamColoursHandleMissingOrInvalidFields()
    {
        assertEquals("1250", SoloArmyBingoPanel.formatPoints("1250.00"));
        assertEquals("—", SoloArmyBingoPanel.formatPoints(""));
        assertEquals(new Color(0x12, 0x34, 0x56), SoloArmyBingoPanel.teamDisplayColor("#123456"));
        assertEquals(Color.LIGHT_GRAY, SoloArmyBingoPanel.teamDisplayColor(""));
        assertEquals(Color.LIGHT_GRAY, SoloArmyBingoPanel.teamDisplayColor("<html>"));
    }
}
