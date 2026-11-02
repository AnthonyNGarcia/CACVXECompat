package com.cacxve.mixin;

import com.cacxve.core.RouteCandidates;
import com.cacxve.core.ServiceContext;
import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;

/**
 * Restricts the partner docks DockRegistry.serviceDock iterates over (rules in {@link RouteCandidates}).
 * serviceDock reads {@code docks.entrySet()} exactly once, in its partner-matching loop.
 */
@Mixin(DockRegistry.class)
public class DockRegistryRouteMixin
{
    private static final String SERVICE_DOCK =
            "serviceDock(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lcom/warborn/caravansconvoys/block/CaravanDockBlockEntity;Z)V";

    @Shadow
    @Final
    private Map<BlockPos, DockRegistry.Record> docks;

    @Inject(method = SERVICE_DOCK, at = @At("HEAD"))
    private void cacxvecompat$beginService(ServerLevel level, BlockPos dock, CaravanDockBlockEntity blockEntity,
                                           boolean force, CallbackInfo callback)
    {
        ServiceContext.begin(level, dock);
    }

    @Inject(method = SERVICE_DOCK, at = @At("RETURN"))
    private void cacxvecompat$endService(ServerLevel level, BlockPos dock, CaravanDockBlockEntity blockEntity,
                                         boolean force, CallbackInfo callback)
    {
        ServiceContext.end();
    }

    @Redirect(method = SERVICE_DOCK, at = @At(value = "INVOKE", target = "Ljava/util/Map;entrySet()Ljava/util/Set;"))
    private Set<Map.Entry<BlockPos, DockRegistry.Record>> cacxvecompat$routeCandidates(Map<BlockPos, DockRegistry.Record> ignored)
    {
        return RouteCandidates.forCurrentService(docks);
    }
}
