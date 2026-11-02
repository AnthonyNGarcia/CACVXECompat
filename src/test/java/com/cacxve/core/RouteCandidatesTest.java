package com.cacxve.core;

import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Routing rules applied to DockRegistry.serviceDock's partner loop. Uses real DockRegistry.Record objects
 * and an oracle copy of the native partner filter so the proxy is checked against the native contract.
 */
@DisplayName("Partner selection for DockRegistry.serviceDock")
class RouteCandidatesTest
{
    private static final UUID VILLAGE = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-0000000000b0");

    private static final BlockPos VILLAGE_DOCK = new BlockPos(50, 64, 50);
    private static final BlockPos VILLAGE_BUYER = new BlockPos(0, 64, 0);
    private static final BlockPos STALL = new BlockPos(-40, 64, -40);
    private static final BlockPos MARKET_BUYER = new BlockPos(30, 64, -30);
    private static final BlockPos IDLE_DOCK = new BlockPos(5, 64, 5);
    private static final BlockPos NATIVE_DOCK = new BlockPos(7, 64, 7);

    private final Map<BlockPos, DockRegistry.Record> docks = new HashMap<>();
    private final Map<BlockPos, RouteEntry> routes = new HashMap<>();
    private final Set<BlockPos> listed = new HashSet<>();
    private DockRegistry.Record nextMarketPartner;

    private final RouteCandidates.Lookup lookup = new RouteCandidates.Lookup()
    {
        @Override
        public RouteEntry route(BlockPos dock)
        {
            return routes.get(dock);
        }

        @Override
        public boolean isVillageOwner(UUID owner)
        {
            return VILLAGE.equals(owner);
        }

        @Override
        public boolean isListed(BlockPos dock)
        {
            return listed.contains(dock);
        }

        @Override
        public DockRegistry.Record marketPartner(BlockPos buyer, RouteEntry route)
        {
            return nextMarketPartner;
        }
    };

    /** Oracle copy of the partner filter at the top of DockRegistry.serviceDock's loop (C&C 1.0.14). */
    private static boolean nativePartnerFilter(BlockPos pos, BlockPos ppos, DockRegistry.Record p)
    {
        return !ppos.equals(pos) && p.owner != null && p.hasOffer() && !p.banditMode && !p.freight
                && (!p.operating || pos.asLong() <= ppos.asLong());
    }

    private static DockRegistry.Record record(UUID owner, String export, int exportAmt, String want, int wantAmt)
    {
        DockRegistry.Record record = new DockRegistry.Record();
        record.owner = owner;
        record.exportId = export;
        record.exportAmt = exportAmt;
        record.wantId = want;
        record.wantAmt = wantAmt;
        return record;
    }

    @BeforeEach
    void setUp()
    {
        DockRegistry.Record village = record(VILLAGE, "minecraft:wheat", 24, "minecraft:iron_ingot", 4);
        village.creative = true;
        docks.put(VILLAGE_DOCK, village);
        docks.put(VILLAGE_BUYER, record(ALICE, "minecraft:iron_ingot", 4, "minecraft:wheat", 24));
        DockRegistry.Record stall = record(BOB, "minecraft:diamond", 4, "minecraft:iron_ingot", 16);
        stall.operating = true;
        stall.wagonId = UUID.randomUUID();
        docks.put(STALL, stall);
        docks.put(MARKET_BUYER, record(ALICE, "minecraft:iron_ingot", 16, "minecraft:diamond", 4));
        docks.put(IDLE_DOCK, record(ALICE, "minecraft:iron_ingot", 1, "minecraft:wheat", 1));
        docks.put(NATIVE_DOCK, record(BOB, "minecraft:wheat", 1, "minecraft:iron_ingot", 1));

        routes.put(VILLAGE_BUYER, RouteEntry.village(VILLAGE_DOCK, RouteEntry.OVERWORLD));
        routes.put(MARKET_BUYER, RouteEntry.player(STALL, RouteEntry.OVERWORLD));
        listed.add(STALL);
        nextMarketPartner = MarketRules.sellerProxy(new MarketListing(RouteEntry.OVERWORLD, STALL, BOB, "Bob",
                "minecraft:diamond", 4, "minecraft:iron_ingot", 16, 0L));
    }

    private static Set<BlockPos> keys(RouteCandidates.Selection selection)
    {
        return selection.entries().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
    }

    @Test
    void villageRouteOnlySeesItsVillageRecord()
    {
        RouteCandidates.Selection selection = RouteCandidates.select(VILLAGE_BUYER, docks, lookup);
        assertEquals(Set.of(VILLAGE_DOCK), keys(selection));
        assertSame(docks.get(VILLAGE_DOCK), selection.entries().iterator().next().getValue(),
                "village routes keep using the real village record");
        assertNull(selection.marketPartner());
    }

    @Test
    void villageRouteToMissingDockSeesNothing()
    {
        docks.remove(VILLAGE_DOCK);
        assertTrue(RouteCandidates.select(VILLAGE_BUYER, docks, lookup).entries().isEmpty());
    }

    @Test
    void marketRouteSeesOnlyThePassiveSellerProxy()
    {
        RouteCandidates.Selection selection = RouteCandidates.select(MARKET_BUYER, docks, lookup);
        assertEquals(Set.of(STALL), keys(selection));
        DockRegistry.Record partner = selection.entries().iterator().next().getValue();
        assertSame(nextMarketPartner, partner);
        assertSame(partner, selection.marketPartner(), "the proxy is what the whitelist hook recognises");
        assertNotSame(docks.get(STALL), partner, "the seller's real (operating) record is never handed to serviceDock");
    }

    @Test
    void sellerProxyPassesNativeFilterEvenWhenTheSellerOperatesAWagonAtALowerPosition()
    {
        assertTrue(STALL.asLong() < MARKET_BUYER.asLong(), "fixture: seller sorts before the buyer");
        assertFalse(nativePartnerFilter(MARKET_BUYER, STALL, docks.get(STALL)),
                "regression guard: the real operating seller record would make the native loop skip the deal");
        DockRegistry.Record partner = RouteCandidates.select(MARKET_BUYER, docks, lookup).entries().iterator().next().getValue();
        assertTrue(nativePartnerFilter(MARKET_BUYER, STALL, partner));
    }

    @Test
    void marketRouteWaitsWhenTheDealCannotRunNow()
    {
        nextMarketPartner = null;
        RouteCandidates.Selection selection = RouteCandidates.select(MARKET_BUYER, docks, lookup);
        assertTrue(selection.entries().isEmpty());
        assertNull(selection.marketPartner());
    }

    @Test
    void docksWithoutARouteNeverSeeCompatManagedEndpoints()
    {
        Set<BlockPos> visible = keys(RouteCandidates.select(IDLE_DOCK, docks, lookup));
        assertFalse(visible.contains(VILLAGE_DOCK), "stopped/idle docks must not start trading with villages on their own");
        assertFalse(visible.contains(STALL), "market stalls only trade with buyers who accepted the offer");
        assertFalse(visible.contains(VILLAGE_BUYER), "docks running a route are serviced only by themselves");
        assertFalse(visible.contains(MARKET_BUYER));
        assertTrue(visible.contains(NATIVE_DOCK), "plain native docks keep native partner matching");
        assertTrue(visible.contains(IDLE_DOCK), "serviceDock skips its own position itself");
    }

    @Test
    void sellerStallNeverServicesItsBuyers()
    {
        Set<BlockPos> visible = keys(RouteCandidates.select(STALL, docks, lookup));
        assertFalse(visible.contains(MARKET_BUYER), "the buyer sends the caravan, never the seller");
        assertFalse(visible.contains(VILLAGE_DOCK));
    }

    @Test
    void nullServicingDockFallsBackToTheOpenSet()
    {
        Set<BlockPos> visible = keys(RouteCandidates.select(null, docks, lookup));
        assertEquals(Set.of(IDLE_DOCK, NATIVE_DOCK), visible);
    }
}
