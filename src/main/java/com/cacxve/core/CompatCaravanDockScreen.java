package com.cacxve.core;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Compat dock screen with two tabs. "Villages" is the village route flow (Find Trades, bulk multipliers);
 * "Players" posts this dock's own market offer from the Export/Import sample slots and opens the player
 * market list. The slots (samples, caravan, chest stock, inventory) are shared by both tabs. The title bar
 * shows the dock's name, which its owner can rename.
 */
public class CompatCaravanDockScreen extends AbstractContainerScreen<CompatCaravanDockMenu>
{
    public enum Tab
    {
        VILLAGES,
        PLAYERS
    }

    private static final int[] MULTIPLIERS = {1, 2, 3, 5, 10};
    private static final int MAX_AMOUNT_DIGITS = 4;
    private static final int NAME_X = 136;
    private static final int NAME_WIDTH = 88;
    private static final int STATUS_X = 140;
    private static final int STATUS_WIDTH = 130;
    private static Tab activeTab = Tab.VILLAGES;

    private final List<Button> multiplierButtons = new ArrayList<>();
    private Button stopButton;
    private Button postButton;
    private Button withdrawButton;
    private Button renameButton;
    private EditBox giveAmount;
    private EditBox wantAmount;
    private EditBox maxTrades;
    private EditBox nameBox;
    private String draftGive = "";
    private String draftWant = "";
    private String draftMax = "";
    private String draftName = "";
    private boolean renaming;
    private boolean amountsEdited;
    private Component postTooltip;

    public CompatCaravanDockScreen(CompatCaravanDockMenu menu, Inventory inventory, Component title)
    {
        super(menu, inventory, title);
        imageWidth = 280;
        imageHeight = 232;
    }

    public static Tab activeTab()
    {
        return activeTab;
    }

    public void showTab(Tab tab)
    {
        if (tab == activeTab)
            return;
        activeTab = tab;
        rebuildWidgets();
    }

    /** Starts renaming, or saves the typed name when already renaming. */
    public void toggleRename()
    {
        if (renaming && nameBox != null)
            RouteNetwork.renameDock(menu.dockPos(), nameBox.getValue());
        else
            draftName = status().dockName();
        renaming = !renaming;
        rebuildWidgets();
    }

    public EditBox nameBox()
    {
        return nameBox;
    }

    private void cancelRename()
    {
        renaming = false;
        rebuildWidgets();
    }

    /** Also runs when returning from the market screen, so typed values must survive it. */
    @Override
    protected void rebuildWidgets()
    {
        if (giveAmount != null)
        {
            draftGive = giveAmount.getValue();
            draftWant = wantAmount.getValue();
            draftMax = maxTrades.getValue();
        }
        if (nameBox != null)
            draftName = nameBox.getValue();
        super.rebuildWidgets();
    }

    private static Component tabLabel(String key, Tab tab)
    {
        Component label = Component.translatable(key);
        return tab == activeTab
                ? label.copy().withStyle(ChatFormatting.YELLOW, ChatFormatting.UNDERLINE)
                : label.copy().withStyle(ChatFormatting.GRAY);
    }

    /** Appends "3/10 trades" (or "3 trades" without a limit) to a status line. */
    public static Component withProgress(Component line, int maxTrades, int tradesDone)
    {
        Component progress = maxTrades > 0
                ? Component.translatable("gui.cacxvecompat.progress_limited", tradesDone, maxTrades)
                : tradesDone > 0 ? Component.translatable("gui.cacxvecompat.progress_unlimited", tradesDone) : null;
        return progress == null ? line : line.copy().append(" \u00b7 ").append(progress);
    }

    @Override
    protected void init()
    {
        super.init();
        multiplierButtons.clear();
        giveAmount = null;
        wantAmount = null;
        maxTrades = null;
        nameBox = null;
        postButton = null;
        postTooltip = null;
        withdrawButton = null;
        topPos = Math.max(4, Math.min(topPos - 24, height - imageHeight - 4));
        RouteNetwork.setSelectedMultiplier(menu.multiplier());

        addRenderableWidget(Button.builder(tabLabel("gui.cacxvecompat.tab.villages", Tab.VILLAGES),
                button -> showTab(Tab.VILLAGES)).bounds(leftPos + 6, topPos + 3, 60, 14).build());
        addRenderableWidget(Button.builder(tabLabel("gui.cacxvecompat.tab.players", Tab.PLAYERS),
                button -> showTab(Tab.PLAYERS)).bounds(leftPos + 68, topPos + 3, 60, 14).build());

        renameButton = addRenderableWidget(Button.builder(Component.translatable(renaming
                        ? "gui.cacxvecompat.save_name" : "gui.cacxvecompat.rename"), button -> toggleRename())
                .bounds(leftPos + 228, topPos + 2, 44, 13)
                .tooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.rename.tooltip"))).build());
        if (renaming)
        {
            nameBox = addRenderableWidget(new EditBox(font, leftPos + NAME_X, topPos + 2, NAME_WIDTH, 13,
                    Component.translatable("gui.cacxvecompat.dock_name")));
            nameBox.setMaxLength(DockNames.MAX_LENGTH);
            nameBox.setValue(draftName);
            setFocused(nameBox);
        }

        stopButton = addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.stop"),
                button -> RouteNetwork.stopRoute(menu.dockPos())).bounds(leftPos + 226, topPos + 16, 44, 20)
                .tooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.stop.tooltip"))).build());

        if (activeTab == Tab.VILLAGES)
            initVillagesTab();
        else
            initPlayersTab();
        updateWidgetStates();
    }

    private void initVillagesTab()
    {
        addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.find_trades"),
                        button -> RouteNetwork.requestVillageOffers(menu.dockPos()))
                .bounds(leftPos + 140, topPos + 16, 84, 20)
                .tooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.find_trades.tooltip"))).build());
        for (int index = 0; index < MULTIPLIERS.length; index++)
        {
            int multiplier = MULTIPLIERS[index];
            Button button = Button.builder(Component.literal(multiplier + "x"), clicked -> {
                RouteNetwork.selectMultiplier(menu.dockPos(), multiplier);
                updateWidgetStates();
            }).bounds(leftPos + 250, topPos + 96 + index * 22, 22, 20).build();
            multiplierButtons.add(addRenderableWidget(button));
        }
    }

    private void initPlayersTab()
    {
        addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.browse_offers"),
                button -> MarketNetwork.requestMarket(menu.dockPos())).bounds(leftPos + 140, topPos + 16, 84, 20)
                .tooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.browse_offers.tooltip"))).build());
        giveAmount = numberBox(leftPos + 101, topPos + 21, 34, draftGive, "gui.cacxvecompat.amount_give",
                "gui.cacxvecompat.amount_hint");
        wantAmount = numberBox(leftPos + 101, topPos + 45, 34, draftWant, "gui.cacxvecompat.amount_want",
                "gui.cacxvecompat.amount_hint");
        maxTrades = numberBox(leftPos + 246, topPos + 113, 28, draftMax, "gui.cacxvecompat.max_trades",
                "gui.cacxvecompat.no_limit_hint");
        maxTrades.setTooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.max_trades.seller_tooltip")));
        postButton = addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.post_offer"),
                button -> postOffer()).bounds(leftPos + 140, topPos + 40, 64, 20).build());
        withdrawButton = addRenderableWidget(Button.builder(Component.translatable("gui.cacxvecompat.withdraw_offer"),
                button -> MarketNetwork.withdrawOffer(menu.dockPos())).bounds(leftPos + 206, topPos + 40, 64, 20)
                .tooltip(Tooltip.create(Component.translatable("gui.cacxvecompat.withdraw_offer.tooltip"))).build());
    }

    private EditBox numberBox(int x, int y, int width, String value, String narrationKey, String hintKey)
    {
        EditBox box = new EditBox(font, x, y, width, 14, Component.translatable(narrationKey));
        box.setMaxLength(MAX_AMOUNT_DIGITS);
        box.setFilter(text -> text.chars().allMatch(Character::isDigit));
        box.setValue(value);
        box.setHint(Component.translatable(hintKey));
        box.setResponder(text -> amountsEdited = true);
        return addRenderableWidget(box);
    }

    private void postOffer()
    {
        int give = parseAmount(giveAmount);
        int want = parseAmount(wantAmount);
        if (give > 0 && want > 0)
        {
            MarketNetwork.postOffer(menu.dockPos(), give, want, parseAmount(maxTrades));
            amountsEdited = false;
        }
    }

    public static int parseAmount(EditBox box)
    {
        if (box == null || box.getValue().isEmpty())
            return 0;
        try
        {
            return Integer.parseInt(box.getValue());
        }
        catch (NumberFormatException ignored)
        {
            return 0;
        }
    }

    private RouteNetwork.DockStatus status()
    {
        RouteNetwork.DockStatus status = RouteNetwork.latestStatus();
        return status.dock().equals(menu.dockPos()) ? status : RouteNetwork.DockStatus.NONE;
    }

    private boolean editingNumbers()
    {
        return giveAmount != null && (giveAmount.isFocused() || wantAmount.isFocused() || maxTrades.isFocused());
    }

    private void updateWidgetStates()
    {
        RouteNetwork.DockStatus status = status();
        for (int index = 0; index < Math.min(MULTIPLIERS.length, multiplierButtons.size()); index++)
            multiplierButtons.get(index).active = RouteNetwork.selectedMultiplier() != MULTIPLIERS[index];
        if (stopButton != null)
            stopButton.active = status.routeKind() != RouteNetwork.DockStatus.NO_ROUTE;
        if (renameButton != null)
            renameButton.visible = status.canRename();
        if (postButton == null)
            return;

        if (status.listed() && !amountsEdited && !editingNumbers())
        {
            giveAmount.setValue(Integer.toString(status.listingGive()));
            wantAmount.setValue(Integer.toString(status.listingWant()));
            maxTrades.setValue(status.listingMax() > 0 ? Integer.toString(status.listingMax()) : "");
            amountsEdited = false;
        }
        withdrawButton.active = status.listed();
        postButton.setMessage(Component.translatable(status.listed() ? "gui.cacxvecompat.update_offer" : "gui.cacxvecompat.post_offer"));

        Component blocker = null;
        if (status.routeKind() != RouteNetwork.DockStatus.NO_ROUTE)
            blocker = Component.translatable("gui.cacxvecompat.post_blocked.route");
        else if (menu.slots.get(0).getItem().isEmpty() || menu.slots.get(1).getItem().isEmpty())
            blocker = Component.translatable("gui.cacxvecompat.post_blocked.samples");
        else if (parseAmount(giveAmount) <= 0 || parseAmount(wantAmount) <= 0)
            blocker = Component.translatable("gui.cacxvecompat.post_blocked.amounts");
        postButton.active = blocker == null;
        Component tooltip = blocker != null ? blocker : Component.translatable("gui.cacxvecompat.post_offer.tooltip");
        if (!tooltip.equals(postTooltip))
        {
            postTooltip = tooltip;
            postButton.setTooltip(Tooltip.create(tooltip));
        }
    }

    @Override
    protected void containerTick()
    {
        super.containerTick();
        for (EditBox box : new EditBox[]{giveAmount, wantAmount, maxTrades, nameBox})
            if (box != null)
                box.tick();
        updateWidgetStates();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers)
    {
        if (nameBox != null && nameBox.isFocused())
        {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
            {
                toggleRename();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE)
            {
                cancelRename();
                return true;
            }
            return nameBox.keyPressed(keyCode, scanCode, modifiers) || nameBox.canConsumeInput();
        }
        EditBox focused = null;
        for (EditBox box : new EditBox[]{giveAmount, wantAmount, maxTrades})
            if (box != null && box.isFocused())
                focused = box;
        if (focused != null && keyCode != GLFW.GLFW_KEY_ESCAPE)
            return focused.keyPressed(keyCode, scanCode, modifiers) || focused.canConsumeInput();
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button)
    {
        for (EditBox box : new EditBox[]{giveAmount, wantAmount, maxTrades, nameBox})
            if (box != null && !box.isMouseOver(mouseX, mouseY))
                box.setFocused(false);
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick)
    {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
        int x = mouseX - leftPos;
        int y = mouseY - topPos;
        String name = dockName();
        if (!renaming && x >= NAME_X && x < NAME_X + NAME_WIDTH && y >= 2 && y < 15 && font.width(name) > NAME_WIDTH)
            graphics.renderTooltip(font, Component.literal(name), mouseX, mouseY);
        int lines = activeTab == Tab.PLAYERS ? 2 : 3;
        int top = activeTab == Tab.PLAYERS ? 64 : 53;
        Component line = statusLine(status());
        if (x >= STATUS_X && x < STATUS_X + STATUS_WIDTH && y >= top && y < top + lines * 11
                && font.split(line, STATUS_WIDTH).size() > lines)
            graphics.renderTooltip(font, font.split(line, 200), mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY)
    {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xC0101010);
        graphics.renderOutline(leftPos, topPos, imageWidth, imageHeight, 0xFFD0A030);
        graphics.fill(leftPos + 1, topPos + 18, leftPos + 134, topPos + 19, 0xFF6D5227);
        for (net.minecraft.world.inventory.Slot slot : menu.slots)
        {
            int x = leftPos + slot.x - 1;
            int y = topPos + slot.y - 1;
            graphics.fill(x, y, x + 18, y + 18, 0xFF17120C);
            graphics.renderOutline(x, y, 18, 18, 0xFF6D5227);
        }
    }

    private String dockName()
    {
        String name = status().dockName();
        return name.isEmpty() ? Component.translatable("gui.cacxvecompat.dock_title").getString() : name;
    }

    private Component statusLine(RouteNetwork.DockStatus status)
    {
        if (activeTab == Tab.VILLAGES)
            return withProgress(Component.empty().append(status.route()).append(" | ").append(status.status()),
                    status.dealMax(), status.dealDone());
        if (status.listed())
            return withProgress(Component.translatable("gui.cacxvecompat.your_offer", status.listingStatus()),
                    status.listingMax(), status.listingDone());
        if (status.routeKind() == RouteNetwork.DockStatus.PLAYER_ROUTE)
            return withProgress(Component.empty().append(status.route()).append(": ").append(status.status()),
                    status.dealMax(), status.dealDone());
        return Component.translatable("gui.cacxvecompat.market.hint");
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY)
    {
        RouteNetwork.DockStatus status = status();
        boolean players = activeTab == Tab.PLAYERS;
        if (!renaming)
        {
            String name = font.plainSubstrByWidth(dockName(), NAME_WIDTH);
            graphics.drawString(font, name, NAME_X + (NAME_WIDTH - font.width(name)) / 2, 5, 0xFFFFB000);
        }
        graphics.drawString(font, Component.translatable(players ? "gui.cacxvecompat.you_give" : "gui.cacxvecompat.export"), 12, 25, 0xFFE8D99A, false);
        graphics.drawString(font, Component.translatable(players ? "gui.cacxvecompat.you_want" : "gui.cacxvecompat.import"), 12, 49, 0xFFE8D99A, false);
        graphics.drawString(font, Component.translatable("gui.cacxvecompat.caravan"), 12, 73, 0xFFE8D99A, false);
        graphics.drawString(font, Component.translatable("gui.cacxvecompat.stock"), 12, 109, 0xFFE8D99A, false);
        graphics.drawString(font, Component.translatable("gui.cacxvecompat.inventory"), 12, 171, 0xFFE8D99A, false);
        if (!players)
        {
            graphics.drawString(font, Component.literal("x" + menu.exportAmount()), 103, 25, 0xFFFFFFFF, false);
            graphics.drawString(font, Component.literal("x" + menu.importAmount()), 103, 49, 0xFFFFFFFF, false);
            graphics.drawString(font, Component.translatable("gui.cacxvecompat.route_status"), STATUS_X, 41, 0xFFFFD05A, false);
            drawWrapped(graphics, statusLine(status), STATUS_X, 53, 3);
            return;
        }
        drawCentered(graphics, Component.translatable("gui.cacxvecompat.max_trades_line1"), 261, 92);
        drawCentered(graphics, Component.translatable("gui.cacxvecompat.max_trades_line2"), 261, 102);
        drawWrapped(graphics, statusLine(status), STATUS_X, 64, 2);
    }

    private void drawCentered(GuiGraphics graphics, Component text, int centerX, int y)
    {
        graphics.drawString(font, text, centerX - font.width(text) / 2, y, 0xFFE8D99A, false);
    }

    private void drawWrapped(GuiGraphics graphics, Component text, int x, int y, int maxLines)
    {
        List<FormattedCharSequence> lines = font.split(text, STATUS_WIDTH);
        for (int index = 0; index < Math.min(maxLines, lines.size()); index++)
            graphics.drawString(font, lines.get(index), x, y + index * 11, 0xFFFFFFFF, false);
    }
}
