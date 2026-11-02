package com.cacxve.core;

import com.example.villagerecruits.faction.VillageFaction;
import com.example.villagerecruits.faction.VillageFactionManager;
import com.example.villagerecruits.special.SpecialFactionManager;
import com.mojang.logging.LogUtils;
import com.warborn.caravansconvoys.CaravansConvoys;
import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import com.warborn.caravansconvoys.entity.WagonCoachEntity;
import com.warborn.caravansconvoys.trade.DockRegistry;
import com.warborn.caravansconvoys.wagon.WagonRig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class VillageTradeManager
{
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Forced re-service cadence for player deals; every forced attempt re-checks the seller's chest. */
    private static final int PLAYER_ROUTE_SERVICE_TICKS = 20;
    private static long ticksUntilScan;
    private static long ticksUntilForceService;
    private static final Map<BlockPos, RouteEntry> SELECTED_ROUTES = new ConcurrentHashMap<>();
    private static final Map<BlockPos, String> ACTIVE_TRADES = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Integer> ROUTE_MULTIPLIERS = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Integer> PENDING_MULTIPLIERS = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Integer> TARGET_MULTIPLIERS = new ConcurrentHashMap<>();
    private static final Map<BlockPos, Integer> NEXT_PLAYER_ROUTE_SERVICE = new ConcurrentHashMap<>();
    private static boolean tradeConfigLoaded;
    private static VillageTypeData villageTypeData;
    private static volatile Set<UUID> villageOwners;
    private static volatile int villageOwnersFactionCount = -1;

    private VillageTradeManager()
    {
    }

    /** Restores persisted routes for the server that just started (static state must not leak between worlds). */
    public static void onServerStarted(MinecraftServer server)
    {
        clearState();
        RouteData data = routeData(server);
        SELECTED_ROUTES.putAll(data.routes());
        ROUTE_MULTIPLIERS.putAll(data.routeMultipliers());
        ACTIVE_TRADES.putAll(data.activeTrades());
        TARGET_MULTIPLIERS.putAll(data.targetMultipliers());
        if (!SELECTED_ROUTES.isEmpty())
            LOGGER.info("Restored {} caravan routes", SELECTED_ROUTES.size());
    }

    public static void onServerStopped()
    {
        clearState();
    }

    private static void clearState()
    {
        SELECTED_ROUTES.clear();
        ACTIVE_TRADES.clear();
        ROUTE_MULTIPLIERS.clear();
        PENDING_MULTIPLIERS.clear();
        TARGET_MULTIPLIERS.clear();
        NEXT_PLAYER_ROUTE_SERVICE.clear();
        tradeConfigLoaded = false;
        villageTypeData = null;
        villageOwners = null;
        villageOwnersFactionCount = -1;
        ticksUntilScan = 0;
        ticksUntilForceService = 0;
    }

    public static void tick(MinecraftServer server)
    {
        ServerLevel level = server.overworld();

        // Runs on a fast, independent cadence (~0.25s) regardless of the slower dock-reconciliation scan below.
        // This is a self-healing safety net covering BOTH: (a) a wagon that was just deployed by
        // startOperation() but never actually got its first dispatch() call, and (b) a wagon idling at
        // home after completing a trip. The WagonReturnMixin hook handles (b) immediately in the common
        // case, but this poll guarantees neither ever stalls indefinitely if that one-shot attempt misses
        // for any transient reason (capability/block-entity not yet settled, packet ordering, etc.).
        if (--ticksUntilForceService <= 0)
        {
            ticksUntilForceService = 5;
            forceServiceStalledRoutes(server);
        }

        if (--ticksUntilScan > 0)
            return;
        ticksUntilScan = 100;

        if (!tradeConfigLoaded)
        {
            Config.setVillageTrades(Config.loadTradeCatalog(FMLPaths.CONFIGDIR.get()));
            Config.villageTypes = Config.loadVillageTypes(
                FMLPaths.CONFIGDIR.get().resolve("cacxvecompat/village-types.json"));
            tradeConfigLoaded = true;
            LOGGER.info("Loaded {} village trade definitions", Config.villageTrades.size());
        }
        VillageTradeData data = level.getDataStorage().computeIfAbsent(
                VillageTradeData::load,
                VillageTradeData::new,
                "cacxvecompat_village_trades"
        );
        villageTypeData = level.getDataStorage().computeIfAbsent(
                VillageTypeData::load,
                VillageTypeData::new,
                "cacxvecompat_village_types"
        );
        refreshVillageOwners();
        cleanupLegacyTradeDocks(level, data);

        if (Config.villageTrades.isEmpty())
            return;

        for (VillageFaction faction : VillageFactionManager.getAllFactions())
        {
            if (faction == null || faction.id == null || !faction.id.startsWith("village_") || faction.center == null)
                continue;

            ensureVillageType(faction);

            List<Config.TradeDefinition> trades = tradesFor(faction);
            LOGGER.debug("Village endpoint reconcile {} center={} trades={}", faction.id, faction.center, trades.size());
            if (trades.isEmpty())
                continue;
            String dockKey = faction.id;
            BlockPos dockPos = data.dockFor(dockKey);
            if (dockPos == null)
            {
                dockPos = findOpenPosition(level, faction.center);
                if (dockPos == null)
                {
                    LOGGER.warn("Could not find a position for village trade dock {}", faction.id);
                    continue;
                }
                placeDock(level, dockPos);
                data.setDock(dockKey, dockPos);
                LOGGER.info("Created village trade dock for {} at {}", faction.id, dockPos);
            }
            ensureCreativeVillageDock(level, dockPos);
            LOGGER.debug("Using village trade endpoint {} for {}", dockPos, faction.id);
            BlockPos activeDockPos = dockPos;
            String activeId = ACTIVE_TRADES.get(activeDockPos);
            if (activeId != null && activeId.startsWith("computed_"))
                continue;
            Config.TradeDefinition active = trades.stream()
                .filter(trade -> trade.id().equals(activeId))
                .findFirst().orElse(trades.get(0));
            active = Config.multiplyTrade(active, TARGET_MULTIPLIERS.getOrDefault(activeDockPos, 1));
            configureDock(level, dockPos, faction, active);
        }
    }

    /**
     * Called via mixin the instant a wagon finishes its return leg and dumps cargo at its home dock
     * (WagonCoachEntity.completeArrival, phase becomes idle). This is the real "trip complete" signal -
     * we force-service the dock immediately so the still-idle wagon is re-matched and redispatched
     * without waiting on any polling interval or timeout.
     */
    public static void onWagonReturnedHome(ServerLevel level, BlockPos homePos)
    {
        if (homePos == null || !SELECTED_ROUTES.containsKey(homePos))
            return;

        try
        {
            if (level.getBlockEntity(homePos) instanceof CaravanDockBlockEntity dock)
            {
                DockRegistry registry = DockRegistry.get(level);
                DockRegistry.Record before = registry.peek(homePos);
                LOGGER.info("Wagon returned home at {}; before service wagon={} operating={}",
                    homePos, before == null ? null : before.wagonId,
                    before != null && before.operating);
                NEXT_PLAYER_ROUTE_SERVICE.remove(homePos);
                registry.serviceDock(level, homePos, dock, true);
                DockRegistry.Record after = registry.peek(homePos);
                LOGGER.info("Return service completed at {}; after service wagon={} operating={}",
                    homePos, after == null ? null : after.wagonId,
                    after != null && after.operating);
            }
        }
        catch (Exception e)
        {
            LOGGER.error("Error re-dispatching wagon at {}", homePos, e);
        }
    }

    /**
     * Safety-net poll (runs every 5 ticks, see tick()): force-services any selected route whose wagon is
     * idle at home. serviceDock() with force=true also bypasses DEFAULT_SURPLUS_FLOOR (native default 64),
     * without which the native per-tick block ticker would never redispatch modest player stockpiles.
     * Player deals are retried at most once a second because each attempt inspects the seller's chest.
     */
    private static void forceServiceStalledRoutes(MinecraftServer server)
    {
        if (SELECTED_ROUTES.isEmpty())
            return;

        int now = server.getTickCount();
        for (Map.Entry<BlockPos, RouteEntry> entry : SELECTED_ROUTES.entrySet())
        {
            BlockPos playerDockPos = entry.getKey();
            RouteEntry route = entry.getValue();
            try
            {
                if (route.kind() == RouteKind.PLAYER
                        && now < NEXT_PLAYER_ROUTE_SERVICE.getOrDefault(playerDockPos, Integer.MIN_VALUE))
                    continue;
                ServerLevel level = levelFor(server, route.dimension());
                if (level == null)
                    continue;
                DockRegistry registry = DockRegistry.get(level);
                DockRegistry.Record record = registry.peek(playerDockPos);
                if (record == null || !record.operating || record.wagonId == null)
                    continue;
                if (!(level.getEntity(record.wagonId) instanceof WagonCoachEntity wagon) || !wagon.isIdle())
                    continue;
                if (!(level.getBlockEntity(playerDockPos) instanceof CaravanDockBlockEntity dock))
                    continue;
                if (route.kind() == RouteKind.PLAYER)
                    NEXT_PLAYER_ROUTE_SERVICE.put(playerDockPos, now + PLAYER_ROUTE_SERVICE_TICKS);
                registry.serviceDock(level, playerDockPos, dock, true);
            }
            catch (Exception e)
            {
                LOGGER.error("Error force-servicing stalled route at {}", playerDockPos, e);
            }
        }
    }

    static ServerLevel levelFor(MinecraftServer server, String dimension)
    {
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        return id == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
    }

    public static String dimensionId(Level level)
    {
        return level.dimension().location().toString();
    }

    public static boolean isVillageOwner(UUID owner)
    {
        if (owner == null)
            return false;
        Set<UUID> owners = villageOwners;
        if (owners == null || villageOwnersFactionCount != VillageFactionManager.getFactions().size())
            owners = refreshVillageOwners();
        return owners.contains(owner);
    }

    private static Set<UUID> refreshVillageOwners()
    {
        Set<UUID> owners = new HashSet<>();
        int count = VillageFactionManager.getFactions().size();
        for (VillageFaction faction : VillageFactionManager.getAllFactions())
        {
            if (faction != null && faction.id != null)
                owners.add(villageOwner(faction));
        }
        Set<UUID> snapshot = Set.copyOf(owners);
        villageOwners = snapshot;
        villageOwnersFactionCount = count;
        return snapshot;
    }

    public static boolean canAccessDock(UUID owner, UUID player, boolean villageDock)
    {
        return canAccessDock(owner, player, villageDock, Config.allowPublicCaravanDocks());
    }

    public static boolean canAccessDock(UUID owner, UUID player, boolean villageDock, boolean allowPublic)
    {
        return Config.canAccessCaravanDock(owner, player, villageDock || isVillageOwner(owner), allowPublic);
    }

    public static String villageType(VillageFaction faction)
    {
        if (faction == null)
            return "";
        if (villageTypeData != null && faction.id != null && faction.center != null)
        {
            String assigned = villageTypeData.typeFor(villageTypeKey(faction));
            if (assigned != null && !assigned.isBlank())
                return displayType(assigned);
        }
        if (faction.specialType != null && !faction.specialType.isBlank())
            return faction.specialType;
        var type = SpecialFactionManager.typeOf(faction);
        return type == null ? "" : type.id();
    }

    public static String villageTypeForOwner(UUID owner)
    {
        VillageFaction faction = factionForOwner(owner);
        return faction == null ? "" : villageType(faction);
    }

    public static List<Config.TradeDefinition> tradesFor(VillageFaction faction)
    {
        Set<String> types = villageTypesFor(faction);
        return Config.tradesForTypes(types);
    }

    private static void ensureVillageType(VillageFaction faction)
    {
        String key = villageTypeKey(faction);
        if (villageTypeData == null || villageTypeData.typeFor(key) != null || Config.villageTypes.isEmpty())
            return;
        VillageTypeData data = villageTypeData;
        String type = Config.villageTypes.get(RandomSource.create().nextInt(Config.villageTypes.size())).id();
        data.setType(key, type);
    }

    private static Set<String> villageTypesFor(VillageFaction faction)
    {
        Set<String> types = new HashSet<>();
        String key = villageTypeKey(faction);
        if (villageTypeData != null && villageTypeData.typeFor(key) != null)
            types.add(villageTypeData.typeFor(key));
        if (faction.specialType != null)
            types.add(faction.specialType);
        var special = SpecialFactionManager.typeOf(faction);
        if (special != null)
            types.add(special.id());
        return types;
    }

    private static String villageTypeKey(VillageFaction faction)
    {
        return faction.id + "@" + (faction.center == null ? 0L : faction.center.asLong());
    }

    private static String displayType(String id)
    {
        return Config.villageTypes.stream().filter(type -> type.id().equalsIgnoreCase(id))
                .map(Config.VillageTypeDefinition::displayName).findFirst().orElse(id);
    }

    /**
     * Village Expansion names AI villages itself (scoreboard team display name, see its villageNamesEnabled
     * config), so docks reuse that name instead of inventing one.
     */
    static String villageDisplayName(ServerLevel level, VillageFaction faction)
    {
        PlayerTeam team = level.getScoreboard().getPlayerTeam(faction.id);
        if (team != null)
        {
            String name = team.getDisplayName().getString();
            if (!name.isBlank())
                return name;
        }
        if (faction.specialName != null && !faction.specialName.isBlank())
            return faction.specialName;
        return faction.id;
    }

    public static boolean isVillageEndpoint(ServerLevel level, BlockPos position)
    {
        if (!(level.getBlockEntity(position) instanceof CaravanDockBlockEntity dock))
            return false;
        return isVillageOwner(dock.getOwner());
    }

    public static void selectRoute(ServerLevel level, ServerPlayer player, BlockPos dock, BlockPos target, String tradeId)
    {
        selectRoute(level, player, dock, target, tradeId, 1);
    }

    public static void selectRoute(ServerLevel level, ServerPlayer player, BlockPos dock, BlockPos target, String tradeId, int multiplier)
    {
        if (multiplier != 1 && multiplier != 2 && multiplier != 3 && multiplier != 5 && multiplier != 10)
            return;
        if (!(level.getBlockEntity(dock) instanceof CaravanDockBlockEntity playerDock))
            return;
        DockRegistry.Record playerRecord = DockRegistry.get(level).record(dock);
        DockRegistry.Record villageRecord = DockRegistry.get(level).peek(target);
        if (villageRecord == null || !isVillageOwner(villageRecord.owner))
            return;
        if (!canAccessDock(playerRecord.owner, player.getUUID(), false))
            return;
        if (PlayerMarket.isListed(level, dock))
        {
            player.displayClientMessage(Component.translatable("message.cacxvecompat.dock_is_market_stall"), false);
            return;
        }

        VillageFaction faction = factionForOwner(villageRecord.owner);
        Config.TradeDefinition trade = faction == null ? null : tradesFor(faction).stream()
            .filter(candidate -> candidate.id().equals(tradeId)).findFirst().orElse(null);
        if (trade == null && faction != null && tradeId != null && tradeId.startsWith("computed_"))
            trade = Config.computeOffer(sampleId(playerDock, 0), sampleId(playerDock, 1),
                villageTypesFor(faction));
        if (trade == null)
            return;
        String baseTradeId = trade.id();
        int selectedMultiplier = multiplier == 1 ? PENDING_MULTIPLIERS.getOrDefault(dock, 1) : multiplier;
        PENDING_MULTIPLIERS.remove(dock);
        trade = Config.multiplyTrade(trade, selectedMultiplier);
        ensureCreativeVillageDock(level, target);
        if (level.getBlockEntity(target) instanceof CaravanDockBlockEntity villageDock)
        {
            villageDock.setOwner(villageRecord.owner);
            villageDock.setOfferSamples(stack(trade.villageExportItem()), stack(trade.villageImportItem()));
        }
        ACTIVE_TRADES.put(target.immutable(), baseTradeId);
        TARGET_MULTIPLIERS.put(target.immutable(), selectedMultiplier);
        applyVillageTrade(villageRecord, trade);
        applyPlayerTrade(playerRecord, trade);
        playerDock.setOfferSamples(stack(playerRecord.exportId), stack(playerRecord.wantId));
        DockRegistry.get(level).setDirty();
        putRoute(level, dock, RouteEntry.village(target, dimensionId(level)), selectedMultiplier);
        ensureDispatching(level, player, dock, playerDock);
    }

    /**
     * Gets the dock's caravan moving on its (already configured) route: reuses a live idle wagon, otherwise
     * deploys one from the caravan slot, then force-services so the first trip leaves immediately.
     */
    static void ensureDispatching(ServerLevel level, ServerPlayer player, BlockPos dockPos, CaravanDockBlockEntity dock)
    {
        DockRegistry registry = DockRegistry.get(level);
        DockRegistry.Record record = registry.record(dockPos);
        WagonCoachEntity wagon = liveWagon(level, record);
        if (wagon == null && player != null && WagonRig.isWagonItem(dock.wagonSlot().getItem(0)))
        {
            // Native startOperation warns "Nothing ships until you add more" when the chest is below the
            // surplus floor, but compat routes force-service past that floor. Hide the export id for the
            // call so the misleading warning is skipped (deploy() never reads it).
            String exportId = record.exportId;
            record.exportId = "";
            boolean started;
            try
            {
                started = registry.startOperation(level, dockPos, dock, player);
            }
            finally
            {
                record.exportId = exportId;
            }
            if (started)
                wagon = liveWagon(level, record);
        }
        if (wagon != null && wagon.isIdle())
            registry.serviceDock(level, dockPos, dock, true);
    }

    static WagonCoachEntity liveWagon(ServerLevel level, DockRegistry.Record record)
    {
        if (record == null || !record.operating || record.wagonId == null)
            return null;
        return level.getEntity(record.wagonId) instanceof WagonCoachEntity wagon && wagon.isAlive() && !wagon.isDerelict()
                ? wagon : null;
    }

    public static int routeMultiplier(BlockPos dock)
    {
        return ROUTE_MULTIPLIERS.getOrDefault(dock, PENDING_MULTIPLIERS.getOrDefault(dock, 1));
    }

    public static void setRouteMultiplier(ServerLevel level, ServerPlayer player, BlockPos dock, int multiplier)
    {
        if (multiplier != 1 && multiplier != 2 && multiplier != 3 && multiplier != 5 && multiplier != 10)
            return;
        if (!(level.getBlockEntity(dock) instanceof CaravanDockBlockEntity playerDock))
            return;
        DockRegistry.Record playerRecord = DockRegistry.get(level).record(dock);
        if (!canAccessDock(playerRecord.owner, player.getUUID(), false))
            return;
        RouteEntry route = SELECTED_ROUTES.get(dock);
        if (route == null)
        {
            PENDING_MULTIPLIERS.put(dock.immutable(), multiplier);
            LOGGER.debug("Stored pending route multiplier {}x for dock {}", multiplier, dock);
            return;
        }
        if (route.kind() != RouteKind.VILLAGE)
            return;
        BlockPos target = route.target();
        DockRegistry.Record villageRecord = DockRegistry.get(level).peek(target);
        if (villageRecord == null)
            return;
        String baseId = ACTIVE_TRADES.get(target);
        VillageFaction faction = factionForOwner(villageRecord.owner);
        if (faction == null)
            return;
        Config.TradeDefinition base = tradesFor(faction).stream().filter(trade -> trade.id().equals(baseId)).findFirst().orElse(null);
        if (base == null)
            return;
        ROUTE_MULTIPLIERS.put(dock.immutable(), multiplier);
        TARGET_MULTIPLIERS.put(target.immutable(), multiplier);
        LOGGER.debug("Updated route multiplier {}x for dock {} target {}", multiplier, dock, target);
        Config.TradeDefinition scaled = Config.multiplyTrade(base, multiplier);
        applyVillageTrade(villageRecord, scaled);
        applyPlayerTrade(DockRegistry.get(level).record(dock), scaled);
        playerDock.setOfferSamples(stack(scaled.villageImportItem()), stack(scaled.villageExportItem()));
        DockRegistry.get(level).setDirty();
        persistRoutes(level.getServer());
    }

    /**
     * Ends the dock's route or player deal. The record's amounts are zeroed so neither the native block
     * ticker nor any partner can match it again; a wagon already on the road finishes its current trip.
     */
    public static boolean stopRoute(ServerLevel level, ServerPlayer player, BlockPos dock)
    {
        DockRegistry.Record record = DockRegistry.get(level).peek(dock);
        if (record == null || !SELECTED_ROUTES.containsKey(dock))
            return false;
        if (player != null && !canAccessDock(record.owner, player.getUUID(), false))
            return false;
        clearRoute(level, dock);
        record.exportAmt = 0;
        record.wantAmt = 0;
        DockRegistry.get(level).setDirty();
        return true;
    }

    /** Ends every player deal pointed at a seller dock whose offer was withdrawn or destroyed. */
    static void endDealsTargeting(ServerLevel level, BlockPos sellerDock)
    {
        endDealsTargeting(level, sellerDock, Component.translatable("message.cacxvecompat.deal_ended_offer_gone"));
    }

    static void endDealsTargeting(ServerLevel level, BlockPos sellerDock, Component reason)
    {
        String dimension = dimensionId(level);
        DockRegistry registry = DockRegistry.get(level);
        boolean changed = false;
        for (Map.Entry<BlockPos, RouteEntry> entry : SELECTED_ROUTES.entrySet())
        {
            RouteEntry route = entry.getValue();
            if (route.kind() != RouteKind.PLAYER || !route.target().equals(sellerDock)
                    || !route.dimension().equals(dimension))
                continue;
            SELECTED_ROUTES.remove(entry.getKey());
            ROUTE_MULTIPLIERS.remove(entry.getKey());
            NEXT_PLAYER_ROUTE_SERVICE.remove(entry.getKey());
            DockRegistry.Record buyer = registry.peek(entry.getKey());
            if (buyer != null)
            {
                buyer.exportAmt = 0;
                buyer.wantAmt = 0;
                notifyOwner(level, buyer.owner, reason);
            }
            changed = true;
        }
        if (changed)
        {
            registry.setDirty();
            persistRoutes(level.getServer());
        }
    }

    static void onDockRemoved(ServerLevel level, BlockPos pos)
    {
        RouteEntry removed = SELECTED_ROUTES.get(pos);
        if (removed != null && removed.dimension().equals(dimensionId(level)))
            clearRoute(level, pos);
        PENDING_MULTIPLIERS.remove(pos);
    }

    private static void notifyOwner(ServerLevel level, UUID owner, Component message)
    {
        if (owner == null)
            return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        if (player != null)
            player.displayClientMessage(message, false);
    }

    static void notifyDockOwner(ServerLevel level, BlockPos dock, Component message)
    {
        DockRegistry.Record record = DockRegistry.get(level).peek(dock);
        if (record != null)
            notifyOwner(level, record.owner, message);
    }

    public static Config.TradeDefinition computedOfferFor(VillageFaction faction, String exportId, String wantId)
    {
        if (faction == null)
            return null;
        return Config.computeOffer(exportId, wantId, villageTypesFor(faction));
    }

    public static void applyVillageTrade(DockRegistry.Record record, Config.TradeDefinition trade)
    {
        record.exportId = trade.villageExportItem();
        record.exportAmt = trade.villageExportQuantity();
        record.wantId = trade.villageImportItem();
        record.wantAmt = trade.villageImportQuantity();
    }

    /**
     * Player side is the mirror image of the village record: sends what the village wants,
     * wants what the village sends. DockRegistry.mirrors()/complements() require exportId/wantId
     * populated on BOTH sides or serviceDock never finds a match (fields default to "", not null).
     */
    public static void applyPlayerTrade(DockRegistry.Record playerRecord, Config.TradeDefinition trade)
    {
        playerRecord.exportId = trade.villageImportItem();
        playerRecord.exportAmt = trade.villageImportQuantity();
        playerRecord.wantId = trade.villageExportItem();
        playerRecord.wantAmt = trade.villageExportQuantity();
    }

    private static VillageFaction factionForOwner(UUID owner)
    {
        if (owner == null)
            return null;
        for (VillageFaction faction : VillageFactionManager.getAllFactions())
            if (faction != null && faction.id != null && owner.equals(villageOwner(faction)))
                return faction;
        return null;
    }

    public static VillageFaction factionForOwnerForUi(UUID owner)
    {
        return factionForOwner(owner);
    }

    private static UUID villageOwner(VillageFaction faction)
    {
        return UUID.nameUUIDFromBytes(("cacxvecompat:village:" + faction.id).getBytes(StandardCharsets.UTF_8));
    }

    public static RouteEntry route(BlockPos dock)
    {
        return dock == null ? null : SELECTED_ROUTES.get(dock);
    }

    public static BlockPos selectedRoute(BlockPos dock)
    {
        RouteEntry route = route(dock);
        return route == null ? null : route.target();
    }

    static Map<BlockPos, RouteEntry> routes()
    {
        return new HashMap<>(SELECTED_ROUTES);
    }

    static void putRoute(ServerLevel level, BlockPos dock, RouteEntry route, int multiplier)
    {
        SELECTED_ROUTES.put(dock.immutable(), route);
        ROUTE_MULTIPLIERS.put(dock.immutable(), multiplier);
        NEXT_PLAYER_ROUTE_SERVICE.remove(dock);
        persistRoutes(level.getServer());
    }

    /** Replaces a running route's entry (e.g. its trip count) without restarting it. */
    static void updateRoute(ServerLevel level, BlockPos dock, RouteEntry route)
    {
        if (SELECTED_ROUTES.replace(dock, route) != null)
            persistRoutes(level.getServer());
    }

    static void clearRoute(ServerLevel level, BlockPos dock)
    {
        SELECTED_ROUTES.remove(dock);
        ROUTE_MULTIPLIERS.remove(dock);
        NEXT_PLAYER_ROUTE_SERVICE.remove(dock);
        persistRoutes(level.getServer());
    }

    /** Test-only: registers a route directly, bypassing the faction/UI lookups in selectRoute(). */
    public static void registerSelectedRouteForTest(BlockPos player, BlockPos village)
    {
        SELECTED_ROUTES.put(player.immutable(), RouteEntry.village(village, RouteEntry.OVERWORLD));
    }

    private static RouteData routeData(MinecraftServer server)
    {
        return server.overworld().getDataStorage().computeIfAbsent(RouteData::load, RouteData::new, RouteData.ID);
    }

    private static void persistRoutes(MinecraftServer server)
    {
        if (server == null)
            return;
        Map<BlockPos, Integer> multipliers = new HashMap<>();
        for (BlockPos dock : SELECTED_ROUTES.keySet())
        {
            Integer multiplier = ROUTE_MULTIPLIERS.get(dock);
            if (multiplier != null)
                multipliers.put(dock, multiplier);
        }
        routeData(server).replaceWith(SELECTED_ROUTES, multipliers, ACTIVE_TRADES, TARGET_MULTIPLIERS);
    }

    static String sampleId(CaravanDockBlockEntity dock, int slot)
    {
        ItemStack sample = dock.offerSamples().getItem(slot);
        if (sample.isEmpty())
            return "";
        ResourceLocation key = ForgeRegistries.ITEMS.getKey(sample.getItem());
        return key == null ? "" : key.toString();
    }

    static Item item(String id)
    {
        ResourceLocation key = id == null || id.isBlank() ? null : ResourceLocation.tryParse(id);
        Item item = key == null ? null : ForgeRegistries.ITEMS.getValue(key);
        return item == Items.AIR ? null : item;
    }

    static ItemStack stack(String id)
    {
        Item item = item(id);
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static boolean isVillageDock(ServerLevel level, BlockPos position)
    {
        return level.getBlockState(position).is(CaravansConvoys.CARAVAN_DOCK.get())
                && level.getBlockEntity(position) instanceof CaravanDockBlockEntity;
    }

    private static void cleanupLegacyTradeDocks(ServerLevel level, VillageTradeData data)
    {
        for (Map.Entry<String, BlockPos> entry : data.docks().entrySet())
        {
            if (!entry.getKey().contains("#"))
                continue;
            BlockPos dock = entry.getValue();
            if (isVillageDock(level, dock))
            {
                level.setBlock(dock.east(), Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(dock, Blocks.AIR.defaultBlockState(), 3);
            }
            data.removeDock(entry.getKey());
        }
    }

    private static BlockPos findOpenPosition(ServerLevel level, BlockPos center)
    {
        for (int radius = 4; radius <= 16; radius++)
        {
            for (BlockPos candidate : BlockPos.withinManhattan(center, radius, 2, radius))
            {
                BlockPos chestPos = candidate.east();
                if (level.isEmptyBlock(candidate) && level.isEmptyBlock(chestPos)
                        && level.getBlockState(candidate.below()).isFaceSturdy(level, candidate.below(), net.minecraft.core.Direction.UP)
                        && level.getBlockState(chestPos.below()).isFaceSturdy(level, chestPos.below(), net.minecraft.core.Direction.UP))
                    return candidate;
            }
        }
        return null;
    }

    private static void placeDock(ServerLevel level, BlockPos dockPos)
    {
        level.setBlock(dockPos, CaravansConvoys.CREATIVE_DOCK.get().defaultBlockState(), 3);
        level.setBlock(dockPos.east(), Blocks.AIR.defaultBlockState(), 3);
    }

    static void ensureCreativeVillageDock(ServerLevel level, BlockPos dockPos)
    {
        if (level.getBlockState(dockPos).is(CaravansConvoys.CREATIVE_DOCK.get()))
            return;

        DockRegistry.Record record = DockRegistry.get(level).peek(dockPos);
        if (record != null && record.operating && record.wagonId != null)
            return;
        level.setBlock(dockPos, CaravansConvoys.CREATIVE_DOCK.get().defaultBlockState(), 3);
    }

    private static void configureDock(ServerLevel level, BlockPos dockPos, VillageFaction faction, Config.TradeDefinition trade)
    {
        BlockEntity blockEntity = level.getBlockEntity(dockPos);
        if (!(blockEntity instanceof CaravanDockBlockEntity dock))
            return;

        UUID owner = villageOwner(faction);
        dock.setOwner(owner);
        dock.setOfferSamples(stack(trade.villageExportItem()), stack(trade.villageImportItem()));

        DockRegistry.Record record = DockRegistry.get(level).record(dockPos);
        record.owner = owner;
        record.ownerName = villageDisplayName(level, faction);
        applyVillageTrade(record, trade);
        record.creative = true;
        record.banditMode = false;
        DockRegistry.get(level).setDirty();

        if (level.getBlockState(dockPos.east()).is(Blocks.CHEST))
            level.setBlock(dockPos.east(), Blocks.AIR.defaultBlockState(), 3);
    }
}
