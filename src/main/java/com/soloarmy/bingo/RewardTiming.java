package com.soloarmy.bingo;

import com.google.gson.JsonObject;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Bounded, session-only reward evidence. No network, disk, scoring or game input. */
final class RewardTiming
{
    static final int SCHEMA_VERSION = 1;
    static final Duration RAID_RETENTION = Duration.ofMinutes(30);

    enum Source
    {
        COX("cox", Set.of(12889), Set.of(12889), 4919),
        TOB("tob", Set.of(12611), Set.of(12867), 14642),
        TOA("toa", Set.of(15696), Set.of(14672), 13454),
        TFA("tfa", Set.of(16472), Set.of(16474), 16470),
        DOOM("doom", Set.of(), Set.of(), -1);

        final String id;
        final Set<Integer> completionRegions;
        final Set<Integer> rewardRegions;
        final int recoveryRegion;

        Source(String id, Set<Integer> completionRegions, Set<Integer> rewardRegions, int recoveryRegion)
        {
            this.id = id;
            this.completionRegions = completionRegions;
            this.rewardRegions = rewardRegions;
            this.recoveryRegion = recoveryRegion;
        }

        static Source fromName(String name)
        {
            if (name == null) return null;
            switch (name)
            {
                case "Chambers of Xeric": return COX;
                case "Theatre of Blood": return TOB;
                case "Tombs of Amascut": return TOA;
                case "Fractured Archive":
                case "The Fractured Archive": return TFA;
                case "Doom of Mokhaiotl": return DOOM;
                default: return null;
            }
        }
    }

    static final class Evidence
    {
        final Source source;
        final String location;
        final String confidence;
        final Instant earliest;
        final Instant latest;
        final Integer firstDelve;
        final Integer lastDelve;

        private Evidence(Source source, String location, String confidence, Instant earliest,
            Instant latest, Integer firstDelve, Integer lastDelve)
        {
            this.source = source;
            this.location = location;
            this.confidence = confidence;
            this.earliest = earliest;
            this.latest = latest;
            this.firstDelve = firstDelve;
            this.lastDelve = lastDelve;
        }

        static Evidence unknown(Source source, String location)
        {
            return new Evidence(source, location, "unknown", null, null, null, null);
        }

        static Evidence raid(Source source, String location, Instant completion)
        {
            return new Evidence(source, location, "observed_completion", completion, completion, null, null);
        }

        static Evidence doom(Instant earliest, Instant latest, Integer first, Integer last)
        {
            return new Evidence(Source.DOOM, "instance", earliest == null ? "unknown" : "observed_interval",
                earliest, latest, first, last);
        }

        JsonObject toJson()
        {
            JsonObject json = new JsonObject();
            json.addProperty("version", SCHEMA_VERSION);
            json.addProperty("activity", source.id);
            json.addProperty("reward_location", location);
            json.addProperty("confidence", confidence);
            if (earliest != null) json.addProperty("earned_not_before", earliest.toString());
            if (latest != null) json.addProperty("earned_not_after", latest.toString());
            if (firstDelve != null) json.addProperty("first_delve", firstDelve);
            if (lastDelve != null) json.addProperty("last_delve", lastDelve);
            return json;
        }
    }

    static void addToDrop(JsonObject body, String rsn, Evidence evidence)
    {
        if (evidence == null) return;
        body.addProperty("rsn", rsn);
        body.add("reward_timing", evidence.toJson());
    }

    static final class Reward
    {
        final boolean duplicate;
        private final Evidence fallback;
        private final Map<Integer, Evidence> byRawId;

        private Reward(boolean duplicate, Evidence fallback, Map<Integer, Evidence> byRawId)
        {
            this.duplicate = duplicate;
            this.fallback = fallback;
            this.byRawId = byRawId;
        }

        Evidence forItem(int rawId)
        {
            return byRawId.getOrDefault(rawId, fallback);
        }
    }

    private static final class Completion
    {
        final Instant at;
        final int tick;
        final boolean recoveryAmbiguous;

        Completion(Instant at, int tick, boolean recoveryAmbiguous)
        {
            this.at = at;
            this.tick = tick;
            this.recoveryAmbiguous = recoveryAmbiguous;
        }
    }

    private static final class SeenReward
    {
        final int tick;
        final Map<Integer, Integer> items;
        final String location;

        SeenReward(int tick, Map<Integer, Integer> items, String location)
        {
            this.tick = tick;
            this.items = Map.copyOf(items);
            this.location = location;
        }
    }

    private static final class DelveEvidence
    {
        final int quantity;
        final Instant earliest;
        final Instant latest;
        final int first;
        final int last;

        DelveEvidence(int quantity, Instant earliest, Instant latest, int first, int last)
        {
            this.quantity = quantity;
            this.earliest = earliest;
            this.latest = latest;
            this.first = first;
            this.last = last;
        }
    }

    private final Map<Source, Completion> completions = new EnumMap<>(Source.class);
    private final Map<Source, Integer> lastCompletionTick = new EnumMap<>(Source.class);
    private final Set<Source> unresolvedRecovery = EnumSet.noneOf(Source.class);
    private final Map<Source, SeenReward> seen = new EnumMap<>(Source.class);
    private final Map<Integer, DelveEvidence> delveItems = new HashMap<>();
    private String account;
    private Boolean wasInstance;
    private Instant instanceEntered;
    private Instant lastSnapshotAt;
    private int lastLevel;
    private Map<Integer, Integer> lastSnapshot = Map.of();
    private boolean doomInvalid;

    synchronized void reset()
    {
        completions.clear();
        lastCompletionTick.clear();
        unresolvedRecovery.clear();
        seen.clear();
        clearDoom();
        account = null;
        wasInstance = null;
        instanceEntered = null;
    }

    /** Local account name never enters timing JSON. Missing/change means discard all evidence. */
    synchronized boolean session(String name, boolean instance, Instant now, int tick)
    {
        if (name == null || name.trim().isEmpty())
        {
            reset();
            return false;
        }
        if (!Objects.equals(account, name))
        {
            reset();
            account = name;
        }
        if (!instance)
        {
            clearDoom();
            instanceEntered = null;
        }
        else if (Boolean.FALSE.equals(wasInstance))
        {
            clearDoom();
            instanceEntered = now;
        }
        wasInstance = instance;
        completions.entrySet().removeIf(entry -> {
            if (!expired(entry.getValue().at, now)) return false;
            // Forget the expired timestamp. Retain only a boolean indicating
            // that an older recovery might still exist in this session.
            unresolvedRecovery.add(entry.getKey());
            return true;
        });
        lastCompletionTick.values().removeIf(t -> tick < t || (long) tick - t > 2);
        seen.values().removeIf(s -> tick < s.tick || (long) tick - s.tick > 2);
        return true;
    }

    private static boolean expired(Instant at, Instant now)
    {
        return now.isBefore(at) || !now.isBefore(at.plus(RAID_RETENTION));
    }

    synchronized void completion(Source source, boolean instance, int region, int tick, Instant now)
    {
        if (account == null || !instance || !source.completionRegions.contains(region)) return;
        Completion previous = completions.get(source);
        if (Objects.equals(lastCompletionTick.get(source), tick)) return;
        lastCompletionTick.put(source, tick);
        // A newer completion can replace an old one for inside loot, but never
        // infer which of two outstanding rewards was recovered from the lobby.
        if (previous != null) unresolvedRecovery.add(source);
        completions.put(source, new Completion(now, tick, unresolvedRecovery.contains(source)));
        seen.remove(source);
    }

    synchronized void doomDeath()
    {
        clearDoom();
        instanceEntered = null;
    }

    private void clearDoom()
    {
        delveItems.clear();
        lastSnapshot = Map.of();
        lastSnapshotAt = null;
        lastLevel = 0;
        doomInvalid = false;
    }

    /** Only the during-run pile, never private storage or inventory. */
    synchronized void doomSnapshot(int level, Map<Integer, Integer> items, boolean instance, Instant now)
    {
        if (account == null || !instance || doomInvalid) return;
        if (items.isEmpty())
        {
            // After a nonempty pile, a clear may indicate the run was reset.
            // Never reuse its evidence for a later claim.
            if (!lastSnapshot.isEmpty())
            {
                doomInvalid = true;
                delveItems.clear();
            }
            return;
        }
        if (level < 1 || level > 9999) return;
        if (level < lastLevel || (lastSnapshotAt != null && now.isBefore(lastSnapshotAt)))
        {
            doomInvalid = true;
            delveItems.clear();
            return;
        }
        for (Map.Entry<Integer, Integer> old : lastSnapshot.entrySet())
        {
            if (items.getOrDefault(old.getKey(), 0) < old.getValue())
            {
                // A shrinking cumulative pile is not an acquisition event.
                doomInvalid = true;
                delveItems.clear();
                return;
            }
        }
        if (items.equals(lastSnapshot)) return;
        Instant base = lastSnapshotAt == null ? instanceEntered : lastSnapshotAt;
        if (base != null && !base.isBefore(now)) base = null;
        int first = Math.max(1, lastLevel + 1);
        if (level == lastLevel) first = level;
        for (Map.Entry<Integer, Integer> item : items.entrySet())
        {
            int id = item.getKey();
            int quantity = item.getValue();
            if (quantity <= lastSnapshot.getOrDefault(id, 0)) continue;
            DelveEvidence old = delveItems.get(id);
            Instant earliest = old == null ? base : old.earliest;
            // Same-level updates may be delivered in several container events;
            // do not narrow the lower bound to the first update of that level.
            if (level == lastLevel && old == null) earliest = null;
            if (base == null) earliest = null;
            delveItems.put(id, new DelveEvidence(quantity, earliest, now, old == null ? first : old.first, level));
        }
        lastSnapshot = Map.copyOf(items);
        lastLevel = level;
        lastSnapshotAt = now;
    }

    static String location(Source source, boolean instance, int region)
    {
        if (source == Source.DOOM) return instance ? "instance" : "unknown";
        if (!instance && region == source.recoveryRegion) return "recovery";
        if (instance && source.rewardRegions.contains(region)) return "instance";
        return "unknown";
    }

    /** Consume once for the WHOLE loot event, even when no item matches the manifest. */
    synchronized Reward reward(Source source, boolean instance, int region, int tick, Instant now,
        Map<Integer, Integer> items, Integer claimLevel)
    {
        String location = location(source, instance, region);
        Evidence unknown = Evidence.unknown(source, location);
        if (account == null || items.isEmpty()) return new Reward(false, unknown, Map.of());
        SeenReward previous = seen.get(source);
        if (previous != null && tick >= previous.tick && (long) tick - previous.tick <= 2
            && previous.items.equals(items) && previous.location.equals(location))
            return new Reward(true, unknown, Map.of());
        seen.put(source, new SeenReward(tick, items, location));
        if (source != Source.DOOM)
        {
            Completion completion = completions.remove(source);
            if (completion != null && ("unknown".equals(location) || expired(completion.at, now)))
                unresolvedRecovery.add(source);
            boolean usable = completion != null && !expired(completion.at, now) && tick >= completion.tick
                && ("instance".equals(location) || ("recovery".equals(location) && source != Source.COX
                    && !completion.recoveryAmbiguous));
            return new Reward(false, usable ? Evidence.raid(source, location, completion.at) : unknown, Map.of());
        }
        Map<Integer, Evidence> result = new HashMap<>();
        if (instance && !doomInvalid && claimLevel != null && claimLevel >= lastLevel && lastLevel > 0)
        {
            for (Map.Entry<Integer, Integer> item : items.entrySet())
            {
                DelveEvidence evidence = delveItems.get(item.getKey());
                if (evidence != null && evidence.quantity == item.getValue() && !now.isBefore(evidence.latest))
                    result.put(item.getKey(), Evidence.doom(evidence.earliest, evidence.latest, evidence.first, evidence.last));
            }
        }
        clearDoom();
        instanceEntered = null;
        return new Reward(false, unknown, Map.copyOf(result));
    }
}
