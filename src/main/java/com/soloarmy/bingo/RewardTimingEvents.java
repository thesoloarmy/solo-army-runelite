package com.soloarmy.bingo;

import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.loottracker.LootReceived;

/** Read only the signals validated by the developer-client tests. */
final class RewardTimingEvents
{
    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern BREAK = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern DOM_LEVEL = Pattern.compile("\\blevel\\s+(\\d{1,4})\\s+complete\\b");

    private RewardTimingEvents() { }

    static RewardTiming.Source completionSource(ChatMessageType type, String raw)
    {
        if (type != ChatMessageType.GAMEMESSAGE && type != ChatMessageType.SPAM
            && type != ChatMessageType.FRIENDSCHATNOTIFICATION) return null;
        if (raw == null || raw.length() > 1024) return null;
        String text = normalize(raw);
        if (text.startsWith("congratulations - your raid is complete!") && text.contains("duration:"))
            return RewardTiming.Source.COX;
        if (text.startsWith("theatre of blood") && text.contains("total completion time:"))
            return RewardTiming.Source.TOB;
        if (text.startsWith("tombs of amascut") && text.contains("total completion time:"))
            return RewardTiming.Source.TOA;
        if (text.startsWith("the fractured archive: total completion time:")
            || text.startsWith("fractured archive: total completion time:"))
            return RewardTiming.Source.TFA;
        return null;
    }

    static boolean observeSession(Client client, RewardTiming timing, Instant now)
    {
        if (client.getGameState() != GameState.LOGGED_IN) return false;
        Player player = client.getLocalPlayer();
        WorldView view = client.getTopLevelWorldView();
        if (player == null || view == null) return false;
        return timing.session(player.getName(), view.isInstance(), now, client.getTickCount());
    }

    static boolean instance(Client client)
    {
        WorldView view = client.getTopLevelWorldView();
        return view != null && view.isInstance();
    }

    static int region(Client client)
    {
        Player player = client.getLocalPlayer();
        LocalPoint local = player == null ? null : player.getLocalLocation();
        if (local == null || client.getWorldView(local.getWorldView()) == null) return -1;
        try
        {
            return WorldPoint.fromLocalInstance(client, local).getRegionID();
        }
        catch (RuntimeException ex)
        {
            // Scene/template can be unavailable during loading. Unknown is safe.
            return -1;
        }
    }

    static int displayedDoomLevel(Client client)
    {
        Widget frame = client.getWidget(InterfaceID.DomEndLevelUi.FRAME);
        if (frame == null || frame.isHidden()) return -1;
        Widget title = frame.getChild(1); // title used by RuneLite's DOM_LOOT_CLAIM handler
        return title == null ? -1 : parseLevel(title.getText());
    }

    static int parseLevel(String text)
    {
        Matcher matcher = DOM_LEVEL.matcher(normalize(text));
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    static Map<Integer, Integer> items(Item[] items)
    {
        Map<Integer, Integer> result = new HashMap<>();
        if (items != null)
        {
            for (Item item : items)
            {
                if (item != null) addItem(result, item.getId(), item.getQuantity());
            }
        }
        return result;
    }

    static Map<Integer, Integer> items(LootReceived event)
    {
        Map<Integer, Integer> result = new HashMap<>();
        if (event.getItems() != null)
        {
            for (ItemStack item : event.getItems())
            {
                if (item != null) addItem(result, item.getId(), item.getQuantity());
            }
        }
        return result;
    }

    static boolean isDoomDuringContainer(int id)
    {
        return id == InventoryID.DOM_LOOTPILE_DURING;
    }

    private static void addItem(Map<Integer, Integer> map, int id, int quantity)
    {
        if (id > 0 && quantity > 0) map.merge(id, quantity, Integer::sum);
    }

    private static String normalize(String value)
    {
        if (value == null) return "";
        String spaces = BREAK.matcher(value).replaceAll(" ");
        return WHITESPACE.matcher(TAG.matcher(spaces).replaceAll("")).replaceAll(" ")
            .trim().toLowerCase(Locale.ROOT);
    }
}
