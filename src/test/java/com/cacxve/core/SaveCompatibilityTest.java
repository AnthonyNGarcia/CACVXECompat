package com.cacxve.core;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Loads real save files written by released versions (src/test/resources/savedata/&lt;version&gt;/, copied from a
 * world's data folder) with the current code. Every release must keep loading all of them without losing a
 * route or offer; add the new release's files to {@link #RELEASES} whenever a save format changes.
 */
@DisplayName("Saves from released versions still load")
class SaveCompatibilityTest
{
    private static final List<String> RELEASES = List.of("1.2.0");

    private static CompoundTag fixture(String version, String id) throws IOException
    {
        try (InputStream in = SaveCompatibilityTest.class.getResourceAsStream("/savedata/" + version + "/" + id + ".dat"))
        {
            assertNotNull(in, "missing fixture savedata/" + version + "/" + id + ".dat");
            return NbtIo.readCompressed(in).getCompound("data");
        }
    }

    @Test
    void everySavedRouteSurvives() throws IOException
    {
        for (String version : RELEASES)
            assertRoutesSurvive(version);
    }

    @Test
    void everySavedOfferSurvives() throws IOException
    {
        for (String version : RELEASES)
            assertOffersSurvive(version);
    }

    @Test
    void everySavedDockNameSurvives() throws IOException
    {
        for (String version : RELEASES)
        {
            CompoundTag tag = fixture(version, DockNameData.ID);
            ListTag stored = tag.getList("Docks", Tag.TAG_COMPOUND);
            assertFalse(stored.isEmpty(), "fixture must contain dock names to be meaningful");
            DockNameData names = DockNameData.load(tag);
            assertEquals(stored.size(), names.size(), "every dock name saved by " + version + " must load");
            for (int index = 0; index < stored.size(); index++)
            {
                CompoundTag raw = stored.getCompound(index);
                assertEquals(new DockNameData.Entry(raw.getUUID("Owner"), raw.getInt("Number"), raw.getString("Name")),
                        names.get(raw.getString("Dim"), BlockPos.of(raw.getLong("Dock"))), "dock name lost: " + raw);
            }
        }
    }

    private static void assertRoutesSurvive(String version) throws IOException
    {
        CompoundTag tag = fixture(version, RouteData.ID);
        ListTag stored = tag.getList("Routes", Tag.TAG_COMPOUND);
        assertFalse(stored.isEmpty(), "fixture must contain routes to be meaningful");

        Map<BlockPos, RouteEntry> routes = RouteData.load(tag).routes();
        assertEquals(stored.size(), routes.size(), "every route saved by " + version + " must load");
        for (int index = 0; index < stored.size(); index++)
        {
            CompoundTag raw = stored.getCompound(index);
            RouteEntry route = routes.get(BlockPos.of(raw.getLong("Dock")));
            assertNotNull(route, "route lost: " + raw);
            assertEquals(BlockPos.of(raw.getLong("Target")), route.target());
            assertEquals(raw.getString("Kind"), route.kind().id());
            assertEquals(raw.getString("Dim"), route.dimension());
            assertEquals(raw.getInt("MaxTrades"), route.maxTrades());
            assertEquals(raw.getInt("TradesDone"), route.tradesDone());
        }

        RouteData upgraded = new RouteData();
        RouteData original = RouteData.load(tag);
        upgraded.replaceWith(original.routes(), original.routeMultipliers(), original.activeTrades(), original.targetMultipliers());
        RouteData reloaded = RouteData.load(upgraded.save(new CompoundTag()));
        assertEquals(routes, reloaded.routes(), "routes must survive being re-saved in the current format");
        assertEquals(original.routeMultipliers(), reloaded.routeMultipliers());
        assertEquals(original.activeTrades(), reloaded.activeTrades());
        assertEquals(original.targetMultipliers(), reloaded.targetMultipliers());
    }

    private static void assertOffersSurvive(String version) throws IOException
    {
        CompoundTag tag = fixture(version, MarketData.ID);
        ListTag stored = tag.getList("Listings", Tag.TAG_COMPOUND);
        assertFalse(stored.isEmpty(), "fixture must contain offers to be meaningful");

        MarketData market = MarketData.load(tag);
        assertEquals(stored.size(), market.size(), "every offer saved by " + version + " must load");
        for (int index = 0; index < stored.size(); index++)
        {
            CompoundTag raw = stored.getCompound(index);
            MarketListing listing = market.get(raw.getString("Dim"), BlockPos.of(raw.getLong("Dock")));
            assertNotNull(listing, "offer lost: " + raw);
            assertEquals(raw.getUUID("Owner"), listing.owner());
            assertTrue(listing.sameTerms(raw.getString("Give"), raw.getInt("GiveAmt"), raw.getString("Want"), raw.getInt("WantAmt")));
            assertEquals(raw.getInt("MaxTrades"), listing.maxTrades(), "a missing limit must read as unlimited (0)");
            assertEquals(raw.getInt("TradesDone"), listing.tradesDone());
        }

        MarketData reloaded = MarketData.load(market.save(new CompoundTag()));
        assertEquals(market.size(), reloaded.size());
        for (int index = 0; index < stored.size(); index++)
        {
            CompoundTag raw = stored.getCompound(index);
            BlockPos dock = BlockPos.of(raw.getLong("Dock"));
            assertEquals(market.get(raw.getString("Dim"), dock), reloaded.get(raw.getString("Dim"), dock));
        }
    }
}
