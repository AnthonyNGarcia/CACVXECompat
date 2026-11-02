package com.cacxve.core;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;

/**
 * Persists selected routes so village routes and player deals keep running across server restarts.
 * VillageTradeManager owns the live maps; this is only their on-disk snapshot.
 */
public class RouteData extends SavedData
{
    public static final String ID = "cacxvecompat_routes";
    /** 1 = 1.2.0, the first release that saved routes. Bump on layout changes; see README. */
    public static final int FORMAT_VERSION = 1;

    private final Map<BlockPos, RouteEntry> routes = new HashMap<>();
    private final Map<BlockPos, Integer> routeMultipliers = new HashMap<>();
    private final Map<BlockPos, String> activeTrades = new HashMap<>();
    private final Map<BlockPos, Integer> targetMultipliers = new HashMap<>();

    public static RouteData load(CompoundTag tag)
    {
        RouteData data = new RouteData();
        SaveFormat.read(tag, ID, FORMAT_VERSION);
        ListTag routeList = tag.getList("Routes", Tag.TAG_COMPOUND);
        for (int index = 0; index < routeList.size(); index++)
        {
            CompoundTag entry = routeList.getCompound(index);
            if (!entry.contains("Dock", Tag.TAG_LONG) || !entry.contains("Target", Tag.TAG_LONG))
                continue;
            try
            {
                BlockPos dock = BlockPos.of(entry.getLong("Dock"));
                data.routes.put(dock, new RouteEntry(BlockPos.of(entry.getLong("Target")),
                        RouteKind.parse(entry.getString("Kind")), entry.getString("Dim"),
                        entry.getInt("MaxTrades"), entry.getInt("TradesDone")));
                if (entry.contains("Mult"))
                    data.routeMultipliers.put(dock, entry.getInt("Mult"));
            }
            catch (RuntimeException problem)
            {
                SaveFormat.skipped(ID, entry, problem);
            }
        }
        ListTag tradeList = tag.getList("ActiveTrades", Tag.TAG_COMPOUND);
        for (int index = 0; index < tradeList.size(); index++)
        {
            CompoundTag entry = tradeList.getCompound(index);
            data.activeTrades.put(BlockPos.of(entry.getLong("Target")), entry.getString("Trade"));
        }
        ListTag multiplierList = tag.getList("TargetMultipliers", Tag.TAG_COMPOUND);
        for (int index = 0; index < multiplierList.size(); index++)
        {
            CompoundTag entry = multiplierList.getCompound(index);
            data.targetMultipliers.put(BlockPos.of(entry.getLong("Target")), entry.getInt("Mult"));
        }
        return data;
    }

    public void replaceWith(Map<BlockPos, RouteEntry> routes, Map<BlockPos, Integer> routeMultipliers,
                            Map<BlockPos, String> activeTrades, Map<BlockPos, Integer> targetMultipliers)
    {
        this.routes.clear();
        this.routes.putAll(routes);
        this.routeMultipliers.clear();
        this.routeMultipliers.putAll(routeMultipliers);
        this.activeTrades.clear();
        this.activeTrades.putAll(activeTrades);
        this.targetMultipliers.clear();
        this.targetMultipliers.putAll(targetMultipliers);
        setDirty();
    }

    public Map<BlockPos, RouteEntry> routes()
    {
        return new HashMap<>(routes);
    }

    public Map<BlockPos, Integer> routeMultipliers()
    {
        return new HashMap<>(routeMultipliers);
    }

    public Map<BlockPos, String> activeTrades()
    {
        return new HashMap<>(activeTrades);
    }

    public Map<BlockPos, Integer> targetMultipliers()
    {
        return new HashMap<>(targetMultipliers);
    }

    @Override
    public CompoundTag save(CompoundTag tag)
    {
        tag.putInt(SaveFormat.KEY, FORMAT_VERSION);
        ListTag routeList = new ListTag();
        routes.forEach((dock, route) ->
        {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Dock", dock.asLong());
            entry.putLong("Target", route.target().asLong());
            entry.putString("Kind", route.kind().id());
            entry.putString("Dim", route.dimension());
            entry.putInt("MaxTrades", route.maxTrades());
            entry.putInt("TradesDone", route.tradesDone());
            Integer multiplier = routeMultipliers.get(dock);
            if (multiplier != null)
                entry.putInt("Mult", multiplier);
            routeList.add(entry);
        });
        tag.put("Routes", routeList);

        ListTag tradeList = new ListTag();
        activeTrades.forEach((target, trade) ->
        {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Target", target.asLong());
            entry.putString("Trade", trade);
            tradeList.add(entry);
        });
        tag.put("ActiveTrades", tradeList);

        ListTag multiplierList = new ListTag();
        targetMultipliers.forEach((target, multiplier) ->
        {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Target", target.asLong());
            entry.putInt("Mult", multiplier);
            multiplierList.add(entry);
        });
        tag.put("TargetMultipliers", multiplierList);
        return tag;
    }
}
