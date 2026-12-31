package com.soloarmy.bingo;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.Actor;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.ScriptID;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.NpcID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.loottracker.LootReceived;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Temporary developer-only reward observations. This deliberately does not
 * infer when an item was earned, link a reward to a completion or award points.
 * No network calls, raw chat, player names, account IDs or credentials.
 */
final class RewardDiagnostics
{
    private static final Logger log = LoggerFactory.getLogger(RewardDiagnostics.class);
    private static final String PREFIX = "[SA-REWARD-DIAG]";
    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern BREAK = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern DOM_LEVEL = Pattern.compile("(?i)\\blevel\\s+(\\d{1,4})\\s+complete\\b");
    private static final Pattern RAID_COUNT = Pattern.compile(
        "^your completed (chambers of xeric(?: challenge mode)?|theatre of blood(?::? (?:hard|entry|story) mode)?|tombs of amascut(?::? (?:entry|expert) mode)?|(?:the )?fractured archive) count is: [0-9,]+\\.?$");
    // Previously observed arena template regions, used ONLY to limit passive
    // menu observations. New/unrecognised regions can still emit container,
    // widget, claim and NPC diagnostics. Never used for scoring.
    private static final Set<Integer> DOM_ARENA_REGIONS = Set.of(50436, 50439, 42954);
    private static final int TOB_LOBBY_REGION = 14642;
    private static final Set<String> RECOVERY_OPTIONS = Set.of("claim", "open", "search", "private", "loot", "collect", "take");

    // Only named reward containers below can enter this bounded map.
    private final Map<Integer, Map<Integer, Integer>> lastSnapshots = new ConcurrentHashMap<>();

    static boolean debugEnabled()
    {
        return log.isDebugEnabled();
    }

    static void safely(Runnable action)
    {
        try
        {
            action.run();
        }
        catch (RuntimeException ex)
        {
            // Do not leak exception messages or data supplied by the game.
            log.debug("{} event=diagnostic_error exception={}", PREFIX, ex.getClass().getSimpleName());
        }
    }

    void reset()
    {
        lastSnapshots.clear();
    }

    void logEnabled()
    {
        log.debug("{} at={} event=diagnostics_enabled local_only=true", PREFIX, Instant.now());
    }

    void onGameStateChanged(Client client, GameStateChanged event)
    {
        GameState state = event.getGameState();
        if (state == GameState.LOGIN_SCREEN || state == GameState.HOPPING
            || state == GameState.CONNECTION_LOST)
        {
            reset();
            record(client, "session_boundary", "state=" + state);
        }
    }

    void onChatMessage(Client client, ChatMessage event)
    {
        String signal = completionSignal(event.getType(), event.getMessage());
        if (signal != null)
        {
            // Only a fixed classification is logged, not the original message.
            record(client, "completion_signal", "signal=" + signal);
        }
    }

    static String completionSignal(ChatMessageType type, String raw)
    {
        if (type != ChatMessageType.GAMEMESSAGE && type != ChatMessageType.SPAM
            && type != ChatMessageType.FRIENDSCHATNOTIFICATION)
        {
            return null;
        }
        if (raw == null || raw.length() > 1024)
        {
            return null;
        }
        String text = normalize(raw);
        if (text.startsWith("congratulations - your raid is complete!") && text.contains("duration:"))
            return "cox_completion";
        if (text.startsWith("theatre of blood") && text.contains("completion time:"))
            return text.contains("total completion time:") ? "tob_total_completion" : "tob_completion";
        // ToA's Wardens challenge message may also contain the whole-raid time.
        if (text.startsWith("challenge complete: the wardens")
            || (text.startsWith("tombs of amascut") && text.contains("completion time:")))
            return text.contains("total completion time:") ? "toa_total_completion" : "toa_completion";
        if (text.startsWith("challenge complete: ocellus"))
            return "tfa_ocellus";
        if (text.startsWith("the fractured archive: total completion time:")
            || text.startsWith("fractured archive: total completion time:"))
            return "tfa_total_completion";
        Matcher count = RAID_COUNT.matcher(text);
        if (count.matches())
        {
            String raid = count.group(1);
            // Count messages are secondary observations, NOT proof of a new kill.
            if (raid.startsWith("chambers of xeric")) return "cox_count";
            if (raid.startsWith("theatre of blood")) return "tob_count";
            if (raid.startsWith("tombs of amascut")) return "toa_count";
            return "tfa_count";
        }
        if (DOM_LEVEL.matcher(text).find() && text.startsWith("level "))
            return "doom_level_complete";
        return null;
    }

    void onWidgetLoaded(Client client, WidgetLoaded event)
    {
        int group = event.getGroupId();
        String name = widgetName(group);
        if (name == null) return;

        int container = rewardContainerForWidget(group);
        ItemContainer contents = container == -1 ? null : client.getItemContainer(container);
        record(client, "reward_widget", "widget=" + name + " group=" + group
            + (group == InterfaceID.DOM_END_LEVEL_UI ? " displayed_level=" + displayedDoomLevel(client) : "")
            + (container == -1 ? "" : " snapshot=" + (contents == null ? "unavailable" : items(contents.getItems()))));
    }

    void onItemContainerChanged(Client client, ItemContainerChanged event)
    {
        int container = event.getContainerId();
        String name = containerName(container);
        if (name == null || event.getItemContainer() == null) return;

        Map<Integer, Integer> current = items(event.getItemContainer().getItems());
        Map<Integer, Integer> previous = lastSnapshots.put(container, current);
        if (current.equals(previous)) return;

        // A first snapshot is a baseline, not evidence that these rewards are new.
        record(client, "reward_container", "container=" + name + " id=" + container
            + " snapshot=" + current + " delta=" + (previous == null ? "baseline" : differences(previous, current))
            + (container == InventoryID.DOM_LOOTPILE || container == InventoryID.DOM_LOOTPILE_DURING
                ? " displayed_level=" + displayedDoomLevel(client) : ""));
    }

    void onScriptPreFired(Client client, ScriptPreFired event)
    {
        if (event.getScriptId() != ScriptID.DOM_LOOT_CLAIM) return;
        ItemContainer contents = client.getItemContainer(InventoryID.DOM_LOOTPILE);
        record(client, "doom_claim_script", "script=" + event.getScriptId()
            + " displayed_level=" + displayedDoomLevel(client)
            + " snapshot=" + (contents == null ? "unavailable" : items(contents.getItems())));
    }

    void onLootReceived(Client client, LootReceived event)
    {
        String source = trackedSource(event.getName());
        if (source == null) return;
        Map<Integer, Integer> received = new TreeMap<>();
        Collection<ItemStack> stacks = event.getItems();
        if (stacks != null)
        {
            for (ItemStack stack : stacks)
            {
                if (stack != null) addItem(received, stack.getId(), stack.getQuantity());
            }
        }
        Object metadata = event.getMetadata();
        String extra = "doom".equals(source) && metadata instanceof Integer
            ? " claimed_level=" + metadata : "";
        record(client, "loot_received", "source=" + source + " type=" + event.getType()
            + " amount=" + event.getAmount() + " items=" + received + extra);
    }

    void onMenuOptionClicked(Client client, MenuOptionClicked event)
    {
        String option = normalize(event.getMenuOption());
        String target = normalize(event.getMenuTarget());
        // Log only a fixed label for known reward interactions, never raw menu text.
        if (RECOVERY_OPTIONS.contains(option))
        {
            if ("rewards niche".equals(target)) record(client, "recovery_click", "source=toa");
            else if ("loot wheelbarrow".equals(target)) record(client, "recovery_click", "source=tfa");
            else if ("storage unit".equals(target)) record(client, "recovery_click", "source=cox_storage");
            else if ("chest".equals(target) && region(client) == TOB_LOBBY_REGION)
                record(client, "recovery_click", "source=tob");
        }

        if ("descend".equals(option) || "claim and leave".equals(option) || "leave".equals(option))
        {
            Widget frame = client.getWidget(InterfaceID.DomEndLevelUi.FRAME);
            if ((frame != null && !frame.isHidden()) || DOM_ARENA_REGIONS.contains(region(client)))
            {
                String action = "claim and leave".equals(option) ? "claim_and_leave" : option;
                record(client, "doom_menu", "action=" + action + " displayed_level=" + displayedDoomLevel(client));
            }
        }
    }

    void onActorDeath(Client client, ActorDeath event)
    {
        Actor actor = event.getActor();
        if (actor instanceof NPC && ((NPC) actor).getId() == NpcID.DOM_BOSS)
            record(client, "doom_npc_death", "npc_id=" + NpcID.DOM_BOSS);
        else if (actor != null && actor == client.getLocalPlayer() && DOM_ARENA_REGIONS.contains(region(client)))
            record(client, "doom_player_death", "");
    }

    void onNpcDespawned(Client client, NpcDespawned event)
    {
        if (event.getNpc().getId() == NpcID.DOM_BOSS)
        {
            // Despawn can mean leaving the arena, not necessarily a completed delve.
            record(client, "doom_npc_despawn", "npc_id=" + NpcID.DOM_BOSS);
        }
    }

    static String trackedSource(String name)
    {
        if (name == null) return null;
        switch (name)
        {
            case "Chambers of Xeric": return "cox";
            case "Theatre of Blood": return "tob";
            case "Tombs of Amascut": return "toa";
            case "Fractured Archive":
            case "The Fractured Archive": return "tfa";
            case "Doom of Mokhaiotl": return "doom";
            default: return null;
        }
    }

    static String widgetName(int group)
    {
        switch (group)
        {
            case InterfaceID.RAIDS_REWARDS: return "RAIDS_REWARDS";
            // Private storage may contain other items. Log its opening only.
            case InterfaceID.RAIDS_STORAGE_PRIVATE: return "RAIDS_STORAGE_PRIVATE";
            case InterfaceID.TOB_CHESTS: return "TOB_CHESTS";
            case InterfaceID.TOA_CHESTS: return "TOA_CHESTS";
            case InterfaceID.TFA_CHESTS: return "TFA_CHESTS";
            case InterfaceID.DOM_END_LEVEL_UI: return "DOM_END_LEVEL_UI";
            default: return null;
        }
    }

    static int rewardContainerForWidget(int group)
    {
        switch (group)
        {
            case InterfaceID.RAIDS_REWARDS: return InventoryID.RAIDS_REWARDS;
            case InterfaceID.TOB_CHESTS: return InventoryID.TOB_CHESTS;
            case InterfaceID.TOA_CHESTS: return InventoryID.TOA_CHESTS;
            case InterfaceID.TFA_CHESTS: return InventoryID.TFA_CHESTS;
            case InterfaceID.DOM_END_LEVEL_UI: return InventoryID.DOM_LOOTPILE;
            default: return -1;
        }
    }

    static String containerName(int id)
    {
        switch (id)
        {
            case InventoryID.RAIDS_REWARDS: return "RAIDS_REWARDS";
            case InventoryID.TOB_CHESTS: return "TOB_CHESTS";
            case InventoryID.TOA_CHESTS: return "TOA_CHESTS";
            case InventoryID.TFA_CHESTS: return "TFA_CHESTS";
            case InventoryID.DOM_LOOTPILE: return "DOM_LOOTPILE";
            case InventoryID.DOM_LOOTPILE_DURING: return "DOM_LOOTPILE_DURING";
            default: return null;
        }
    }

    static Map<Integer, Integer> items(Item[] items)
    {
        Map<Integer, Integer> result = new TreeMap<>();
        if (items != null)
        {
            for (Item item : items)
            {
                if (item != null) addItem(result, item.getId(), item.getQuantity());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static void addItem(Map<Integer, Integer> map, int id, int quantity)
    {
        if (id > 0 && quantity > 0) map.merge(id, quantity, Integer::sum);
    }

    static Map<Integer, Integer> differences(Map<Integer, Integer> previous, Map<Integer, Integer> current)
    {
        Map<Integer, Integer> result = new TreeMap<>();
        previous.forEach((id, quantity) -> result.put(id, -quantity));
        current.forEach((id, quantity) -> result.merge(id, quantity, Integer::sum));
        result.values().removeIf(quantity -> quantity == 0);
        return result;
    }

    static String normalize(String value)
    {
        if (value == null) return "";
        String spaces = BREAK.matcher(value).replaceAll(" ");
        return WHITESPACE.matcher(TAG.matcher(spaces).replaceAll("")).replaceAll(" ")
            .trim().toLowerCase(Locale.ROOT);
    }

    private static String displayedDoomLevel(Client client)
    {
        Widget frame = client.getWidget(InterfaceID.DomEndLevelUi.FRAME);
        if (frame == null || frame.isHidden()) return "unknown";
        Widget title = frame.getChild(1); // title used by RuneLite's DOM_LOOT_CLAIM handler
        if (title == null) return "unknown";
        Matcher matcher = DOM_LEVEL.matcher(normalize(title.getText()));
        return matcher.find() ? matcher.group(1) : "unknown";
    }

    private static int region(Client client)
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
            // The scene/template can be unavailable during a loading transition.
            return -1;
        }
    }

    private static void record(Client client, String event, String details)
    {
        WorldView view = client.getTopLevelWorldView();
        String instance = view == null ? "unknown" : Boolean.toString(view.isInstance());
        int region = region(client);
        log.debug("{} at={} tick={} instance={} region={} event={} {}", PREFIX, Instant.now(),
            client.getTickCount(), instance, region == -1 ? "unknown" : Integer.toString(region), event, details);
    }
}
