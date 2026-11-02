package com.cacxve.core;

import net.minecraft.core.BlockPos;

import java.util.UUID;

/**
 * A player's standing market offer, posted from one of their caravan docks: the seller gives
 * {@code giveAmount} x {@code giveItem} from the dock's chest in exchange for {@code wantAmount} x
 * {@code wantItem}. Buyers fulfil it by sending their own caravan to this dock. {@code maxTrades} caps the
 * total fills across all buyers (0 = no limit); {@code tradesDone} counts fills so far.
 */
public record MarketListing(String dimension, BlockPos dock, UUID owner, String ownerName,
                            String giveItem, int giveAmount, String wantItem, int wantAmount, long postedAt,
                            int maxTrades, int tradesDone)
{
    public MarketListing
    {
        dock = dock.immutable();
        ownerName = ownerName == null ? "" : ownerName;
        maxTrades = MarketRules.normalizeTradeLimit(maxTrades);
        tradesDone = Math.max(0, tradesDone);
    }

    /** An offer without a trade limit. */
    public MarketListing(String dimension, BlockPos dock, UUID owner, String ownerName,
                         String giveItem, int giveAmount, String wantItem, int wantAmount, long postedAt)
    {
        this(dimension, dock, owner, ownerName, giveItem, giveAmount, wantItem, wantAmount, postedAt, 0, 0);
    }

    public boolean sameTerms(String giveItem, int giveAmount, String wantItem, int wantAmount)
    {
        return this.giveItem.equals(giveItem) && this.giveAmount == giveAmount
                && this.wantItem.equals(wantItem) && this.wantAmount == wantAmount;
    }

    public MarketListing withTradeDone()
    {
        return new MarketListing(dimension, dock, owner, ownerName, giveItem, giveAmount, wantItem, wantAmount,
                postedAt, maxTrades, tradesDone + 1);
    }

    public boolean limitReached()
    {
        return MarketRules.limitReached(maxTrades, tradesDone);
    }
}
