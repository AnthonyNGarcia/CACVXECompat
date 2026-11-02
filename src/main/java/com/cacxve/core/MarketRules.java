package com.cacxve.core;

import com.warborn.caravansconvoys.trade.DockRegistry;

/**
 * Pure player-market rules (no world access) so they can be unit tested against real
 * {@link DockRegistry.Record} objects.
 */
public final class MarketRules
{
    /** Upper bound of Caravans & Convoys' wagonCargoStacks config. */
    public static final int MAX_CARGO_STACKS = 27;
    /** Highest trade limit accepted from the UI; 0 means no limit. */
    public static final int MAX_TRADE_LIMIT = 9999;

    public enum SellerState
    {
        AVAILABLE("available"),
        MISSING_DOCK("missing_dock"),
        NO_CHEST("no_chest"),
        OUT_OF_STOCK("out_of_stock"),
        NO_ROOM("no_room");

        private final String key;

        SellerState(String key)
        {
            this.key = key;
        }

        public String key()
        {
            return key;
        }
    }

    public enum BuyerBlock
    {
        NONE("none"),
        SAME_DOCK("same_dock"),
        BUYER_LISTED("buyer_listed"),
        NO_CARAVAN("no_caravan"),
        NO_CHEST("no_chest"),
        NOT_ENOUGH_STOCK("not_enough_stock");

        private final String key;

        BuyerBlock(String key)
        {
            this.key = key;
        }

        public String key()
        {
            return key;
        }
    }

    private MarketRules()
    {
    }

    public static int normalizeTradeLimit(int limit)
    {
        return limit <= 0 ? 0 : Math.min(MAX_TRADE_LIMIT, limit);
    }

    public static boolean limitReached(int maxTrades, int tradesDone)
    {
        return maxTrades > 0 && tradesDone >= maxTrades;
    }

    /** Trades left before the limit, or -1 when there is no limit. */
    public static int tradesLeft(int maxTrades, int tradesDone)
    {
        return maxTrades <= 0 ? -1 : Math.max(0, maxTrades - tradesDone);
    }

    public static int stacksFor(int amount, int maxStackSize)
    {
        int stack = Math.max(1, maxStackSize);
        return (amount + stack - 1) / stack;
    }

    /**
     * Returns null when the offer terms are tradeable, otherwise the reason key
     * ({@code missing_items}, {@code same_item}, {@code invalid_amount}, {@code too_large}).
     * A single caravan run must be able to carry each side, mirroring DockRegistry.serviceDock's cargo check.
     */
    public static String validateTerms(String giveItem, int giveAmount, int giveMaxStack,
                                       String wantItem, int wantAmount, int wantMaxStack, int cargoStacks)
    {
        if (giveItem == null || wantItem == null || giveItem.isBlank() || wantItem.isBlank()
                || "minecraft:air".equals(giveItem) || "minecraft:air".equals(wantItem))
            return "missing_items";
        if (giveItem.equals(wantItem))
            return "same_item";
        if (giveAmount <= 0 || wantAmount <= 0)
            return "invalid_amount";
        int stacks = Math.max(1, Math.min(MAX_CARGO_STACKS, cargoStacks));
        if (stacksFor(giveAmount, giveMaxStack) > stacks || stacksFor(wantAmount, wantMaxStack) > stacks)
            return "too_large";
        return null;
    }

    /** The seller's dock record holds the offer exactly as listed. */
    public static void applySellerTerms(DockRegistry.Record seller, MarketListing listing)
    {
        seller.exportId = listing.giveItem();
        seller.exportAmt = listing.giveAmount();
        seller.wantId = listing.wantItem();
        seller.wantAmt = listing.wantAmount();
    }

    /** The buyer mirrors the listing: ships what the seller wants, receives what the seller gives. */
    public static void applyBuyerTerms(DockRegistry.Record buyer, MarketListing listing)
    {
        buyer.exportId = listing.wantItem();
        buyer.exportAmt = listing.wantAmount();
        buyer.wantId = listing.giveItem();
        buyer.wantAmt = listing.giveAmount();
    }

    public static boolean buyerMatches(DockRegistry.Record buyer, MarketListing listing)
    {
        return buyer != null
                && listing.wantItem().equals(buyer.exportId) && listing.wantAmount() == buyer.exportAmt
                && listing.giveItem().equals(buyer.wantId) && listing.giveAmount() == buyer.wantAmt;
    }

    /**
     * Stand-in partner record handed to DockRegistry.serviceDock for a market deal. Built from the listing
     * (the source of truth) and never "operating", so the native code neither waits for the seller to
     * initiate nor sends the two wagons to a rendezvous: the buyer's caravan drives to the seller's dock.
     */
    public static DockRegistry.Record sellerProxy(MarketListing listing)
    {
        DockRegistry.Record proxy = new DockRegistry.Record();
        proxy.owner = listing.owner();
        proxy.ownerName = listing.ownerName();
        applySellerTerms(proxy, listing);
        proxy.operating = false;
        proxy.wagonId = null;
        proxy.creative = false;
        proxy.banditMode = false;
        proxy.freight = false;
        return proxy;
    }

    public static SellerState sellerState(boolean dockPresent, boolean hasChest, int stock, int giveAmount,
                                          int room, int roomNeeded)
    {
        if (!dockPresent)
            return SellerState.MISSING_DOCK;
        if (!hasChest)
            return SellerState.NO_CHEST;
        if (stock < giveAmount)
            return SellerState.OUT_OF_STOCK;
        if (room < roomNeeded)
            return SellerState.NO_ROOM;
        return SellerState.AVAILABLE;
    }

    /** A player may trade between their own docks; only a dock buying from its own offer is refused. */
    public static BuyerBlock buyerBlock(boolean sameDock, boolean buyerListed, boolean hasCaravan,
                                        boolean hasChest, int stock, int needed)
    {
        if (sameDock)
            return BuyerBlock.SAME_DOCK;
        if (buyerListed)
            return BuyerBlock.BUYER_LISTED;
        if (!hasCaravan)
            return BuyerBlock.NO_CARAVAN;
        if (!hasChest)
            return BuyerBlock.NO_CHEST;
        if (stock < needed)
            return BuyerBlock.NOT_ENOUGH_STOCK;
        return BuyerBlock.NONE;
    }
}
