package com.cacxve.core;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Cleans compat state when a dock block is removed (DockRegistry.onDockDestroyed hook). */
public final class CompatDockLifecycle
{
    private CompatDockLifecycle()
    {
    }

    public static void onDockRemoved(ServerLevel level, BlockPos pos)
    {
        PlayerMarket.onDockRemoved(level, pos);
        VillageTradeManager.onDockRemoved(level, pos);
        DockNames.onDockRemoved(level, pos);
    }
}
