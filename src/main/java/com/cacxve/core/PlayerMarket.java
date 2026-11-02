package com.cacxve.core;

import com.mojang.logging.LogUtils;
import com.warborn.caravansconvoys.CaravansConvoys;
import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import com.warborn.caravansconvoys.entity.WagonCoachEntity;
import com.warborn.caravansconvoys.trade.DockRegistry;
import com.warborn.caravansconvoys.wagon.WagonRig;
import com.cacxve.mixin.WagonCoachAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Server side of the player-to-player market. A seller posts a standing offer from one of their docks;
 * a buyer accepts it from another dock (their own docks included), which becomes a {@link RouteKind#PLAYER}
 * route: the buyer's caravan carries the payment to the seller's chest and brings the goods back, repeating
 * while both chests can fulfil the deal and neither side's trade limit is reached. Offers are only listed
 * while the seller's chest holds the goods and has room for the payment.
 */
public final class PlayerMarket
{
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int MAX_OFFERS_SENT = 64;
    private static final int CLEANUP_INTERVAL = 200;
    private static int ticksUntilCleanup;

    public record Result(boolean success, Component message)
    {
        static Result ok(Component message)
        {
            return new Result(true, message);
        }

        static Result fail(Component message)
        {
            return new Result(false, message);
        }
    }

    /** {@code tradesLeft} is -1 when the offer has no trade limit. */
    public record OfferView(BlockPos seller, String sellerName, String dockName, boolean own, String giveItem,
                            int giveAmount, String wantItem, int wantAmount, int distance, int tradesLeft,
                            boolean acceptable, Component reason)
    {
    }

    public record DealView(BlockPos seller, String sellerName, String dockName, String sendItem, int sendAmount,
                           String receiveItem, int receiveAmount, int maxTrades, int tradesDone, Component status)
    {
    }

    public record Snapshot(BlockPos dock, List<OfferView> offers, DealView deal, Component listingStatus)
    {
    }

    private PlayerMarket()
    {
    }

    public static MarketData data(MinecraftServer server)
    {
        return server.overworld().getDataStorage().computeIfAbsent(MarketData::load, MarketData::new, MarketData.ID);
    }

    public static MarketListing listingAt(ServerLevel level, BlockPos dock)
    {
        return data(level.getServer()).get(VillageTradeManager.dimensionId(level), dock);
    }

    public static boolean isListed(ServerLevel level, BlockPos dock)
    {
        return data(level.getServer()).contains(VillageTradeManager.dimensionId(level), dock);
    }

    // ---------------------------------------------------------------- posting & withdrawing

    /** Posts (or replaces) the dock's offer using its Export/Import sample slots as the give/want items. */
    public static Result post(ServerLevel level, ServerPlayer player, BlockPos dockPos, int giveAmount, int wantAmount,
                              int maxTrades)
    {
        if (!(level.getBlockEntity(dockPos) instanceof CaravanDockBlockEntity dock))
            return Result.fail(error("not_a_dock"));
        DockRegistry.Record record = DockRegistry.get(level).record(dockPos);
        if (!VillageTradeManager.canAccessDock(record.owner, player.getUUID(), false))
            return Result.fail(error("no_access"));
        if (record.owner == null)
        {
            record.owner = player.getUUID();
            record.ownerName = player.getGameProfile().getName();
            dock.setOwner(player.getUUID());
        }
        return postOffer(level, dockPos, VillageTradeManager.sampleId(dock, 0), giveAmount,
                VillageTradeManager.sampleId(dock, 1), wantAmount, maxTrades);
    }

    public static Result postOffer(ServerLevel level, BlockPos dockPos, String giveItem, int giveAmount,
                                   String wantItem, int wantAmount)
    {
        return postOffer(level, dockPos, giveItem, giveAmount, wantItem, wantAmount, 0);
    }

    /**
     * {@code maxTrades} caps total fills (0 = no limit). Updating an offer with unchanged terms keeps its fill
     * count, so raising the limit continues where it was; new terms start a fresh count.
     */
    public static Result postOffer(ServerLevel level, BlockPos dockPos, String giveItem, int giveAmount,
                                   String wantItem, int wantAmount, int maxTrades)
    {
        if (!level.getBlockState(dockPos).is(CaravansConvoys.CARAVAN_DOCK.get())
                || !(level.getBlockEntity(dockPos) instanceof CaravanDockBlockEntity dock))
            return Result.fail(error("not_a_dock"));
        DockRegistry registry = DockRegistry.get(level);
        DockRegistry.Record record = registry.record(dockPos);
        if (record.owner == null || VillageTradeManager.isVillageOwner(record.owner))
            return Result.fail(error("not_a_dock"));
        if (VillageTradeManager.route(dockPos) != null)
            return Result.fail(error("route_active"));

        Item give = VillageTradeManager.item(giveItem);
        Item want = VillageTradeManager.item(wantItem);
        String problem = give == null || want == null ? "missing_items"
                : MarketRules.validateTerms(giveItem, giveAmount, new ItemStack(give).getMaxStackSize(),
                        wantItem, wantAmount, new ItemStack(want).getMaxStackSize(), cargoStacks());
        if (problem != null)
            return Result.fail(problem.equals("too_large")
                    ? Component.translatable("market.cacxvecompat.error.too_large", cargoStacks())
                    : error(problem));
        if (dock.neighborInventory() == null)
            return Result.fail(error("no_chest"));

        MarketListing previous = listingAt(level, dockPos);
        int done = previous != null && previous.sameTerms(giveItem, giveAmount, wantItem, wantAmount)
                ? previous.tradesDone() : 0;
        int limit = MarketRules.normalizeTradeLimit(maxTrades);
        if (MarketRules.limitReached(limit, done))
            return Result.fail(Component.translatable("market.cacxvecompat.error.limit_already_reached", done));

        MarketListing listing = new MarketListing(VillageTradeManager.dimensionId(level), dockPos,
                record.owner, DockNames.ownerName(level, record), giveItem, giveAmount, wantItem, wantAmount,
                level.getGameTime(), limit, done);
        MarketRules.applySellerTerms(record, listing);
        dock.setOfferSamples(new ItemStack(give), new ItemStack(want));
        registry.setDirty();
        data(level.getServer()).put(listing);
        LOGGER.info("Market offer posted at {} by {}: {}x{} for {}x{} (limit {}, done {})", dockPos, listing.ownerName(),
                giveAmount, giveItem, wantAmount, wantItem, limit, done);

        MarketRules.SellerState state = sellerState(level, listing, reservedInbound(level, dockPos, null));
        Component message = state == MarketRules.SellerState.AVAILABLE
                ? Component.translatable("market.cacxvecompat.posted",
                        giveAmount, give.getDescription(), wantAmount, want.getDescription())
                : Component.translatable("market.cacxvecompat.posted_hidden",
                        giveAmount, give.getDescription(), wantAmount, want.getDescription());
        return Result.ok(withLimit(message, limit, done));
    }

    private static Component withLimit(Component message, int limit, int done)
    {
        if (limit <= 0)
            return message;
        return message.copy().append(" ").append(Component.translatable("market.cacxvecompat.limit_suffix",
                MarketRules.tradesLeft(limit, done)));
    }

    public static Result withdraw(ServerLevel level, ServerPlayer player, BlockPos dockPos)
    {
        DockRegistry.Record record = DockRegistry.get(level).peek(dockPos);
        if (record == null || !VillageTradeManager.canAccessDock(record.owner, player.getUUID(), false))
            return Result.fail(error("no_access"));
        return withdrawOffer(level, dockPos);
    }

    public static Result withdrawOffer(ServerLevel level, BlockPos dockPos)
    {
        return withdrawOffer(level, dockPos, Component.translatable("message.cacxvecompat.deal_ended_offer_gone"));
    }

    static Result withdrawOffer(ServerLevel level, BlockPos dockPos, Component dealEndedReason)
    {
        MarketListing removed = data(level.getServer()).remove(VillageTradeManager.dimensionId(level), dockPos);
        if (removed == null)
            return Result.fail(error("not_listed"));
        DockRegistry registry = DockRegistry.get(level);
        DockRegistry.Record record = registry.peek(dockPos);
        if (record != null)
        {
            record.exportAmt = 0;
            record.wantAmt = 0;
            registry.setDirty();
        }
        VillageTradeManager.endDealsTargeting(level, dockPos, dealEndedReason);
        return Result.ok(Component.translatable("market.cacxvecompat.withdrawn"));
    }

    // ---------------------------------------------------------------- accepting

    public static Result accept(ServerLevel level, ServerPlayer player, BlockPos buyerPos, BlockPos sellerPos,
                                String giveItem, int giveAmount, String wantItem, int wantAmount, int maxTrades)
    {
        MarketListing listing = listingAt(level, sellerPos);
        if (listing == null)
            return Result.fail(error("offer_gone"));
        if (!listing.sameTerms(giveItem, giveAmount, wantItem, wantAmount))
            return Result.fail(error("offer_changed"));
        return acceptListing(level, player, buyerPos, listing, maxTrades);
    }

    public static Result acceptListing(ServerLevel level, ServerPlayer player, BlockPos buyerPos, MarketListing listing)
    {
        return acceptListing(level, player, buyerPos, listing, 0);
    }

    /** {@code maxTrades} ends the deal after that many trips (0 = until stopped). */
    public static Result acceptListing(ServerLevel level, ServerPlayer player, BlockPos buyerPos, MarketListing listing,
                                       int maxTrades)
    {
        if (!level.getBlockState(buyerPos).is(CaravansConvoys.CARAVAN_DOCK.get())
                || !(level.getBlockEntity(buyerPos) instanceof CaravanDockBlockEntity buyerDock))
            return Result.fail(error("not_a_dock"));
        if (!listing.dimension().equals(VillageTradeManager.dimensionId(level)))
            return Result.fail(error("offer_gone"));
        DockRegistry registry = DockRegistry.get(level);
        DockRegistry.Record buyer = registry.record(buyerPos);
        if (!VillageTradeManager.canAccessDock(buyer.owner, player.getUUID(), false))
            return Result.fail(error("no_access"));

        MarketRules.SellerState seller = sellerState(level, listing, reservedInbound(level, listing.dock(), buyerPos));
        if (seller != MarketRules.SellerState.AVAILABLE)
            return Result.fail(Component.translatable("market.cacxvecompat.error.seller_unavailable",
                    sellerReason(seller, listing)));
        MarketRules.BuyerBlock block = buyerBlock(level, buyerPos, buyerDock, buyer, listing);
        if (block != MarketRules.BuyerBlock.NONE)
            return Result.fail(buyerReason(block, level, buyerDock, listing));

        int limit = MarketRules.normalizeTradeLimit(maxTrades);
        VillageTradeManager.putRoute(level, buyerPos, RouteEntry.player(listing.dock(), listing.dimension(), limit), 1);
        MarketRules.applyBuyerTerms(buyer, listing);
        buyerDock.setOfferSamples(VillageTradeManager.stack(listing.wantItem()), VillageTradeManager.stack(listing.giveItem()));
        registry.setDirty();
        String sellerDock = DockNames.nameOf(level, listing.dock());
        LOGGER.info("Market deal accepted: dock {} buys {}x{} from {} at {} for {}x{} (limit {})", buyerPos,
                listing.giveAmount(), listing.giveItem(), sellerDock, listing.dock(),
                listing.wantAmount(), listing.wantItem(), limit);
        VillageTradeManager.ensureDispatching(level, player, buyerPos, buyerDock);
        Component message = Component.translatable("market.cacxvecompat.accepted", sellerDock,
                listing.wantAmount(), itemName(listing.wantItem()), listing.giveAmount(), itemName(listing.giveItem()));
        return Result.ok(withLimit(message, limit, 0));
    }

    // ---------------------------------------------------------------- dispatch gate (DockRegistryRouteMixin)

    /**
     * Partner record for a buyer's market route, or null if the deal cannot run right now. Mirrors the
     * listing visibility rule: the seller must hold the goods and have room for the payment (including
     * payments already on their way from other buyers).
     */
    public static DockRegistry.Record marketPartner(ServerLevel level, BlockPos buyerPos, RouteEntry route)
    {
        if (level == null || !route.dimension().equals(VillageTradeManager.dimensionId(level)))
            return null;
        MarketListing listing = listingAt(level, route.target());
        if (listing == null)
            return null;
        if (!MarketRules.buyerMatches(DockRegistry.get(level).peek(buyerPos), listing))
            return null;
        if (sellerState(level, listing, reservedInbound(level, listing.dock(), buyerPos)) != MarketRules.SellerState.AVAILABLE)
            return null;
        return MarketRules.sellerProxy(listing);
    }

    // ---------------------------------------------------------------- trade counting (WagonDispatchMixin)

    /**
     * A wagon left during DockRegistry.serviceDock. Both chests were debited at dispatch, so a market deal's
     * trade counts now; limits end the buyer's deal or withdraw the seller's offer while the trip still completes.
     */
    public static void onWagonDispatched(BlockPos destination)
    {
        ServerLevel level = ServiceContext.level();
        BlockPos buyerPos = ServiceContext.dock();
        if (level == null || buyerPos == null || !ServiceContext.hasMarketPartner())
            return;
        RouteEntry route = VillageTradeManager.route(buyerPos);
        if (route != null && route.kind() == RouteKind.PLAYER && route.target().equals(destination))
            recordTrade(level, buyerPos, route);
    }

    static void recordTrade(ServerLevel level, BlockPos buyerPos, RouteEntry route)
    {
        String sellerDock = DockNames.nameOf(level, route.target());
        RouteEntry counted = route.withTradeDone();
        if (counted.limitReached())
        {
            VillageTradeManager.stopRoute(level, null, buyerPos);
            VillageTradeManager.notifyDockOwner(level, buyerPos, Component.translatable(
                    "message.cacxvecompat.deal_complete", sellerDock, counted.tradesDone()));
        }
        else
            VillageTradeManager.updateRoute(level, buyerPos, counted);

        MarketListing listing = listingAt(level, route.target());
        if (listing == null)
            return;
        MarketListing filled = listing.withTradeDone();
        if (!filled.limitReached())
        {
            data(level.getServer()).put(filled);
            return;
        }
        withdrawOffer(level, listing.dock(), Component.translatable("message.cacxvecompat.deal_ended_offer_complete"));
        VillageTradeManager.notifyDockOwner(level, listing.dock(), Component.translatable(
                "message.cacxvecompat.offer_complete", sellerDock, filled.tradesDone()));
        LOGGER.info("Market offer at {} reached its limit of {} trades and was withdrawn", listing.dock(), filled.maxTrades());
    }

    // ---------------------------------------------------------------- state evaluation

    public static MarketRules.SellerState sellerState(ServerLevel level, MarketListing listing, int reservedInbound)
    {
        BlockPos pos = listing.dock();
        if (!level.getBlockState(pos).is(CaravansConvoys.CARAVAN_DOCK.get())
                || !(level.getBlockEntity(pos) instanceof CaravanDockBlockEntity dock))
            return MarketRules.SellerState.MISSING_DOCK;
        IItemHandler chest = dock.neighborInventory();
        Item give = VillageTradeManager.item(listing.giveItem());
        Item want = VillageTradeManager.item(listing.wantItem());
        if (chest == null || give == null || want == null)
            return MarketRules.sellerState(true, false, 0, listing.giveAmount(), 0, 0);
        int needed = listing.wantAmount() + Math.max(0, reservedInbound);
        return MarketRules.sellerState(true, true, count(chest, give), listing.giveAmount(),
                insertCapacity(chest, want, needed), needed);
    }

    /** Payment already travelling to the seller in other buyers' wagons (it will need chest room on arrival). */
    static int reservedInbound(ServerLevel level, BlockPos sellerPos, BlockPos excludeBuyer)
    {
        String dimension = VillageTradeManager.dimensionId(level);
        DockRegistry registry = DockRegistry.get(level);
        int total = 0;
        for (Map.Entry<BlockPos, RouteEntry> entry : VillageTradeManager.routes().entrySet())
        {
            RouteEntry route = entry.getValue();
            if (route.kind() != RouteKind.PLAYER || !route.target().equals(sellerPos)
                    || !route.dimension().equals(dimension) || entry.getKey().equals(excludeBuyer))
                continue;
            DockRegistry.Record buyer = registry.peek(entry.getKey());
            if (buyer != null && buyer.wagonId != null
                    && level.getEntity(buyer.wagonId) instanceof WagonCoachEntity wagon
                    && isDeliveringTo(wagon, sellerPos))
                total += Math.max(0, buyer.exportAmt);
        }
        return total;
    }

    static boolean isDeliveringTo(WagonCoachEntity wagon, BlockPos dock)
    {
        WagonCoachAccessor state = (WagonCoachAccessor) wagon;
        int phase = state.cacxvecompat$phase();
        if (phase == 1)
            return dock.equals(state.cacxvecompat$destPos());
        return phase == 5 && state.cacxvecompat$serviceOutbound() && dock.equals(state.cacxvecompat$serviceDockPos());
    }

    static MarketRules.BuyerBlock buyerBlock(ServerLevel level, BlockPos buyerPos, CaravanDockBlockEntity buyerDock,
                                             DockRegistry.Record buyer, MarketListing listing)
    {
        IItemHandler chest = buyerDock.neighborInventory();
        Item payment = VillageTradeManager.item(listing.wantItem());
        int stock = chest == null || payment == null ? 0 : count(chest, payment);
        return MarketRules.buyerBlock(buyerPos.equals(listing.dock()), isListed(level, buyerPos),
                hasCaravan(level, buyerDock, buyer), chest != null, stock, listing.wantAmount());
    }

    static boolean hasCaravan(ServerLevel level, CaravanDockBlockEntity dock, DockRegistry.Record record)
    {
        ItemStack slot = dock.wagonSlot().getItem(0);
        if (WagonRig.isWagonItem(slot) && !WagonRig.isBannedWagonItem(slot))
            return true;
        return VillageTradeManager.liveWagon(level, record) != null;
    }

    // ---------------------------------------------------------------- views for the client

    /** Offers this dock can buy from: the player's other docks first, then everyone else's by distance. */
    public static Snapshot snapshot(ServerLevel level, ServerPlayer player, BlockPos buyerPos)
    {
        String dimension = VillageTradeManager.dimensionId(level);
        DockRegistry registry = DockRegistry.get(level);
        DockRegistry.Record buyer = registry.peek(buyerPos);
        CaravanDockBlockEntity buyerDock = level.getBlockEntity(buyerPos) instanceof CaravanDockBlockEntity dock ? dock : null;

        List<MarketListing> candidates = new ArrayList<>(data(level.getServer()).listings(dimension));
        candidates.removeIf(listing -> listing.dock().equals(buyerPos));
        candidates.sort(Comparator.comparing((MarketListing listing) -> !isOwn(listing, player, buyer))
                .thenComparingDouble(listing -> listing.dock().distSqr(buyerPos)));

        List<OfferView> offers = new ArrayList<>();
        for (MarketListing listing : candidates)
        {
            if (offers.size() >= MAX_OFFERS_SENT)
                break;
            if (sellerState(level, listing, reservedInbound(level, listing.dock(), buyerPos)) != MarketRules.SellerState.AVAILABLE)
                continue;
            MarketRules.BuyerBlock block = buyerDock == null || buyer == null ? MarketRules.BuyerBlock.NO_CARAVAN
                    : buyerBlock(level, buyerPos, buyerDock, buyer, listing);
            Component reason = block == MarketRules.BuyerBlock.NONE ? Component.empty()
                    : buyerReason(block, level, buyerDock, listing);
            offers.add(new OfferView(listing.dock(), listing.ownerName(), DockNames.nameOf(level, listing.dock()),
                    isOwn(listing, player, buyer), listing.giveItem(), listing.giveAmount(), listing.wantItem(),
                    listing.wantAmount(), (int) Math.sqrt(listing.dock().distSqr(buyerPos)),
                    MarketRules.tradesLeft(listing.maxTrades(), listing.tradesDone()),
                    block == MarketRules.BuyerBlock.NONE, reason));
        }

        DealView deal = null;
        RouteEntry route = VillageTradeManager.route(buyerPos);
        if (route != null && route.kind() == RouteKind.PLAYER && buyer != null)
        {
            MarketListing listing = listingAt(level, route.target());
            deal = new DealView(route.target(), listing == null ? "" : listing.ownerName(),
                    DockNames.nameOf(level, route.target()), buyer.exportId, buyer.exportAmt, buyer.wantId,
                    buyer.wantAmt, route.maxTrades(), route.tradesDone(), dealStatus(level, buyerPos, route, true));
        }
        MarketListing mine = listingAt(level, buyerPos);
        return new Snapshot(buyerPos, offers, deal, mine == null ? null : listingStatus(level, mine, true));
    }

    private static boolean isOwn(MarketListing listing, ServerPlayer player, DockRegistry.Record buyer)
    {
        return listing.owner().equals(player.getUUID()) || buyer != null && listing.owner().equals(buyer.owner);
    }

    /** Status line for a buyer's active deal. {@code loadSeller=false} never force-loads the seller's chunk. */
    public static Component dealStatus(ServerLevel level, BlockPos buyerPos, RouteEntry route, boolean loadSeller)
    {
        DockRegistry.Record buyer = DockRegistry.get(level).peek(buyerPos);
        WagonCoachEntity wagon = VillageTradeManager.liveWagon(level, buyer);
        if (wagon != null && !wagon.isIdle())
            return Component.translatable("status.cacxvecompat.en_route");
        MarketListing listing = listingAt(level, route.target());
        if (listing == null)
            return Component.translatable("status.cacxvecompat.paused_offer_gone");
        if (!MarketRules.buyerMatches(buyer, listing))
            return Component.translatable("status.cacxvecompat.paused_offer_changed");
        if (!(level.getBlockEntity(buyerPos) instanceof CaravanDockBlockEntity buyerDock))
            return Component.translatable("status.cacxvecompat.paused_no_route");
        if (wagon == null && !hasCaravan(level, buyerDock, buyer))
            return Component.translatable("status.cacxvecompat.paused_no_caravan");
        IItemHandler chest = buyerDock.neighborInventory();
        Item payment = VillageTradeManager.item(listing.wantItem());
        if (chest == null || payment == null || count(chest, payment) < listing.wantAmount())
            return Component.translatable("status.cacxvecompat.paused_insufficient_export");
        if (loadSeller || level.isLoaded(listing.dock()))
        {
            MarketRules.SellerState state = sellerState(level, listing, reservedInbound(level, listing.dock(), buyerPos));
            if (state != MarketRules.SellerState.AVAILABLE)
                return Component.translatable("status.cacxvecompat.paused_seller", sellerReason(state, listing));
        }
        return Component.translatable("status.cacxvecompat.ready");
    }

    /** Status line for the seller's own listing. {@code loadSeller=false} never force-loads chunks. */
    public static Component listingStatus(ServerLevel level, MarketListing listing, boolean loadSeller)
    {
        if (!loadSeller && !level.isLoaded(listing.dock()))
            return Component.translatable("status.cacxvecompat.listing_listed");
        MarketRules.SellerState state = sellerState(level, listing, reservedInbound(level, listing.dock(), null));
        if (state == MarketRules.SellerState.AVAILABLE)
            return Component.translatable("status.cacxvecompat.listing_listed");
        return Component.translatable("status.cacxvecompat.listing_hidden", sellerReason(state, listing));
    }

    static Component sellerReason(MarketRules.SellerState state, MarketListing listing)
    {
        return switch (state)
        {
            case OUT_OF_STOCK -> Component.translatable("market.cacxvecompat.seller.out_of_stock", itemName(listing.giveItem()));
            case NO_ROOM -> Component.translatable("market.cacxvecompat.seller.no_room", itemName(listing.wantItem()));
            case NO_CHEST -> Component.translatable("market.cacxvecompat.seller.no_chest");
            case MISSING_DOCK -> Component.translatable("market.cacxvecompat.seller.missing_dock");
            case AVAILABLE -> Component.empty();
        };
    }

    static Component buyerReason(MarketRules.BuyerBlock block, ServerLevel level, CaravanDockBlockEntity buyerDock,
                                 MarketListing listing)
    {
        if (block == MarketRules.BuyerBlock.NOT_ENOUGH_STOCK)
        {
            IItemHandler chest = buyerDock == null ? null : buyerDock.neighborInventory();
            Item payment = VillageTradeManager.item(listing.wantItem());
            int have = chest == null || payment == null ? 0 : count(chest, payment);
            return Component.translatable("market.cacxvecompat.buyer.not_enough_stock",
                    listing.wantAmount(), itemName(listing.wantItem()), have);
        }
        return Component.translatable("market.cacxvecompat.buyer." + block.key());
    }

    // ---------------------------------------------------------------- lifecycle

    public static void onDockRemoved(ServerLevel level, BlockPos pos)
    {
        if (isListed(level, pos))
        {
            data(level.getServer()).remove(VillageTradeManager.dimensionId(level), pos);
            VillageTradeManager.endDealsTargeting(level, pos);
            LOGGER.info("Removed market offer at {} because its dock was destroyed", pos);
        }
    }

    /** Drops listings whose dock is gone (checked only in loaded chunks, never force-loading). */
    public static void tick(MinecraftServer server)
    {
        if (--ticksUntilCleanup > 0)
            return;
        ticksUntilCleanup = CLEANUP_INTERVAL;
        MarketData data = data(server);
        for (ServerLevel level : server.getAllLevels())
        {
            for (MarketListing listing : data.listings(VillageTradeManager.dimensionId(level)))
            {
                if (level.isLoaded(listing.dock()) && !level.getBlockState(listing.dock()).is(CaravansConvoys.CARAVAN_DOCK.get()))
                    onDockRemoved(level, listing.dock());
            }
        }
    }

    public static void onServerStopped()
    {
        ticksUntilCleanup = 0;
    }

    // ---------------------------------------------------------------- helpers

    static int cargoStacks()
    {
        try
        {
            return com.warborn.caravansconvoys.Config.WAGON_CARGO_STACKS.get();
        }
        catch (IllegalStateException notLoaded)
        {
            return 6;
        }
    }

    static Component itemName(String id)
    {
        Item item = VillageTradeManager.item(id);
        return item == null ? Component.literal(id) : item.getDescription();
    }

    private static Component error(String key)
    {
        return Component.translatable("market.cacxvecompat.error." + key);
    }

    static int count(IItemHandler handler, Item item)
    {
        int total = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++)
        {
            ItemStack stack = handler.getStackInSlot(slot);
            if (stack.is(item))
                total += stack.getCount();
        }
        return total;
    }

    /** How many of {@code item} (up to {@code wanted}) the handler could accept right now. */
    static int insertCapacity(IItemHandler handler, Item item, int wanted)
    {
        int remaining = wanted;
        for (int slot = 0; slot < handler.getSlots() && remaining > 0; slot++)
            remaining = handler.insertItem(slot, new ItemStack(item, remaining), true).getCount();
        return wanted - remaining;
    }
}
