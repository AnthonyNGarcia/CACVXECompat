package com.cacxve.core;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Dock naming rules")
class DockNamesTest
{
    @Test
    void defaultNumbersFillTheLowestGap()
    {
        assertEquals(1, DockNames.nextNumber(Set.of()));
        assertEquals(2, DockNames.nextNumber(Set.of(1, 3)));
        assertEquals(4, DockNames.nextNumber(Set.of(1, 2, 3)));
    }

    @Test
    void defaultNameIsOwnerDockNumber()
    {
        assertEquals("Lysho Dock 2", DockNames.defaultName("Lysho", 2));
    }

    @Test
    void sanitizeDropsFormattingCodesAndControlCharacters()
    {
        String cleaned = DockNames.sanitize("  \u00a7cWheat\tFarm\u0007 ");
        assertFalse(cleaned.contains("\u00a7"), "formatting codes must not reach other players' screens");
        assertEquals("cWheat Farm", cleaned);
    }

    @Test
    void sanitizeCollapsesWhitespaceAndTrims()
    {
        assertEquals("North Gate Depot", DockNames.sanitize("North   Gate\n\nDepot  "));
        assertEquals("", DockNames.sanitize("   "));
        assertEquals("", DockNames.sanitize(null));
    }

    @Test
    void sanitizeCapsTheLengthWithoutATrailingSpace()
    {
        assertEquals(DockNames.MAX_LENGTH, DockNames.sanitize("x".repeat(50)).length());
        String almostFull = "a".repeat(DockNames.MAX_LENGTH - 1) + " b";
        assertEquals("a".repeat(DockNames.MAX_LENGTH - 1), DockNames.sanitize(almostFull));
        assertEquals(DockNames.MAX_LENGTH, DockNames.sanitize("a".repeat(DockNames.MAX_LENGTH - 2) + " b").length());
    }
}
