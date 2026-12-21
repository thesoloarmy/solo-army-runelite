package com.soloarmy.bingo;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BingoRulesTest
{
    @Test
    public void rulesArePlainTextAndAvailableEvenWithoutAnActiveBingo()
    {
        JsonObject state = new JsonObject();
        state.addProperty("active", false);
        String rules = "1. Weekend only\n\n2. <html>Literal text</html> • No exceptions";
        state.addProperty("rules_text", rules);
        assertEquals(rules, SoloArmyBingoPanel.rulesText(state));
    }

    @Test
    public void olderServersAndInvalidValuesHaveAnUnavailableMessage()
    {
        JsonObject state = new JsonObject();
        assertTrue(SoloArmyBingoPanel.rulesText(state).contains("unavailable"));
        state.add("rules_text", JsonNull.INSTANCE);
        assertTrue(SoloArmyBingoPanel.rulesText(state).contains("unavailable"));
        state.addProperty("rules_text", 123);
        assertTrue(SoloArmyBingoPanel.rulesText(state).contains("unavailable"));
        state.add("rules_text", new JsonObject());
        assertTrue(SoloArmyBingoPanel.rulesText(state).contains("unavailable"));
    }

    @Test
    public void emptyPublishedRulesHaveAnExplicitEmptyState()
    {
        JsonObject state = new JsonObject();
        state.addProperty("rules_text", " \n\t");
        assertEquals("No Bingo rules have been published yet.", SoloArmyBingoPanel.rulesText(state));
    }

    @Test
    public void repeatedSyncDoesNotReplaceTextOrResetReadingPosition() throws Exception
    {
        SwingUtilities.invokeAndWait(() -> {
            JTextArea area = new JTextArea();
            SoloArmyBingoPanel.updateRulesText(area, "First rule\nSecond rule");
            area.setCaretPosition(14);
            SoloArmyBingoPanel.updateRulesText(area, "First rule\nSecond rule");
            assertEquals(14, area.getCaretPosition());
            SoloArmyBingoPanel.updateRulesText(area, "Updated rules");
            assertEquals("Updated rules", area.getText());
            assertEquals(0, area.getCaretPosition());
        });
    }
}
