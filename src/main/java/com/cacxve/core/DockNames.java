package com.cacxve.core;

import com.warborn.caravansconvoys.CaravansConvoys;
import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.UUID;

/**
 * Dock names shown on the dock screen, the market and route status. Village docks use their village's
 * name; player docks default to "&lt;owner&gt; Dock &lt;n&gt;" (numbered on first use, lowest free number) and
 * can be renamed by their owner.
 */
public final class DockNames
{
    public static final int MAX_LENGTH = 32;
    private static final String UNCLAIMED = "Caravan Dock";

    private DockNames()
    {
    }

    public static DockNameData data(MinecraftServer server)
    {
        return server.overworld().getDataStorage().computeIfAbsent(DockNameData::load, DockNameData::new, DockNameData.ID);
    }

    public static String nameOf(ServerLevel level, BlockPos pos)
    {
        DockRegistry.Record record = DockRegistry.get(level).peek(pos);
        if (record == null || record.owner == null)
            return UNCLAIMED;
        if (VillageTradeManager.isVillageOwner(record.owner))
            return record.ownerName == null || record.ownerName.isBlank() ? UNCLAIMED : record.ownerName;
        DockNameData.Entry entry = entry(level, pos, record.owner);
        return entry.name().isEmpty() ? defaultName(ownerName(level, record), entry.number()) : entry.name();
    }

    /** The dock's name entry, numbering it for its current owner if it has none (or changed hands). */
    private static DockNameData.Entry entry(ServerLevel level, BlockPos pos, UUID owner)
    {
        DockNameData data = data(level.getServer());
        String dimension = VillageTradeManager.dimensionId(level);
        DockNameData.Entry entry = data.get(dimension, pos);
        if (entry == null || !entry.owner().equals(owner))
        {
            entry = new DockNameData.Entry(owner, nextNumber(data.numbersUsedBy(owner)), "");
            data.put(dimension, pos, entry);
        }
        return entry;
    }

    public static boolean canRename(ServerLevel level, ServerPlayer player, BlockPos pos)
    {
        DockRegistry.Record record = DockRegistry.get(level).peek(pos);
        return player != null && record != null && player.getUUID().equals(record.owner)
                && level.getBlockState(pos).is(CaravansConvoys.CARAVAN_DOCK.get());
    }

    /** Renames the player's dock; a blank name restores the default. */
    public static PlayerMarket.Result rename(ServerLevel level, ServerPlayer player, BlockPos pos, String requested)
    {
        if (!canRename(level, player, pos))
            return PlayerMarket.Result.fail(Component.translatable("market.cacxvecompat.error.rename_owner_only"));
        String name = sanitize(requested);
        DockNameData.Entry entry = entry(level, pos, player.getUUID());
        data(level.getServer()).put(VillageTradeManager.dimensionId(level), pos,
                new DockNameData.Entry(entry.owner(), entry.number(), name));
        return PlayerMarket.Result.ok(Component.translatable(name.isEmpty() ? "message.cacxvecompat.dock_name_reset"
                : "message.cacxvecompat.dock_renamed", nameOf(level, pos)));
    }

    static void onDockRemoved(ServerLevel level, BlockPos pos)
    {
        data(level.getServer()).remove(VillageTradeManager.dimensionId(level), pos);
    }

    static String ownerName(ServerLevel level, DockRegistry.Record record)
    {
        if (record.ownerName != null && !record.ownerName.isBlank())
            return record.ownerName;
        ServerPlayer online = record.owner == null ? null : level.getServer().getPlayerList().getPlayer(record.owner);
        return online == null ? "Player" : online.getGameProfile().getName();
    }

    public static int nextNumber(Collection<Integer> used)
    {
        int number = 1;
        while (used.contains(number))
            number++;
        return number;
    }

    public static String defaultName(String ownerName, int number)
    {
        return ownerName + " Dock " + number;
    }

    /** Drops formatting codes and control characters, collapses whitespace and caps the length. */
    public static String sanitize(String raw)
    {
        if (raw == null)
            return "";
        StringBuilder out = new StringBuilder();
        int length = 0;
        boolean pendingSpace = false;
        for (int index = 0; index < raw.length() && length < MAX_LENGTH; )
        {
            int codePoint = raw.codePointAt(index);
            index += Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint))
            {
                pendingSpace = out.length() > 0;
                continue;
            }
            if (codePoint == '\u00a7' || Character.isISOControl(codePoint) || !Character.isDefined(codePoint))
                continue;
            if (pendingSpace)
            {
                if (length + 1 >= MAX_LENGTH)
                    break;
                out.append(' ');
                length++;
                pendingSpace = false;
            }
            out.appendCodePoint(codePoint);
            length++;
        }
        return out.toString();
    }
}
