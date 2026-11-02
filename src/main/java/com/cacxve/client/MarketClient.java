package com.cacxve.client;

import com.cacxve.core.CompatCaravanDockScreen;
import com.cacxve.core.PlayerMarket;
import com.cacxve.core.VillageOffers;
import net.minecraft.client.Minecraft;

/** Client-only entry points for snapshot messages (never loaded on a dedicated server). */
public final class MarketClient
{
    private MarketClient()
    {
    }

    public static void onVillageOffers(VillageOffers.Snapshot snapshot)
    {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof VillageOffersScreen offers && offers.dock().equals(snapshot.dock()))
        {
            offers.update(snapshot);
            return;
        }
        if (minecraft.screen instanceof CompatCaravanDockScreen dockScreen
                && dockScreen.getMenu().dockPos().equals(snapshot.dock()))
            minecraft.setScreen(new VillageOffersScreen(dockScreen, snapshot));
    }

    public static void onSnapshot(PlayerMarket.Snapshot snapshot)
    {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof PlayerMarketScreen market && market.dock().equals(snapshot.dock()))
        {
            market.update(snapshot);
            return;
        }
        if (minecraft.screen instanceof CompatCaravanDockScreen dockScreen
                && dockScreen.getMenu().dockPos().equals(snapshot.dock()))
            minecraft.setScreen(new PlayerMarketScreen(dockScreen, snapshot));
    }
}
