package com.cacxve.mixin;

import com.mojang.logging.LogUtils;
import com.cacxve.core.DispatchTestProbe;
import com.cacxve.core.PlayerMarket;
import com.warborn.caravansconvoys.entity.WagonCoachEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(WagonCoachEntity.class)
public class WagonDispatchMixin
{
    private static final Logger LOGGER = LogUtils.getLogger();

    @Inject(method = "dispatch(Lnet/minecraft/core/BlockPos;Ljava/util/List;Ljava/util/List;)V", at = @At("TAIL"))
    private void traceDispatch(BlockPos destination, List<ItemStack> outbound, List<ItemStack> returned, CallbackInfo callback)
    {
        DispatchTestProbe.record(((WagonCoachEntity) (Object) this).getUUID());
        LOGGER.info("Wagon dispatched to {} with outbound {} and return {}", destination, outbound, returned);
        try
        {
            PlayerMarket.onWagonDispatched(destination);
        }
        catch (RuntimeException problem)
        {
            LOGGER.error("Could not count a market trade for the wagon dispatched to {}", destination, problem);
        }
    }
}