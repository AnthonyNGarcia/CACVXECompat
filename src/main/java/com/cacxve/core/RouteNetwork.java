package com.cacxve.core;

import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import com.warborn.caravansconvoys.entity.WagonCoachEntity;
import com.warborn.caravansconvoys.trade.DockRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The compat network channel. Route messages live here; player-market messages are registered by
 * {@link MarketNetwork}. Bump {@link #PROTOCOL} whenever a message layout changes.
 */
public final class RouteNetwork
{
    private static final String PROTOCOL = "3";
    private static final int MAX_DOCK_NAME = 64;
    private static final int MAX_ID = 256;
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(CaravansAndConvoysCompat.MOD_ID, "routes"),
            () -> PROTOCOL,
            PROTOCOL::equals,
            PROTOCOL::equals
    );
    private static final Map<UUID, Integer> STATUS_TICKS = new HashMap<>();
    private static final Map<UUID, Integer> LAST_RENAME = new HashMap<>();
    private static final Map<UUID, Integer> LAST_OFFERS = new HashMap<>();
    private static int selectedMultiplier = 1;
    private static DockStatus latestStatus = DockStatus.NONE;

    /** Latest dock state pushed to the client while a compat dock menu is open. */
    public record DockStatus(BlockPos dock, String dockName, boolean canRename, Component route, Component status,
                             int multiplier, int routeKind, int dealMax, int dealDone, boolean listed,
                             int listingGive, int listingWant, int listingMax, int listingDone, Component listingStatus)
    {
        public static final int NO_ROUTE = 0;
        public static final int VILLAGE_ROUTE = 1;
        public static final int PLAYER_ROUTE = 2;
        static final DockStatus NONE = new DockStatus(BlockPos.ZERO, "", false,
                Component.translatable("status.cacxvecompat.no_route"), Component.empty(), 1, NO_ROUTE, 0, 0,
                false, 0, 0, 0, 0, Component.empty());

        private void encode(FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(dock);
            buffer.writeUtf(clip(dockName, MAX_DOCK_NAME), MAX_DOCK_NAME);
            buffer.writeBoolean(canRename);
            buffer.writeComponent(route);
            buffer.writeComponent(status);
            buffer.writeVarInt(multiplier);
            buffer.writeVarInt(routeKind);
            buffer.writeVarInt(dealMax);
            buffer.writeVarInt(dealDone);
            buffer.writeBoolean(listed);
            buffer.writeVarInt(listingGive);
            buffer.writeVarInt(listingWant);
            buffer.writeVarInt(listingMax);
            buffer.writeVarInt(listingDone);
            buffer.writeComponent(listingStatus);
        }

        private static DockStatus decode(FriendlyByteBuf buffer)
        {
            return new DockStatus(buffer.readBlockPos(), buffer.readUtf(MAX_DOCK_NAME), buffer.readBoolean(),
                    buffer.readComponent(), buffer.readComponent(), buffer.readVarInt(), buffer.readVarInt(),
                    buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean(), buffer.readVarInt(),
                    buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readComponent());
        }
    }

    static String clip(String value, int max)
    {
        return value == null ? "" : value.length() <= max ? value : value.substring(0, max);
    }

    private RouteNetwork()
    {
    }

    public static void register()
    {
        CHANNEL.registerMessage(0, SelectRouteMessage.class, SelectRouteMessage::encode,
                SelectRouteMessage::decode, SelectRouteMessage::handle);
        CHANNEL.registerMessage(1, RouteStatusMessage.class, RouteStatusMessage::encode,
            RouteStatusMessage::decode, RouteStatusMessage::handle);
        CHANNEL.registerMessage(2, SetMultiplierMessage.class, SetMultiplierMessage::encode,
            SetMultiplierMessage::decode, SetMultiplierMessage::handle);
        CHANNEL.registerMessage(3, StopRouteMessage.class, StopRouteMessage::encode,
            StopRouteMessage::decode, StopRouteMessage::handle);
        MarketNetwork.register(CHANNEL, 4);
        CHANNEL.registerMessage(9, RenameDockMessage.class, RenameDockMessage::encode,
            RenameDockMessage::decode, RenameDockMessage::handle);
        CHANNEL.registerMessage(10, VillageOffersRequestMessage.class, VillageOffersRequestMessage::encode,
            VillageOffersRequestMessage::decode, VillageOffersRequestMessage::handle);
        CHANNEL.registerMessage(11, VillageOffersMessage.class, VillageOffersMessage::encode,
            VillageOffersMessage::decode, VillageOffersMessage::handle);
    }

    static SimpleChannel channel()
    {
        return CHANNEL;
    }

    /**
     * Server-side authorization for dock actions: the sender must currently have the compat menu for
     * exactly that dock open, which implies they were allowed to open it and are standing next to it.
     */
    static boolean hasDockOpen(ServerPlayer player, BlockPos dock)
    {
        return player != null && dock != null
                && player.containerMenu instanceof CompatCaravanDockMenu menu
                && menu.dockPos().equals(dock)
                && menu.stillValid(player);
    }

    public static void onServerStopped()
    {
        STATUS_TICKS.clear();
        LAST_RENAME.clear();
        LAST_OFFERS.clear();
        MarketNetwork.onServerStopped();
    }

    public static void tickStatus(MinecraftServer server)
    {
        for (ServerPlayer player : server.getPlayerList().getPlayers())
        {
            if (!(player.containerMenu instanceof CompatCaravanDockMenu menu))
            {
                STATUS_TICKS.remove(player.getUUID());
                continue;
            }
            int ticks = STATUS_TICKS.getOrDefault(player.getUUID(), 0) - 1;
            if (ticks > 0)
            {
                STATUS_TICKS.put(player.getUUID(), ticks);
                continue;
            }
            STATUS_TICKS.put(player.getUUID(), 10);
            sendStatus(player, menu.dockPos());
        }
    }

    static void sendStatus(ServerPlayer player, BlockPos dockPos)
    {
        CHANNEL.sendTo(new RouteStatusMessage(statusFor(player.serverLevel(), dockPos, player)),
                player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    static DockStatus statusFor(ServerLevel level, BlockPos dockPos, ServerPlayer viewer)
    {
        DockRegistry registry = DockRegistry.get(level);
        DockRegistry.Record record = registry.peek(dockPos);
        RouteEntry route = VillageTradeManager.route(dockPos);
        Component routeName;
        Component status;
        int kind;
        if (route == null)
        {
            routeName = Component.translatable("status.cacxvecompat.no_route");
            status = Component.translatable("status.cacxvecompat.paused_no_route");
            kind = DockStatus.NO_ROUTE;
        }
        else if (route.kind() == RouteKind.PLAYER)
        {
            routeName = Component.translatable("status.cacxvecompat.deal_with", DockNames.nameOf(level, route.target()));
            status = PlayerMarket.dealStatus(level, dockPos, route, false);
            kind = DockStatus.PLAYER_ROUTE;
        }
        else
        {
            DockRegistry.Record target = registry.peek(route.target());
            routeName = target == null ? Component.translatable("status.cacxvecompat.no_route") : Component.literal(target.ownerName);
            status = villageStatus(level, dockPos, record);
            kind = DockStatus.VILLAGE_ROUTE;
        }
        boolean deal = kind == DockStatus.PLAYER_ROUTE;
        MarketListing mine = PlayerMarket.listingAt(level, dockPos);
        return new DockStatus(dockPos, DockNames.nameOf(level, dockPos), DockNames.canRename(level, viewer, dockPos),
                routeName, status, VillageTradeManager.routeMultiplier(dockPos), kind,
                deal ? route.maxTrades() : 0, deal ? route.tradesDone() : 0, mine != null,
                mine == null ? 0 : mine.giveAmount(), mine == null ? 0 : mine.wantAmount(),
                mine == null ? 0 : mine.maxTrades(), mine == null ? 0 : mine.tradesDone(),
                mine == null ? Component.empty() : PlayerMarket.listingStatus(level, mine, false));
    }

    private static Component villageStatus(ServerLevel level, BlockPos dockPos, DockRegistry.Record record)
    {
        WagonCoachEntity wagon = VillageTradeManager.liveWagon(level, record);
        if (wagon != null && !wagon.isIdle())
            return Component.translatable("status.cacxvecompat.en_route");
        if (record != null && level.getBlockEntity(dockPos) instanceof CaravanDockBlockEntity dock
                && count(dock.neighborInventory(), record.exportId) < record.exportAmt)
            return Component.translatable("status.cacxvecompat.paused_insufficient_export");
        if (wagon == null && record != null && record.operating && record.wagonId != null)
            return Component.translatable("status.cacxvecompat.paused_wagon_unavailable");
        if (wagon == null)
            return Component.translatable("status.cacxvecompat.paused_no_caravan");
        return Component.translatable("status.cacxvecompat.ready");
    }

    private static int count(IItemHandler inventory, String itemId)
    {
        var item = VillageTradeManager.item(itemId);
        return inventory == null || item == null ? 0 : PlayerMarket.count(inventory, item);
    }

    public static DockStatus latestStatus()
    {
        return latestStatus;
    }

    public static int selectedMultiplier()
    {
        return selectedMultiplier;
    }

    public static void setSelectedMultiplier(int multiplier)
    {
        if (multiplier == 1 || multiplier == 2 || multiplier == 3 || multiplier == 5 || multiplier == 10)
            selectedMultiplier = multiplier;
    }

    public static void selectMultiplier(BlockPos dock, int multiplier)
    {
        setSelectedMultiplier(multiplier);
        CHANNEL.sendToServer(new SetMultiplierMessage(dock, multiplier));
    }

    public static void stopRoute(BlockPos dock)
    {
        CHANNEL.sendToServer(new StopRouteMessage(dock));
    }

    public static void renameDock(BlockPos dock, String name)
    {
        CHANNEL.sendToServer(new RenameDockMessage(dock, clip(name, MAX_DOCK_NAME)));
    }

    public static void requestVillageOffers(BlockPos dock)
    {
        CHANNEL.sendToServer(new VillageOffersRequestMessage(dock));
    }

    private record VillageOffersRequestMessage(BlockPos dock)
    {
        private static void encode(VillageOffersRequestMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
        }

        private static VillageOffersRequestMessage decode(FriendlyByteBuf buffer)
        {
            return new VillageOffersRequestMessage(buffer.readBlockPos());
        }

        private static void handle(VillageOffersRequestMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                ServerPlayer player = context.getSender();
                if (!hasDockOpen(player, message.dock) || !(player.level() instanceof ServerLevel level)
                        || MarketNetwork.rateLimited(LAST_OFFERS, player))
                    return;
                CHANNEL.sendTo(new VillageOffersMessage(VillageOffers.snapshot(level, message.dock)),
                        player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
            });
            context.setPacketHandled(true);
        }
    }

    private record VillageOffersMessage(VillageOffers.Snapshot snapshot)
    {
        private static void encode(VillageOffersMessage message, FriendlyByteBuf buffer)
        {
            VillageOffers.Snapshot snapshot = message.snapshot;
            buffer.writeBlockPos(snapshot.dock());
            buffer.writeBoolean(snapshot.overview());
            buffer.writeBoolean(snapshot.truncated());
            int count = Math.min(VillageOffers.MAX_ENTRIES, snapshot.entries().size());
            buffer.writeVarInt(count);
            for (int index = 0; index < count; index++)
            {
                VillageOffers.Entry entry = snapshot.entries().get(index);
                buffer.writeBlockPos(entry.village());
                buffer.writeUtf(clip(entry.name(), MAX_DOCK_NAME), MAX_DOCK_NAME);
                buffer.writeUtf(clip(entry.type(), MAX_DOCK_NAME), MAX_DOCK_NAME);
                buffer.writeVarInt(Math.max(0, entry.distance()));
                buffer.writeUtf(clip(entry.tradeId(), MAX_ID), MAX_ID);
                buffer.writeUtf(clip(entry.receiveItem(), MAX_ID), MAX_ID);
                buffer.writeVarInt(entry.receiveAmount());
                buffer.writeUtf(clip(entry.payItem(), MAX_ID), MAX_ID);
                buffer.writeVarInt(entry.payAmount());
            }
        }

        private static VillageOffersMessage decode(FriendlyByteBuf buffer)
        {
            BlockPos dock = buffer.readBlockPos();
            boolean overview = buffer.readBoolean();
            boolean truncated = buffer.readBoolean();
            int count = Math.min(VillageOffers.MAX_ENTRIES, buffer.readVarInt());
            List<VillageOffers.Entry> entries = new ArrayList<>(count);
            for (int index = 0; index < count; index++)
                entries.add(new VillageOffers.Entry(buffer.readBlockPos(), buffer.readUtf(MAX_DOCK_NAME),
                        buffer.readUtf(MAX_DOCK_NAME), buffer.readVarInt(), buffer.readUtf(MAX_ID), buffer.readUtf(MAX_ID),
                        buffer.readVarInt(), buffer.readUtf(MAX_ID), buffer.readVarInt()));
            return new VillageOffersMessage(new VillageOffers.Snapshot(dock, overview, truncated, entries));
        }

        private static void handle(VillageOffersMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> com.cacxve.client.MarketClient.onVillageOffers(message.snapshot)));
            context.setPacketHandled(true);
        }
    }

    private record RenameDockMessage(BlockPos dock, String name)
    {
        private static void encode(RenameDockMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
            buffer.writeUtf(message.name, MAX_DOCK_NAME);
        }

        private static RenameDockMessage decode(FriendlyByteBuf buffer)
        {
            return new RenameDockMessage(buffer.readBlockPos(), buffer.readUtf(MAX_DOCK_NAME));
        }

        private static void handle(RenameDockMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                ServerPlayer player = context.getSender();
                if (!hasDockOpen(player, message.dock) || !(player.level() instanceof ServerLevel level)
                        || MarketNetwork.rateLimited(LAST_RENAME, player))
                    return;
                player.displayClientMessage(DockNames.rename(level, player, message.dock, message.name).message(), false);
                sendStatus(player, message.dock);
            });
            context.setPacketHandled(true);
        }
    }

    private record RouteStatusMessage(DockStatus status)
    {
        private static void encode(RouteStatusMessage message, FriendlyByteBuf buffer)
        {
            message.status.encode(buffer);
        }

        private static RouteStatusMessage decode(FriendlyByteBuf buffer)
        {
            return new RouteStatusMessage(DockStatus.decode(buffer));
        }

        private static void handle(RouteStatusMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                latestStatus = message.status;
                setSelectedMultiplier(message.status.multiplier());
            });
            context.setPacketHandled(true);
        }
    }

    private record SetMultiplierMessage(BlockPos dock, int multiplier)
    {
        private static void encode(SetMultiplierMessage message, FriendlyByteBuf buffer)
        { buffer.writeBlockPos(message.dock); buffer.writeVarInt(message.multiplier); }
        private static SetMultiplierMessage decode(FriendlyByteBuf buffer)
        { return new SetMultiplierMessage(buffer.readBlockPos(), buffer.readVarInt()); }
        private static void handle(SetMultiplierMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> { ServerPlayer player = context.getSender(); if (player != null && player.level() instanceof ServerLevel level) VillageTradeManager.setRouteMultiplier(level, player, message.dock, message.multiplier); });
            context.setPacketHandled(true);
        }
    }

    private record StopRouteMessage(BlockPos dock)
    {
        private static void encode(StopRouteMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
        }

        private static StopRouteMessage decode(FriendlyByteBuf buffer)
        {
            return new StopRouteMessage(buffer.readBlockPos());
        }

        private static void handle(StopRouteMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                ServerPlayer player = context.getSender();
                if (!hasDockOpen(player, message.dock) || !(player.level() instanceof ServerLevel level))
                    return;
                if (VillageTradeManager.stopRoute(level, player, message.dock))
                    player.displayClientMessage(Component.translatable("message.cacxvecompat.route_stopped"), false);
                sendStatus(player, message.dock);
            });
            context.setPacketHandled(true);
        }
    }

    public static void select(BlockPos dock, BlockPos target, String tradeId)
    {
        CHANNEL.sendToServer(new SelectRouteMessage(dock, target, tradeId, selectedMultiplier));
    }

    private record SelectRouteMessage(BlockPos dock, BlockPos target, String tradeId, int multiplier)
    {
        private static void encode(SelectRouteMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
            buffer.writeBlockPos(message.target);
            buffer.writeUtf(message.tradeId, 256);
            buffer.writeVarInt(message.multiplier);
        }

        private static SelectRouteMessage decode(FriendlyByteBuf buffer)
        {
            return new SelectRouteMessage(buffer.readBlockPos(), buffer.readBlockPos(), buffer.readUtf(256), buffer.readVarInt());
        }

        private static void handle(SelectRouteMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null && player.level() instanceof ServerLevel level)
                    VillageTradeManager.selectRoute(level, player, message.dock, message.target, message.tradeId, message.multiplier);
            });
            context.setPacketHandled(true);
        }
    }
}
