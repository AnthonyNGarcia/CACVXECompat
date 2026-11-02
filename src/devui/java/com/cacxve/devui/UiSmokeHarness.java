package com.cacxve.devui;

import com.cacxve.client.PlayerMarketScreen;
import com.cacxve.client.VillageOffersScreen;
import com.cacxve.core.CaravansAndConvoysCompat;
import com.cacxve.core.CompatCaravanDockMenu;
import com.cacxve.core.CompatCaravanDockScreen;
import com.cacxve.core.DockNames;
import com.cacxve.core.MarketNetwork;
import com.cacxve.core.PlayerMarket;
import com.cacxve.core.VillageOffers;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import com.warborn.caravansconvoys.CaravansConvoys;
import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import com.warborn.caravansconvoys.trade.DockRegistry;
import com.warborn.caravansconvoys.wagon.WagonRig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Dev-only scripted UI walkthrough (enable with {@code gradlew runClient -PuiSmoke=true}). Creates a flat
 * creative world with the player's two docks and three seller stalls along a road, then checks Find Trades
 * (real request, plus sample village data for layout and paging since the flat world has no villages), renames a
 * dock, fills the Players tab, browses the market, accepts a limited deal and films the caravan on the road,
 * saving screenshots to run/screenshots/cacxve-*.png before quitting. Lives in the devui source set, which is
 * never packaged into the release jar.
 */
@Mod.EventBusSubscriber(modid = CaravansAndConvoysCompat.MOD_ID, value = Dist.CLIENT)
public final class UiSmokeHarness
{
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("cacxvecompat.uiSmoke");
    private static boolean worldRequested;
    private static int ticks = -1;
    private static BlockPos home;
    private static BlockPos alice;
    private static CompatCaravanDockScreen homeScreen;

    private UiSmokeHarness()
    {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event)
    {
        if (!ENABLED || event.phase != TickEvent.Phase.END)
            return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null)
        {
            if (!worldRequested && minecraft.screen instanceof TitleScreen)
            {
                worldRequested = true;
                createWorld(minecraft);
            }
            return;
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null || minecraft.player == null)
            return;
        ticks++;
        try
        {
            step(minecraft, server);
        }
        catch (Exception exception)
        {
            LOGGER.error("UI smoke step failed at tick {}", ticks, exception);
            minecraft.stop();
        }
    }

    private static void createWorld(Minecraft minecraft)
    {
        String name = "cacxve-ui-smoke-" + System.currentTimeMillis();
        LevelSettings settings = new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        minecraft.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(20261101L, false, false),
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
    }

    private static void step(Minecraft minecraft, IntegratedServer server)
    {
        switch (ticks)
        {
            case 60 ->
            {
                setJeiOverlay(false);
                server.execute(() -> setUp(server, minecraft.player.getUUID()));
            }
            case 100, 245, 340, 365 -> minecraft.gui.getChat().clearMessages(false);
            case 120 ->
            {
                homeScreen = dockScreen(minecraft);
                shot(minecraft, "1-villages-tab");
            }
            case 122 -> press(minecraft, "Find Trades", 0);
            case 140 ->
            {
                if (!(minecraft.screen instanceof VillageOffersScreen offers))
                    throw new IllegalStateException("Find Trades did not open the village list: " + minecraft.screen);
                LOGGER.info("UI smoke Find Trades answered: overview={} entries={}", offers.snapshot().overview(),
                        offers.snapshot().entries().size());
                minecraft.setScreen(new VillageOffersScreen(homeScreen, sampleOverview()));
            }
            case 155 -> shot(minecraft, "2-village-overview");
            case 160 -> minecraft.setScreen(new VillageOffersScreen(homeScreen, sampleOffers()));
            case 175 -> shot(minecraft, "3-village-offers");
            case 180 -> press(minecraft, ">", 0);
            case 190 -> shot(minecraft, "4-village-offers-page-2");
            case 195 -> press(minecraft, "Back", 0);
            case 205 ->
            {
                CompatCaravanDockScreen screen = dockScreen(minecraft);
                screen.toggleRename();
                screen.nameBox().setValue("Home Base");
            }
            case 220 -> shot(minecraft, "5-renaming");
            case 225 -> dockScreen(minecraft).toggleRename();
            case 230 ->
            {
                CompatCaravanDockScreen screen = dockScreen(minecraft);
                screen.showTab(CompatCaravanDockScreen.Tab.PLAYERS);
                type(screen, "Amount you give", "16");
                type(screen, "Amount you want", "4");
                type(screen, "Max trades", "10");
            }
            case 255 -> shot(minecraft, "6-players-tab");
            case 260 -> MarketNetwork.requestMarket(home);
            case 300 -> shot(minecraft, "7-market");
            case 305 -> acceptAlicesOffer(minecraft);
            case 350 -> shot(minecraft, "8-market-with-deal");
            case 355 -> press(minecraft, "Back", 0);
            case 380 -> shot(minecraft, "9-players-tab-deal");
            case 385 ->
            {
                minecraft.player.closeContainer();
                minecraft.options.hideGui = true;
                server.execute(() -> overlook(server, minecraft.player.getUUID()));
            }
            case 440 -> shot(minecraft, "10-caravan-on-the-road");
            case 520 -> shot(minecraft, "11-caravan-at-the-market");
            case 530 ->
            {
                minecraft.options.hideGui = false;
                setJeiOverlay(true);
                minecraft.stop();
            }
            default -> { }
        }
    }

    private static VillageOffers.Snapshot sampleOverview()
    {
        String[][] villages = {{"Briarwatch", "Military"}, {"Cinderbook", "Mining"}, {"Oakhollow", "Forestry"},
                {"Fernmoor", "Farming"}, {"Goldcrest", "Merchant"}, {"Stonereach", "Mining"}, {"Willowmere", "Farming"},
                {"Duskvale", "Military"}};
        List<VillageOffers.Entry> entries = new ArrayList<>();
        for (int index = 0; index < villages.length; index++)
            entries.add(new VillageOffers.Entry(home.offset(60 + index * 70, 0, 0), villages[index][0], villages[index][1],
                    54 + index * 71, "", "", 0, "", 0));
        return new VillageOffers.Snapshot(home, true, false, entries);
    }

    /** What a dock with emeralds in Export sees: everything the villages sell for emeralds. */
    private static VillageOffers.Snapshot sampleOffers()
    {
        Object[][] offers = {{"Briarwatch", "Military", 54, "minecraft:iron_sword", 1, 6},
                {"Briarwatch", "Military", 54, "minecraft:bow", 1, 4}, {"Briarwatch", "Military", 54, "minecraft:arrow", 32, 2},
                {"Cinderbook", "Mining", 125, "minecraft:iron_ingot", 8, 3}, {"Cinderbook", "Mining", 125, "minecraft:coal", 32, 2},
                {"Oakhollow", "Forestry", 196, "minecraft:oak_log", 16, 3}, {"Fernmoor", "Farming", 267, "minecraft:wheat", 24, 2},
                {"Goldcrest", "Merchant", 338, "minecraft:ender_pearl", 4, 8}};
        List<VillageOffers.Entry> entries = new ArrayList<>();
        for (Object[] offer : offers)
            entries.add(new VillageOffers.Entry(home.offset((int) offer[2], 0, 0), (String) offer[0], (String) offer[1],
                    (int) offer[2], "sample_" + offer[3], (String) offer[3], (int) offer[4], "minecraft:emerald", (int) offer[5]));
        return new VillageOffers.Snapshot(home, false, false, entries);
    }

    /** Hides JEI's ingredient panel for clean screenshots (JEI internals; dev-only, best effort). */
    private static void setJeiOverlay(boolean enabled)
    {
        try
        {
            var toggles = mezz.jei.common.Internal.getClientToggleState();
            if (toggles.isOverlayEnabled() != enabled)
                toggles.toggleOverlayEnabled();
        }
        catch (Throwable unavailable)
        {
            LOGGER.warn("UI smoke could not toggle the JEI overlay: {}", unavailable.toString());
        }
    }

    private static CompatCaravanDockScreen dockScreen(Minecraft minecraft)
    {
        if (minecraft.screen instanceof CompatCaravanDockScreen screen)
            return screen;
        throw new IllegalStateException("expected the dock screen, found " + minecraft.screen);
    }

    private static void acceptAlicesOffer(Minecraft minecraft)
    {
        if (!(minecraft.screen instanceof PlayerMarketScreen market))
            throw new IllegalStateException("expected the market screen, found " + minecraft.screen);
        market.maxTradesBox().setValue("5");
        List<PlayerMarket.OfferView> offers = market.snapshot().offers();
        for (int row = 0; row < offers.size(); row++)
            if (offers.get(row).seller().equals(alice))
            {
                press(minecraft, "Trade", row);
                return;
            }
        throw new IllegalStateException("Alice's offer is not listed");
    }

    private static void type(Screen screen, String label, String value)
    {
        for (var child : screen.children())
            if (child instanceof EditBox box && box.getMessage().getString().equals(label))
            {
                box.setValue(value);
                return;
            }
        throw new IllegalStateException("no '" + label + "' box on " + screen);
    }

    /** Presses the {@code index}-th button with this label (market rows add one Trade button each, in order). */
    private static void press(Minecraft minecraft, String label, int index)
    {
        int seen = 0;
        for (var child : minecraft.screen.children())
        {
            if (!(child instanceof Button button) || !button.getMessage().getString().equals(label))
                continue;
            if (seen++ == index && button.active)
            {
                button.onPress();
                return;
            }
        }
        throw new IllegalStateException("no active '" + label + "' button #" + index + " on " + minecraft.screen);
    }

    private static void shot(Minecraft minecraft, String name)
    {
        Screenshot.grab(minecraft.gameDirectory, "cacxve-" + name + ".png", minecraft.getMainRenderTarget(),
                message -> LOGGER.info("UI smoke screenshot {}: {}", name, message.getString()));
    }

    private static void setUp(IntegratedServer server, UUID playerId)
    {
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        ServerLevel level = player.serverLevel();
        level.setDayTime(6000);
        level.setWeatherParameters(12000, 0, false, false);
        BlockPos origin = player.blockPosition();
        for (int x = -35; x <= 2; x++)
            for (int z = 1; z <= 2; z++)
                level.setBlock(origin.offset(x, -1, z), Blocks.DIRT_PATH.defaultBlockState(), 2);
        for (int x = -30; x <= 0; x += 10)
        {
            level.setBlock(origin.offset(x, 0, 3), Blocks.OAK_FENCE.defaultBlockState(), 2);
            level.setBlock(origin.offset(x, 1, 3), Blocks.LANTERN.defaultBlockState(), 2);
        }

        home = origin.offset(3, 0, 0);
        CaravanDockBlockEntity buyer = placeDock(level, home, player.getUUID(), player.getGameProfile().getName());
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(home.north());
        chest.setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        chest.setItem(1, new ItemStack(Items.WHEAT, 32));
        chest.setItem(2, new ItemStack(Items.BREAD, 10));
        buyer.wagonSlot().setItem(0, WagonRig.anyWagonItem());
        buyer.setOfferSamples(new ItemStack(Items.IRON_INGOT), new ItemStack(Items.DIAMOND));

        BlockPos outpost = origin.offset(16, 0, -8);
        placeDock(level, outpost, player.getUUID(), player.getGameProfile().getName());
        ((ChestBlockEntity) level.getBlockEntity(outpost.north())).setItem(0, new ItemStack(Items.WHEAT, 64));
        log("own outpost", PlayerMarket.postOffer(level, outpost, "minecraft:wheat", 32, "minecraft:bread", 4));

        alice = origin.offset(-36, 0, 0);
        seller(level, alice, "Alice", Items.DIAMOND, 48, "minecraft:diamond", 4, "minecraft:iron_ingot", 16, 10);
        ServerPlayer aliceOwner = FakePlayerFactory.get(level, new GameProfile(ownerId("Alice"), "Alice"));
        log("Alice rename", DockNames.rename(level, aliceOwner, alice, "Alice's Mine"));
        seller(level, origin.offset(-14, 0, -12), "Bob", Items.OAK_LOG, 64, "minecraft:oak_log", 32, "minecraft:emerald", 4, 0);
        seller(level, origin.offset(-24, 0, 10), "Carol", Items.BREAD, 16, "minecraft:bread", 8, "minecraft:wheat", 12, 0);

        NetworkHooks.openScreen(player, new SimpleMenuProvider((id, inventory, ignored) ->
                new CompatCaravanDockMenu(id, inventory, buyer), Component.literal("Caravan Dock")),
                buffer -> buffer.writeBlockPos(home));
    }

    /** Spectator camera south of the road, looking north over the docks so the caravan's trip is in frame. */
    private static void overlook(IntegratedServer server, UUID playerId)
    {
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        player.setGameMode(GameType.SPECTATOR);
        BlockPos road = home.offset(-20, 0, 0);
        player.teleportTo(player.serverLevel(), road.getX() + 0.5, road.getY() + 9, road.getZ() + 16, 180f, 30f);
    }

    private static UUID ownerId(String name)
    {
        return UUID.nameUUIDFromBytes(name.getBytes());
    }

    private static void log(String what, PlayerMarket.Result result)
    {
        LOGGER.info("UI smoke {}: {}", what, result.message().getString());
    }

    private static CaravanDockBlockEntity placeDock(ServerLevel level, BlockPos pos, UUID owner, String ownerName)
    {
        level.setBlock(pos, CaravansConvoys.CARAVAN_DOCK.get().defaultBlockState(), 3);
        level.setBlock(pos.north(), Blocks.CHEST.defaultBlockState(), 3);
        CaravanDockBlockEntity entity = (CaravanDockBlockEntity) level.getBlockEntity(pos);
        DockRegistry.get(level).claim(level, pos, owner, ownerName);
        entity.setOwner(owner);
        return entity;
    }

    private static void seller(ServerLevel level, BlockPos pos, String name, net.minecraft.world.item.Item stock,
                               int stockAmount, String give, int giveAmount, String want, int wantAmount, int maxTrades)
    {
        placeDock(level, pos, ownerId(name), name);
        ((ChestBlockEntity) level.getBlockEntity(pos.north())).setItem(0, new ItemStack(stock, stockAmount));
        log("seller " + name, PlayerMarket.postOffer(level, pos, give, giveAmount, want, wantAmount, maxTrades));
    }
}
