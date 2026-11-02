package com.cacxve.core;

import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * State of the DockRegistry.serviceDock call currently running on the server thread, captured by
 * DockRegistryRouteMixin so the static DockRegistry.whitelisted hook can recognise market deals.
 */
public final class ServiceContext
{
    private static ServerLevel level;
    private static BlockPos dock;
    private static DockRegistry.Record marketPartner;

    private ServiceContext()
    {
    }

    public static void begin(ServerLevel serviceLevel, BlockPos servicingDock)
    {
        level = serviceLevel;
        dock = servicingDock;
        marketPartner = null;
    }

    public static void end()
    {
        level = null;
        dock = null;
        marketPartner = null;
    }

    public static ServerLevel level()
    {
        return level;
    }

    public static BlockPos dock()
    {
        return dock;
    }

    static void recordMarketPartner(DockRegistry.Record partner)
    {
        marketPartner = partner;
    }

    static boolean hasMarketPartner()
    {
        return marketPartner != null;
    }

    /** Identity check: only the proxy built for the running service call is treated as a whitelisted partner. */
    public static boolean isMarketPartner(DockRegistry.Record record)
    {
        return record != null && record == marketPartner;
    }
}
