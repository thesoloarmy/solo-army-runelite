package com.soloarmy.bingo;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;

@ConfigGroup(SoloArmyBingoConfig.GROUP)
public interface SoloArmyBingoConfig extends Config
{
    String GROUP = "soloarmybingo";
    String REWARD_DIAGNOSTICS_KEY = "rewardDiagnostics";

    @ConfigItem(
        keyName = "enabled",
        name = "Automatic Bingo tracking",
        description = "When enabled, this plugin connects to soloarmy.info to retrieve Bingo boards, bounties, standings and tracked item IDs. It sends your RuneScape name and an installation identifier to link your device, and sends matching loot item IDs, quantities, loot sources, timestamps and plugin version for Bingo submissions, including your current RuneScape name and locally observed raid completion or Doom reward timing for matching raid/Doom loot where available. Your device authorization token is sent with authenticated requests.",
        warning = "This feature submits your IP address to a 3rd-party server not controlled or verified by RuneLite developers"
    )
    default boolean enabled()
    {
        return false;
    }

    @ConfigItem(
        keyName = REWARD_DIAGNOSTICS_KEY,
        name = "Development: reward diagnostics",
        description = "Temporary local DEBUG logs for raid and Doom reward timing tests. Records matching activity signals, item IDs, quantities and instance/region context. Does not send diagnostic data to soloarmy.info. Use the developer client with --debug.",
        position = 1
    )
    default boolean rewardDiagnostics()
    {
        return false;
    }
}
