package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import java.awt.Component;
import java.awt.Container;
import java.time.Instant;
import javax.swing.JComboBox;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import org.junit.Test;
import net.runelite.api.Skill;
import static org.junit.Assert.*;

public class SkillingPanelTest
{
    private static JsonObject goal(Instant now)
    {
        JsonObject goal = new JsonObject();
        goal.addProperty("id", 1);
        goal.addProperty("metric", "cooking");
        goal.addProperty("start_at", now.minusSeconds(60).toString());
        goal.addProperty("end_at", now.plusSeconds(60).toString());
        goal.addProperty("target_xp", 200000);
        goal.addProperty("team_xp", 250000);
        goal.addProperty("progress_xp", 50000);
        goal.addProperty("progress_percent", 25.0);
        goal.addProperty("completions", 1);
        goal.addProperty("points_earned", 50);
        goal.addProperty("sync_status", "synced");
        goal.addProperty("repeatable", true);
        return goal;
    }

    @Test
    public void mapsWomMetricsToBuiltInSkills()
    {
        assertEquals(Skill.COOKING, SkillingPanel.skillForMetric("cooking"));
        assertEquals(Skill.MINING, SkillingPanel.skillForMetric(" Mining "));
        assertEquals(Skill.RUNECRAFT, SkillingPanel.skillForMetric("runecrafting"));
        assertEquals(Skill.RUNECRAFT, SkillingPanel.skillForMetric("runecraft"));
        assertEquals(Skill.HITPOINTS, SkillingPanel.skillForMetric("hit points"));
        assertNull(SkillingPanel.skillForMetric("overall"));
        assertNull(SkillingPanel.skillForMetric("unknown"));
        assertNull(SkillingPanel.skillForMetric(null));
    }

    @Test
    public void activeWindowIsInclusiveStartAndExclusiveEnd()
    {
        Instant now = Instant.parse("2027-01-16T12:00:00Z");
        JsonArray goals = new JsonArray();
        goals.add(goal(now));
        goals.add(JsonNull.INSTANCE);
        goals.add(new JsonObject());
        assertEquals(1, SkillingPanel.activeChallenges(goals, now.minusSeconds(60)).size());
        assertEquals(0, SkillingPanel.activeChallenges(goals, now.minusSeconds(61)).size());
        assertEquals(0, SkillingPanel.activeChallenges(goals, now.plusSeconds(60)).size());
        assertEquals(0, SkillingPanel.activeChallenges(null, now).size());
    }

    @Test
    public void usesServerProvidedProgressAndPreservesUnknownValues()
    {
        JsonObject goal = goal(Instant.now());
        assertEquals(25, SkillingPanel.progressValue(goal));
        assertEquals("250,000", SkillingPanel.number(goal, "team_xp"));
        goal.addProperty("team_xp", 3000000000L);
        assertEquals("3,000,000,000", SkillingPanel.number(goal, "team_xp"));
        goal.addProperty("progress_percent", 0);
        goal.addProperty("completions", 2);
        assertEquals(0, SkillingPanel.progressValue(goal));
        assertEquals("2", SkillingPanel.number(goal, "completions"));
        goal.add("team_xp", JsonNull.INSTANCE);
        assertEquals("—", SkillingPanel.number(goal, "team_xp"));
        goal.addProperty("team_xp", 0);
        assertEquals("0", SkillingPanel.number(goal, "team_xp"));
    }

    @Test
    public void unchangedSnapshotDoesNotRebuildCards() throws Exception
    {
        SwingUtilities.invokeAndWait(() -> {
            SkillingPanel panel = new SkillingPanel(null);
            JsonArray goals = new JsonArray();
            goals.add(goal(Instant.now()));
            assertTrue(panel.setChallenges(goals));
            Component card = panel.getComponent(0);
            assertFalse(panel.setChallenges(goals.deepCopy()));
            assertSame(card, panel.getComponent(0));
            goals.get(0).getAsJsonObject().addProperty("sync_status", "stale");
            assertTrue(panel.setChallenges(goals));
            assertNotSame(card, panel.getComponent(0));
        });
    }

    @Test
    public void compactGoalsExpandIndependentlyAndSurviveRefresh() throws Exception
    {
        SwingUtilities.invokeAndWait(() -> {
            SkillingPanel panel = new SkillingPanel(null);
            JsonArray goals = new JsonArray();
            JsonObject first = goal(Instant.now());
            first.addProperty("window", "Weekend 1");
            first.addProperty("personal_xp", 123);
            JsonObject second = first.deepCopy();
            second.addProperty("id", 2);
            goals.add(first);
            goals.add(second);
            panel.setChallenges(goals);
            JPanel firstCard = (JPanel) panel.getComponent(0);
            JPanel secondCard = (JPanel) panel.getComponent(2);
            assertFalse(firstCard.getComponent(3).isVisible());
            assertFalse(secondCard.getComponent(3).isVisible());
            assertFalse(firstCard.getComponent(1).isVisible());
            int compactHeight = firstCard.getPreferredSize().height;
            ((JButton) firstCard.getComponent(0)).doClick(0);
            assertTrue(firstCard.getComponent(3).isVisible());
            assertFalse(secondCard.getComponent(3).isVisible());
            assertTrue(firstCard.getComponent(1).isVisible());
            assertTrue(firstCard.getPreferredSize().height > compactHeight);
            first.addProperty("progress_percent", 30);
            panel.setChallenges(goals);
            firstCard = (JPanel) panel.getComponent(0);
            secondCard = (JPanel) panel.getComponent(2);
            assertTrue(firstCard.getComponent(3).isVisible());
            assertFalse(secondCard.getComponent(3).isVisible());
            ((JButton) secondCard.getComponent(0)).doClick(0);
            assertTrue(secondCard.getComponent(3).isVisible());
            panel.collapseAll();
            assertFalse(((JPanel) panel.getComponent(0)).getComponent(3).isVisible());
            assertFalse(((JPanel) panel.getComponent(2)).getComponent(3).isVisible());
        });
    }

    @Test
    public void skillingBoardChoiceAppearsPersistsAndFallsBack() throws Exception
    {
        SoloArmyBingoPanel[] panel = new SoloArmyBingoPanel[1];
        SwingUtilities.invokeAndWait(() -> panel[0] = new SoloArmyBingoPanel(() -> {}, null, text -> {}, null));
        try
        {
            JsonObject state = new JsonObject();
            state.addProperty("schema_version", 1);
            state.addProperty("active", true);
            Instant now = Instant.now();
            state.addProperty("server_time", now.toString());
            JsonObject comp = new JsonObject();
            comp.addProperty("id", 1);
            comp.addProperty("name", "Test");
            state.add("competition", comp);
            JsonArray boards = new JsonArray();
            JsonObject board = new JsonObject();
            board.addProperty("id", 1);
            board.addProperty("name", "Easy");
            boards.add(board);
            // Equal labels must not confuse real-board and virtual-board selection.
            JsonObject board2 = new JsonObject();
            board2.addProperty("id", 2);
            board2.addProperty("name", "Skilling");
            boards.add(board2);
            state.add("sections", boards);
            panel[0].showState(state);
            SwingUtilities.invokeAndWait(() -> {
                assertEquals(5, findTabs(panel[0]).getTabCount());
                JComboBox<?> choices = findCombo(panel[0]);
                assertEquals(2, choices.getItemCount());
                choices.setSelectedIndex(1);
            });
            JsonArray goals = new JsonArray();
            goals.add(goal(now));
            state.add("skill_challenges", goals);
            panel[0].showState(state);
            SwingUtilities.invokeAndWait(() -> {
                JTabbedPane tabs = findTabs(panel[0]);
                assertEquals(5, tabs.getTabCount());
                JComboBox<?> choices = findCombo(panel[0]);
                assertEquals(3, choices.getItemCount());
                assertEquals(1, choices.getSelectedIndex());
                assertEquals("Skilling", choices.getItemAt(2).toString());
                choices.setSelectedIndex(2);
                assertEquals(2, choices.getSelectedIndex());
                assertEquals(0, tabs.getSelectedIndex());
            });
            panel[0].showState(state.deepCopy());
            SwingUtilities.invokeAndWait(() -> assertEquals(2, findCombo(panel[0]).getSelectedIndex()));
            state.remove("skill_challenges");
            panel[0].showState(state);
            SwingUtilities.invokeAndWait(() -> {
                JComboBox<?> choices = findCombo(panel[0]);
                assertEquals(2, choices.getItemCount());
                assertEquals(1, choices.getSelectedIndex());
            });

            // Skilling remains accessible when no actual Bingo boards are visible.
            state.add("sections", new JsonArray());
            state.add("skill_challenges", goals);
            panel[0].showState(state);
            SwingUtilities.invokeAndWait(() -> {
                JComboBox<?> choices = findCombo(panel[0]);
                assertEquals(1, choices.getItemCount());
                assertEquals(0, choices.getSelectedIndex());
                assertEquals("Skilling", choices.getSelectedItem().toString());
            });
            panel[0].resetSession();
            SwingUtilities.invokeAndWait(() -> assertEquals(0, findCombo(panel[0]).getItemCount()));
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> panel[0].dispose());
        }
    }

    private static JComboBox<?> findCombo(Container parent)
    {
        for (Component child : parent.getComponents())
        {
            if (child instanceof JComboBox) return (JComboBox<?>) child;
            if (child instanceof Container)
            {
                JComboBox<?> combo = findCombo((Container) child);
                if (combo != null) return combo;
            }
        }
        return null;
    }

    private static JTabbedPane findTabs(Container parent)
    {
        for (Component child : parent.getComponents())
        {
            if (child instanceof JTabbedPane) return (JTabbedPane) child;
            if (child instanceof Container)
            {
                JTabbedPane tabs = findTabs((Container) child);
                if (tabs != null) return tabs;
            }
        }
        return null;
    }
}
