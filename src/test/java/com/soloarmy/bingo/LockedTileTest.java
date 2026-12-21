package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import javax.swing.ImageIcon;
import org.junit.Test;
import static org.junit.Assert.*;

public class LockedTileTest
{
    @Test
    public void missingLockMetadataIsCompatibleWithOlderApi()
    {
        assertFalse(SoloArmyBingoPanel.tileLocked(new JsonObject()));
        assertFalse(SoloArmyBingoPanel.tileLocked(null));
    }

    @Test
    public void lockedTileCannotBeRestoredWhenSelectedTileIsRelocked()
    {
        JsonObject tile = new JsonObject();
        tile.addProperty("id", 42);
        JsonArray tiles = new JsonArray();
        tiles.add(tile);
        JsonObject board = new JsonObject();
        board.add("tiles", tiles);
        assertSame(tile, SoloArmyBingoPanel.findSelectedTile(board, 42));

        tile.addProperty("locked", true);
        assertTrue(SoloArmyBingoPanel.tileLocked(tile));
        assertNull(SoloArmyBingoPanel.findSelectedTile(board, 42));
        tile.addProperty("locked", false);
        assertSame(tile, SoloArmyBingoPanel.findSelectedTile(board, 42));
    }

    @Test
    public void tooltipOnlyUsesPrerequisiteNotConcealedItemName()
    {
        JsonObject tile = new JsonObject();
        tile.addProperty("locked", true);
        tile.addProperty("name", "Secret item");
        tile.addProperty("unlock_after_section_name", "Medium Board");
        assertEquals("Locked · Unlock Medium Board first", SoloArmyBingoPanel.lockedTileTooltip(tile));
        assertFalse(SoloArmyBingoPanel.lockedTileTooltip(tile).contains("Secret item"));
    }

    @Test
    public void lockIconSupportsHiddenAndDimmedTiles()
    {
        ImageIcon hidden = SoloArmyBingoPanel.lockedTileIcon(null);
        assertEquals(32, hidden.getIconWidth());
        assertEquals(32, hidden.getIconHeight());
        BufferedImage hiddenImage = (BufferedImage) hidden.getImage();
        assertEquals(0, hiddenImage.getRGB(0, 0) >>> 24);
        assertTrue((hiddenImage.getRGB(9, 20) >>> 24) > 0);

        BufferedImage item = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        item.setRGB(3, 3, 0xffffffff);
        BufferedImage dimmed = (BufferedImage) SoloArmyBingoPanel.lockedTileIcon(item).getImage();
        // The icon contains the lock and a translucent, not full-opacity, item.
        assertEquals(0, dimmed.getRGB(0, 0) >>> 24);
        int spriteAlpha = dimmed.getRGB(4, 4) >>> 24;
        assertTrue(spriteAlpha > 0 && spriteAlpha < 255);
        assertTrue((dimmed.getRGB(16, 16) >>> 24) > 0);
    }
}
