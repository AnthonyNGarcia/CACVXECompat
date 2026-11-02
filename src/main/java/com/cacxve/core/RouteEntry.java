package com.cacxve.core;

import net.minecraft.core.BlockPos;

/**
 * A dock's selected route. The dock that owns the entry always sends the caravan; {@code target} is the
 * village dock or the seller's market dock it drives to. {@code dimension} is the level id the docks live in.
 * {@code maxTrades} (player deals only, 0 = no limit) ends the deal after that many trips; {@code tradesDone}
 * counts trips so far.
 */
public record RouteEntry(BlockPos target, RouteKind kind, String dimension, int maxTrades, int tradesDone)
{
    public static final String OVERWORLD = "minecraft:overworld";

    public RouteEntry
    {
        target = target.immutable();
        dimension = dimension == null || dimension.isBlank() ? OVERWORLD : dimension;
        maxTrades = MarketRules.normalizeTradeLimit(maxTrades);
        tradesDone = Math.max(0, tradesDone);
    }

    public RouteEntry(BlockPos target, RouteKind kind, String dimension)
    {
        this(target, kind, dimension, 0, 0);
    }

    public static RouteEntry village(BlockPos target, String dimension)
    {
        return new RouteEntry(target, RouteKind.VILLAGE, dimension);
    }

    public static RouteEntry player(BlockPos target, String dimension)
    {
        return player(target, dimension, 0);
    }

    public static RouteEntry player(BlockPos target, String dimension, int maxTrades)
    {
        return new RouteEntry(target, RouteKind.PLAYER, dimension, maxTrades, 0);
    }

    public RouteEntry withTradeDone()
    {
        return new RouteEntry(target, kind, dimension, maxTrades, tradesDone + 1);
    }

    public boolean limitReached()
    {
        return MarketRules.limitReached(maxTrades, tradesDone);
    }
}
