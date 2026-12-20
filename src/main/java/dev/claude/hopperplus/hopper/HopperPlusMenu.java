package dev.claude.hopperplus.hopper;

import com.simibubi.create.content.logistics.filter.FilterItemStack;
import dev.claude.hopperplus.registry.CHPRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.jetbrains.annotations.Nullable;

import static dev.claude.hopperplus.hopper.HopperGuiLayout.*;

/**
 * Menu slots: 0..4 stock (real items), 5..9 filters (ghost / physical filter, never picked up directly), 10..45 player.
 * Amounts, locks, blocked mask and flags are {@link HopperGuiData} container data; changes come in as menu buttons.
 */
public class HopperPlusMenu extends AbstractContainerMenu {
    public static final int N = HopperPlusBlockEntity.SLOTS;
    public static final int STOCK0 = 0, FILTER0 = N, PLAYER0 = 2 * N;

    public final BlockPos pos;
    @Nullable public final HopperPlusBlockEntity be;      // server side only
    public final Container filters;
    public final ContainerData data;
    private final Level level;

    /** client */
    public HopperPlusMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        this(id, inv, buf.readBlockPos(), null, new ItemStackHandler(N), new SimpleContainer(N), new SimpleContainerData(HopperGuiData.COUNT));
    }

    /** server */
    public HopperPlusMenu(int id, Inventory inv, HopperPlusBlockEntity be) {
        this(id, inv, be.getBlockPos(), be, be.items, filterView(be), be.data);
    }

    private HopperPlusMenu(int id, Inventory inv, BlockPos pos, @Nullable HopperPlusBlockEntity be, IItemHandler stock,
                           Container filters, ContainerData data) {
        super(CHPRegistry.HOPPER_PLUS_MENU.get(), id);
        this.pos = pos;
        this.be = be;
        this.filters = filters;
        this.data = data;
        this.level = inv.player.level();
        for (int i = 0; i < N; i++) {
            final int slot = i;
            addSlot(new SlotItemHandler(stock, i, colX(i) + ITEM_DX, STOCK_Y) {
                @Override public boolean mayPlace(ItemStack s) { return canPlaceInStock(slot, s); }
            });
        }
        for (int i = 0; i < N; i++)
            addSlot(new Slot(filters, i, colX(i) + ITEM_DX, FILTER_Y) {
                @Override public boolean mayPickup(Player p) { return false; }
                @Override public boolean mayPlace(ItemStack s) { return false; }
                @Override public int getMaxStackSize() { return 1; }
            });
        for (int r = 0; r < 3; r++)
            for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c + r * 9 + 9, INV_X + 1 + c * 18, INV_Y + 1 + r * 18));
        for (int c = 0; c < 9; c++) addSlot(new Slot(inv, c, INV_X + 1 + c * 18, HOTBAR_Y + 1));
        addDataSlots(data);
    }

    /** server: live view of the block entity's filters so the menu syncs them to the client */
    static Container filterView(HopperPlusBlockEntity be) {
        return new SimpleContainer(N) {
            @Override public ItemStack getItem(int i) { return be.getFilter(i); }
            @Override public void setItem(int i, ItemStack s) {}
            @Override public ItemStack removeItem(int i, int n) { return ItemStack.EMPTY; }
            @Override public ItemStack removeItemNoUpdate(int i) { return ItemStack.EMPTY; }
        };
    }

    // ------------------------------------------------------------------ client-readable state
    public int inAmount(int i) { return data.get(HopperGuiData.IN + i); }
    public int outAmount(int i) { return data.get(HopperGuiData.OUT + i); }
    public boolean locked(int i) { return (data.get(HopperGuiData.LOCKS) & (1 << i)) != 0; }
    public boolean blocked(int i) { return (data.get(HopperGuiData.BLOCKED) & (1 << i)) != 0; }
    public boolean enabled() { return (data.get(HopperGuiData.FLAGS) & HopperGuiData.FLAG_ENABLED) != 0; }
    public ItemStack filter(int i) { return slots.get(FILTER0 + i).getItem(); }

    boolean canPlaceInStock(int slot, ItemStack s) {
        if (be != null) return be.accepts(slot, s);
        // client prediction (the server decides): lock + filter + same item
        if (locked(slot)) return false;
        ItemStack f = filter(slot);
        if (!f.isEmpty() && !FilterItemStack.of(f.copy()).test(level, s)) return false;
        ItemStack in = slots.get(STOCK0 + slot).getItem();
        return in.isEmpty() || ItemStack.isSameItemSameComponents(in, s);
    }

    // ------------------------------------------------------------------ buttons (see HopperGuiData)
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (be == null || player.isSpectator()) return false;
        if (id >= HopperGuiData.BTN_LOCK && id < HopperGuiData.BTN_LOCK + N) {
            int slot = id - HopperGuiData.BTN_LOCK;
            be.setLocked(slot, !be.isLocked(slot));
            return true;
        }
        int kind;
        int rest;
        if (id >= HopperGuiData.BTN_IN && id < HopperGuiData.BTN_IN + N * 100) { kind = HopperGuiData.KIND_IN; rest = id - HopperGuiData.BTN_IN; }
        else if (id >= HopperGuiData.BTN_OUT && id < HopperGuiData.BTN_OUT + N * 100) { kind = HopperGuiData.KIND_OUT; rest = id - HopperGuiData.BTN_OUT; }
        else return false;
        int slot = rest / 100, value = rest % 100;
        if (value < 1 || value > HopperPlusBlockEntity.MAX_AMOUNT) return false;
        if (kind == HopperGuiData.KIND_IN) be.setInAmount(slot, value); else be.setOutAmount(slot, value);
        return true;
    }

    // ------------------------------------------------------------------ ghost / physical filter slots
    @Override
    public void clicked(int id, int button, ClickType type, Player player) {
        if (id >= FILTER0 && id < FILTER0 + N) {
            if (be == null || player.isSpectator() || !player.mayBuild()) return;   // server decides, then syncs
            if (type != ClickType.PICKUP && type != ClickType.QUICK_MOVE) return;
            ItemStack carried = getCarried();
            ItemStack refund = be.applyFilterFromPlayer(id - FILTER0, carried, player);
            if (!refund.isEmpty()) {
                if (getCarried().isEmpty()) setCarried(refund);
                else player.getInventory().placeItemBackInInventory(refund);
            }
            return;
        }
        super.clicked(id, button, type, player);
    }

    @Override
    public boolean canDragTo(Slot slot) { return slot.index < FILTER0 || slot.index >= PLAYER0; }

    /** JEI drag (plain items only — filter items must be put in by hand so they are not duplicated) */
    public void setGhostFilter(int slot, ItemStack stack) {
        if (be == null || slot < 0 || slot >= N || HopperPlusBlockEntity.isPhysicalFilter(stack)) return;
        if (HopperPlusBlockEntity.isPhysicalFilter(be.getFilter(slot))) return;   // don't silently drop a physical filter
        be.setFilterRaw(slot, stack);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot s = slots.get(index);
        if (s == null || !s.hasItem()) return ItemStack.EMPTY;
        ItemStack st = s.getItem();
        if (index < FILTER0) {                                            // hopper → player
            ItemStack copy = st.copy();
            if (!moveItemStackTo(st, PLAYER0, slots.size(), true)) return ItemStack.EMPTY;
            if (st.isEmpty()) s.set(ItemStack.EMPTY); else s.setChanged();
            if (be != null) be.setChanged();                              // stack shrunk in place: mark for saving
            return copy;
        }
        if (index >= PLAYER0 && be != null) {                            // player → hopper, by the slot rules
            ItemStack rest = be.insert(st, st.getCount(), false);
            if (rest.getCount() != st.getCount()) s.set(rest);
        }
        return ItemStack.EMPTY;                                          // one move per click (no loop)
    }

    @Override public boolean stillValid(Player p) {
        return be == null || (!be.isRemoved() && p.distanceToSqr(pos.getCenter()) < 64);
    }
}
