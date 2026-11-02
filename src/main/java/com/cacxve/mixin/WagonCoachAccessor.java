package com.cacxve.mixin;

import com.warborn.caravansconvoys.entity.WagonCoachEntity;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only view of the native wagon's leg state (Caravans & Convoys fields are not obfuscated). */
@Mixin(WagonCoachEntity.class)
public interface WagonCoachAccessor
{
    @Accessor(value = "phase", remap = false)
    int cacxvecompat$phase();

    @Accessor(value = "destPos", remap = false)
    BlockPos cacxvecompat$destPos();

    @Accessor(value = "serviceOutbound", remap = false)
    boolean cacxvecompat$serviceOutbound();

    @Accessor(value = "serviceDockPos", remap = false)
    BlockPos cacxvecompat$serviceDockPos();
}
