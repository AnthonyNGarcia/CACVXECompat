package com.cacxve.core;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SavedDataTest
{
    @Test
    void tradeDataStoresCopiesAndNeighbors()
    {
        VillageTradeData data = new VillageTradeData();
        BlockPos dock = new BlockPos(4, 70, -2);
        data.setDock("village_a", dock);

        assertEquals(dock, data.dockFor("village_a"));
        assertTrue(data.containsDock(dock));
        assertTrue(data.containsDock(dock.east()));
        assertFalse(data.containsDock(dock.north()));
        Map<String, BlockPos> copy = data.docks();
        copy.clear();
        assertEquals(dock, data.dockFor("village_a"));
    }

    @Test
    void tradeDataRoundTripsNbt()
    {
        VillageTradeData data = new VillageTradeData();
        data.setDock("village_a", new BlockPos(1, 2, 3));
        VillageTradeData loaded = VillageTradeData.load(data.save(new CompoundTag()));
        assertEquals(new BlockPos(1, 2, 3), loaded.dockFor("village_a"));
    }

    @Test
    void tradeDataRemovalAndReplacementAreSafe()
    {
        VillageTradeData data = new VillageTradeData();
        data.setDock("village_a", new BlockPos(1, 2, 3));
        data.setDock("village_a", new BlockPos(4, 5, 6));
        data.removeDock("missing");
        data.removeDock("village_a");
        assertNull(data.dockFor("village_a"));
    }

    @Test
    void typeDataRoundTripsAndReplaces()
    {
        VillageTypeData data = new VillageTypeData();
        data.setType("village_a", "farming");
        data.setType("village_a", "mining");
        VillageTypeData loaded = VillageTypeData.load(data.save(new CompoundTag()));
        assertEquals("mining", loaded.typeFor("village_a"));
        assertNull(loaded.typeFor("missing"));
    }

    @Test
    void routeDataRoundTripsVillageRoutesAndPlayerDeals()
    {
        BlockPos villageBuyer = new BlockPos(1, 64, 1);
        BlockPos villageDock = new BlockPos(40, 64, 40);
        BlockPos marketBuyer = new BlockPos(-5, 70, 9);
        BlockPos seller = new BlockPos(100, 66, -20);
        RouteData data = new RouteData();
        data.replaceWith(
                Map.of(villageBuyer, RouteEntry.village(villageDock, RouteEntry.OVERWORLD),
                        marketBuyer, RouteEntry.player(seller, "minecraft:the_nether")),
                Map.of(villageBuyer, 5),
                Map.of(villageDock, "farming_wheat"),
                Map.of(villageDock, 5));
        assertTrue(data.isDirty());

        RouteData loaded = RouteData.load(data.save(new CompoundTag()));
        assertEquals(RouteEntry.village(villageDock, RouteEntry.OVERWORLD), loaded.routes().get(villageBuyer));
        assertEquals(RouteEntry.player(seller, "minecraft:the_nether"), loaded.routes().get(marketBuyer));
        assertEquals(5, loaded.routeMultipliers().get(villageBuyer));
        assertNull(loaded.routeMultipliers().get(marketBuyer));
        assertEquals("farming_wheat", loaded.activeTrades().get(villageDock));
        assertEquals(5, loaded.targetMultipliers().get(villageDock));
    }

    @Test
    void routeDataReplaceDropsStoppedRoutes()
    {
        BlockPos buyer = new BlockPos(1, 64, 1);
        RouteData data = new RouteData();
        data.replaceWith(Map.of(buyer, RouteEntry.village(new BlockPos(9, 64, 9), RouteEntry.OVERWORLD)),
                Map.of(), Map.of(), Map.of());
        data.replaceWith(Map.of(), Map.of(), Map.of(), Map.of());
        assertTrue(RouteData.load(data.save(new CompoundTag())).routes().isEmpty());
    }

    @Test
    void routeEntryDefaultsBlankDimensionToOverworld()
    {
        assertEquals(RouteEntry.OVERWORLD, new RouteEntry(BlockPos.ZERO, RouteKind.PLAYER, "").dimension());
        assertEquals(RouteKind.VILLAGE, RouteKind.parse("anything-else"));
        assertEquals(RouteKind.PLAYER, RouteKind.parse(RouteKind.PLAYER.id()));
    }

    @Test
    void marketDataRoundTripsListingsPerDimension()
    {
        UUID seller = UUID.fromString("00000000-0000-0000-0000-00000000beef");
        MarketListing overworld = new MarketListing(RouteEntry.OVERWORLD, new BlockPos(5, 64, 5), seller, "Alice",
                "minecraft:diamond", 4, "minecraft:iron_ingot", 16, 1200L);
        MarketListing nether = new MarketListing("minecraft:the_nether", new BlockPos(5, 64, 5), seller, "Alice",
                "minecraft:quartz", 32, "minecraft:emerald", 2, 1300L);
        MarketData data = new MarketData();
        data.put(overworld);
        data.put(nether);

        MarketData loaded = MarketData.load(data.save(new CompoundTag()));
        assertEquals(2, loaded.size());
        assertEquals(overworld, loaded.get(RouteEntry.OVERWORLD, new BlockPos(5, 64, 5)));
        assertEquals(nether, loaded.get("minecraft:the_nether", new BlockPos(5, 64, 5)));
        assertTrue(loaded.contains(RouteEntry.OVERWORLD, new BlockPos(5, 64, 5)));
        assertFalse(loaded.contains(RouteEntry.OVERWORLD, new BlockPos(6, 64, 5)));
        assertEquals(1, loaded.listings("minecraft:the_nether").size());
    }

    @Test
    void marketDataRemoveAndReplace()
    {
        UUID seller = UUID.randomUUID();
        BlockPos dock = new BlockPos(1, 2, 3);
        MarketData data = new MarketData();
        data.put(new MarketListing(RouteEntry.OVERWORLD, dock, seller, "Bob", "minecraft:wheat", 16,
                "minecraft:emerald", 1, 0L));
        data.put(new MarketListing(RouteEntry.OVERWORLD, dock, seller, "Bob", "minecraft:wheat", 32,
                "minecraft:emerald", 2, 5L));
        assertEquals(1, data.size(), "re-posting from the same dock replaces the old offer");
        assertEquals(32, data.get(RouteEntry.OVERWORLD, dock).giveAmount());
        assertNull(data.remove(RouteEntry.OVERWORLD, new BlockPos(9, 9, 9)));
        assertNotNull(data.remove(RouteEntry.OVERWORLD, dock));
        assertTrue(data.listings(RouteEntry.OVERWORLD).isEmpty());
    }

    @Test
    void marketDataSkipsCorruptListingsOnLoad()
    {
        UUID seller = UUID.randomUUID();
        MarketData data = new MarketData();
        data.put(new MarketListing(RouteEntry.OVERWORLD, new BlockPos(1, 1, 1), seller, "Bob", "minecraft:wheat", 0,
                "minecraft:emerald", 1, 0L));
        data.put(new MarketListing(RouteEntry.OVERWORLD, new BlockPos(2, 2, 2), seller, "Bob", "minecraft:wheat", 8,
                "minecraft:wheat", 1, 0L));
        assertEquals(0, MarketData.load(data.save(new CompoundTag())).size());
    }

    @Test
    void routeDataKeepsDealLimitsAndProgressAndStampsItsFormat()
    {
        BlockPos buyer = new BlockPos(3, 70, 3);
        RouteEntry deal = RouteEntry.player(new BlockPos(30, 70, 30), RouteEntry.OVERWORLD, 10).withTradeDone().withTradeDone();
        RouteData data = new RouteData();
        data.replaceWith(Map.of(buyer, deal), Map.of(), Map.of(), Map.of());
        CompoundTag saved = data.save(new CompoundTag());
        assertEquals(RouteData.FORMAT_VERSION, saved.getInt(SaveFormat.KEY));

        RouteEntry loaded = RouteData.load(saved).routes().get(buyer);
        assertEquals(deal, loaded);
        assertEquals(10, loaded.maxTrades());
        assertEquals(2, loaded.tradesDone());
    }

    @Test
    void routeDataSkipsEntriesWithoutPositionsInsteadOfInventingThem()
    {
        CompoundTag good = new CompoundTag();
        good.putLong("Dock", new BlockPos(1, 64, 1).asLong());
        good.putLong("Target", new BlockPos(9, 64, 9).asLong());
        good.putString("Kind", "village");
        CompoundTag broken = new CompoundTag();
        broken.putString("Kind", "player");
        ListTag routes = new ListTag();
        routes.add(broken);
        routes.add(good);
        CompoundTag tag = new CompoundTag();
        tag.put("Routes", routes);

        Map<BlockPos, RouteEntry> loaded = RouteData.load(tag).routes();
        assertEquals(1, loaded.size());
        assertEquals(RouteEntry.village(new BlockPos(9, 64, 9), RouteEntry.OVERWORLD), loaded.get(new BlockPos(1, 64, 1)));
    }

    @Test
    void marketDataKeepsOfferLimitsAndProgress()
    {
        MarketListing listing = new MarketListing(RouteEntry.OVERWORLD, new BlockPos(7, 64, 7), UUID.randomUUID(), "Cara",
                "minecraft:bread", 8, "minecraft:wheat", 12, 40L, 5, 3);
        MarketData data = new MarketData();
        data.put(listing);
        CompoundTag saved = data.save(new CompoundTag());
        assertEquals(MarketData.FORMAT_VERSION, saved.getInt(SaveFormat.KEY));
        assertEquals(listing, MarketData.load(saved).get(RouteEntry.OVERWORLD, new BlockPos(7, 64, 7)));
    }

    @Test
    void dockNameDataRoundTripsAndTracksNumbersPerOwner()
    {
        UUID lysho = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        DockNameData data = new DockNameData();
        data.put(RouteEntry.OVERWORLD, new BlockPos(1, 64, 1), new DockNameData.Entry(lysho, 1, ""));
        data.put("minecraft:the_nether", new BlockPos(1, 64, 1), new DockNameData.Entry(lysho, 3, "Nether Depot"));
        data.put(RouteEntry.OVERWORLD, new BlockPos(5, 64, 5), new DockNameData.Entry(other, 1, "Farm"));
        assertTrue(data.isDirty());
        assertEquals(Set.of(1, 3), data.numbersUsedBy(lysho), "numbers are per owner, across dimensions");

        CompoundTag saved = data.save(new CompoundTag());
        assertEquals(DockNameData.FORMAT_VERSION, saved.getInt(SaveFormat.KEY));
        DockNameData loaded = DockNameData.load(saved);
        assertEquals(3, loaded.size());
        assertEquals(new DockNameData.Entry(lysho, 3, "Nether Depot"), loaded.get("minecraft:the_nether", new BlockPos(1, 64, 1)));
        assertEquals("", loaded.get(RouteEntry.OVERWORLD, new BlockPos(1, 64, 1)).name());
        assertNotNull(loaded.remove(RouteEntry.OVERWORLD, new BlockPos(1, 64, 1)));
        assertEquals(Set.of(3), loaded.numbersUsedBy(lysho), "a removed dock frees its number");
    }
}
