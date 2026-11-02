package com.cacxve.core;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;

/**
 * Format stamp shared by the compat SavedData files (rules in README "Save data compatibility").
 * Files without a stamp count as format 1.
 */
final class SaveFormat
{
    static final String KEY = "FormatVersion";
    private static final Logger LOGGER = LogUtils.getLogger();

    private SaveFormat()
    {
    }

    static int read(CompoundTag tag, String id, int current)
    {
        int version = tag.contains(KEY, Tag.TAG_INT) ? tag.getInt(KEY) : 1;
        if (version > current)
            LOGGER.warn("{} was saved by a newer version of {} (format {} > {}); data it added may be lost",
                    id, CaravansAndConvoysCompat.MOD_ID, version, current);
        return version;
    }

    static void skipped(String id, CompoundTag entry, RuntimeException problem)
    {
        LOGGER.warn("Skipping unreadable {} entry {}", id, entry, problem);
    }
}
