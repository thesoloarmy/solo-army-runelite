package com.soloarmy.bingo;

import org.junit.Test;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BoardScrollLayoutTest
{
    @Test
    public void shortViewportUsesOneContinuousScrollArea()
    {
        assertTrue(SoloArmyBingoPanel.shouldInlineEligibleItems(300, 204));
    }

    @Test
    public void tallerViewportKeepsIndependentItemScrolling()
    {
        assertFalse(SoloArmyBingoPanel.shouldInlineEligibleItems(500, 204));
        assertFalse(SoloArmyBingoPanel.shouldInlineEligibleItems(469, 204));
        assertTrue(SoloArmyBingoPanel.shouldInlineEligibleItems(468, 204));
    }

    @Test
    public void layoutDependsOnBoardHeightAndNotScreenResolution()
    {
        assertTrue(SoloArmyBingoPanel.shouldInlineEligibleItems(500, 300));
        assertFalse(SoloArmyBingoPanel.shouldInlineEligibleItems(500, 100));
    }

    @Test
    public void unlaidOutViewportDefersCompactMode()
    {
        assertFalse(SoloArmyBingoPanel.shouldInlineEligibleItems(0, 204));
    }
}
