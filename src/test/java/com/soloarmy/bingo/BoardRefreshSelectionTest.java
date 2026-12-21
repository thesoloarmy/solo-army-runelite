package com.soloarmy.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class BoardRefreshSelectionTest
{
    private static JsonObject tile(int id, int progress)
    {
        JsonObject tile = new JsonObject();
        tile.addProperty("id", id);
        tile.addProperty("my_team_progress", progress);
        return tile;
    }

    private static JsonObject board(int id, JsonObject... tiles)
    {
        JsonObject board = new JsonObject();
        board.addProperty("id", id);
        JsonArray entries = new JsonArray();
        for (JsonObject tile : tiles) entries.add(tile);
        board.add("tiles", entries);
        return board;
    }

    @Test
    public void boardSelectionFollowsIdAcrossReorderingAndInsertion()
    {
        JsonArray boards = new JsonArray();
        boards.add(board(30));
        boards.add(board(10));
        boards.add(board(20));
        assertEquals(2, SoloArmyBingoPanel.preferredBoardIndex(boards, 20));
        assertEquals(1, SoloArmyBingoPanel.preferredBoardIndex(boards, 10));
    }

    @Test
    public void missingBoardFallsBackAndEmptyBoardsClearSelection()
    {
        JsonArray boards = new JsonArray();
        boards.add(board(30));
        assertEquals(0, SoloArmyBingoPanel.preferredBoardIndex(boards, 20));
        assertEquals(-1, SoloArmyBingoPanel.preferredBoardIndex(new JsonArray(), 20));
    }

    @Test
    public void selectedTileUsesFreshServerProgress()
    {
        JsonObject updated = tile(201, 5);
        JsonObject refreshedBoard = board(20, tile(202, 0), updated);
        assertSame(updated, SoloArmyBingoPanel.findSelectedTile(refreshedBoard, 201));
    }

    @Test
    public void missingOrUnselectedTileIsNotRestored()
    {
        JsonObject remainingBoard = board(10, tile(101, 2));
        assertNull(SoloArmyBingoPanel.findSelectedTile(remainingBoard, 201));
        assertNull(SoloArmyBingoPanel.findSelectedTile(remainingBoard, -1));
        assertNull(SoloArmyBingoPanel.findSelectedTile(null, 201));
    }
}
