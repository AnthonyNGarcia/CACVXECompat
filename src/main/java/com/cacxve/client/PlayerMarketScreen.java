package com.cacxve.client;

import com.cacxve.core.CompatCaravanDockMenu;
import com.cacxve.core.CompatCaravanDockScreen;
import com.cacxve.core.MarketNetwork;
import com.cacxve.core.PlayerMarket;
import com.cacxve.core.RouteNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;

/**
 * Player market list opened from the dock's Players tab: offers whose chests can currently fulfil them (the
 * player's other docks first), each with a Trade button that sends this dock's caravan, plus this dock's
 * active deal. The "Max trades" box applies to the next deal accepted here.
 */
public class PlayerMarketScreen extends Screen
{
    private static final int PANEL_W = 380;
    private static final int PANEL_H = 240;
    private static final int ROW_H = 24;
    private static final int ROWS = 6;
    private static final int REFRESH_AFTER_STOP_TICKS = 12;

    private final CompatCaravanDockScreen parent;
    private PlayerMarket.Snapshot snapshot;
    private EditBox maxTrades;
    private String maxTradesDraft = "";
    private int page;
    private int left;
    private int top;
    private int refreshCountdown;

    public PlayerMarketScreen(CompatCaravanDockScreen parent, PlayerMarket.Snapshot snapshot)
    {
        super(Component.translatable("gui.cacxvecompat.market_title"));
        this.parent = parent;
        this.snapshot = snapshot;
    }

    public BlockPos dock()
    {
        return snapshot.dock();
    }

    public PlayerMarket.Snapshot snapshot()
    {
        return snapshot;
    }

    public void update(PlayerMarket.Snapshot snapshot)
    {
        this.snapshot = snapshot;
        page = Math.min(page, maxPage());
        rebuildWidgets();
    }

    public EditBox maxTradesBox()
    {
        return maxTrades;
    }

    @Override
    protected void rebuildWidgets()
    {
        if (maxTrades != null)
            maxTradesDraft = maxTrades.getValue();
        super.rebuildWidgets();
    }

    private int maxPage()
    {
        return Math.max(0, (snapshot.offers().size() - 1) / ROWS);
    }

    private int rowsTop()
    {
        return top + 62;
    }

    @Override
    protected void init()
    {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        int bottom = top + PANEL_H - 26;
        addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.back"), button -> back())
                .bounds(left + 10, bottom, 60, 20).build());
        Button previous = addRenderableWidget(Button.builder(Component.literal("<"), button ->
        {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        }).bounds(left + 120, bottom, 20, 20).build());
        Button next = addRenderableWidget(Button.builder(Component.literal(">"), button ->
        {
            page = Math.min(maxPage(), page + 1);
            rebuildWidgets();
        }).bounds(left + PANEL_W - 140, bottom, 20, 20).build());
        previous.active = page > 0;
        next.active = page < maxPage();
        addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.refresh"),
                button -> MarketNetwork.requestMarket(dock())).bounds(left + PANEL_W - 70, bottom, 60, 20).build());

        if (snapshot.deal() != null)
            addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.stop_deal"), button ->
            {
                RouteNetwork.stopRoute(dock());
                button.active = false;
                refreshCountdown = REFRESH_AFTER_STOP_TICKS;
            }).bounds(left + PANEL_W - 70, top + 22, 60, 20)
                    .tooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.stop.tooltip"))).build());

        maxTrades = new EditBox(font, left + PANEL_W - 70, top + 45, 60, 14,
                Component.translatable("gui.cacxvecompat.max_trades"));
        maxTrades.setMaxLength(4);
        maxTrades.setFilter(text -> text.chars().allMatch(Character::isDigit));
        maxTrades.setValue(maxTradesDraft);
        maxTrades.setHint(Component.translatable("gui.cacxvecompat.no_limit_hint"));
        maxTrades.setTooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.max_trades.buyer_tooltip")));
        addRenderableWidget(maxTrades);

        List<PlayerMarket.OfferView> offers = snapshot.offers();
        int start = page * ROWS;
        for (int row = 0; row < ROWS && start + row < offers.size(); row++)
        {
            PlayerMarket.OfferView offer = offers.get(start + row);
            Button trade = Button.builder(Component.translatable("gui.cacxvecompat.trade"),
                    button -> MarketNetwork.acceptOffer(dock(), offer, CompatCaravanDockScreen.parseAmount(maxTrades)))
                    .bounds(left + PANEL_W - 70, rowsTop() + row * ROW_H + 1, 60, 20).build();
            trade.active = offer.acceptable();
            trade.setTooltip(Tooltip.create(offer.acceptable()
                    ? Component.translatable("gui.cacxvecompat.trade.tooltip", offer.wantAmount(),
                            itemName(offer.wantItem()), offer.dockName(), offer.giveAmount(), itemName(offer.giveItem()))
                    : offer.reason()));
            addRenderableWidget(trade);
        }
    }

    @Override
    public void tick()
    {
        if (maxTrades != null)
            maxTrades.tick();
        if (refreshCountdown > 0 && --refreshCountdown == 0)
            MarketNetwork.requestMarket(dock());
    }

    private void back()
    {
        if (minecraft != null)
            minecraft.setScreen(parent);
    }

    @Override
    public void onClose()
    {
        if (minecraft != null && minecraft.player != null && minecraft.player.containerMenu instanceof CompatCaravanDockMenu)
            minecraft.player.closeContainer();
        else
            super.onClose();
    }

    @Override
    public boolean isPauseScreen()
    {
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick)
    {
        renderBackground(graphics);
        graphics.fill(left, top, left + PANEL_W, top + PANEL_H, 0xE0101010);
        graphics.renderOutline(left, top, PANEL_W, PANEL_H, 0xFFD0A030);
        graphics.drawCenteredString(font, title.copy().withStyle(ChatFormatting.BOLD), width / 2, top + 8, 0xFFFFB000);

        PlayerMarket.DealView deal = snapshot.deal();
        if (deal != null)
        {
            Component line = Component.translatable("gui.cacxvecompat.deal_line", deal.dockName(), deal.sendAmount(),
                    itemName(deal.sendItem()), deal.receiveAmount(), itemName(deal.receiveItem()));
            drawClipped(graphics, line, left + 12, top + 24, PANEL_W - 90, 0xFFFFFFFF);
            drawClipped(graphics, CompatCaravanDockScreen.withProgress(deal.status(), deal.maxTrades(), deal.tradesDone()),
                    left + 12, top + 35, PANEL_W - 90, 0xFFB8E0A0);
        }
        else
        {
            List<FormattedCharSequence> hint = font.split(Component.translatable("gui.cacxvecompat.market.browse_hint"), PANEL_W - 24);
            for (int index = 0; index < Math.min(2, hint.size()); index++)
                graphics.drawString(font, hint.get(index), left + 12, top + 24 + index * 11, 0xFFC8C8C8, false);
        }

        graphics.drawString(font, Component.translatable("gui.cacxvecompat.offers_header", snapshot.offers().size()),
                left + 12, top + 50, 0xFFFFD05A, false);
        Component limitLabel = Component.translatable("gui.cacxvecompat.max_trades_for_deal");
        graphics.drawString(font, limitLabel, left + PANEL_W - 74 - font.width(limitLabel), top + 48, 0xFFE8D99A, false);

        List<PlayerMarket.OfferView> offers = snapshot.offers();
        if (offers.isEmpty())
            graphics.drawCenteredString(font, Component.translatable("gui.cacxvecompat.no_offers"), width / 2,
                    rowsTop() + 40, 0xFFA0A0A0);
        ItemStack hovered = ItemStack.EMPTY;
        int start = page * ROWS;
        for (int row = 0; row < ROWS && start + row < offers.size(); row++)
        {
            PlayerMarket.OfferView offer = offers.get(start + row);
            int y = rowsTop() + row * ROW_H;
            int tint = offer.own() ? (row % 2 == 0 ? 0x3040C040 : 0x2040C040) : (row % 2 == 0 ? 0x30FFFFFF : 0x18FFFFFF);
            graphics.fill(left + 8, y, left + PANEL_W - 8, y + ROW_H - 2, tint);
            ItemStack give = stack(offer.giveItem());
            ItemStack want = stack(offer.wantItem());
            graphics.renderItem(give, left + 12, y + 3);
            graphics.renderItemDecorations(font, give, left + 12, y + 3, amountText(offer.giveAmount()));
            graphics.drawString(font, Component.translatable("gui.cacxvecompat.for"), left + 32, y + 7, 0xFFA0A0A0, false);
            graphics.renderItem(want, left + 52, y + 3);
            graphics.renderItemDecorations(font, want, left + 52, y + 3, amountText(offer.wantAmount()));
            if (isOver(mouseX, mouseY, left + 12, y + 3))
                hovered = give;
            else if (isOver(mouseX, mouseY, left + 52, y + 3))
                hovered = want;

            int textWidth = PANEL_W - 76 - 76;
            Component seller = offer.own()
                    ? Component.translatable("gui.cacxvecompat.offer_dock_own", offer.dockName(), offer.distance())
                    : Component.translatable("gui.cacxvecompat.offer_dock", offer.dockName(), offer.sellerName(), offer.distance());
            drawClipped(graphics, seller, left + 76, y + 2, textWidth, offer.own() ? 0xFFB8F0B0 : 0xFFFFFFFF);
            Component terms = Component.translatable("gui.cacxvecompat.offer_terms", offer.giveAmount(),
                    itemName(offer.giveItem()), offer.wantAmount(), itemName(offer.wantItem()));
            if (offer.tradesLeft() >= 0)
                terms = terms.copy().append(" \u00b7 ").append(Component.translatable("gui.cacxvecompat.trades_left", offer.tradesLeft()));
            drawClipped(graphics, terms, left + 76, y + 12, textWidth, 0xFFB0B0B0);
        }

        graphics.drawCenteredString(font, Component.literal((page + 1) + " / " + (maxPage() + 1)),
                left + PANEL_W / 2, top + PANEL_H - 20, 0xFFFFFFFF);
        super.render(graphics, mouseX, mouseY, partialTick);
        if (!hovered.isEmpty())
            graphics.renderTooltip(font, hovered, mouseX, mouseY);
    }

    private static boolean isOver(int mouseX, int mouseY, int x, int y)
    {
        return mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
    }

    private void drawClipped(GuiGraphics graphics, Component text, int x, int y, int maxWidth, int color)
    {
        List<FormattedCharSequence> lines = font.split(text, maxWidth);
        if (!lines.isEmpty())
            graphics.drawString(font, lines.get(0), x, y, color, false);
    }

    private static String amountText(int amount)
    {
        return amount >= 1000 ? (amount / 1000) + "k" : Integer.toString(amount);
    }

    private static ItemStack stack(String id)
    {
        ResourceLocation key = ResourceLocation.tryParse(id);
        Item item = key == null ? null : ForgeRegistries.ITEMS.getValue(key);
        return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    private static Component itemName(String id)
    {
        ItemStack stack = stack(id);
        return stack.isEmpty() ? Component.literal(id) : stack.getHoverName();
    }
}
