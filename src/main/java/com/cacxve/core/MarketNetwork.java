package com.cacxve.core;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Player-market messages on the compat channel. Every client request is authorized server-side by
 * requiring the sender to have the compat menu of that exact dock open ({@link RouteNetwork#hasDockOpen}).
 */
public final class MarketNetwork
{
    private static final int MAX_ITEM_ID = 256;
    private static final int MAX_NAME = 64;
    private static final int REQUEST_COOLDOWN_TICKS = 10;
    private static final Map<UUID, Integer> LAST_REQUEST = new HashMap<>();
    private static final Map<UUID, Integer> LAST_ACCEPT = new HashMap<>();

    private MarketNetwork()
    {
    }

    static void onServerStopped()
    {
        LAST_REQUEST.clear();
        LAST_ACCEPT.clear();
    }

    static void register(SimpleChannel channel, int firstId)
    {
        int id = firstId;
        channel.registerMessage(id++, MarketRequestMessage.class, MarketRequestMessage::encode,
                MarketRequestMessage::decode, MarketRequestMessage::handle);
        channel.registerMessage(id++, MarketSnapshotMessage.class, MarketSnapshotMessage::encode,
                MarketSnapshotMessage::decode, MarketSnapshotMessage::handle);
        channel.registerMessage(id++, PostOfferMessage.class, PostOfferMessage::encode,
                PostOfferMessage::decode, PostOfferMessage::handle);
        channel.registerMessage(id++, WithdrawOfferMessage.class, WithdrawOfferMessage::encode,
                WithdrawOfferMessage::decode, WithdrawOfferMessage::handle);
        channel.registerMessage(id, AcceptOfferMessage.class, AcceptOfferMessage::encode,
                AcceptOfferMessage::decode, AcceptOfferMessage::handle);
    }

    // ---------------------------------------------------------------- client -> server API

    public static void requestMarket(BlockPos dock)
    {
        RouteNetwork.channel().sendToServer(new MarketRequestMessage(dock));
    }

    public static void postOffer(BlockPos dock, int giveAmount, int wantAmount, int maxTrades)
    {
        RouteNetwork.channel().sendToServer(new PostOfferMessage(dock, giveAmount, wantAmount, maxTrades));
    }

    public static void withdrawOffer(BlockPos dock)
    {
        RouteNetwork.channel().sendToServer(new WithdrawOfferMessage(dock));
    }

    public static void acceptOffer(BlockPos dock, PlayerMarket.OfferView offer, int maxTrades)
    {
        RouteNetwork.channel().sendToServer(new AcceptOfferMessage(dock, offer.seller(), offer.giveItem(),
                offer.giveAmount(), offer.wantItem(), offer.wantAmount(), maxTrades));
    }

    // ---------------------------------------------------------------- server helpers

    private static void sendSnapshot(ServerPlayer player, ServerLevel level, BlockPos dock)
    {
        RouteNetwork.channel().sendTo(new MarketSnapshotMessage(PlayerMarket.snapshot(level, player, dock)),
                player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    private static void report(ServerPlayer player, PlayerMarket.Result result)
    {
        player.displayClientMessage(result.message(), false);
    }

    static boolean rateLimited(Map<UUID, Integer> lastSeen, ServerPlayer player)
    {
        int now = player.server.getTickCount();
        Integer last = lastSeen.get(player.getUUID());
        if (last != null && now - last >= 0 && now - last < REQUEST_COOLDOWN_TICKS)
            return true;
        lastSeen.put(player.getUUID(), now);
        return false;
    }

    private static ServerLevel authorizedLevel(NetworkEvent.Context context, BlockPos dock)
    {
        ServerPlayer player = context.getSender();
        if (!RouteNetwork.hasDockOpen(player, dock) || !(player.level() instanceof ServerLevel level))
            return null;
        return level;
    }

    // ---------------------------------------------------------------- messages

    private record MarketRequestMessage(BlockPos dock)
    {
        private static void encode(MarketRequestMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
        }

        private static MarketRequestMessage decode(FriendlyByteBuf buffer)
        {
            return new MarketRequestMessage(buffer.readBlockPos());
        }

        private static void handle(MarketRequestMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                ServerLevel level = authorizedLevel(context, message.dock);
                ServerPlayer player = context.getSender();
                if (level == null || rateLimited(LAST_REQUEST, player))
                    return;
                sendSnapshot(player, level, message.dock);
            });
            context.setPacketHandled(true);
        }
    }

    record MarketSnapshotMessage(PlayerMarket.Snapshot snapshot)
    {
        private static void encode(MarketSnapshotMessage message, FriendlyByteBuf buffer)
        {
            PlayerMarket.Snapshot snapshot = message.snapshot;
            buffer.writeBlockPos(snapshot.dock());
            List<PlayerMarket.OfferView> offers = snapshot.offers();
            int count = Math.min(PlayerMarket.MAX_OFFERS_SENT, offers.size());
            buffer.writeVarInt(count);
            for (int index = 0; index < count; index++)
            {
                PlayerMarket.OfferView offer = offers.get(index);
                buffer.writeBlockPos(offer.seller());
                buffer.writeUtf(clip(offer.sellerName(), MAX_NAME), MAX_NAME);
                buffer.writeUtf(clip(offer.dockName(), MAX_NAME), MAX_NAME);
                buffer.writeBoolean(offer.own());
                buffer.writeUtf(offer.giveItem(), MAX_ITEM_ID);
                buffer.writeVarInt(offer.giveAmount());
                buffer.writeUtf(offer.wantItem(), MAX_ITEM_ID);
                buffer.writeVarInt(offer.wantAmount());
                buffer.writeVarInt(offer.distance());
                buffer.writeInt(offer.tradesLeft());
                buffer.writeBoolean(offer.acceptable());
                buffer.writeComponent(offer.reason());
            }
            PlayerMarket.DealView deal = snapshot.deal();
            buffer.writeBoolean(deal != null);
            if (deal != null)
            {
                buffer.writeBlockPos(deal.seller());
                buffer.writeUtf(clip(deal.sellerName(), MAX_NAME), MAX_NAME);
                buffer.writeUtf(clip(deal.dockName(), MAX_NAME), MAX_NAME);
                buffer.writeUtf(deal.sendItem(), MAX_ITEM_ID);
                buffer.writeVarInt(deal.sendAmount());
                buffer.writeUtf(deal.receiveItem(), MAX_ITEM_ID);
                buffer.writeVarInt(deal.receiveAmount());
                buffer.writeVarInt(deal.maxTrades());
                buffer.writeVarInt(deal.tradesDone());
                buffer.writeComponent(deal.status());
            }
            buffer.writeBoolean(snapshot.listingStatus() != null);
            if (snapshot.listingStatus() != null)
                buffer.writeComponent(snapshot.listingStatus());
        }

        private static MarketSnapshotMessage decode(FriendlyByteBuf buffer)
        {
            BlockPos dock = buffer.readBlockPos();
            int count = Math.min(PlayerMarket.MAX_OFFERS_SENT, buffer.readVarInt());
            List<PlayerMarket.OfferView> offers = new ArrayList<>(count);
            for (int index = 0; index < count; index++)
                offers.add(new PlayerMarket.OfferView(buffer.readBlockPos(), buffer.readUtf(MAX_NAME),
                        buffer.readUtf(MAX_NAME), buffer.readBoolean(), buffer.readUtf(MAX_ITEM_ID), buffer.readVarInt(),
                        buffer.readUtf(MAX_ITEM_ID), buffer.readVarInt(), buffer.readVarInt(), buffer.readInt(),
                        buffer.readBoolean(), buffer.readComponent()));
            PlayerMarket.DealView deal = null;
            if (buffer.readBoolean())
                deal = new PlayerMarket.DealView(buffer.readBlockPos(), buffer.readUtf(MAX_NAME), buffer.readUtf(MAX_NAME),
                        buffer.readUtf(MAX_ITEM_ID), buffer.readVarInt(), buffer.readUtf(MAX_ITEM_ID),
                        buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readComponent());
            Component listingStatus = buffer.readBoolean() ? buffer.readComponent() : null;
            return new MarketSnapshotMessage(new PlayerMarket.Snapshot(dock, offers, deal, listingStatus));
        }

        private static void handle(MarketSnapshotMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> com.cacxve.client.MarketClient.onSnapshot(message.snapshot)));
            context.setPacketHandled(true);
        }
    }

    private record PostOfferMessage(BlockPos dock, int giveAmount, int wantAmount, int maxTrades)
    {
        private static void encode(PostOfferMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
            buffer.writeVarInt(message.giveAmount);
            buffer.writeVarInt(message.wantAmount);
            buffer.writeVarInt(message.maxTrades);
        }

        private static PostOfferMessage decode(FriendlyByteBuf buffer)
        {
            return new PostOfferMessage(buffer.readBlockPos(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
        }

        private static void handle(PostOfferMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                ServerLevel level = authorizedLevel(context, message.dock);
                ServerPlayer player = context.getSender();
                if (level == null)
                    return;
                report(player, PlayerMarket.post(level, player, message.dock, message.giveAmount, message.wantAmount,
                        message.maxTrades));
                RouteNetwork.sendStatus(player, message.dock);
            });
            context.setPacketHandled(true);
        }
    }

    private record WithdrawOfferMessage(BlockPos dock)
    {
        private static void encode(WithdrawOfferMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
        }

        private static WithdrawOfferMessage decode(FriendlyByteBuf buffer)
        {
            return new WithdrawOfferMessage(buffer.readBlockPos());
        }

        private static void handle(WithdrawOfferMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                ServerLevel level = authorizedLevel(context, message.dock);
                ServerPlayer player = context.getSender();
                if (level == null)
                    return;
                report(player, PlayerMarket.withdraw(level, player, message.dock));
                RouteNetwork.sendStatus(player, message.dock);
            });
            context.setPacketHandled(true);
        }
    }

    private record AcceptOfferMessage(BlockPos dock, BlockPos seller, String giveItem, int giveAmount,
                                      String wantItem, int wantAmount, int maxTrades)
    {
        private static void encode(AcceptOfferMessage message, FriendlyByteBuf buffer)
        {
            buffer.writeBlockPos(message.dock);
            buffer.writeBlockPos(message.seller);
            buffer.writeUtf(message.giveItem, MAX_ITEM_ID);
            buffer.writeVarInt(message.giveAmount);
            buffer.writeUtf(message.wantItem, MAX_ITEM_ID);
            buffer.writeVarInt(message.wantAmount);
            buffer.writeVarInt(message.maxTrades);
        }

        private static AcceptOfferMessage decode(FriendlyByteBuf buffer)
        {
            return new AcceptOfferMessage(buffer.readBlockPos(), buffer.readBlockPos(), buffer.readUtf(MAX_ITEM_ID),
                    buffer.readVarInt(), buffer.readUtf(MAX_ITEM_ID), buffer.readVarInt(), buffer.readVarInt());
        }

        private static void handle(AcceptOfferMessage message, Supplier<NetworkEvent.Context> contextSupplier)
        {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() ->
            {
                ServerLevel level = authorizedLevel(context, message.dock);
                ServerPlayer player = context.getSender();
                if (level == null || rateLimited(LAST_ACCEPT, player))
                    return;
                report(player, PlayerMarket.accept(level, player, message.dock, message.seller,
                        message.giveItem, message.giveAmount, message.wantItem, message.wantAmount, message.maxTrades));
                RouteNetwork.sendStatus(player, message.dock);
                sendSnapshot(player, level, message.dock);
            });
            context.setPacketHandled(true);
        }
    }

    private static String clip(String value, int max)
    {
        return RouteNetwork.clip(value, max);
    }
}
