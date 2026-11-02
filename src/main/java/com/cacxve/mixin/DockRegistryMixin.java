package com.cacxve.mixin;

import com.cacxve.core.CompatDockLifecycle;
import com.cacxve.core.ServiceContext;
import com.cacxve.core.VillageTradeManager;
import com.cacxve.core.Config;
import com.mojang.logging.LogUtils;
import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;
import org.spongepowered.asm.mixin.Unique;

@Mixin(DockRegistry.class)
public class DockRegistryMixin
{
    private static final Logger LOGGER = LogUtils.getLogger();
    @Unique
    private UUID cacxvecompat$restoredOwner;

    @Inject(method = "depositToDock(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void discardVillageCargoFallback(ServerLevel level, BlockPos position,
                                                     net.minecraft.world.item.ItemStack stack,
                                                     CallbackInfo callback)
    {
        if (VillageTradeManager.isVillageEndpoint(level, position))
            callback.cancel();
    }

    @Inject(method = "onDockDestroyed(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)V", at = @At("TAIL"))
    private void cacxvecompat$forgetDestroyedDock(ServerLevel level, BlockPos position, CallbackInfo callback)
    {
        CompatDockLifecycle.onDockRemoved(level, position);
    }

    @Inject(method = "startOperation", at = @At("RETURN"))
        private void traceStartOperation(
            ServerLevel level,
            BlockPos dockPos,
            CaravanDockBlockEntity dock,
            ServerPlayer player,
            CallbackInfoReturnable<Boolean> callback)
    {
        DockRegistry.Record record = ((DockRegistry) (Object) this).record(dockPos);
        LOGGER.info("Start operation at {} by {} returned {}; offer={}x{} want={}x{} wagon={} operating={}",
                dockPos,
                player.getGameProfile().getName(),
                callback.getReturnValue(),
                record.exportId,
                record.exportAmt,
                record.wantId,
                record.wantAmt,
                record.wagonId,
                record.operating);
    }

    @Inject(method = "startOperation", at = @At("HEAD"))
    private void cacxvecompat$allowPublicStart(ServerLevel level, BlockPos dockPos,
                                                CaravanDockBlockEntity dock, ServerPlayer player,
                                                CallbackInfoReturnable<Boolean> callback)
    {
        DockRegistry.Record record = ((DockRegistry) (Object) this).record(dockPos);
        if (player != null && Config.allowPublicCaravanDocks()
                && !VillageTradeManager.isVillageOwner(record.owner)
                && record.owner != null && !record.owner.equals(player.getUUID()))
        {
            cacxvecompat$restoredOwner = record.owner;
            record.owner = null;
        }
    }

    @Inject(method = "startOperation", at = @At("RETURN"))
    private void cacxvecompat$restorePublicOwner(ServerLevel level, BlockPos dockPos,
                                                  CaravanDockBlockEntity dock, ServerPlayer player,
                                                  CallbackInfoReturnable<Boolean> callback)
    {
        if (cacxvecompat$restoredOwner != null)
        {
            ((DockRegistry) (Object) this).record(dockPos).owner = cacxvecompat$restoredOwner;
            cacxvecompat$restoredOwner = null;
        }
    }

    @Inject(method = "whitelisted", at = @At("HEAD"), cancellable = true)
    private static void allowVillagePartners(
            DockRegistry.Record first,
            DockRegistry.Record second,
            CallbackInfoReturnable<Boolean> callback)
    {
        if (VillageTradeManager.isVillageOwner(first.owner)
                || VillageTradeManager.isVillageOwner(second.owner)
                || ServiceContext.isMarketPartner(first)
                || ServiceContext.isMarketPartner(second))
            callback.setReturnValue(true);
    }
}