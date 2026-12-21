package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class StandingsTest
{
    private static JsonObject team(String name, String points)
    {
        JsonObject team = new JsonObject();
        team.addProperty("name", name);
        team.addProperty("points", points);
        return team;
    }

    @Test
    public void teamsAreRankedNumericallyHighestFirst()
    {
        JsonObject first = team("First", "100.00");
        JsonObject second = team("Second", "20.25");
        JsonObject third = team("Third", "9.50");
        JsonArray teams = new JsonArray();
        teams.add(third);
        teams.add(first);
        teams.add(second);
        assertEquals(List.of(first, second, third), SoloArmyBingoPanel.orderedTeams(teams));
        assertEquals(third, teams.get(0));
    }

    @Test
    public void exactScoresDetermineRankEvenWhenDisplayIsEqual()
    {
        JsonObject lower = team("Lower", "10.1");
        JsonObject higher = team("Higher", "10.4");
        JsonObject tied = team("Tied", "10.40");
        JsonArray teams = new JsonArray();
        teams.add(lower);
        teams.add(higher);
        teams.add(tied);
        assertEquals(List.of(higher, tied, lower), SoloArmyBingoPanel.orderedTeams(teams));
        assertEquals("10", SoloArmyBingoPanel.formatStandingPoints(higher));
        assertEquals("10", SoloArmyBingoPanel.formatStandingPoints(lower));
    }

    @Test
    public void pointsFormatWithoutDecimalsAndHandleInvalidValues()
    {
        assertEquals("1250", SoloArmyBingoPanel.formatStandingPoints(team("A", "1250.00")));
        assertEquals("13", SoloArmyBingoPanel.formatStandingPoints(team("A", "12.5")));
        JsonObject numeric = new JsonObject();
        numeric.addProperty("points", 42);
        assertEquals("42", SoloArmyBingoPanel.formatStandingPoints(numeric));
        assertEquals("—", SoloArmyBingoPanel.formatStandingPoints(new JsonObject()));
        assertEquals("—", SoloArmyBingoPanel.formatStandingPoints(team("A", "invalid")));
    }

    @Test
    public void invalidScoresSortLast()
    {
        JsonObject invalid = team("Invalid", "unknown");
        JsonObject zero = team("Zero", "0");
        JsonArray teams = new JsonArray();
        teams.add(invalid);
        teams.add(zero);
        assertEquals(List.of(zero, invalid), SoloArmyBingoPanel.orderedTeams(teams));
    }
}
