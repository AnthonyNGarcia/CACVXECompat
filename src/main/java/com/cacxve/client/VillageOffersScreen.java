package com.cacxve.client;

import com.cacxve.core.CompatCaravanDockMenu;
import com.cacxve.core.CompatCaravanDockScreen;
import com.cacxve.core.RouteNetwork;
import com.cacxve.core.VillageOffers;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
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
 * Find Trades list for a player dock: one summary row per village when the sample slots are empty, otherwise
 * the village offers matching the samples, each with a Select button that starts the route. Paginated.
 */
public class VillageOffersScreen extends Screen
{
    private static final int PANEL_W = 380;
    private static final int PANEL_H = 240;
    private static final int ROW_H = 24;
    private static final int ROWS = 6;

    private final CompatCaravanDockScreen parent;
    private VillageOffers.Snapshot snapshot;
    private int page;
    private int selected = -1;
    private int left;
    private int top;

    public VillageOffersScreen(CompatCaravanDockScreen parent, VillageOffers.Snapshot snapshot)
    {
        super(Component.translatable("gui.cacxvecompat.trade_offers"));
        this.parent = parent;
        this.snapshot = snapshot;
    }

    public BlockPos dock()
    {
        return snapshot.dock();
    }

    public VillageOffers.Snapshot snapshot()
    {
        return snapshot;
    }

    public void update(VillageOffers.Snapshot snapshot)
    {
        this.snapshot = snapshot;
        selected = -1;
        page = Math.min(page, maxPage());
        rebuildWidgets();
    }

    private int maxPage()
    {
        return Math.max(0, (snapshot.entries().size() - 1) / ROWS);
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
        }).bounds(left + PANEL_W / 2 - 50, bottom, 20, 20).build());
        Button next = addRenderableWidget(Button.builder(Component.literal(">"), button ->
        {
            page = Math.min(maxPage(), page + 1);
            rebuildWidgets();
        }).bounds(left + PANEL_W / 2 + 30, bottom, 20, 20).build());
        previous.active = page > 0;
        next.active = page < maxPage();
        addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.refresh"),
                button -> RouteNetwork.requestVillageOffers(dock())).bounds(left + PANEL_W - 70, bottom, 60, 20).build());

        List<VillageOffers.Entry> entries = snapshot.entries();
        int start = page * ROWS;
        for (int row = 0; row < ROWS && start + row < entries.size(); row++)
        {
            int index = start + row;
            VillageOffers.Entry entry = entries.get(index);
            if (entry.summary())
                continue;
            Button select = Button.builder(Component.translatable(index == selected
                            ? "gui.cacxvecompat.selected" : "gui.cacxvecompat.select"), button -> select(index))
                    .bounds(left + PANEL_W - 70, rowsTop() + row * ROW_H + 1, 60, 20)
                    .tooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.select.tooltip", entry.payAmount(),
                            itemName(entry.payItem()), entry.name(), entry.receiveAmount(), itemName(entry.receiveItem()))))
                    .build();
            select.active = index != selected;
            addRenderableWidget(select);
        }
    }

    private void select(int index)
    {
        VillageOffers.Entry entry = snapshot.entries().get(index);
        RouteNetwork.select(dock(), entry.village(), entry.tradeId());
        selected = index;
        rebuildWidgets();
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

        List<FormattedCharSequence> hint = font.split(Component.translatable(snapshot.overview()
                ? "gui.cacxvecompat.offers.overview_hint" : "gui.cacxvecompat.offers.pick_hint"), PANEL_W - 24);
        for (int index = 0; index < Math.min(2, hint.size()); index++)
            graphics.drawString(font, hint.get(index), left + 12, top + 24 + index * 11, 0xFFC8C8C8, false);

        List<VillageOffers.Entry> entries = snapshot.entries();
        Component header = Component.translatable(snapshot.overview() ? "gui.cacxvecompat.offers.villages_header"
                : "gui.cacxvecompat.offers.offers_header", entries.size());
        if (snapshot.truncated())
            header = header.copy().append(" ").append(Component.translatable("gui.cacxvecompat.offers.truncated"));
        graphics.drawString(font, header, left + 12, top + 50, 0xFFFFD05A, false);
        if (entries.isEmpty())
            graphics.drawCenteredString(font, Component.translatable(snapshot.overview()
                    ? "gui.cacxvecompat.offers.no_villages" : "gui.cacxvecompat.offers.no_offers"), width / 2,
                    rowsTop() + 40, 0xFFA0A0A0);

        ItemStack hoveredItem = ItemStack.EMPTY;
        Component hoveredRow = null;
        int start = page * ROWS;
        for (int row = 0; row < ROWS && start + row < entries.size(); row++)
        {
            VillageOffers.Entry entry = entries.get(start + row);
            int y = rowsTop() + row * ROW_H;
            int tint = start + row == selected ? 0x4040C040 : row % 2 == 0 ? 0x30FFFFFF : 0x18FFFFFF;
            graphics.fill(left + 8, y, left + PANEL_W - 8, y + ROW_H - 2, tint);
            Component village = entry.type().isBlank()
                    ? Component.translatable("gui.cacxvecompat.offers.village", entry.name(), entry.distance())
                    : Component.translatable("gui.cacxvecompat.offers.village_typed", entry.name(), entry.type(), entry.distance());
            if (entry.summary())
            {
                drawClipped(graphics, village, left + 14, y + 2, PANEL_W - 28, 0xFFFFFFFF);
                drawClipped(graphics, entry.type().isBlank() ? Component.translatable("gui.cacxvecompat.offers.summary")
                        : Component.translatable("gui.cacxvecompat.offers.summary_typed", entry.type()),
                        left + 14, y + 12, PANEL_W - 28, 0xFFB0B0B0);
                if (mouseX >= left + 8 && mouseX < left + PANEL_W - 8 && mouseY >= y && mouseY < y + ROW_H - 2)
                    hoveredRow = Component.translatable("gui.cacxvecompat.offers.summary_tooltip", entry.name());
                continue;
            }
            ItemStack receive = stack(entry.receiveItem());
            ItemStack pay = stack(entry.payItem());
            graphics.renderItem(receive, left + 12, y + 3);
            graphics.renderItemDecorations(font, receive, left + 12, y + 3, amountText(entry.receiveAmount()));
            graphics.drawString(font, Component.translatable("gui.cacxvecompat.for"), left + 32, y + 7, 0xFFA0A0A0, false);
            graphics.renderItem(pay, left + 52, y + 3);
            graphics.renderItemDecorations(font, pay, left + 52, y + 3, amountText(entry.payAmount()));
            if (isOver(mouseX, mouseY, left + 12, y + 3))
                hoveredItem = receive;
            else if (isOver(mouseX, mouseY, left + 52, y + 3))
                hoveredItem = pay;
            int textWidth = PANEL_W - 76 - 76;
            drawClipped(graphics, village, left + 76, y + 2, textWidth, 0xFFFFFFFF);
            drawClipped(graphics, Component.translatable("gui.cacxvecompat.offers.terms", entry.receiveAmount(),
                    itemName(entry.receiveItem()), entry.payAmount(), itemName(entry.payItem())),
                    left + 76, y + 12, textWidth, 0xFFB0B0B0);
        }

        graphics.drawCenteredString(font, Component.literal((page + 1) + " / " + (maxPage() + 1)),
                left + PANEL_W / 2, top + PANEL_H - 20, 0xFFFFFFFF);
        super.render(graphics, mouseX, mouseY, partialTick);
        if (!hoveredItem.isEmpty())
            graphics.renderTooltip(font, hoveredItem, mouseX, mouseY);
        else if (hoveredRow != null)
            graphics.renderTooltip(font, font.split(hoveredRow, 220), mouseX, mouseY);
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
