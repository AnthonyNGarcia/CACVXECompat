package com.cacxve.gametest;

import com.cacxve.core.CaravansAndConvoysCompat;
import com.cacxve.core.CompatCaravanDockMenu;
import com.cacxve.core.DispatchTestProbe;
import com.cacxve.core.DockNames;
import com.cacxve.core.MarketListing;
import com.cacxve.core.MarketRules;
import com.cacxve.core.PlayerMarket;
import com.cacxve.core.RouteData;
import com.cacxve.core.RouteEntry;
import com.cacxve.core.RouteKind;
import com.cacxve.core.VillageTradeManager;
import com.mojang.authlib.GameProfile;
import com.warborn.caravansconvoys.CaravansConvoys;
import com.warborn.caravansconvoys.block.CaravanDockBlockEntity;
import com.warborn.caravansconvoys.entity.WagonCoachEntity;
import com.warborn.caravansconvoys.menu.CaravanDockMenu;
import com.warborn.caravansconvoys.trade.DockRegistry;
import com.warborn.caravansconvoys.wagon.WagonRig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;

import java.util.UUID;

/**
 * Live player-to-player market tests: real docks, chests and wagons on a GameTest server. The seller never
 * has a route of their own; every trade must be carried by the buyer's caravan to the seller's chest.
 */
@GameTestHolder(CaravansAndConvoysCompat.MOD_ID)
public class PlayerMarketGameTest
{
    private static final String TEMPLATE = "dispatch_loop";
    private static final BlockPos SELLER = new BlockPos(2, 1, 4);
    private static final BlockPos BUYER = new BlockPos(14, 1, 4);
    private static final BlockPos SECOND_BUYER = new BlockPos(14, 1, 14);

    private record Dock(BlockPos pos, CaravanDockBlockEntity entity, ChestBlockEntity chest, ServerPlayer owner)
    {
    }

    private static Dock dock(GameTestHelper helper, BlockPos relative, String ownerName)
    {
        return dock(helper, relative, FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), ownerName)));
    }

    private static Dock dock(GameTestHelper helper, BlockPos relative, ServerPlayer owner)
    {
        ServerLevel level = helper.getLevel();
        helper.setBlock(relative, CaravansConvoys.CARAVAN_DOCK.get());
        helper.setBlock(relative.north(), Blocks.CHEST);
        if (!(helper.getBlockEntity(relative) instanceof CaravanDockBlockEntity entity)
                || !(helper.getBlockEntity(relative.north()) instanceof ChestBlockEntity chest))
            throw new GameTestAssertException("dock fixture missing at " + relative);
        BlockPos pos = helper.absolutePos(relative);
        DockRegistry.Record record = DockRegistry.get(level).record(pos);
        record.owner = owner.getUUID();
        record.ownerName = owner.getGameProfile().getName();
        entity.setOwner(owner.getUUID());
        return new Dock(pos, entity, chest, owner);
    }

    private static MarketListing post(GameTestHelper helper, Dock seller, Item give, int giveAmount, Item want, int wantAmount)
    {
        return post(helper, seller, give, giveAmount, want, wantAmount, 0);
    }

    private static MarketListing post(GameTestHelper helper, Dock seller, Item give, int giveAmount, Item want, int wantAmount,
                                      int maxTrades)
    {
        PlayerMarket.Result result = PlayerMarket.postOffer(helper.getLevel(), seller.pos(), id(give), giveAmount, id(want),
                wantAmount, maxTrades);
        if (!result.success())
            throw new GameTestAssertException("posting failed: " + result.message().getString());
        MarketListing listing = PlayerMarket.listingAt(helper.getLevel(), seller.pos());
        if (listing == null)
            throw new GameTestAssertException("posted offer was not stored");
        return listing;
    }

    private static String id(Item item)
    {
        return net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(item).toString();
    }

    private static int count(ChestBlockEntity chest, Item item)
    {
        int total = 0;
        for (int slot = 0; slot < chest.getContainerSize(); slot++)
            if (chest.getItem(slot).is(item))
                total += chest.getItem(slot).getCount();
        return total;
    }

    private static boolean offered(ServerLevel level, Dock buyer, Dock seller)
    {
        return PlayerMarket.snapshot(level, buyer.owner(), buyer.pos()).offers().stream()
                .anyMatch(offer -> offer.seller().equals(seller.pos()));
    }

    private static WagonCoachEntity wagon(ServerLevel level, Dock dock)
    {
        DockRegistry.Record record = DockRegistry.get(level).peek(dock.pos());
        return record != null && record.wagonId != null && level.getEntity(record.wagonId) instanceof WagonCoachEntity wagon
                ? wagon : null;
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 8000)
    public static void buyerCaravanRunsDealAtSellerChestUntilSellerSellsOut(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "MarketSeller");
        Dock buyer = dock(helper, BUYER, "MarketBuyer");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 8));
        buyer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 32));
        buyer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16);

        if (!offered(level, buyer, seller))
            throw new GameTestAssertException("a stocked offer with chest room must be listed for other players");
        if (PlayerMarket.snapshot(level, seller.owner(), seller.pos()).offers().stream().anyMatch(o -> o.seller().equals(seller.pos())))
            throw new GameTestAssertException("a dock must not list its own offer");

        PlayerMarket.Result accepted = PlayerMarket.acceptListing(level, buyer.owner(), buyer.pos(), listing);
        if (!accepted.success())
            throw new GameTestAssertException("accept failed: " + accepted.message().getString());
        RouteEntry route = VillageTradeManager.route(buyer.pos());
        if (route == null || route.kind() != RouteKind.PLAYER || !route.target().equals(seller.pos()))
            throw new GameTestAssertException("accepting must register a player route to the seller's dock: " + route);
        if (!MarketRules.buyerMatches(DockRegistry.get(level).peek(buyer.pos()), listing))
            throw new GameTestAssertException("buyer record does not mirror the listing");
        RouteData stored = level.getServer().overworld().getDataStorage().get(RouteData::load, RouteData.ID);
        if (stored == null || !route.equals(stored.routes().get(buyer.pos())))
            throw new GameTestAssertException("player deal was not persisted for server restarts");

        WagonCoachEntity buyerWagon = wagon(level, buyer);
        if (buyerWagon == null)
            throw new GameTestAssertException("accepting did not deploy the buyer's caravan");
        UUID wagonId = buyerWagon.getUUID();
        helper.succeedWhen(() ->
        {
            WagonCoachEntity current = wagon(level, buyer);
            if (current == null || !current.getUUID().equals(wagonId))
                throw new GameTestAssertException("buyer lost or replaced its caravan");
            if (!current.isIdle() || DispatchTestProbe.dispatchesFor(wagonId) < 2)
                throw new GameTestAssertException("waiting for two completed market trips; dispatches="
                        + DispatchTestProbe.dispatchesFor(wagonId));
            if (count(seller.chest(), Items.DIAMOND) != 0 || count(seller.chest(), Items.IRON_INGOT) != 32)
                throw new GameTestAssertException("seller chest should hold 0 diamonds and 32 iron, has "
                        + count(seller.chest(), Items.DIAMOND) + "/" + count(seller.chest(), Items.IRON_INGOT));
            if (count(buyer.chest(), Items.DIAMOND) != 8 || count(buyer.chest(), Items.IRON_INGOT) != 0)
                throw new GameTestAssertException("buyer chest should hold 8 diamonds and 0 iron, has "
                        + count(buyer.chest(), Items.DIAMOND) + "/" + count(buyer.chest(), Items.IRON_INGOT));
            DockRegistry.Record sellerRecord = DockRegistry.get(level).peek(seller.pos());
            if (sellerRecord.operating || sellerRecord.wagonId != null)
                throw new GameTestAssertException("the seller never sends a caravan");
            if (offered(level, buyer, seller))
                throw new GameTestAssertException("a sold-out offer must disappear from the market");
            if (DispatchTestProbe.dispatchesFor(wagonId) != 2)
                throw new GameTestAssertException("the deal must pause once the seller is out of stock");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 6000)
    public static void sellerWithItsOwnIdleWagonStaysPassive(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "IdleSeller");
        Dock buyer = dock(helper, BUYER, "EagerBuyer");
        if (seller.pos().asLong() >= buyer.pos().asLong())
            throw new GameTestAssertException("fixture must put the seller first in DockRegistry's position order");
        seller.chest().setItem(0, new ItemStack(Items.EMERALD, 2));
        seller.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        buyer.chest().setItem(0, new ItemStack(Items.WHEAT, 20));
        buyer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());

        DockRegistry registry = DockRegistry.get(level);
        if (!registry.startOperation(level, seller.pos(), seller.entity(), seller.owner()))
            throw new GameTestAssertException("could not deploy the seller's own wagon");
        UUID sellerWagon = registry.peek(seller.pos()).wagonId;
        MarketListing listing = post(helper, seller, Items.EMERALD, 2, Items.WHEAT, 20);
        PlayerMarket.Result accepted = PlayerMarket.acceptListing(level, buyer.owner(), buyer.pos(), listing);
        if (!accepted.success())
            throw new GameTestAssertException("accept failed: " + accepted.message().getString());
        UUID buyerWagon = registry.peek(buyer.pos()).wagonId;

        helper.succeedWhen(() ->
        {
            if (DispatchTestProbe.dispatchesFor(sellerWagon) != 0)
                throw new GameTestAssertException("the seller's wagon must never be dispatched for a market deal");
            if (DispatchTestProbe.dispatchesFor(buyerWagon) < 1)
                throw new GameTestAssertException("buyer must drive to the seller (no rendezvous, no waiting for the seller)");
            WagonCoachEntity wagon = wagon(level, buyer);
            if (wagon == null || !wagon.isIdle())
                throw new GameTestAssertException("waiting for the buyer's caravan to return");
            if (count(buyer.chest(), Items.EMERALD) != 2 || count(seller.chest(), Items.WHEAT) != 20)
                throw new GameTestAssertException("goods were not exchanged at the seller's chest");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 6000)
    public static void offerNeedsChestRoomIncludingPaymentsAlreadyOnTheRoad(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "FullSeller");
        Dock first = dock(helper, BUYER, "FirstBuyer");
        Dock second = dock(helper, SECOND_BUYER, "SecondBuyer");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 8));
        for (int slot = 1; slot < seller.chest().getContainerSize(); slot++)
            seller.chest().setItem(slot, new ItemStack(Items.DIRT, 64));
        for (Dock buyer : new Dock[]{first, second})
        {
            buyer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 64));
            buyer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        }
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 64);

        if (offered(level, first, seller))
            throw new GameTestAssertException("an offer whose chest has no room for the payment must be hidden");
        if (PlayerMarket.acceptListing(level, first.owner(), first.pos(), listing).success())
            throw new GameTestAssertException("accepting an offer without chest room must fail");

        seller.chest().setItem(seller.chest().getContainerSize() - 1, ItemStack.EMPTY);
        if (!offered(level, first, seller))
            throw new GameTestAssertException("freeing one slot (room for 64 iron) must list the offer again");
        if (!PlayerMarket.acceptListing(level, first.owner(), first.pos(), listing).success())
            throw new GameTestAssertException("first buyer could not accept");
        UUID firstWagon = DockRegistry.get(level).peek(first.pos()).wagonId;
        if (DispatchTestProbe.dispatchesFor(firstWagon) != 1)
            throw new GameTestAssertException("first buyer's caravan should leave immediately");
        if (PlayerMarket.acceptListing(level, second.owner(), second.pos(), listing).success())
            throw new GameTestAssertException("the free slot is reserved for the payment already on the road");
        if (VillageTradeManager.route(second.pos()) != null)
            throw new GameTestAssertException("a refused accept must not register a route");

        helper.succeedWhen(() ->
        {
            WagonCoachEntity wagon = wagon(level, first);
            if (wagon == null || !wagon.isIdle() || count(seller.chest(), Items.IRON_INGOT) != 64)
                throw new GameTestAssertException("waiting for the first delivery");
            BlockPos seen = seller.pos();
            if (!level.getEntitiesOfClass(ItemEntity.class, new AABB(seen).inflate(4)).isEmpty())
                throw new GameTestAssertException("payment spilled on the ground instead of fitting in the chest");
            if (offered(level, second, seller))
                throw new GameTestAssertException("a full chest hides the offer again");
            if (DispatchTestProbe.dispatchesFor(firstWagon) != 1)
                throw new GameTestAssertException("no second trip may start without chest room");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void acceptRequiresACaravanAndStockOnAnotherDock(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "PickySeller");
        Dock buyer = dock(helper, BUYER, "BrokeBuyer");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 4));
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16);

        expectRefusal(level, buyer, listing, "without a caravan");
        buyer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        buyer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 15));
        expectRefusal(level, buyer, listing, "with 15 of the 16 iron");
        if (PlayerMarket.snapshot(level, buyer.owner(), buyer.pos()).offers().stream()
                .noneMatch(offer -> offer.seller().equals(seller.pos()) && !offer.acceptable()))
            throw new GameTestAssertException("the offer stays visible but is marked not acceptable for this buyer");

        seller.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        if (PlayerMarket.acceptListing(level, seller.owner(), seller.pos(), listing).success())
            throw new GameTestAssertException("a dock cannot buy from its own offer");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 6000)
    public static void playersCanRunDealsBetweenTheirOwnDocks(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock outpost = dock(helper, SELLER, "Hauler");
        Dock home = dock(helper, BUYER, outpost.owner());
        outpost.chest().setItem(0, new ItemStack(Items.WHEAT, 64));
        home.chest().setItem(0, new ItemStack(Items.BREAD, 8));
        home.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        MarketListing listing = post(helper, outpost, Items.WHEAT, 32, Items.BREAD, 4);

        PlayerMarket.OfferView own = PlayerMarket.snapshot(level, home.owner(), home.pos()).offers().stream()
                .filter(offer -> offer.seller().equals(outpost.pos())).findFirst()
                .orElseThrow(() -> new GameTestAssertException("a player's offer must be listed for their other docks"));
        if (!own.own() || !own.acceptable() || !own.dockName().startsWith("Hauler Dock "))
            throw new GameTestAssertException("own offer must be flagged, acceptable and named: own=" + own.own()
                    + " acceptable=" + own.acceptable() + " name=" + own.dockName() + " reason=" + own.reason().getString());

        PlayerMarket.Result accepted = PlayerMarket.acceptListing(level, home.owner(), home.pos(), listing);
        if (!accepted.success())
            throw new GameTestAssertException("own-dock deal refused: " + accepted.message().getString());
        UUID wagonId = DockRegistry.get(level).peek(home.pos()).wagonId;
        helper.succeedWhen(() ->
        {
            WagonCoachEntity wagon = wagon(level, home);
            if (wagon == null || !wagon.isIdle() || DispatchTestProbe.dispatchesFor(wagonId) < 2)
                throw new GameTestAssertException("waiting for two trips between the player's docks; dispatches="
                        + DispatchTestProbe.dispatchesFor(wagonId));
            if (count(home.chest(), Items.WHEAT) != 64 || count(home.chest(), Items.BREAD) != 0
                    || count(outpost.chest(), Items.WHEAT) != 0 || count(outpost.chest(), Items.BREAD) != 8)
                throw new GameTestAssertException("goods were not moved between the player's docks: home "
                        + count(home.chest(), Items.WHEAT) + " wheat/" + count(home.chest(), Items.BREAD) + " bread, outpost "
                        + count(outpost.chest(), Items.WHEAT) + " wheat/" + count(outpost.chest(), Items.BREAD) + " bread");
            if (DispatchTestProbe.dispatchesFor(wagonId) != 2)
                throw new GameTestAssertException("the deal must pause once the outpost is out of wheat");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 8000)
    public static void buyerTradeLimitEndsTheDealAfterTheLastTrip(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "BulkSeller");
        Dock buyer = dock(helper, BUYER, "CarefulBuyer");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 32));
        buyer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        buyer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 8);
        if (!PlayerMarket.acceptListing(level, buyer.owner(), buyer.pos(), listing, 2).success())
            throw new GameTestAssertException("accept with a trade limit failed");
        RouteEntry route = VillageTradeManager.route(buyer.pos());
        if (route == null || route.maxTrades() != 2)
            throw new GameTestAssertException("the deal must remember its trade limit: " + route);
        UUID wagonId = DockRegistry.get(level).peek(buyer.pos()).wagonId;

        final long[] idleSince = {-1};
        helper.succeedWhen(() ->
        {
            WagonCoachEntity wagon = wagon(level, buyer);
            if (wagon == null || !wagon.isIdle() || DispatchTestProbe.dispatchesFor(wagonId) < 2
                    || VillageTradeManager.route(buyer.pos()) != null)
                throw new GameTestAssertException("waiting for the second and last trip; dispatches="
                        + DispatchTestProbe.dispatchesFor(wagonId) + " route=" + VillageTradeManager.route(buyer.pos()));
            if (idleSince[0] < 0)
                idleSince[0] = helper.getTick();
            if (DispatchTestProbe.dispatchesFor(wagonId) != 2)
                throw new GameTestAssertException("a deal limited to 2 trades made a third trip");
            if (count(buyer.chest(), Items.DIAMOND) != 8 || count(buyer.chest(), Items.IRON_INGOT) != 48)
                throw new GameTestAssertException("buyer should have traded exactly twice: " + count(buyer.chest(), Items.DIAMOND)
                        + " diamonds, " + count(buyer.chest(), Items.IRON_INGOT) + " iron");
            if (DockRegistry.get(level).peek(buyer.pos()).hasOffer())
                throw new GameTestAssertException("a finished deal must not leave a matchable offer on the buyer's dock");
            MarketListing after = PlayerMarket.listingAt(level, seller.pos());
            if (after == null || after.tradesDone() != 2)
                throw new GameTestAssertException("the unlimited offer stays listed and counts both trades: " + after);
            if (helper.getTick() - idleSince[0] < 100)
                throw new GameTestAssertException("watching for an unwanted third trip");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 8000)
    public static void sellerTradeLimitWithdrawsTheOfferWhenFilled(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "LimitedSeller");
        Dock buyer = dock(helper, BUYER, "HungryBuyer");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 32));
        buyer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 64));
        buyer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 8, 2);
        PlayerMarket.OfferView view = PlayerMarket.snapshot(level, buyer.owner(), buyer.pos()).offers().stream()
                .filter(offer -> offer.seller().equals(seller.pos())).findFirst()
                .orElseThrow(() -> new GameTestAssertException("limited offer not listed"));
        if (view.tradesLeft() != 2)
            throw new GameTestAssertException("buyers must see how many trades the offer has left: " + view.tradesLeft());
        if (!PlayerMarket.acceptListing(level, buyer.owner(), buyer.pos(), listing).success())
            throw new GameTestAssertException("accept failed");
        UUID wagonId = DockRegistry.get(level).peek(buyer.pos()).wagonId;

        final long[] idleSince = {-1};
        helper.succeedWhen(() ->
        {
            WagonCoachEntity wagon = wagon(level, buyer);
            if (wagon == null || !wagon.isIdle() || DispatchTestProbe.dispatchesFor(wagonId) < 2
                    || PlayerMarket.listingAt(level, seller.pos()) != null)
                throw new GameTestAssertException("waiting for the offer to be filled twice; dispatches="
                        + DispatchTestProbe.dispatchesFor(wagonId) + " listing=" + PlayerMarket.listingAt(level, seller.pos()));
            if (idleSince[0] < 0)
                idleSince[0] = helper.getTick();
            if (VillageTradeManager.route(buyer.pos()) != null)
                throw new GameTestAssertException("deals with a filled offer must end");
            if (DispatchTestProbe.dispatchesFor(wagonId) != 2)
                throw new GameTestAssertException("an offer limited to 2 trades was filled more often");
            if (count(seller.chest(), Items.DIAMOND) != 24 || count(seller.chest(), Items.IRON_INGOT) != 16)
                throw new GameTestAssertException("seller should have sold exactly twice: " + count(seller.chest(), Items.DIAMOND)
                        + " diamonds, " + count(seller.chest(), Items.IRON_INGOT) + " iron");
            if (helper.getTick() - idleSince[0] < 100)
                throw new GameTestAssertException("watching for an unwanted third trip");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void updatingAnOfferKeepsItsTradeCountUnlessTheTermsChange(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "AdjustingSeller");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 8));
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16, 5);
        PlayerMarket.data(level.getServer()).put(listing.withTradeDone().withTradeDone());

        MarketListing raised = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16, 10);
        if (raised.tradesDone() != 2 || raised.maxTrades() != 10)
            throw new GameTestAssertException("raising the limit must keep the count: " + raised);
        if (PlayerMarket.postOffer(level, seller.pos(), "minecraft:diamond", 4, "minecraft:iron_ingot", 16, 2).success())
            throw new GameTestAssertException("a limit the offer has already reached must be refused");
        MarketListing unlimited = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16, 0);
        if (unlimited.maxTrades() != 0 || unlimited.tradesDone() != 2)
            throw new GameTestAssertException("clearing the limit keeps the count: " + unlimited);
        MarketListing changed = post(helper, seller, Items.DIAMOND, 2, Items.IRON_INGOT, 16, 3);
        if (changed.tradesDone() != 0)
            throw new GameTestAssertException("new terms start a fresh count: " + changed);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void docksAreNamedPerOwnerAndRenamedOnlyByTheirOwner(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock first = dock(helper, SELLER, "Namer");
        Dock second = dock(helper, BUYER, first.owner());
        expectName(level, first, "Namer Dock 1");
        expectName(level, second, "Namer Dock 2");

        ServerPlayer stranger = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "Stranger"));
        if (DockNames.rename(level, stranger, first.pos(), "Mine Now").success())
            throw new GameTestAssertException("only the owner may rename a dock");
        if (!DockNames.rename(level, first.owner(), first.pos(), "  Wheat \u00a7cFarm\t").success())
            throw new GameTestAssertException("owner rename failed");
        expectName(level, first, "Wheat cFarm");

        Dock third = dock(helper, SECOND_BUYER, "Shopper");
        third.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        first.chest().setItem(0, new ItemStack(Items.WHEAT, 32));
        post(helper, first, Items.WHEAT, 16, Items.EMERALD, 1);
        if (PlayerMarket.snapshot(level, third.owner(), third.pos()).offers().stream()
                .noneMatch(offer -> offer.dockName().equals("Wheat cFarm") && offer.sellerName().equals("Namer")))
            throw new GameTestAssertException("the market must show the custom dock name and its owner");

        if (!DockNames.rename(level, first.owner(), first.pos(), "   ").success())
            throw new GameTestAssertException("resetting the name failed");
        expectName(level, first, "Namer Dock 1");

        helper.setBlock(BUYER, Blocks.AIR);
        Dock replacement = dock(helper, new BlockPos(8, 1, 14), first.owner());
        expectName(level, replacement, "Namer Dock 2");
        helper.succeed();
    }

    private static void expectName(ServerLevel level, Dock dock, String expected)
    {
        String actual = DockNames.nameOf(level, dock.pos());
        if (!expected.equals(actual))
            throw new GameTestAssertException("expected dock name '" + expected + "' but was '" + actual + "'");
    }

    private static void expectRefusal(ServerLevel level, Dock buyer, MarketListing listing, String context)
    {
        if (PlayerMarket.acceptListing(level, buyer.owner(), buyer.pos(), listing).success())
            throw new GameTestAssertException("accept must be refused " + context);
        if (VillageTradeManager.route(buyer.pos()) != null)
            throw new GameTestAssertException("a refused accept registered a route " + context);
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 6000)
    public static void withdrawnOfferEndsTheDealAfterTheTripInProgress(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "LeavingSeller");
        Dock buyer = dock(helper, BUYER, "LoyalBuyer");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 12));
        buyer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 48));
        buyer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16);
        if (!PlayerMarket.acceptListing(level, buyer.owner(), buyer.pos(), listing).success())
            throw new GameTestAssertException("accept failed");
        UUID wagonId = DockRegistry.get(level).peek(buyer.pos()).wagonId;

        if (!PlayerMarket.withdrawOffer(level, seller.pos()).success())
            throw new GameTestAssertException("withdraw failed");
        if (PlayerMarket.listingAt(level, seller.pos()) != null || VillageTradeManager.route(buyer.pos()) != null)
            throw new GameTestAssertException("withdrawing must remove the listing and end deals with it");
        DockRegistry.Record buyerRecord = DockRegistry.get(level).peek(buyer.pos());
        if (buyerRecord.hasOffer())
            throw new GameTestAssertException("an ended deal must not leave a matchable offer on the buyer's dock");

        final long[] idleSince = {-1};
        helper.succeedWhen(() ->
        {
            WagonCoachEntity wagon = wagon(level, buyer);
            if (wagon == null || !wagon.isIdle())
                throw new GameTestAssertException("waiting for the trip in progress to finish");
            if (idleSince[0] < 0)
                idleSince[0] = helper.getTick();
            if (DispatchTestProbe.dispatchesFor(wagonId) != 1)
                throw new GameTestAssertException("no new trip may start after the offer was withdrawn");
            if (helper.getTick() - idleSince[0] < 100)
                throw new GameTestAssertException("watching for an unwanted redispatch");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 6000)
    public static void stopHaltsAVillageRouteAfterTheCurrentTrip(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock player = dock(helper, BUYER, "StoppingPlayer");
        helper.setBlock(SELLER, CaravansConvoys.CREATIVE_DOCK.get());
        BlockPos village = helper.absolutePos(SELLER);
        DockRegistry registry = DockRegistry.get(level);
        DockRegistry.Record villageRecord = registry.record(village);
        villageRecord.owner = UUID.randomUUID();
        villageRecord.creative = true;
        villageRecord.exportId = "minecraft:wheat";
        villageRecord.exportAmt = 24;
        villageRecord.wantId = "minecraft:iron_ingot";
        villageRecord.wantAmt = 4;
        DockRegistry.Record playerRecord = registry.record(player.pos());
        playerRecord.exportId = "minecraft:iron_ingot";
        playerRecord.exportAmt = 4;
        playerRecord.wantId = "minecraft:wheat";
        playerRecord.wantAmt = 24;
        player.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 40));
        player.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        VillageTradeManager.registerSelectedRouteForTest(player.pos(), village);
        if (!registry.startOperation(level, player.pos(), player.entity(), player.owner()))
            throw new GameTestAssertException("startOperation refused");
        registry.serviceDock(level, player.pos(), player.entity(), true);
        UUID wagonId = registry.peek(player.pos()).wagonId;
        if (DispatchTestProbe.dispatchesFor(wagonId) != 1)
            throw new GameTestAssertException("village route did not dispatch");
        if (!VillageTradeManager.stopRoute(level, player.owner(), player.pos()))
            throw new GameTestAssertException("stop was refused");
        if (VillageTradeManager.route(player.pos()) != null || registry.peek(player.pos()).hasOffer())
            throw new GameTestAssertException("stop must clear the route and the matchable offer");

        final long[] idleSince = {-1};
        helper.succeedWhen(() ->
        {
            WagonCoachEntity wagon = wagon(level, player);
            if (wagon == null || !wagon.isIdle())
                throw new GameTestAssertException("waiting for the current trip to finish");
            if (idleSince[0] < 0)
                idleSince[0] = helper.getTick();
            if (count(player.chest(), Items.WHEAT) != 24)
                throw new GameTestAssertException("the trip in progress must still complete; wheat="
                        + count(player.chest(), Items.WHEAT) + " iron=" + count(player.chest(), Items.IRON_INGOT)
                        + " dispatches=" + DispatchTestProbe.dispatchesFor(wagonId) + " wagonAt=" + wagon.blockPosition()
                        + " home=" + player.pos() + " village=" + village
                        + " drops=" + level.getEntitiesOfClass(ItemEntity.class, new AABB(player.pos()).inflate(24)).size());
            if (DispatchTestProbe.dispatchesFor(wagonId) != 1)
                throw new GameTestAssertException("a stopped route must not redispatch while stock remains");
            if (helper.getTick() - idleSince[0] < 100)
                throw new GameTestAssertException("watching for an unwanted redispatch");
            helper.succeed();
        });
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void postingIsRefusedWhileTheDockRunsARoute(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "BusySeller");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 4));
        VillageTradeManager.registerSelectedRouteForTest(seller.pos(), helper.absolutePos(BUYER));
        if (PlayerMarket.postOffer(level, seller.pos(), "minecraft:diamond", 4, "minecraft:iron_ingot", 16).success())
            throw new GameTestAssertException("a dock running a route cannot also host a market offer");
        VillageTradeManager.stopRoute(level, null, seller.pos());
        if (!PlayerMarket.postOffer(level, seller.pos(), "minecraft:diamond", 4, "minecraft:iron_ingot", 16).success())
            throw new GameTestAssertException("posting must work once the route is stopped");
        if (PlayerMarket.postOffer(level, seller.pos(), "minecraft:diamond", 4, "minecraft:diamond", 16).success()
                || PlayerMarket.postOffer(level, seller.pos(), "minecraft:diamond", 0, "minecraft:iron_ingot", 16).success()
                || PlayerMarket.postOffer(level, seller.pos(), "minecraft:diamond", 100000, "minecraft:iron_ingot", 16).success())
            throw new GameTestAssertException("invalid terms must be refused");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void sampleEditsKeepAPostedOfferIntact(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "TinkeringSeller");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 4));
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16);
        CompatCaravanDockMenu menu = new CompatCaravanDockMenu(1, seller.owner().getInventory(), seller.entity());
        menu.setCarried(new ItemStack(Items.GOLD_INGOT));
        menu.clicked(0, 0, ClickType.PICKUP, seller.owner());
        menu.setCarried(ItemStack.EMPTY);
        DockRegistry.Record record = DockRegistry.get(level).peek(seller.pos());
        if (!seller.entity().offerSamples().getItem(0).is(Items.GOLD_INGOT))
            throw new GameTestAssertException("the sample slot should show the new draft item");
        if (!listing.giveItem().equals(record.exportId) || record.exportAmt != 4
                || !listing.wantItem().equals(record.wantId) || record.wantAmt != 16)
            throw new GameTestAssertException("editing samples must not change a posted offer: " + record.exportAmt
                    + "x" + record.exportId + " for " + record.wantAmt + "x" + record.wantId);
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void destroyingTheSellersDockEndsItsDeals(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        Dock seller = dock(helper, SELLER, "DemolishedSeller");
        Dock buyer = dock(helper, BUYER, "StrandedBuyer");
        seller.chest().setItem(0, new ItemStack(Items.DIAMOND, 4));
        buyer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 16));
        MarketListing listing = post(helper, seller, Items.DIAMOND, 4, Items.IRON_INGOT, 16);
        VillageTradeManager.registerSelectedRouteForTest(buyer.pos(), seller.pos());
        if (PlayerMarket.listingAt(level, seller.pos()) == null)
            throw new GameTestAssertException("fixture listing missing");

        BlockPos buyerDealDock = helper.absolutePos(SECOND_BUYER);
        Dock dealer = dock(helper, SECOND_BUYER, "DealBuyer");
        dealer.chest().setItem(0, new ItemStack(Items.IRON_INGOT, 16));
        dealer.entity().wagonSlot().setItem(0, WagonRig.anyWagonItem());
        if (!PlayerMarket.acceptListing(level, dealer.owner(), buyerDealDock, listing).success())
            throw new GameTestAssertException("accept failed");

        helper.setBlock(SELLER, Blocks.AIR);
        if (PlayerMarket.listingAt(level, seller.pos()) != null)
            throw new GameTestAssertException("a destroyed dock's offer must leave the market");
        if (VillageTradeManager.route(buyerDealDock) != null)
            throw new GameTestAssertException("deals with a destroyed dock must end");
        helper.setBlock(BUYER, Blocks.AIR);
        if (VillageTradeManager.route(buyer.pos()) != null)
            throw new GameTestAssertException("a destroyed dock's own route must be forgotten");
        helper.succeed();
    }

    @GameTest(template = TEMPLATE, timeoutTicks = 200)
    public static void freightAndCreativeDocksKeepTheirNativeScreens(GameTestHelper helper)
    {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "ScreenTester"));

        openBy(helper, player, SELLER, CaravansConvoys.FREIGHT_DOCK.get());
        if (player.containerMenu instanceof CompatCaravanDockMenu || !(player.containerMenu instanceof CaravanDockMenu))
            throw new GameTestAssertException("freight docks must open the native dock terminal, got " + player.containerMenu);
        player.closeContainer();

        openBy(helper, player, new BlockPos(8, 1, 4), CaravansConvoys.CREATIVE_DOCK.get());
        if (player.containerMenu instanceof CompatCaravanDockMenu)
            throw new GameTestAssertException("creative docks must not open the compat screen");
        player.closeContainer();

        openBy(helper, player, BUYER, CaravansConvoys.CARAVAN_DOCK.get());
        if (!(player.containerMenu instanceof CompatCaravanDockMenu))
            throw new GameTestAssertException("regular docks must open the compat screen, got " + player.containerMenu);
        if (!player.getUUID().equals(DockRegistry.get(level).peek(helper.absolutePos(BUYER)).owner))
            throw new GameTestAssertException("opening an unclaimed dock claims it like the native screen does");
        player.closeContainer();
        helper.succeed();
    }

    private static void openBy(GameTestHelper helper, ServerPlayer player, BlockPos relative, Block block)
    {
        helper.setBlock(relative, block);
        BlockPos pos = helper.absolutePos(relative);
        helper.getLevel().getBlockState(pos).use(helper.getLevel(), player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }
}
