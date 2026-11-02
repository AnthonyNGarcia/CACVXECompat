package com.cacxve.core;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Find Trades village list")
class VillageOffersTest
{
    private static final Config.TradeDefinition SELLS_WHEAT =
            new Config.TradeDefinition("farm_wheat", "minecraft:wheat", "minecraft:emerald", 24, 2, "farming");
    private static final Config.TradeDefinition BUYS_WHEAT =
            new Config.TradeDefinition("farm_wheat_reverse", "minecraft:emerald", "minecraft:wheat", 1, 24, "");
    private static final Config.TradeDefinition SELLS_LOGS =
            new Config.TradeDefinition("forest_logs", "minecraft:oak_log", "minecraft:emerald", 16, 3, "forestry");
    private static final Config.TradeDefinition COMPUTED =
            new Config.TradeDefinition("computed_minecraft_wheat_for_minecraft_oak_log", "minecraft:oak_log",
                    "minecraft:wheat", 32, 48, "");

    private static VillageOffers.Village village(String name, int distance, Supplier<Config.TradeDefinition> computed,
                                                 Config.TradeDefinition... trades)
    {
        return new VillageOffers.Village(new BlockPos(distance, 64, 0), name, "Farming", distance, List.of(trades), computed);
    }

    private static List<String> ids(List<VillageOffers.Entry> entries)
    {
        return entries.stream().map(VillageOffers.Entry::tradeId).toList();
    }

    @Test
    void emptySamplesListEachVillageOnceAsASummary()
    {
        List<VillageOffers.Entry> entries = VillageOffers.build("", "", List.of(
                village("Briarwatch", 54, () -> null, SELLS_WHEAT, BUYS_WHEAT, SELLS_LOGS),
                village("Cinderbook", 120, () -> null, SELLS_WHEAT, BUYS_WHEAT)));
        assertEquals(List.of("Briarwatch", "Cinderbook"), entries.stream().map(VillageOffers.Entry::name).toList());
        assertTrue(entries.stream().allMatch(VillageOffers.Entry::summary), "summaries carry no trade to select");
        assertEquals("Farming", entries.get(0).type());
        assertEquals(54, entries.get(0).distance());
    }

    @Test
    void exportSampleListsWhatVillagesBuy()
    {
        List<VillageOffers.Entry> entries = VillageOffers.build("minecraft:wheat", "",
                List.of(village("Briarwatch", 54, () -> null, SELLS_WHEAT, BUYS_WHEAT, SELLS_LOGS)));
        assertEquals(List.of("farm_wheat_reverse"), ids(entries));
        VillageOffers.Entry entry = entries.get(0);
        assertEquals("minecraft:emerald", entry.receiveItem(), "the player receives what the village exports");
        assertEquals(24, entry.payAmount(), "the player pays what the village imports");
    }

    @Test
    void importSampleListsWhatVillagesSell()
    {
        assertEquals(List.of("forest_logs"), ids(VillageOffers.build("", "minecraft:oak_log",
                List.of(village("Oakhollow", 80, () -> null, SELLS_WHEAT, BUYS_WHEAT, SELLS_LOGS)))));
    }

    @Test
    void bothSamplesMatchExactlyAndOnlyFallBackToAComputedOffer()
    {
        AtomicInteger computedCalls = new AtomicInteger();
        Supplier<Config.TradeDefinition> computed = () ->
        {
            computedCalls.incrementAndGet();
            return COMPUTED;
        };
        assertEquals(List.of("farm_wheat"), ids(VillageOffers.build("minecraft:emerald", "minecraft:wheat",
                List.of(village("Fernmoor", 60, computed, SELLS_WHEAT, BUYS_WHEAT)))));
        assertEquals(0, computedCalls.get(), "a catalog match needs no computed barter");

        assertEquals(List.of(COMPUTED.id()), ids(VillageOffers.build("minecraft:wheat", "minecraft:oak_log",
                List.of(village("Fernmoor", 60, computed, SELLS_WHEAT, BUYS_WHEAT)))));
        assertEquals(1, computedCalls.get());
        assertTrue(VillageOffers.build("minecraft:wheat", "minecraft:oak_log",
                List.of(village("Fernmoor", 60, () -> null, SELLS_WHEAT))).isEmpty());
    }

    @Test
    void oneSidedSamplesNeverComputeABarter()
    {
        AtomicInteger computedCalls = new AtomicInteger();
        VillageOffers.build("minecraft:diamond", "", List.of(village("Goldcrest", 90, () ->
        {
            computedCalls.incrementAndGet();
            return COMPUTED;
        }, SELLS_WHEAT)));
        assertEquals(0, computedCalls.get());
    }

    @Test
    void listIsCappedToBoundTheNetworkPacket()
    {
        List<VillageOffers.Village> villages = new ArrayList<>();
        for (int index = 0; index < VillageOffers.MAX_ENTRIES + 40; index++)
            villages.add(village("Village " + index, index, () -> null, BUYS_WHEAT));
        assertEquals(VillageOffers.MAX_ENTRIES, VillageOffers.build("", "", villages).size());
        assertEquals(VillageOffers.MAX_ENTRIES, VillageOffers.build("minecraft:wheat", "", villages).size());
    }
}
