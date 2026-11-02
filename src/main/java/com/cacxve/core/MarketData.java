package com.cacxve.core;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** World-wide store of posted player market offers, keyed by dimension and seller dock position. */
public class MarketData extends SavedData
{
    public static final String ID = "cacxvecompat_player_market";
    /** 1 = 1.2.0, the first release with the market. Bump on layout changes; see README. */
    public static final int FORMAT_VERSION = 1;

    private final Map<String, Map<BlockPos, MarketListing>> byDimension = new HashMap<>();

    public static MarketData load(CompoundTag tag)
    {
        MarketData data = new MarketData();
        SaveFormat.read(tag, ID, FORMAT_VERSION);
        ListTag list = tag.getList("Listings", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++)
        {
            CompoundTag entry = list.getCompound(index);
            if (!entry.hasUUID("Owner") || !entry.contains("Dock", Tag.TAG_LONG))
                continue;
            try
            {
                MarketListing listing = new MarketListing(entry.getString("Dim"), BlockPos.of(entry.getLong("Dock")),
                        entry.getUUID("Owner"), entry.getString("OwnerName"), entry.getString("Give"),
                        entry.getInt("GiveAmt"), entry.getString("Want"), entry.getInt("WantAmt"),
                        entry.getLong("Posted"), entry.getInt("MaxTrades"), entry.getInt("TradesDone"));
                if (MarketRules.validateTerms(listing.giveItem(), listing.giveAmount(), 64,
                        listing.wantItem(), listing.wantAmount(), 64, MarketRules.MAX_CARGO_STACKS) == null)
                    data.putQuietly(listing);
            }
            catch (RuntimeException problem)
            {
                SaveFormat.skipped(ID, entry, problem);
            }
        }
        return data;
    }

    public MarketListing get(String dimension, BlockPos dock)
    {
        Map<BlockPos, MarketListing> listings = byDimension.get(dimension);
        return listings == null ? null : listings.get(dock);
    }

    public boolean contains(String dimension, BlockPos dock)
    {
        Map<BlockPos, MarketListing> listings = byDimension.get(dimension);
        return listings != null && listings.containsKey(dock);
    }

    public void put(MarketListing listing)
    {
        putQuietly(listing);
        setDirty();
    }

    private void putQuietly(MarketListing listing)
    {
        byDimension.computeIfAbsent(listing.dimension(), ignored -> new HashMap<>()).put(listing.dock(), listing);
    }

    public MarketListing remove(String dimension, BlockPos dock)
    {
        Map<BlockPos, MarketListing> listings = byDimension.get(dimension);
        MarketListing removed = listings == null ? null : listings.remove(dock);
        if (removed != null)
            setDirty();
        return removed;
    }

    public List<MarketListing> listings(String dimension)
    {
        Map<BlockPos, MarketListing> listings = byDimension.get(dimension);
        return listings == null ? List.of() : new ArrayList<>(listings.values());
    }

    public int size()
    {
        return byDimension.values().stream().mapToInt(Map::size).sum();
    }

    @Override
    public CompoundTag save(CompoundTag tag)
    {
        tag.putInt(SaveFormat.KEY, FORMAT_VERSION);
        ListTag list = new ListTag();
        for (Map<BlockPos, MarketListing> listings : byDimension.values())
        {
            for (MarketListing listing : listings.values())
            {
                CompoundTag entry = new CompoundTag();
                entry.putString("Dim", listing.dimension());
                entry.putLong("Dock", listing.dock().asLong());
                entry.putUUID("Owner", listing.owner());
                entry.putString("OwnerName", listing.ownerName());
                entry.putString("Give", listing.giveItem());
                entry.putInt("GiveAmt", listing.giveAmount());
                entry.putString("Want", listing.wantItem());
                entry.putInt("WantAmt", listing.wantAmount());
                entry.putLong("Posted", listing.postedAt());
                entry.putInt("MaxTrades", listing.maxTrades());
                entry.putInt("TradesDone", listing.tradesDone());
                list.add(entry);
            }
        }
        tag.put("Listings", list);
        return tag;
    }
}
