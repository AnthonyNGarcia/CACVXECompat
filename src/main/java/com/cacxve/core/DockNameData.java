package com.cacxve.core;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Player dock names, keyed by dimension and dock position. Logic lives in {@link DockNames}. */
public class DockNameData extends SavedData
{
    public static final String ID = "cacxvecompat_dock_names";
    /** 1 = 1.2.0. Bump on layout changes; see README. */
    public static final int FORMAT_VERSION = 1;

    /** {@code number} backs the default "&lt;owner&gt; Dock &lt;number&gt;" name; {@code name} is blank until renamed. */
    public record Entry(UUID owner, int number, String name)
    {
        public Entry
        {
            name = name == null ? "" : name;
        }
    }

    private final Map<String, Map<BlockPos, Entry>> byDimension = new HashMap<>();

    public static DockNameData load(CompoundTag tag)
    {
        DockNameData data = new DockNameData();
        SaveFormat.read(tag, ID, FORMAT_VERSION);
        ListTag list = tag.getList("Docks", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++)
        {
            CompoundTag entry = list.getCompound(index);
            if (!entry.hasUUID("Owner") || !entry.contains("Dock", Tag.TAG_LONG))
                continue;
            try
            {
                data.byDimension.computeIfAbsent(entry.getString("Dim"), ignored -> new HashMap<>())
                        .put(BlockPos.of(entry.getLong("Dock")),
                                new Entry(entry.getUUID("Owner"), entry.getInt("Number"), entry.getString("Name")));
            }
            catch (RuntimeException problem)
            {
                SaveFormat.skipped(ID, entry, problem);
            }
        }
        return data;
    }

    public Entry get(String dimension, BlockPos dock)
    {
        Map<BlockPos, Entry> docks = byDimension.get(dimension);
        return docks == null ? null : docks.get(dock);
    }

    public void put(String dimension, BlockPos dock, Entry entry)
    {
        byDimension.computeIfAbsent(dimension, ignored -> new HashMap<>()).put(dock.immutable(), entry);
        setDirty();
    }

    public Entry remove(String dimension, BlockPos dock)
    {
        Map<BlockPos, Entry> docks = byDimension.get(dimension);
        Entry removed = docks == null ? null : docks.remove(dock);
        if (removed != null)
            setDirty();
        return removed;
    }

    /** Default-name numbers already taken by the owner's docks in any dimension. */
    public Set<Integer> numbersUsedBy(UUID owner)
    {
        Set<Integer> used = new HashSet<>();
        for (Map<BlockPos, Entry> docks : byDimension.values())
            for (Entry entry : docks.values())
                if (entry.owner().equals(owner))
                    used.add(entry.number());
        return used;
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
        byDimension.forEach((dimension, docks) -> docks.forEach((dock, entry) ->
        {
            CompoundTag item = new CompoundTag();
            item.putString("Dim", dimension);
            item.putLong("Dock", dock.asLong());
            item.putUUID("Owner", entry.owner());
            item.putInt("Number", entry.number());
            item.putString("Name", entry.name());
            list.add(item);
        }));
        tag.put("Docks", list);
        return tag;
    }
}
