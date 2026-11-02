package com.cacxve.core;

import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Decides which partner docks DockRegistry.serviceDock may consider for the dock being serviced
 * (wired in by DockRegistryRouteMixin). Pure so the routing rules are unit-testable:
 * <ul>
 *   <li>A dock with a selected route only ever sees its target. Village targets are passed through as-is;
 *       player-market targets are replaced by a passive proxy of the listing, or hidden when the deal
 *       cannot be fulfilled right now (seller stock/room, terms changed, offer withdrawn).</li>
 *   <li>Any other dock never sees compat-managed endpoints (village docks, market stalls, docks running a
 *       route), so idle or stopped docks cannot start trading with them on their own.</li>
 * </ul>
 */
public final class RouteCandidates
{
    public interface Lookup
    {
        RouteEntry route(BlockPos dock);

        boolean isVillageOwner(UUID owner);

        boolean isListed(BlockPos dock);

        /** Returns the listing proxy the buyer may trade with now, or null when the deal must wait. */
        DockRegistry.Record marketPartner(BlockPos buyer, RouteEntry route);
    }

    public record Selection(Set<Map.Entry<BlockPos, DockRegistry.Record>> entries, DockRegistry.Record marketPartner)
    {
    }

    private RouteCandidates()
    {
    }

    /** Live selection for the serviceDock call described by {@link ServiceContext}. */
    public static Set<Map.Entry<BlockPos, DockRegistry.Record>> forCurrentService(Map<BlockPos, DockRegistry.Record> docks)
    {
        ServerLevel level = ServiceContext.level();
        Selection selection = select(ServiceContext.dock(), docks, new Lookup()
        {
            @Override
            public RouteEntry route(BlockPos dock)
            {
                return VillageTradeManager.route(dock);
            }

            @Override
            public boolean isVillageOwner(UUID owner)
            {
                return VillageTradeManager.isVillageOwner(owner);
            }

            @Override
            public boolean isListed(BlockPos dock)
            {
                return level != null && PlayerMarket.isListed(level, dock);
            }

            @Override
            public DockRegistry.Record marketPartner(BlockPos buyer, RouteEntry route)
            {
                return PlayerMarket.marketPartner(level, buyer, route);
            }
        });
        ServiceContext.recordMarketPartner(selection.marketPartner());
        return selection.entries();
    }

    public static Selection select(BlockPos servicing, Map<BlockPos, DockRegistry.Record> docks, Lookup lookup)
    {
        RouteEntry route = servicing == null ? null : lookup.route(servicing);
        if (route != null)
        {
            if (route.kind() == RouteKind.PLAYER)
            {
                DockRegistry.Record partner = lookup.marketPartner(servicing, route);
                if (partner == null)
                    return new Selection(Set.of(), null);
                return new Selection(Set.of(Map.entry(route.target(), partner)), partner);
            }
            DockRegistry.Record target = docks.get(route.target());
            if (target == null)
                return new Selection(Set.of(), null);
            return new Selection(Set.of(Map.entry(route.target(), target)), null);
        }

        Set<Map.Entry<BlockPos, DockRegistry.Record>> open = new HashSet<>();
        for (Map.Entry<BlockPos, DockRegistry.Record> entry : docks.entrySet())
        {
            if (lookup.isVillageOwner(entry.getValue().owner)
                    || lookup.isListed(entry.getKey())
                    || lookup.route(entry.getKey()) != null)
                continue;
            open.add(entry);
        }
        return new Selection(open, null);
    }
}
