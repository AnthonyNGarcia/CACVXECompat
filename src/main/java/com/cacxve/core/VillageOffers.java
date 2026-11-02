package com.cacxve.core;

import com.cacxve.mixin.DockRegistryAccessor;
import com.example.villagerecruits.faction.VillageFaction;
import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Village routes for a player dock's Find Trades list. With empty sample slots every village gets one summary
 * row; otherwise each village's catalog is filtered by the samples (Export = what the player gives, Import =
 * what they want), falling back to a computed barter offer when both are set and no catalog trade matches.
 */
public final class VillageOffers
{
    public static final int MAX_ENTRIES = 256;

    /** One list row; {@code tradeId} is blank for a village summary, which cannot be selected. */
    public record Entry(BlockPos village, String name, String type, int distance, String tradeId,
                        String receiveItem, int receiveAmount, String payItem, int payAmount)
    {
        public boolean summary()
        {
            return tradeId.isEmpty();
        }
    }

    public record Snapshot(BlockPos dock, boolean overview, boolean truncated, List<Entry> entries)
    {
    }

    record Village(BlockPos dock, String name, String type, int distance, List<Config.TradeDefinition> catalog,
                   Supplier<Config.TradeDefinition> computed)
    {
    }

    private VillageOffers()
    {
    }

    public static Snapshot snapshot(ServerLevel level, BlockPos dockPos)
    {
        CaravanDockBlockEntity dock = level.getBlockEntity(dockPos) instanceof CaravanDockBlockEntity entity ? entity : null;
        String gives = dock == null ? "" : VillageTradeManager.sampleId(dock, 0);
        String wants = dock == null ? "" : VillageTradeManager.sampleId(dock, 1);
        List<Entry> entries = build(gives, wants, villages(level, dockPos, gives, wants));
        return new Snapshot(dockPos, gives.isEmpty() && wants.isEmpty(), entries.size() >= MAX_ENTRIES, entries);
    }

    /** Village docks registered in this level, nearest first. */
    private static List<Village> villages(ServerLevel level, BlockPos dockPos, String gives, String wants)
    {
        Map<BlockPos, DockRegistry.Record> docks = ((DockRegistryAccessor) (Object) DockRegistry.get(level)).cacxvecompat$docks();
        List<Village> villages = new ArrayList<>();
        for (Map.Entry<BlockPos, DockRegistry.Record> entry : docks.entrySet())
        {
            DockRegistry.Record record = entry.getValue();
            if (entry.getKey().equals(dockPos) || !VillageTradeManager.isVillageOwner(record.owner))
                continue;
            VillageFaction faction = VillageTradeManager.factionForOwnerForUi(record.owner);
            if (faction == null)
                continue;
            String name = record.ownerName == null || record.ownerName.isBlank() ? "Village" : record.ownerName;
            villages.add(new Village(entry.getKey(), name, VillageTradeManager.villageType(faction),
                    (int) Math.sqrt(entry.getKey().distSqr(dockPos)), VillageTradeManager.tradesFor(faction),
                    () -> VillageTradeManager.computedOfferFor(faction, gives, wants)));
        }
        villages.sort(Comparator.comparingInt(Village::distance));
        return villages;
    }

    static List<Entry> build(String gives, String wants, List<Village> villages)
    {
        boolean overview = gives.isEmpty() && wants.isEmpty();
        List<Entry> entries = new ArrayList<>();
        for (Village village : villages)
        {
            List<Config.TradeDefinition> trades = overview ? List.of() : matching(village.catalog(), gives, wants);
            if (trades.isEmpty() && !gives.isEmpty() && !wants.isEmpty())
            {
                Config.TradeDefinition computed = village.computed().get();
                trades = computed == null ? List.of() : List.of(computed);
            }
            if (overview)
                entries.add(new Entry(village.dock(), village.name(), village.type(), village.distance(), "", "", 0, "", 0));
            for (Config.TradeDefinition trade : trades)
            {
                if (entries.size() >= MAX_ENTRIES)
                    return entries;
                entries.add(new Entry(village.dock(), village.name(), village.type(), village.distance(), trade.id(),
                        trade.villageExportItem(), trade.villageExportQuantity(),
                        trade.villageImportItem(), trade.villageImportQuantity()));
            }
            if (entries.size() >= MAX_ENTRIES)
                return entries;
        }
        return entries;
    }

    /** Catalog trades for the samples: what the player gives is what the village imports, and vice versa. */
    public static List<Config.TradeDefinition> matching(List<Config.TradeDefinition> catalog, String gives, String wants)
    {
        return catalog.stream()
                .filter(trade -> gives.isEmpty() || gives.equals(trade.villageImportItem()))
                .filter(trade -> wants.isEmpty() || wants.equals(trade.villageExportItem()))
                .sorted(Comparator.comparing(Config.TradeDefinition::villageExportItem)
                        .thenComparing(Config.TradeDefinition::villageImportItem))
                .toList();
    }
}
