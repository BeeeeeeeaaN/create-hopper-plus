package dev.claude.hopperplus.client;

import dev.claude.hopperplus.CreateHopperPlus;
import dev.claude.hopperplus.hopper.HopperGuiData;
import dev.claude.hopperplus.hopper.HopperPlusBlockEntity;
import dev.claude.hopperplus.hopper.HopperPlusMenu;
import dev.claude.hopperplus.network.SetFilterPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

import static dev.claude.hopperplus.hopper.HopperGuiLayout.*;

/**
 * Hopper Plus screen. Uses the design texture {@code textures/gui/hopper_plus.png} when the resource exists; until then
 * (or if it is missing) it draws a flat dark-metal fallback. All dynamic parts (numbers, amounts, bars, lock icons,
 * blocked marks, tooltips) are drawn by code at the {@link dev.claude.hopperplus.hopper.HopperGuiLayout} positions.
 *
 * <p>Amount box: wheel ±1, Ctrl+wheel ±8, click = type a number (the shown value starts selected, so typing replaces
 * it; Enter applies, Esc cancels), right click = 1 ↔ 64.
 * Lock button: click toggles. Filter slot: click with an item = set, empty hand = clear (a physical Create filter comes
 * back to the cursor), JEI drag = set (plain items). A filled filter slot shows one tooltip: ours with the item's own
 * lines inside it.
 */
public class HopperPlusScreen extends AbstractContainerScreen<HopperPlusMenu> {
    static final ResourceLocation TEX = CreateHopperPlus.id(TEXTURE);
    static final int BG = 0xFF1E2126, PANEL = 0xFF282C32, EDGE = 0xFF464C54, SLOT_BG = 0xFF16181C, SLOT_EDGE = 0xFF5A6068,
            BLUE = 0xFF6EAAE6, COPPER = 0xFFD08A4E, TEXT = 0xFFE1E6EB, DIM = 0xFF96A0A8, GREEN = 0xFF5AC86E,
            AMBER = 0xFFE6AA3C, RED = 0xFFE05A50;

    private EditBox edit;
    private int editSlot = -1, editKind = -1;
    private boolean hasTexture;

    public HopperPlusScreen(HopperPlusMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
        titleLabelX = TITLE_X; titleLabelY = TITLE_Y;
        inventoryLabelX = INV_LABEL_X; inventoryLabelY = INV_LABEL_Y;
    }

    @Override
    protected void init() {
        super.init();
        hasTexture = minecraft != null && minecraft.getResourceManager().getResource(TEX).isPresent();
        edit = new EditBox(font, 0, 0, BOX_W, BOX_H, Component.empty());
        edit.setMaxLength(9);                              // over 64 is clamped on apply (9 digits always fit an int)
        edit.setFilter(s -> s.chars().allMatch(Character::isDigit));
        edit.setBordered(false);
        edit.setVisible(false);
        addRenderableWidget(edit);
    }

    int cx(int i) { return leftPos + colX(i); }
    int boxY(int kind) { return topPos + (kind == HopperGuiData.KIND_IN ? IN_Y : OUT_Y); }
    int amount(int kind, int i) { return kind == HopperGuiData.KIND_IN ? menu.inAmount(i) : menu.outAmount(i); }

    // ------------------------------------------------------------------ drawing
    @Override
    protected void renderBg(GuiGraphics g, float pt, int mx, int my) {
        int x = leftPos, y = topPos;
        if (hasTexture) g.blit(TEX, x, y, 0, 0, imageWidth, imageHeight, TEX_SIZE, TEX_SIZE);
        else drawFallbackBackground(g, x, y);

        for (int i = 0; i < HopperPlusMenu.N; i++) {
            int c = cx(i);
            boolean locked = menu.locked(i);
            g.drawString(font, String.valueOf(i + 1), c + NUM_DX, y + NUM_Y, locked ? DIM : TEXT, false);
            drawLock(g, c + LOCK_DX, y + LOCK_Y, locked, inBox(mx, my, c + LOCK_DX, y + LOCK_Y, LOCK_W, LOCK_H));
            if (!hasTexture) {
                slotFrame(g, c + ITEM_DX - 1, y + FILTER_Y - 1, menu.filter(i).isEmpty() ? SLOT_EDGE : BLUE);
                slotFrame(g, c + ITEM_DX - 1, y + STOCK_Y - 1, SLOT_EDGE);
            } else if (!menu.filter(i).isEmpty()) {
                outline(g, c + ITEM_DX - 1, y + FILTER_Y - 1, 18, 18, BLUE);
            }
            for (int kind = 0; kind < 2; kind++) drawAmountBox(g, i, kind, mx, my);
            int n = menu.slots.get(HopperPlusMenu.STOCK0 + i).getItem().getCount();
            g.fill(c + BAR_DX, y + BAR_Y, c + BAR_DX + BAR_W, y + BAR_Y + BAR_H, SLOT_BG);
            g.fill(c + BAR_DX, y + BAR_Y, c + BAR_DX + BAR_W * Math.min(n, 64) / 64, y + BAR_Y + BAR_H,
                    menu.blocked(i) ? RED : n >= 64 ? AMBER : GREEN);
        }
        drawHelp(g, x + HELP_X, y + HELP_Y, inBox(mx, my, x + HELP_X, y + HELP_Y, HELP_W, HELP_H));
    }

    /** marks drawn over the slot items: locked slots are dimmed, blocked slots get a red frame */
    @Override
    protected void renderLabels(GuiGraphics g, int mx, int my) {
        g.drawString(font, title, titleLabelX, titleLabelY, TEXT, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, DIM, false);
        if (!menu.enabled()) {
            Component off = Component.translatable("gui.create_hopper_plus.redstone_locked");
            g.drawString(font, off, HELP_X - 4 - font.width(off), TITLE_Y, RED, false);
        }
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        for (int i = 0; i < HopperPlusMenu.N; i++) {
            int c = colX(i);
            if (menu.locked(i)) {
                g.fill(c + ITEM_DX, FILTER_Y, c + ITEM_DX + 16, FILTER_Y + 16, 0x90101214);
                g.fill(c + ITEM_DX, STOCK_Y, c + ITEM_DX + 16, STOCK_Y + 16, 0x90101214);
            }
            if (menu.blocked(i)) {
                if (hasTexture) g.blit(TEX, c + ITEM_DX - 1, STOCK_Y - 1, SPR_BLOCKED_U, SPR_BLOCKED_V, SPR_BLOCKED_W, SPR_BLOCKED_H, TEX_SIZE, TEX_SIZE);
                else outline(g, c + ITEM_DX - 1, STOCK_Y - 1, 18, 18, RED);
            }
        }
        g.pose().popPose();
    }

    private void drawFallbackBackground(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + imageWidth, y + imageHeight, BG);
        outline(g, x, y, imageWidth, imageHeight, EDGE);
        g.fill(x + 2, y + 2, x + imageWidth - 2, y + 17, PANEL);
        g.fill(x + 1, y + 17, x + imageWidth - 1, y + 18, COPPER);
        g.fill(x + 4, y + INV_LABEL_Y - 4, x + imageWidth - 4, y + INV_LABEL_Y - 3, EDGE);
        for (Slot s : menu.slots) if (s.index >= HopperPlusMenu.PLAYER0) slotFrame(g, x + s.x - 1, y + s.y - 1, SLOT_EDGE);
    }

    private void drawAmountBox(GuiGraphics g, int i, int kind, int mx, int my) {
        int bx = cx(i) + BOX_DX, by = boxY(kind);
        boolean hot = inBox(mx, my, bx, by, BOX_W, BOX_H);
        if (!hasTexture) g.fill(bx, by, bx + BOX_W, by + BOX_H, SLOT_BG);
        outline(g, bx, by, BOX_W, BOX_H, hot ? BLUE : hasTexture ? 0x00000000 : SLOT_EDGE);
        if (editSlot == i && editKind == kind) return;
        String tag = Component.translatable(kind == HopperGuiData.KIND_IN ? "gui.create_hopper_plus.in_short" : "gui.create_hopper_plus.out_short").getString();
        g.drawString(font, tag, bx + 2, by + 2, kind == HopperGuiData.KIND_IN ? BLUE : COPPER, false);
        String v = String.valueOf(amount(kind, i));
        g.drawString(font, v, bx + BOX_W - 2 - font.width(v), by + 2, menu.locked(i) && kind == HopperGuiData.KIND_IN ? DIM : TEXT, false);
    }

    private void drawLock(GuiGraphics g, int x, int y, boolean locked, boolean hot) {
        if (hasTexture) {
            g.blit(TEX, x, y, locked ? SPR_LOCK_CLOSED_U : SPR_LOCK_OPEN_U, locked ? SPR_LOCK_CLOSED_V : SPR_LOCK_OPEN_V,
                    LOCK_W, LOCK_H, TEX_SIZE, TEX_SIZE);
            if (hot) outline(g, x - 1, y - 1, LOCK_W + 2, LOCK_H + 2, BLUE);
            return;
        }
        int c = locked ? AMBER : (hot ? TEXT : DIM);
        // shackle
        g.fill(x + 3, y, x + 7, y + 1, c);
        g.fill(x + 2, y + 1, x + 3, y + 4, c);
        if (locked) g.fill(x + 7, y + 1, x + 8, y + 4, c); else g.fill(x + 7, y + 1, x + 8, y + 2, c);
        // body
        g.fill(x + 1, y + 4, x + 9, y + 10, c);
        g.fill(x + 4, y + 6, x + 6, y + 8, BG);
    }

    private void drawHelp(GuiGraphics g, int x, int y, boolean hot) {
        if (hasTexture) { g.blit(TEX, x, y, SPR_HELP_U, SPR_HELP_V, HELP_W, HELP_H, TEX_SIZE, TEX_SIZE); return; }
        outline(g, x, y, HELP_W, HELP_H, hot ? BLUE : SLOT_EDGE);
        g.drawString(font, "?", x + 3, y + 2, hot ? TEXT : DIM, false);
    }

    static void outline(GuiGraphics g, int x, int y, int w, int h, int c) {
        if ((c >>> 24) == 0) return;
        g.fill(x, y, x + w, y + 1, c); g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c); g.fill(x + w - 1, y, x + w, y + h, c);
    }
    static void slotFrame(GuiGraphics g, int x, int y, int edge) { g.fill(x, y, x + 18, y + 18, SLOT_BG); outline(g, x, y, 18, 18, edge); }
    static boolean inBox(double mx, double my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y && my < y + h; }

    // ------------------------------------------------------------------ tooltips
    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        List<Component> tip = tooltipAt(mx, my);
        if (tip.isEmpty()) { renderTooltip(g, mx, my); return; }       // ordinary slots: the item's own tooltip
        // one box only: on a filled filter slot the item's own lines are already inside tip (see tooltipAt)
        ItemStack f = filterUnder(mx, my);
        if (f.isEmpty()) g.renderComponentTooltip(font, tip, mx, my);
        else g.renderTooltip(font, tip, f.getTooltipImage(), f, mx, my);
    }

    /** whether the plain item tooltip of the slot under the cursor is drawn as its own box */
    public boolean showsSlotTooltipAt(int mx, int my) {
        if (!menu.getCarried().isEmpty() || !tooltipAt(mx, my).isEmpty()) return false;
        for (Slot s : menu.slots)
            if (s.isActive() && s.hasItem() && isHovering(s.x, s.y, 16, 16, mx, my)) return true;
        return false;
    }

    private ItemStack filterUnder(int mx, int my) {
        for (int i = 0; i < HopperPlusMenu.N; i++)
            if (inBox(mx, my, cx(i) + ITEM_DX - 1, topPos + FILTER_Y - 1, 18, 18)) return menu.filter(i);
        return ItemStack.EMPTY;
    }

    public List<Component> tooltipAt(int mx, int my) {
        List<Component> tip = new ArrayList<>();
        int y = topPos;
        if (inBox(mx, my, leftPos + HELP_X, y + HELP_Y, HELP_W, HELP_H)) {
            tip.add(Component.translatable("gui.create_hopper_plus.help.title").withStyle(ChatFormatting.GOLD));
            for (int k = 1; k <= 6; k++) tip.add(Component.translatable("gui.create_hopper_plus.help." + k).withStyle(ChatFormatting.GRAY));
            return tip;
        }
        for (int i = 0; i < HopperPlusMenu.N; i++) {
            int c = cx(i);
            if (inBox(mx, my, c + LOCK_DX, y + LOCK_Y, LOCK_W, LOCK_H)) {
                tip.add(Component.translatable(menu.locked(i) ? "gui.create_hopper_plus.locked" : "gui.create_hopper_plus.unlocked"));
                tip.add(Component.translatable("gui.create_hopper_plus.lock_hint").withStyle(ChatFormatting.GRAY));
            } else if (inBox(mx, my, c + ITEM_DX - 1, y + FILTER_Y - 1, 18, 18)) {
                ItemStack f = menu.filter(i);
                if (f.isEmpty()) tip.add(Component.translatable("gui.create_hopper_plus.filter_empty").withColor(BLUE));
                else {
                    tip.add(Component.translatable("gui.create_hopper_plus.filter_set", f.getHoverName()).withColor(BLUE));
                    // the item's own lines (a Create filter's list, mod name, ...) without its name line, which is above
                    List<Component> own = getTooltipFromContainerItem(f);
                    if (own.size() > 1) tip.addAll(own.subList(1, own.size()));
                    if (HopperPlusBlockEntity.isPhysicalFilter(f))
                        tip.add(Component.translatable("gui.create_hopper_plus.filter_physical").withStyle(ChatFormatting.GRAY));
                }
                tip.add(Component.translatable("gui.create_hopper_plus.filter_hint").withStyle(ChatFormatting.GRAY));
            } else if (inBox(mx, my, c + BOX_DX, y + IN_Y, BOX_W, BOX_H)) {
                tip.add(Component.translatable("gui.create_hopper_plus.amount_in", menu.inAmount(i)));
                tip.add(Component.translatable("gui.create_hopper_plus.amount_hint").withStyle(ChatFormatting.GRAY));
            } else if (inBox(mx, my, c + BOX_DX, y + OUT_Y, BOX_W, BOX_H)) {
                tip.add(Component.translatable("gui.create_hopper_plus.amount_out", menu.outAmount(i)));
                tip.add(Component.translatable("gui.create_hopper_plus.amount_hint").withStyle(ChatFormatting.GRAY));
            } else if (inBox(mx, my, c + BAR_DX, y + BAR_Y - 2, BAR_W, BAR_H + 4)) {
                tip.add(Component.translatable("gui.create_hopper_plus.fill", menu.slots.get(HopperPlusMenu.STOCK0 + i).getItem().getCount()));
            } else continue;
            if (menu.blocked(i)) tip.add(Component.translatable("gui.create_hopper_plus.blocked").withColor(RED));
            return tip;
        }
        return tip;
    }

    // ------------------------------------------------------------------ input
    int boxAt(double mx, double my) {
        for (int i = 0; i < HopperPlusMenu.N; i++)
            for (int kind = 0; kind < 2; kind++)
                if (inBox(mx, my, cx(i) + BOX_DX, boxY(kind), BOX_W, BOX_H)) return kind * 10 + i;
        return -1;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int b = boxAt(mx, my);
        if (b >= 0 && sy != 0) {
            int kind = b / 10, i = b % 10, step = Screen.hasControlDown() ? 8 : 1;
            sendAmount(kind, i, amount(kind, i) + (sy > 0 ? step : -step));
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        int b = boxAt(mx, my);
        if (b >= 0) {
            int kind = b / 10, i = b % 10;
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) sendAmount(kind, i, amount(kind, i) == 64 ? 1 : 64);
            else startEdit(kind, i);
            return true;
        }
        for (int i = 0; i < HopperPlusMenu.N; i++)
            if (inBox(mx, my, cx(i) + LOCK_DX, topPos + LOCK_Y, LOCK_W, LOCK_H)) {
                pressButton(HopperGuiData.lockButton(i));
                return true;
            }
        if (editSlot >= 0 && !edit.isMouseOver(mx, my)) finishEdit(true);
        return super.mouseClicked(mx, my, button);
    }

    void startEdit(int kind, int i) {
        if (editSlot >= 0) finishEdit(true);
        editSlot = i; editKind = kind;
        edit.setX(cx(i) + BOX_DX + 2);
        edit.setY(boxY(kind) + 2);
        edit.setValue(String.valueOf(amount(kind, i)));
        edit.setHighlightPos(0);                             // whole value selected: the first digit typed replaces it
        edit.setVisible(true);
        setFocused(edit);
        edit.setFocused(true);
    }

    void finishEdit(boolean apply) {
        if (editSlot < 0) return;
        if (apply && !edit.getValue().isEmpty()) sendAmount(editKind, editSlot, Integer.parseInt(edit.getValue()));
        editSlot = -1; editKind = -1;
        edit.setVisible(false);
        edit.setFocused(false);
    }

    @Override
    public boolean keyPressed(int key, int sc, int mods) {
        if (editSlot >= 0) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) { finishEdit(true); return true; }
            if (key == GLFW.GLFW_KEY_ESCAPE) { finishEdit(false); return true; }
            edit.keyPressed(key, sc, mods);
            return true;                                     // typing must not close the screen (E key)
        }
        return super.keyPressed(key, sc, mods);
    }

    @Override
    public void removed() {
        finishEdit(true);
        super.removed();
    }

    void sendAmount(int kind, int slot, int v) {
        int value = HopperPlusBlockEntity.clampAmount(v);
        // show it at once so fast wheel steps build on each other; the server value follows through container data
        menu.data.set((kind == HopperGuiData.KIND_IN ? HopperGuiData.IN : HopperGuiData.OUT) + slot, value);
        pressButton(HopperGuiData.amountButton(kind, slot, value));
    }

    void pressButton(int id) {
        if (minecraft != null && minecraft.gameMode != null) minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
    }

    // ------------------------------------------------------------------ JEI
    public Rect2i filterRect(int i) { return new Rect2i(cx(i) + ITEM_DX - 1, topPos + FILTER_Y - 1, 18, 18); }

    public void setFilterFromJei(int slot, ItemStack s) {
        PacketDistributor.sendToServer(new SetFilterPayload(menu.containerId, slot, s.copyWithCount(1)));
    }
}
