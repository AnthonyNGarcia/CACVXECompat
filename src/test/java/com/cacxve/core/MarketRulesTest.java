package com.cacxve.core;

import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Player market rules (pure, against real DockRegistry.Record objects)")
class MarketRulesTest
{
    private static final UUID SELLER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final MarketListing LISTING = new MarketListing(RouteEntry.OVERWORLD, new BlockPos(10, 64, 10),
            SELLER, "Alice", "minecraft:diamond", 4, "minecraft:iron_ingot", 16, 0L);

    /** Oracle copy of DockRegistry.mirrors (C&C 1.0.14). */
    private static boolean mirrors(DockRegistry.Record a, DockRegistry.Record b)
    {
        return a.exportId.equals(b.wantId) && a.exportAmt == b.wantAmt
                && b.exportId.equals(a.wantId) && b.exportAmt == a.wantAmt;
    }

    @Test
    void validTermsPass()
    {
        assertNull(MarketRules.validateTerms("minecraft:diamond", 4, 64, "minecraft:iron_ingot", 16, 64, 6));
    }

    @Test
    void missingOrAirItemsAreRejected()
    {
        assertEquals("missing_items", MarketRules.validateTerms("", 4, 64, "minecraft:iron_ingot", 16, 64, 6));
        assertEquals("missing_items", MarketRules.validateTerms("minecraft:diamond", 4, 64, null, 16, 64, 6));
        assertEquals("missing_items", MarketRules.validateTerms("minecraft:air", 4, 64, "minecraft:iron_ingot", 16, 64, 6));
    }

    @Test
    void tradingAnItemForItselfIsRejected()
    {
        assertEquals("same_item", MarketRules.validateTerms("minecraft:wheat", 4, 64, "minecraft:wheat", 8, 64, 6));
    }

    @Test
    void nonPositiveAmountsAreRejected()
    {
        assertEquals("invalid_amount", MarketRules.validateTerms("minecraft:diamond", 0, 64, "minecraft:iron_ingot", 16, 64, 6));
        assertEquals("invalid_amount", MarketRules.validateTerms("minecraft:diamond", 4, 64, "minecraft:iron_ingot", -1, 64, 6));
    }

    @Test
    void eachSideMustFitInOneCaravanRun()
    {
        assertNull(MarketRules.validateTerms("minecraft:diamond", 384, 64, "minecraft:iron_ingot", 1, 64, 6));
        assertEquals("too_large", MarketRules.validateTerms("minecraft:diamond", 385, 64, "minecraft:iron_ingot", 1, 64, 6));
        assertEquals("too_large", MarketRules.validateTerms("minecraft:diamond", 1, 64, "minecraft:ender_pearl", 97, 16, 6),
                "16-stackables count by their own stack size");
        assertEquals("too_large", MarketRules.validateTerms("minecraft:diamond", 1, 64, "minecraft:iron_ingot", 2000, 64, 500),
                "cargoStacks is clamped to the native maximum of 27");
    }

    @Test
    void stacksForRoundsUp()
    {
        assertEquals(1, MarketRules.stacksFor(1, 64));
        assertEquals(1, MarketRules.stacksFor(64, 64));
        assertEquals(2, MarketRules.stacksFor(65, 64));
        assertEquals(3, MarketRules.stacksFor(3, 1));
        assertEquals(5, MarketRules.stacksFor(5, 0), "a broken max stack size of 0 is treated as 1");
    }

    @Test
    void buyerTermsMirrorTheListingSoNativeMatchingAccepts()
    {
        DockRegistry.Record buyer = new DockRegistry.Record();
        MarketRules.applyBuyerTerms(buyer, LISTING);
        assertEquals("minecraft:iron_ingot", buyer.exportId);
        assertEquals(16, buyer.exportAmt);
        assertEquals("minecraft:diamond", buyer.wantId);
        assertEquals(4, buyer.wantAmt);
        assertTrue(buyer.hasOffer());
        assertTrue(MarketRules.buyerMatches(buyer, LISTING));
        assertTrue(mirrors(buyer, MarketRules.sellerProxy(LISTING)),
                "buyer and seller proxy must satisfy DockRegistry.mirrors() or serviceDock never dispatches");
    }

    @Test
    void changedOfferNoLongerMatchesTheBuyer()
    {
        DockRegistry.Record buyer = new DockRegistry.Record();
        MarketRules.applyBuyerTerms(buyer, LISTING);
        MarketListing changed = new MarketListing(LISTING.dimension(), LISTING.dock(), SELLER, "Alice",
                "minecraft:diamond", 3, "minecraft:iron_ingot", 16, 1L);
        assertFalse(MarketRules.buyerMatches(buyer, changed));
        assertFalse(MarketRules.buyerMatches(null, LISTING));
        assertFalse(changed.sameTerms(LISTING.giveItem(), LISTING.giveAmount(), LISTING.wantItem(), LISTING.wantAmount()));
        assertTrue(LISTING.sameTerms("minecraft:diamond", 4, "minecraft:iron_ingot", 16));
    }

    @Test
    void sellerProxyIsPassiveSoTheBuyerAlwaysDrives()
    {
        DockRegistry.Record proxy = MarketRules.sellerProxy(LISTING);
        assertEquals(SELLER, proxy.owner, "native serviceDock skips partners without an owner");
        assertEquals("Alice", proxy.ownerName);
        assertTrue(proxy.hasOffer());
        assertFalse(proxy.operating, "an operating partner with a lower position would make the native code wait for the seller");
        assertNull(proxy.wagonId, "no partner wagon means no rendezvous: the buyer drives to the seller's dock");
        assertFalse(proxy.creative);
        assertFalse(proxy.banditMode);
        assertFalse(proxy.freight);
    }

    @Test
    void sellerStateChecksDockChestStockThenRoom()
    {
        assertEquals(MarketRules.SellerState.MISSING_DOCK, MarketRules.sellerState(false, true, 99, 4, 99, 16));
        assertEquals(MarketRules.SellerState.NO_CHEST, MarketRules.sellerState(true, false, 99, 4, 99, 16));
        assertEquals(MarketRules.SellerState.OUT_OF_STOCK, MarketRules.sellerState(true, true, 3, 4, 99, 16));
        assertEquals(MarketRules.SellerState.NO_ROOM, MarketRules.sellerState(true, true, 4, 4, 15, 16));
        assertEquals(MarketRules.SellerState.AVAILABLE, MarketRules.sellerState(true, true, 4, 4, 16, 16));
    }

    @Test
    void buyerBlocksAreReportedInPriorityOrder()
    {
        assertEquals(MarketRules.BuyerBlock.SAME_DOCK, MarketRules.buyerBlock(true, true, false, false, 0, 16));
        assertEquals(MarketRules.BuyerBlock.BUYER_LISTED, MarketRules.buyerBlock(false, true, false, false, 0, 16));
        assertEquals(MarketRules.BuyerBlock.NO_CARAVAN, MarketRules.buyerBlock(false, false, false, true, 99, 16));
        assertEquals(MarketRules.BuyerBlock.NO_CHEST, MarketRules.buyerBlock(false, false, true, false, 0, 16));
        assertEquals(MarketRules.BuyerBlock.NOT_ENOUGH_STOCK, MarketRules.buyerBlock(false, false, true, true, 15, 16));
        assertEquals(MarketRules.BuyerBlock.NONE, MarketRules.buyerBlock(false, false, true, true, 16, 16));
    }

    @Test
    void tradeLimitsTreatBlankOrZeroAsUnlimited()
    {
        assertEquals(0, MarketRules.normalizeTradeLimit(0));
        assertEquals(0, MarketRules.normalizeTradeLimit(-5));
        assertEquals(10, MarketRules.normalizeTradeLimit(10));
        assertEquals(MarketRules.MAX_TRADE_LIMIT, MarketRules.normalizeTradeLimit(1_000_000));
        assertFalse(MarketRules.limitReached(0, 500), "0 means no limit");
        assertFalse(MarketRules.limitReached(3, 2));
        assertTrue(MarketRules.limitReached(3, 3));
        assertEquals(-1, MarketRules.tradesLeft(0, 7));
        assertEquals(1, MarketRules.tradesLeft(3, 2));
        assertEquals(0, MarketRules.tradesLeft(3, 9));
    }

    @Test
    void offersAndDealsCountTradesUpToTheirLimits()
    {
        MarketListing limited = new MarketListing(LISTING.dimension(), LISTING.dock(), SELLER, "Alice",
                "minecraft:diamond", 4, "minecraft:iron_ingot", 16, 0L, 2, 0);
        MarketListing once = limited.withTradeDone();
        assertEquals(1, once.tradesDone());
        assertFalse(once.limitReached());
        assertTrue(once.withTradeDone().limitReached());
        assertTrue(once.sameTerms("minecraft:diamond", 4, "minecraft:iron_ingot", 16),
                "counting must not change the terms buyers mirror");
        assertFalse(LISTING.withTradeDone().withTradeDone().limitReached(), "unlimited offers never run out");

        RouteEntry deal = RouteEntry.player(LISTING.dock(), RouteEntry.OVERWORLD, 2);
        assertEquals(RouteKind.PLAYER, deal.kind());
        assertEquals(0, deal.tradesDone());
        assertFalse(deal.withTradeDone().limitReached());
        assertTrue(deal.withTradeDone().withTradeDone().limitReached());
        assertFalse(RouteEntry.player(LISTING.dock(), RouteEntry.OVERWORLD).withTradeDone().limitReached());
        assertEquals(MarketRules.MAX_TRADE_LIMIT, RouteEntry.player(LISTING.dock(), RouteEntry.OVERWORLD, 123456).maxTrades());
        assertEquals(0, RouteEntry.player(LISTING.dock(), RouteEntry.OVERWORLD, -1).maxTrades());
    }
}
