package dev.claude.hopperplus.hopper;

import com.simibubi.create.content.equipment.clipboard.ClipboardCloneable;
import com.simibubi.create.content.logistics.filter.FilterItem;
import com.simibubi.create.content.logistics.filter.FilterItemStack;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import dev.claude.hopperplus.registry.CHPRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Containers;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.BlockCapabilityCache;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Hopper Plus: 5 slots, each with its own filter (plain item, Create list/attribute filter, Create: Filter Plus filter),
 * its own pull (input) and push (output) amount 1..64 and a lock. Every 8 ticks it pushes one slot (up to that slot's
 * push amount) into the block in front — a slot the front can't take is skipped and the next slot is tried — and pulls
 * one kind of item from the container above (or the ground) up to the receiving slot's pull amount.
 * Max 64 items / 8 ticks per direction = 160 items/s.
 *
 * <p>Load: the 8-tick wait also applies when nothing could be done (no every-tick retry), neighbour capabilities are
 * cached ({@link BlockCapabilityCache}), a large source above is scanned at most {@link #PULL_SCAN_BUDGET} slots per
 * attempt, ground items are not searched under a full block, and the side lamps are a synced mask, not block state.
 *
 * <p>Filters: plain items are ghosts (free). Create filter items (list/attribute/Filter Plus — anything that
 * {@code instanceof FilterItem}) are held physically like Create 6 filter slots: setting one takes one from the player,
 * replacing/clearing gives it back, breaking the block drops it. This keeps filters from being duplicated.
 */
public class HopperPlusBlockEntity extends SmartBlockEntity implements MenuProvider, ClipboardCloneable {
    public static final int SLOTS = 5, CAPACITY = 64, MAX_AMOUNT = 64, COOLDOWN = 8;
    /** most slots of the source above looked at in one pull attempt (only matters for very large inventories) */
    public static final int PULL_SCAN_BUDGET = 128;
    /** fewest ticks between two lamp syncs */
    public static final int LAMP_SYNC_INTERVAL = 4;

    /** raw storage: no rules here (rules live in {@link #accepts}, {@link #insert} and {@link #external}) */
    public final ItemStackHandler items = new ItemStackHandler(SLOTS) {
        @Override public int getSlotLimit(int slot) { return CAPACITY; }
        @Override protected void onContentsChanged(int slot) { onInventoryChanged(); }
    };
    private final ItemStack[] filters = new ItemStack[SLOTS];
    private final FilterItemStack[] filterTests = new FilterItemStack[SLOTS];
    private final int[] inAmounts = new int[SLOTS];
    private final int[] outAmounts = new int[SLOTS];
    private int lockMask;

    // runtime
    private int cooldown;
    private boolean lastWorked;
    private int nextSlot;
    private int pullCursor;
    private int blockedMask;
    private int lampMask;            // last mask sent to clients (client: last mask received)
    private boolean lampDirty;
    private long lastLampSync = Long.MIN_VALUE / 2;
    private Direction cachedFacing;
    private BlockCapabilityCache<IItemHandler, Direction> frontCache, aboveCache;
    /** dev counter for tests: how many push/pull attempts ran */
    public int debugAttempts;

    public HopperPlusBlockEntity(BlockPos pos, BlockState state) {
        this(CHPRegistry.HOPPER_PLUS_BE.get(), pos, state);
    }

    public HopperPlusBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        for (int i = 0; i < SLOTS; i++) {
            filters[i] = ItemStack.EMPTY;
            filterTests[i] = FilterItemStack.empty();
            inAmounts[i] = 1;
            outAmounts[i] = 1;
        }
    }

    @Override public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

    // =================================================================== settings
    public ItemStack getFilter(int slot) { return filters[slot]; }
    public int getInAmount(int slot) { return inAmounts[slot]; }
    public int getOutAmount(int slot) { return outAmounts[slot]; }
    public boolean isLocked(int slot) { return (lockMask & (1 << slot)) != 0; }
    public int getLockMask() { return lockMask; }
    public int getBlockedMask() { return blockedMask; }
    public int getLampMask() { return lampMask; }
    public boolean isEnabled() { return getBlockState().getValue(HopperPlusBlock.ENABLED); }

    public static boolean isPhysicalFilter(ItemStack s) { return s.getItem() instanceof FilterItem; }

    /**
     * Stores a filter without any item bookkeeping (count is forced to 1). Callers that deal with players use
     * {@link #applyFilterFromPlayer}. Returns the previous filter.
     */
    public ItemStack setFilterRaw(int slot, ItemStack stack) {
        ItemStack old = filters[slot];
        filters[slot] = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
        filterTests[slot] = FilterItemStack.of(filters[slot].copy());
        settingsChanged();
        return old;
    }

    public void setInAmount(int slot, int v) { inAmounts[slot] = clampAmount(v); settingsChanged(); }
    public void setOutAmount(int slot, int v) { outAmounts[slot] = clampAmount(v); settingsChanged(); }
    public void setLocked(int slot, boolean locked) {
        lockMask = locked ? lockMask | (1 << slot) : lockMask & ~(1 << slot);
        settingsChanged();
    }

    public static int clampAmount(int v) { return Math.max(1, Math.min(MAX_AMOUNT, v)); }

    private void settingsChanged() {
        setChanged();
        wake();
    }

    /**
     * A player puts {@code offered} into the filter of a slot (empty = clear). Plain items become a ghost copy.
     * A Create filter item is moved: one is taken from {@code offered} (unless creative) and a physical filter that was
     * there goes back to the player. Returns the stack to give back to the player (old physical filter) or EMPTY.
     */
    public ItemStack applyFilterFromPlayer(int slot, ItemStack offered, Player player) {
        boolean creative = player.getAbilities().instabuild;
        ItemStack newFilter = offered.isEmpty() ? ItemStack.EMPTY : offered.copyWithCount(1);
        ItemStack old = setFilterRaw(slot, newFilter);
        if (isPhysicalFilter(newFilter) && !creative) offered.shrink(1);
        return isPhysicalFilter(old) ? old : ItemStack.EMPTY;
    }

    // =================================================================== rules
    public boolean filterAllows(int slot, ItemStack stack) {
        return filters[slot].isEmpty() || filterTests[slot].test(level, stack);
    }

    /** can (some of) this stack go into this slot? */
    public boolean accepts(int slot, ItemStack stack) {
        if (stack.isEmpty() || isLocked(slot) || !filterAllows(slot, stack)) return false;
        ItemStack in = items.getStackInSlot(slot);
        if (in.isEmpty()) return true;
        return in.getCount() < Math.min(CAPACITY, in.getMaxStackSize()) && ItemStack.isSameItemSameComponents(in, stack);
    }

    /** first slot that would receive this stack: slots with a filter first, then slots without one; -1 = none */
    public int targetSlotFor(ItemStack stack) {
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < SLOTS; i++)
                if ((pass == 0) == !filters[i].isEmpty() && accepts(i, stack)) return i;
        return -1;
    }

    /** puts at most {@code max} of the stack in (filtered slots first, then free ones). Returns what is left. */
    public ItemStack insert(ItemStack stack, int max, boolean simulate) {
        if (stack.isEmpty()) return stack;
        ItemStack rest = stack.copy();
        int budget = Math.min(max, rest.getCount());
        for (int pass = 0; pass < 2 && budget > 0; pass++) {
            for (int i = 0; i < SLOTS && budget > 0; i++) {
                if ((pass == 0) == filters[i].isEmpty() || !accepts(i, rest)) continue;
                ItemStack part = rest.copyWithCount(Math.min(budget, rest.getCount()));
                ItemStack left = items.insertItem(i, part, simulate);
                int moved = part.getCount() - left.getCount();
                budget -= moved;
                rest.shrink(moved);
            }
        }
        return rest;
    }

    private boolean anyOccupied() {
        for (int i = 0; i < SLOTS; i++) if (!items.getStackInSlot(i).isEmpty()) return true;
        return false;
    }

    /** cheap check before scanning sources: is there any unlocked slot with room? */
    private boolean anyInputRoom() {
        for (int i = 0; i < SLOTS; i++) {
            if (isLocked(i)) continue;
            ItemStack in = items.getStackInSlot(i);
            if (in.isEmpty() || in.getCount() < Math.min(CAPACITY, in.getMaxStackSize())) return true;
        }
        return false;
    }

    // =================================================================== tick
    public static void serverTick(Level level, BlockPos pos, BlockState state, HopperPlusBlockEntity be) {
        be.flushLamps(level);
        if (--be.cooldown > 0) return;
        be.cooldown = COOLDOWN;          // the wait applies whether or not anything moved (no every-tick retry)
        if (!state.getValue(HopperPlusBlock.ENABLED)) { be.lastWorked = false; return; }
        be.debugAttempts++;
        IItemHandler front = be.front();
        IItemHandler above = be.above();
        boolean pushed = front != null ? be.pushInto(front) : be.clearBlocked();
        boolean pulled = above != null ? be.pullFrom(above) : be.pullGround();
        be.lastWorked = pushed || pulled;
    }

    /**
     * Something worth retrying happened (neighbour placed/removed, redstone unlock, settings). Only shortens the wait
     * when the last cycle was idle, so it can never raise throughput above 64 items / 8 ticks.
     */
    public void wake() {
        if (!lastWorked && cooldown > 1) cooldown = 1;
    }

    public void onFacingChanged() {
        frontCache = null;
        blockedMask = 0;
        wake();
    }

    @Nullable private IItemHandler front() {
        if (!(level instanceof ServerLevel sl)) return null;
        Direction out = getBlockState().getValue(HopperPlusBlock.FACING);
        if (!sl.isLoaded(worldPosition.relative(out))) return null;      // never load a chunk from a hopper tick
        if (frontCache == null || cachedFacing != out) {
            cachedFacing = out;
            frontCache = BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK, sl, worldPosition.relative(out),
                    out.getOpposite(), () -> !isRemoved(), this::wake);
        }
        return frontCache.getCapability();
    }

    @Nullable private IItemHandler above() {
        if (!(level instanceof ServerLevel sl) || !sl.isLoaded(worldPosition.above())) return null;
        if (aboveCache == null)
            aboveCache = BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK, sl, worldPosition.above(),
                    Direction.DOWN, () -> !isRemoved(), this::wake);
        return aboveCache.getCapability();
    }

    private boolean clearBlocked() { blockedMask = 0; return false; }

    // =================================================================== push
    /**
     * Pushes one slot into {@code target}, starting after the slot that went last. A slot whose item the target can't
     * take is skipped (marked in the blocked mask) and the next one is tried. Returns true if anything moved.
     * Items are never lost: whatever the target refuses on the real insert goes back into the same slot.
     */
    public boolean pushInto(IItemHandler target) {
        if (!anyOccupied()) { blockedMask = 0; return false; }
        int blocked = 0;
        ItemStack[] refused = new ItemStack[SLOTS];
        int refusedCount = 0;
        for (int k = 0; k < SLOTS; k++) {
            int i = (nextSlot + k) % SLOTS;
            ItemStack in = items.getStackInSlot(i);
            if (in.isEmpty()) continue;
            if (sameAsAny(refused, refusedCount, in)) { blocked |= 1 << i; continue; }   // same item already refused
            int want = Math.min(outAmounts[i], in.getCount());
            ItemStack left = insertInto(target, in.copyWithCount(want), true);
            int can = want - left.getCount();
            if (can <= 0) { blocked |= 1 << i; refused[refusedCount++] = in; continue; }
            ItemStack real = items.extractItem(i, can, false);
            ItemStack back = insertInto(target, real, false);
            if (!back.isEmpty()) returnToSlot(i, back);
            if (back.getCount() < real.getCount()) {
                nextSlot = (i + 1) % SLOTS;
                blockedMask = blocked;
                return true;
            }
            blocked |= 1 << i;
        }
        blockedMask = blocked;
        return false;
    }

    private static boolean sameAsAny(ItemStack[] list, int n, ItemStack s) {
        for (int j = 0; j < n; j++) if (ItemStack.isSameItemSameComponents(list[j], s)) return true;
        return false;
    }

    static ItemStack insertInto(IItemHandler h, ItemStack s, boolean sim) {
        int n = h.getSlots();
        for (int j = 0; j < n && !s.isEmpty(); j++) s = h.insertItem(j, s, sim);
        return s;
    }

    /** puts items that were taken out of slot {@code i} back there (bypassing filters); never deletes items */
    private void returnToSlot(int i, ItemStack back) {
        ItemStack in = items.getStackInSlot(i);
        if (in.isEmpty()) items.setStackInSlot(i, back.copy());
        else if (ItemStack.isSameItemSameComponents(in, back)) items.setStackInSlot(i, in.copyWithCount(in.getCount() + back.getCount()));
        else spill(back);
    }

    private void spill(ItemStack s) {
        if (s.isEmpty() || level == null) return;
        Containers.dropItemStack(level, worldPosition.getX() + .5, worldPosition.getY() + 1, worldPosition.getZ() + .5, s.copy());
    }

    // =================================================================== pull
    /**
     * Pulls one kind of item from {@code src}: the first item (from the scan cursor) that a slot accepts, at most that
     * slot's pull amount. A source with more than {@link #PULL_SCAN_BUDGET} slots is scanned in parts across attempts.
     */
    public boolean pullFrom(IItemHandler src) {
        if (!anyInputRoom()) return false;
        int n = src.getSlots();
        if (n <= 0) return false;
        int budget = Math.min(n, PULL_SCAN_BUDGET);
        int start = n > budget ? Math.floorMod(pullCursor, n) : 0;
        for (int k = 0; k < budget; k++) {
            int j = (start + k) % n;
            ItemStack s = src.getStackInSlot(j);
            if (s.isEmpty()) continue;
            int slot = targetSlotFor(s);
            if (slot < 0) continue;
            int max = inAmounts[slot];
            ItemStack ex = src.extractItem(j, max, true);
            if (ex.isEmpty()) continue;
            ItemStack rest = insert(ex, max, true);
            int can = ex.getCount() - rest.getCount();
            if (can <= 0) continue;
            ItemStack real = src.extractItem(j, can, false);
            if (real.isEmpty()) continue;
            ItemStack left = insert(real, real.getCount(), false);
            if (!left.isEmpty()) {                                    // never delete: back to the source, else drop
                left = src.insertItem(j, left, false);
                if (!left.isEmpty()) left = insertInto(src, left, false);
                spill(left);
            }
            pullCursor = n > budget ? j : 0;
            return left.getCount() < real.getCount();
        }
        if (n > budget) pullCursor = (start + budget) % n;
        return false;
    }

    /** picks up one item entity lying on top (up to the receiving slot's pull amount); skipped under a full block */
    public boolean pullGround() {
        if (level == null || !anyInputRoom()) return false;
        BlockPos up = worldPosition.above();
        BlockState aboveState = level.getBlockState(up);
        if (aboveState.isCollisionShapeFullBlock(level, up) && !aboveState.is(BlockTags.DOES_NOT_BLOCK_HOPPERS)) return false;
        AABB box = new AABB(worldPosition.getX(), worldPosition.getY() + 1, worldPosition.getZ(),
                worldPosition.getX() + 1, worldPosition.getY() + 1.6, worldPosition.getZ() + 1);
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, box)) {
            if (!e.isAlive()) continue;
            ItemStack s = e.getItem();
            int slot = targetSlotFor(s);
            if (slot < 0) continue;
            ItemStack rest = insert(s, inAmounts[slot], false);
            if (rest.getCount() == s.getCount()) continue;
            if (rest.isEmpty()) e.discard(); else e.setItem(rest);
            return true;
        }
        return false;
    }

    // =================================================================== lamps (synced mask, no block state)
    private void onInventoryChanged() {
        setChanged();
        if (level != null && !level.isClientSide && computeLampMask() != lampMask) lampDirty = true;
    }

    private int computeLampMask() {
        int m = 0;
        for (int i = 0; i < SLOTS; i++) if (!items.getStackInSlot(i).isEmpty()) m |= 1 << i;
        return m;
    }

    private void flushLamps(Level level) {
        if (!lampDirty) return;
        long now = level.getGameTime();
        if (now - lastLampSync < LAMP_SYNC_INTERVAL) return;
        lampDirty = false;
        int m = computeLampMask();
        if (m == lampMask) return;
        lampMask = m;
        lastLampSync = now;
        sendData();
    }

    // =================================================================== capability (funnels, chutes, belts, pipes…)
    /**
     * What other blocks see. Insert follows slot rules (lock, filter, same item) and the priority rule: a slot without
     * a filter refuses an item that some filtered slot would take, so inserters that walk slots 0..4 fill filtered
     * slots first. Extract is free (any slot).
     */
    public final IItemHandler external = new IItemHandler() {
        @Override public int getSlots() { return SLOTS; }
        @Override public @NotNull ItemStack getStackInSlot(int slot) { return items.getStackInSlot(slot); }
        @Override public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
            if (!acceptsExternal(slot, stack)) return stack;
            return items.insertItem(slot, stack, simulate);
        }
        @Override public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) { return items.extractItem(slot, amount, simulate); }
        @Override public int getSlotLimit(int slot) { return CAPACITY; }
        @Override public boolean isItemValid(int slot, @NotNull ItemStack stack) { return acceptsExternal(slot, stack); }
    };

    boolean acceptsExternal(int slot, ItemStack stack) {
        if (slot < 0 || slot >= SLOTS || !accepts(slot, stack)) return false;
        if (filters[slot].isEmpty())
            for (int i = 0; i < SLOTS; i++)
                if (!filters[i].isEmpty() && accepts(i, stack)) return false;
        return true;
    }

    // =================================================================== drops
    public void dropContents() {
        if (level == null) return;
        for (int i = 0; i < SLOTS; i++) {
            Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), items.getStackInSlot(i).copy());
            items.setStackInSlot(i, ItemStack.EMPTY);
            if (isPhysicalFilter(filters[i])) {
                Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), filters[i].copy());
                filters[i] = ItemStack.EMPTY;
                filterTests[i] = FilterItemStack.empty();
            }
        }
    }

    // =================================================================== save / sync
    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider r, boolean clientPacket) {
        super.write(tag, r, clientPacket);
        if (clientPacket) {                // clients only need the lamps (GUI data goes through the menu)
            tag.putByte("Lamps", (byte) lampMask);
            return;
        }
        tag.put("Items", items.serializeNBT(r));
        tag.put("Filters", writeFilters(r));
        tag.putIntArray("In", inAmounts.clone());
        tag.putIntArray("Out", outAmounts.clone());
        tag.putInt("Locks", lockMask);
        tag.putInt("Cooldown", cooldown);
        tag.putInt("NextSlot", nextSlot);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider r, boolean clientPacket) {
        super.read(tag, r, clientPacket);
        if (clientPacket) {
            lampMask = tag.getByte("Lamps") & 0x1F;
            return;
        }
        if (tag.contains("Items")) {
            // read into a scratch handler: a foreign/edited "Size" must not resize ours (index errors every tick)
            ItemStackHandler tmp = new ItemStackHandler(SLOTS);
            tmp.deserializeNBT(r, tag.getCompound("Items"));
            for (int i = 0; i < SLOTS; i++) items.setStackInSlot(i, i < tmp.getSlots() ? tmp.getStackInSlot(i) : ItemStack.EMPTY);
        }
        readFilters(r, tag.getList("Filters", Tag.TAG_COMPOUND));
        readAmounts(tag, "In", inAmounts);
        readAmounts(tag, "Out", outAmounts);
        lockMask = tag.getInt("Locks") & 0x1F;
        cooldown = Math.max(0, Math.min(COOLDOWN, tag.getInt("Cooldown")));
        nextSlot = Math.floorMod(tag.getInt("NextSlot"), SLOTS);
        lampMask = computeLampMask();
    }

    private ListTag writeFilters(HolderLookup.Provider r) {
        ListTag list = new ListTag();
        for (int i = 0; i < SLOTS; i++) {
            CompoundTag t = filters[i].isEmpty() ? new CompoundTag() : (CompoundTag) filters[i].save(r);
            t.putByte("Slot", (byte) i);
            list.add(t);
        }
        return list;
    }

    private void readFilters(HolderLookup.Provider r, ListTag list) {
        for (int i = 0; i < SLOTS; i++) { filters[i] = ItemStack.EMPTY; filterTests[i] = FilterItemStack.empty(); }
        for (int k = 0; k < list.size(); k++) {
            CompoundTag t = list.getCompound(k);
            int i = t.getByte("Slot");
            if (i < 0 || i >= SLOTS || !t.contains("id")) continue;
            ItemStack s = ItemStack.parseOptional(r, t);
            filters[i] = s.isEmpty() ? ItemStack.EMPTY : s.copyWithCount(1);
            filterTests[i] = FilterItemStack.of(filters[i].copy());
        }
    }

    private static void readAmounts(CompoundTag tag, String key, int[] into) {
        int[] a = tag.getIntArray(key);
        for (int i = 0; i < SLOTS; i++) into[i] = i < a.length ? clampAmount(a[i]) : 1;
    }

    // =================================================================== Create clipboard
    @Override public String getClipboardKey() { return "HopperPlus"; }

    /** copies filters, pull/push amounts and locks */
    @Override
    public boolean writeToClipboard(@NotNull HolderLookup.Provider r, CompoundTag tag, Direction side) {
        tag.put("Filters", writeFilters(r));
        tag.put("In", new IntArrayTag(inAmounts.clone()));
        tag.put("Out", new IntArrayTag(outAmounts.clone()));
        tag.putInt("Locks", lockMask);
        return true;
    }

    /**
     * Pastes settings. Ghost filters are free. A Create filter item in the copied settings needs one filter item of
     * the same type in the player's inventory (taken, like Create's own filter slots); without one that slot keeps its
     * filter and the player is told. A physical filter that gets replaced goes back to the player.
     */
    @Override
    public boolean readFromClipboard(@NotNull HolderLookup.Provider r, CompoundTag tag, Player player, Direction side, boolean simulate) {
        if (!tag.contains("In") || !player.mayBuild()) return false;
        if (simulate || level == null || level.isClientSide) return true;
        readAmounts(tag, "In", inAmounts);
        readAmounts(tag, "Out", outAmounts);
        lockMask = tag.getInt("Locks") & 0x1F;
        ItemStack[] copied = new ItemStack[SLOTS];
        for (int i = 0; i < SLOTS; i++) copied[i] = ItemStack.EMPTY;
        ListTag list = tag.getList("Filters", Tag.TAG_COMPOUND);
        for (int k = 0; k < list.size(); k++) {
            CompoundTag t = list.getCompound(k);
            int i = t.getByte("Slot");
            if (i >= 0 && i < SLOTS && t.contains("id")) copied[i] = ItemStack.parseOptional(r, t);
        }
        boolean creative = player.getAbilities().instabuild;
        Inventory inv = player.getInventory();
        for (int i = 0; i < SLOTS; i++) {
            ItemStack want = copied[i];
            if (ItemStack.isSameItemSameComponents(want, filters[i])) continue;
            if (isPhysicalFilter(want) && !creative) {
                int from = findFilterItem(inv, want);
                if (from < 0) {
                    player.displayClientMessage(Component.translatable("message.create_hopper_plus.filter_requires_item",
                            i + 1, want.getHoverName().copy().withStyle(ChatFormatting.WHITE)).withStyle(ChatFormatting.RED), true);
                    continue;
                }
                inv.getItem(from).shrink(1);
            }
            ItemStack old = setFilterRaw(i, want);
            if (isPhysicalFilter(old)) inv.placeItemBackInInventory(old);     // a real item: always give it back
        }
        setChanged();
        wake();
        return true;
    }

    /** a filter item of the same type; prefers blank ones (like Create) */
    private static int findFilterItem(Inventory inv, ItemStack want) {
        int any = -1;
        for (int j = 0; j < inv.getContainerSize(); j++) {
            ItemStack s = inv.getItem(j);
            if (s.isEmpty() || s.getItem() != want.getItem()) continue;
            if (s.isComponentsPatchEmpty()) return j;
            if (any < 0) any = j;
        }
        return any;
    }

    // =================================================================== menu
    /** values the menu syncs to the client: see {@link HopperGuiData} */
    public final ContainerData data = new ContainerData() {
        @Override public int get(int i) {
            if (i < SLOTS) return inAmounts[i];
            if (i < 2 * SLOTS) return outAmounts[i - SLOTS];
            return switch (i) {
                case HopperGuiData.LOCKS -> lockMask;
                case HopperGuiData.BLOCKED -> blockedMask;
                case HopperGuiData.FLAGS -> isEnabled() ? HopperGuiData.FLAG_ENABLED : 0;
                default -> 0;
            };
        }
        @Override public void set(int i, int v) {}           // server values only change through menu buttons
        @Override public int getCount() { return HopperGuiData.COUNT; }
    };

    @Override public Component getDisplayName() { return getBlockState().getBlock().getName(); }
    @Override public AbstractContainerMenu createMenu(int id, Inventory inv, Player p) { return new HopperPlusMenu(id, inv, this); }
}
