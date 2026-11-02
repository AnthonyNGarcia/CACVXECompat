package com.cacxve.mixin;

import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

/** Read access to the native dock records (Caravans & Convoys fields are not obfuscated). */
@Mixin(DockRegistry.class)
public interface DockRegistryAccessor
{
    @Accessor(value = "docks", remap = false)
    Map<BlockPos, DockRegistry.Record> cacxvecompat$docks();
}
