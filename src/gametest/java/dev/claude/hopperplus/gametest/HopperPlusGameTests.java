package dev.claude.hopperplus.gametest;

import com.mojang.serialization.JsonOps;
import com.google.gson.JsonParser;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.logistics.filter.AttributeFilterWhitelistMode;
import com.simibubi.create.content.logistics.item.filter.attribute.AllItemAttributeTypes;
import com.simibubi.create.content.logistics.item.filter.attribute.ItemAttribute;
import dev.claude.hopperplus.CreateHopperPlus;
import dev.claude.hopperplus.hopper.HopperGuiData;
import dev.claude.hopperplus.hopper.HopperPlusBlock;
import dev.claude.hopperplus.hopper.HopperPlusBlockEntity;
import dev.claude.hopperplus.hopper.HopperPlusMenu;
import dev.claude.hopperplus.registry.CHPRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.List;

/**
 * Core checks of Create: Hopper Plus. Run: ./gradlew runGameTestServer (Filter Plus is on the test classpath when
 * libs/cuf-0.10.7.jar exists; -PnoCfp runs without it).
 */
@GameTestHolder(CreateHopperPlus.MODID)
@PrefixGameTestTemplate(false)
public class HopperPlusGameTests {
    static final String T = "platform";
    static final BlockPos H = new BlockPos(3, 2, 3);           // hopper position (relative)

    // ------------------------------------------------------------------ helpers
    static HopperPlusBlockEntity hopper(GameTestHelper h, BlockPos rel, Direction facing) {
        h.setBlock(rel, CHPRegistry.HOPPER_PLUS_BLOCK.get().defaultBlockState().setValue(HopperPlusBlock.FACING, facing));
        BlockEntity be = h.getBlockEntity(rel);
        if (!(be instanceof HopperPlusBlockEntity hp)) throw new IllegalStateException("no hopper BE");
        return hp;
    }

    static IItemHandler cap(GameTestHelper h, BlockPos rel, Direction side) {
        IItemHandler c = h.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, h.absolutePos(rel), side);
        if (c == null) throw new IllegalStateException("no item handler at " + rel);
        return c;
    }

    static int count(IItemHandler inv) {
        int n = 0;
        for (int i = 0; i < inv.getSlots(); i++) n += inv.getStackInSlot(i).getCount();
        return n;
    }

    static int countOf(IItemHandler inv, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < inv.getSlots(); i++) if (inv.getStackInSlot(i).is(item)) n += inv.getStackInSlot(i).getCount();
        return n;
    }

    static ServerPlayer survivalPlayer(GameTestHelper h) {
        // a FakePlayer does not join the player list (a mock login makes Create send packets to a dead connection)
        ServerPlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.randomUUID(), "chp_test"));
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        return p;
    }

    static ItemStack listFilter(boolean blacklist, ItemStack... items) {
        ItemStack f = AllItems.FILTER.asStack();
        f.set(AllDataComponents.FILTER_ITEMS, ItemContainerContents.fromItems(List.of(items)));
        if (blacklist) f.set(AllDataComponents.FILTER_ITEMS_BLACKLIST, true);
        return f;
    }

    // ------------------------------------------------------------------ 1. filters & insert priority
    @GameTest(template = T)
    public static void plainFilterAndPriority(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.setFilterRaw(2, new ItemStack(Items.IRON_INGOT));
        h.assertTrue(be.insert(new ItemStack(Items.IRON_INGOT, 10), 64, false).isEmpty(), "iron should fit");
        h.assertTrue(be.items.getStackInSlot(2).getCount() == 10, "iron must go to the filtered slot 2 first");
        h.assertTrue(be.insert(new ItemStack(Items.COBBLESTONE, 5), 64, false).isEmpty(), "cobble should fit");
        h.assertTrue(be.items.getStackInSlot(0).is(Items.COBBLESTONE), "cobble goes to the first free slot (0)");
        h.assertTrue(!be.external.insertItem(2, new ItemStack(Items.DIRT), true).isEmpty(), "slot 2 filter must refuse dirt");
        h.assertTrue(!be.external.insertItem(1, new ItemStack(Items.IRON_INGOT), true).isEmpty(),
                "free slot must refuse iron while the filtered slot can take it (priority)");
        h.assertTrue(h.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, h.absolutePos(H), Direction.UP) == be.external,
                "capability must expose the rule-checked handler");
        h.succeed();
    }

    // ------------------------------------------------------------------ 2. slot lock
    @GameTest(template = T)
    public static void lockedSlotTakesNothing(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.items.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 3));
        be.setLocked(0, true);
        h.assertTrue(!be.external.insertItem(0, new ItemStack(Items.COBBLESTONE), true).isEmpty(), "locked slot refuses input");
        be.insert(new ItemStack(Items.COBBLESTONE, 10), 64, false);
        h.assertTrue(be.items.getStackInSlot(0).getCount() == 3, "locked slot must not grow");
        h.assertTrue(be.items.getStackInSlot(1).getCount() == 10, "items go to the next open slot");
        ItemStackHandler target = new ItemStackHandler(1);
        h.assertTrue(be.pushInto(target), "a locked slot still drains");
        h.succeed();
    }

    // ------------------------------------------------------------------ 3. blocked slot is skipped
    @GameTest(template = T)
    public static void blockedSlotIsSkipped(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.NORTH);
        ItemStackHandler target = new ItemStackHandler(2) {
            @Override public boolean isItemValid(int slot, ItemStack stack) { return stack.is(Items.IRON_INGOT); }
        };
        be.items.setStackInSlot(0, new ItemStack(Items.COBBLESTONE, 10));
        be.items.setStackInSlot(1, new ItemStack(Items.IRON_INGOT, 5));
        be.setOutAmount(1, 64);
        h.assertTrue(be.pushInto(target), "should push the iron slot");
        h.assertTrue(countOf(target, Items.IRON_INGOT) == 5, "all 5 iron moved");
        h.assertTrue(be.items.getStackInSlot(0).getCount() == 10, "cobble stays");
        h.assertTrue((be.getBlockedMask() & 1) != 0, "slot 0 marked blocked");
        h.succeed();
    }

    // ------------------------------------------------------------------ 4. push / pull amounts
    @GameTest(template = T)
    public static void pullAndPushAmountsAreSeparate(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        ItemStackHandler src = new ItemStackHandler(3);
        src.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 64));
        be.setInAmount(0, 10);
        be.setOutAmount(0, 3);
        h.assertTrue(be.pullFrom(src), "pull");
        h.assertTrue(be.items.getStackInSlot(0).getCount() == 10, "pulled exactly the pull amount (10)");
        h.assertTrue(src.getStackInSlot(0).getCount() == 54, "source lost exactly 10");
        ItemStackHandler dst = new ItemStackHandler(3);
        h.assertTrue(be.pushInto(dst), "push");
        h.assertTrue(count(dst) == 3, "pushed exactly the push amount (3)");
        h.assertTrue(be.items.getStackInSlot(0).getCount() == 7, "7 left");
        h.succeed();
    }

    // ------------------------------------------------------------------ 5. real world: chest → hopper → chest, 64 / 8 ticks cap
    @GameTest(template = T, timeoutTicks = 200)
    public static void throughputCapIs64Per8Ticks(GameTestHelper h) {
        BlockPos below = H.below();
        h.setBlock(below, Blocks.CHEST);
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        net.minecraft.world.item.Item[] kinds = {Items.IRON_INGOT, Items.GOLD_INGOT, Items.COPPER_INGOT, Items.COBBLESTONE, Items.DIRT};
        for (int i = 0; i < 5; i++) {
            be.items.setStackInSlot(i, new ItemStack(kinds[i], 64));
            be.setOutAmount(i, 64);
        }
        int[] maxSeen = {0};
        long start = h.getLevel().getGameTime();
        h.onEachTick(() -> {
            be.wake();                                               // wake spam must not raise throughput
            int moved = count(cap(h, below, Direction.UP));
            long t = h.getLevel().getGameTime() - start;
            int allowed = 64 * (int) (t / 8 + 1);
            if (moved > allowed) h.fail("moved " + moved + " after " + t + " ticks, cap " + allowed);
            maxSeen[0] = Math.max(maxSeen[0], moved);
        });
        h.startSequence()
                .thenIdle(20)
                .thenExecute(() -> {
                    int moved = count(cap(h, below, Direction.UP));
                    h.assertTrue(moved >= 128 && moved <= 192, "after 20 ticks expected 128..192, got " + moved);
                })
                .thenIdle(30)
                .thenExecute(() -> h.assertTrue(count(cap(h, below, Direction.UP)) == 320, "all 320 items should be out after 50 ticks"))
                .thenSucceed();
    }

    // ------------------------------------------------------------------ 6. pulls from the container above in the world
    @GameTest(template = T, timeoutTicks = 100)
    public static void pullsFromChestAbove(GameTestHelper h) {
        BlockPos above = H.above();
        h.setBlock(above, Blocks.CHEST);
        cap(h, above, Direction.DOWN).insertItem(5, new ItemStack(Items.IRON_INGOT, 64), false);
        HopperPlusBlockEntity be = hopper(h, H, Direction.NORTH);
        be.setInAmount(0, 16);
        h.succeedWhen(() -> {
            int n = be.items.getStackInSlot(0).getCount();
            h.assertTrue(n >= 32, "waiting for 2 pulls, have " + n);
            h.assertTrue(n % 16 == 0, "pull amount must be honoured, have " + n);
        });
    }

    // ------------------------------------------------------------------ 7. ground items
    @GameTest(template = T)
    public static void groundPickupHonoursAmountAndSolidBlock(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.NORTH);
        be.setInAmount(0, 7);
        ItemEntity e = h.spawnItem(Items.IRON_INGOT, H.getX() + .5f, H.getY() + 1.2f, H.getZ() + .5f);
        e.setItem(new ItemStack(Items.IRON_INGOT, 30));
        h.assertTrue(be.pullGround(), "picks up from the ground");
        h.assertTrue(be.items.getStackInSlot(0).getCount() == 7, "only the pull amount (7)");
        h.assertTrue(e.getItem().getCount() == 23, "entity keeps the rest");
        h.setBlock(H.above(), Blocks.STONE);
        h.assertTrue(!be.pullGround(), "no ground search under a full block");
        h.succeed();
    }

    // ------------------------------------------------------------------ 8. redstone
    @GameTest(template = T, timeoutTicks = 100)
    public static void redstoneStops(GameTestHelper h) {
        BlockPos below = H.below();
        h.setBlock(below, Blocks.CHEST);
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 10));
        h.setBlock(H.east(), Blocks.REDSTONE_BLOCK);
        h.startSequence().thenIdle(30).thenExecute(() -> {
            h.assertTrue(!h.getBlockState(H).getValue(HopperPlusBlock.ENABLED), "should be disabled");
            h.assertTrue(count(cap(h, below, Direction.UP)) == 0, "nothing may move while powered");
            h.setBlock(H.east(), Blocks.AIR);
        }).thenIdle(20).thenExecute(() -> h.assertTrue(count(cap(h, below, Direction.UP)) > 0, "moves again after unpowering"))
                .thenSucceed();
    }

    // ------------------------------------------------------------------ 9. Create wrench rotation + capability cache follow
    @GameTest(template = T, timeoutTicks = 100)
    public static void wrenchCyclesOutputAndCacheFollows(GameTestHelper h) {
        HopperPlusBlock block = CHPRegistry.HOPPER_PLUS_BLOCK.get();
        BlockState s = block.defaultBlockState();
        Direction[] expect = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.DOWN};
        for (Direction d : expect) {
            s = block.getRotatedBlockState(s, Direction.UP);
            h.assertTrue(s.getValue(HopperPlusBlock.FACING) == d, "wrench order broken at " + d);
        }
        h.setBlock(H.below(), Blocks.CHEST);
        h.setBlock(H.east(), Blocks.BARREL);
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 40));
        be.setOutAmount(0, 4);
        h.startSequence().thenIdle(10).thenExecute(() -> {
            h.assertTrue(count(cap(h, H.below(), Direction.UP)) > 0, "first goes down");
            // like IWrenchable.onWrenched: set the rotated state (down → north → east), then notify
            BlockState st = h.getBlockState(H);
            st = block.getRotatedBlockState(block.getRotatedBlockState(st, Direction.UP), Direction.UP);
            h.getLevel().setBlock(h.absolutePos(H), st, 3);
            be.onFacingChanged();
        }).thenIdle(20).thenExecute(() -> {
            h.assertTrue(h.getBlockEntity(H) == be, "block entity must survive the rotation");
            h.assertTrue(count(cap(h, H.east(), Direction.WEST)) > 0, "after wrenching to east, items go into the barrel");
        }).thenSucceed();
    }

    // ------------------------------------------------------------------ 9b. a wrench click goes to the wrench, not to the menu
    @GameTest(template = T)
    public static void wrenchClickTurnsInsteadOfOpeningMenu(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.setInAmount(1, 9);
        ServerPlayer p = survivalPlayer(h);
        p.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(h.absolutePos(H.south(2))));
        ItemStack wrench = AllItems.WRENCH.asStack();
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, wrench);
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(h.absolutePos(H)),
                Direction.SOUTH, h.absolutePos(H), false);
        // the server's own right-click path (ServerPlayerGameMode → block → item)
        var r = p.gameMode.useItemOn(p, h.getLevel(), wrench, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        h.assertTrue(r.consumesAction(), "wrench click handled, got " + r);
        h.assertTrue(h.getBlockState(H).getValue(HopperPlusBlock.FACING) == Direction.NORTH, "wrench turned it down → north");
        h.assertTrue(!(p.containerMenu instanceof HopperPlusMenu), "wrench click did not open the menu");
        h.assertTrue(h.getBlockEntity(H) == be && be.getInAmount(1) == 9, "same block entity, settings kept");
        // an empty hand still goes to the block (opens the menu; a FakePlayer cannot show one, so check the result)
        p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        var r2 = p.gameMode.useItemOn(p, h.getLevel(), ItemStack.EMPTY, net.minecraft.world.InteractionHand.MAIN_HAND, hit);
        h.assertTrue(r2 == net.minecraft.world.InteractionResult.CONSUME, "empty hand is handled by the block, got " + r2);
        h.assertTrue(h.getBlockState(H).getValue(HopperPlusBlock.FACING) == Direction.NORTH, "empty hand does not turn it");
        h.succeed();
    }

    // ------------------------------------------------------------------ 10. Create list filter (whitelist / blacklist)
    @GameTest(template = T)
    public static void createListFilter(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.setFilterRaw(0, listFilter(false, new ItemStack(Items.IRON_INGOT), new ItemStack(Items.GOLD_INGOT)));
        h.assertTrue(be.filterAllows(0, new ItemStack(Items.IRON_INGOT)), "list whitelist: iron");
        h.assertTrue(be.filterAllows(0, new ItemStack(Items.GOLD_INGOT)), "list whitelist: gold");
        h.assertTrue(!be.filterAllows(0, new ItemStack(Items.COBBLESTONE)), "list whitelist: not cobble");
        be.setFilterRaw(1, listFilter(true, new ItemStack(Items.IRON_INGOT)));
        h.assertTrue(!be.filterAllows(1, new ItemStack(Items.IRON_INGOT)), "list blacklist: not iron");
        h.assertTrue(be.filterAllows(1, new ItemStack(Items.COBBLESTONE)), "list blacklist: cobble ok");
        be.insert(new ItemStack(Items.GOLD_INGOT, 4), 64, false);
        h.assertTrue(be.items.getStackInSlot(0).is(Items.GOLD_INGOT), "gold routed by the list filter slot");
        h.succeed();
    }

    // ------------------------------------------------------------------ 11. Create attribute filter
    @GameTest(template = T)
    public static void createAttributeFilter(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        ItemStack f = AllItems.ATTRIBUTE_FILTER.asStack();
        f.set(AllDataComponents.ATTRIBUTE_FILTER_WHITELIST_MODE, AttributeFilterWhitelistMode.WHITELIST_DISJ);
        f.set(AllDataComponents.ATTRIBUTE_FILTER_MATCHED_ATTRIBUTES,
                List.of(new ItemAttribute.ItemAttributeEntry(AllItemAttributeTypes.PLACEABLE.createAttribute(), false)));
        be.setFilterRaw(0, f);
        h.assertTrue(be.filterAllows(0, new ItemStack(Items.STONE)), "placeable: stone");
        h.assertTrue(!be.filterAllows(0, new ItemStack(Items.IRON_INGOT)), "placeable: not an ingot");
        h.succeed();
    }

    // ------------------------------------------------------------------ 12. Create: Filter Plus (optional)
    @GameTest(template = T)
    public static void filterPlusFilter(GameTestHelper h) {
        if (!ModList.get().isLoaded("cuf")) {
            CreateHopperPlusTestLog.note("filterPlusFilter: cuf not loaded — optional dependency absent, skipped");
            h.succeed();
            return;
        }
        String json = "{\"id\":\"cuf:universal_filter\",\"count\":1,\"components\":{\"cuf:universal_filter_data\":"
                + "{\"version\":2,\"entries\":[{\"type\":\"item\",\"stack\":{\"id\":\"minecraft:iron_ingot\"}},"
                + "{\"type\":\"item\",\"stack\":{\"id\":\"minecraft:diamond\"}}]}}}";
        RegistryOps<com.google.gson.JsonElement> ops = h.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        ItemStack f = ItemStack.CODEC.parse(ops, JsonParser.parseString(json)).getOrThrow();
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.setFilterRaw(0, f);
        h.assertTrue(HopperPlusBlockEntity.isPhysicalFilter(f), "Filter Plus filter is a Create FilterItem");
        h.assertTrue(be.filterAllows(0, new ItemStack(Items.IRON_INGOT)), "CFP: iron");
        h.assertTrue(be.filterAllows(0, new ItemStack(Items.DIAMOND)), "CFP: diamond");
        h.assertTrue(!be.filterAllows(0, new ItemStack(Items.COBBLESTONE)), "CFP: not cobble");
        CreateHopperPlusTestLog.note("filterPlusFilter: cuf loaded, CFP filter matched through Create FilterItem API");
        h.succeed();
    }

    // ------------------------------------------------------------------ 13. Create clipboard copy / paste
    @GameTest(template = T)
    public static void clipboardCopiesSettings(GameTestHelper h) {
        HopperPlusBlockEntity a = hopper(h, H, Direction.DOWN);
        HopperPlusBlockEntity b = hopper(h, H.east(2), Direction.DOWN);
        var reg = h.getLevel().registryAccess();
        a.setFilterRaw(0, new ItemStack(Items.IRON_INGOT));
        a.setFilterRaw(1, listFilter(false, new ItemStack(Items.GOLD_INGOT)));
        a.setInAmount(3, 12);
        a.setOutAmount(4, 40);
        a.setLocked(2, true);
        CompoundTag tag = new CompoundTag();
        h.assertTrue(a.writeToClipboard(reg, tag, Direction.UP), "copy");
        ServerPlayer p = survivalPlayer(h);
        h.assertTrue(b.readFromClipboard(reg, tag, p, Direction.UP, true), "simulate paste");
        h.assertTrue(b.readFromClipboard(reg, tag, p, Direction.UP, false), "paste");
        h.assertTrue(b.getFilter(0).is(Items.IRON_INGOT), "ghost filter pasted for free");
        h.assertTrue(b.getFilter(1).isEmpty(), "physical filter needs an item in the inventory");
        h.assertTrue(b.getInAmount(3) == 12 && b.getOutAmount(4) == 40 && b.isLocked(2), "amounts and lock pasted");
        p.getInventory().add(AllItems.FILTER.asStack());
        h.assertTrue(b.readFromClipboard(reg, tag, p, Direction.UP, false), "paste again");
        h.assertTrue(b.getFilter(1).is(AllItems.FILTER.get()) && b.filterAllows(1, new ItemStack(Items.GOLD_INGOT)),
                "list filter pasted with its contents");
        h.assertTrue(p.getInventory().countItem(AllItems.FILTER.get()) == 0, "the blank filter was used up");
        h.succeed();
    }

    // ------------------------------------------------------------------ 13b. clipboard / creative: replaced filters come back
    static boolean holdsOnly(ItemStack f, net.minecraft.world.item.Item listed) {
        ItemContainerContents c = f.get(AllDataComponents.FILTER_ITEMS);
        return f.is(AllItems.FILTER.get()) && c != null && c.nonEmptyStream().anyMatch(s -> s.is(listed));
    }

    static int filtersIn(net.minecraft.world.entity.player.Inventory inv, net.minecraft.world.item.Item listed) {
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) if (holdsOnly(inv.getItem(i), listed)) n += inv.getItem(i).getCount();
        return n;
    }

    static int filtersDropped(GameTestHelper h, ServerPlayer p, net.minecraft.world.item.Item listed) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(3)).stream()
                .filter(e -> holdsOnly(e.getItem(), listed)).mapToInt(e -> e.getItem().getCount()).sum();
    }

    @GameTest(template = T)
    public static void clipboardAndCreativeReturnReplacedFilters(GameTestHelper h) {
        var reg = h.getLevel().registryAccess();
        HopperPlusBlockEntity src = hopper(h, H, Direction.DOWN);
        src.setFilterRaw(0, listFilter(false, new ItemStack(Items.DIAMOND)));   // slot 0: a different physical filter
        src.setFilterRaw(2, new ItemStack(Items.STONE));                        // slot 1: empty, slot 2: ghost
        CompoundTag tag = new CompoundTag();
        h.assertTrue(src.writeToClipboard(reg, tag, Direction.UP), "copy");

        // (a) survival, room in the inventory: old filters of slots 0 and 1 come back, one blank filter is used
        HopperPlusBlockEntity b = hopper(h, H.east(2), Direction.DOWN);
        b.setFilterRaw(0, listFilter(false, new ItemStack(Items.IRON_INGOT)));
        b.setFilterRaw(1, listFilter(false, new ItemStack(Items.GOLD_INGOT)));
        ServerPlayer p = survivalPlayer(h);
        p.setPos(net.minecraft.world.phys.Vec3.atCenterOf(h.absolutePos(H.east(2).above())));
        p.getInventory().add(AllItems.FILTER.asStack());
        h.assertTrue(b.readFromClipboard(reg, tag, p, Direction.UP, false), "survival paste");
        h.assertTrue(holdsOnly(b.getFilter(0), Items.DIAMOND), "slot 0 has the copied filter");
        h.assertTrue(b.getFilter(1).isEmpty() && b.getFilter(2).is(Items.STONE), "slot 1 cleared, slot 2 ghost");
        h.assertTrue(filtersIn(p.getInventory(), Items.IRON_INGOT) == 1, "survival: replaced iron filter returned");
        h.assertTrue(filtersIn(p.getInventory(), Items.GOLD_INGOT) == 1, "survival: cleared gold filter returned");
        h.assertTrue(p.getInventory().countItem(AllItems.FILTER.get()) == 2, "survival: the blank was used, nothing else");

        // (b) survival, inventory full: what does not fit is dropped at the player, never deleted
        HopperPlusBlockEntity c = hopper(h, H.south(2), Direction.DOWN);
        c.setFilterRaw(0, listFilter(false, new ItemStack(Items.IRON_INGOT)));
        c.setFilterRaw(1, listFilter(false, new ItemStack(Items.GOLD_INGOT)));
        ServerPlayer q = survivalPlayer(h);
        q.setPos(net.minecraft.world.phys.Vec3.atCenterOf(h.absolutePos(H.south(2).east(2).above())));   // not over a hopper
        for (int i = 0; i < q.getInventory().items.size(); i++) q.getInventory().items.set(i, new ItemStack(Items.COBBLESTONE, 64));
        q.getInventory().items.set(5, AllItems.FILTER.asStack());
        h.assertTrue(c.readFromClipboard(reg, tag, q, Direction.UP, false), "full-inventory paste");
        h.assertTrue(holdsOnly(c.getFilter(0), Items.DIAMOND), "full inventory: copied filter set");
        int iron = filtersIn(q.getInventory(), Items.IRON_INGOT) + filtersDropped(h, q, Items.IRON_INGOT);
        int gold = filtersIn(q.getInventory(), Items.GOLD_INGOT) + filtersDropped(h, q, Items.GOLD_INGOT);
        h.assertTrue(iron == 1 && gold == 1, "full inventory: both old filters kept or dropped, iron=" + iron + " gold=" + gold);

        // (c) creative: the copied filter is free, the replaced ones still come back
        HopperPlusBlockEntity d = hopper(h, H.west(2), Direction.DOWN);
        d.setFilterRaw(0, listFilter(false, new ItemStack(Items.IRON_INGOT)));
        d.setFilterRaw(1, listFilter(false, new ItemStack(Items.GOLD_INGOT)));
        ServerPlayer cr = survivalPlayer(h);
        cr.setGameMode(GameType.CREATIVE);
        h.assertTrue(d.readFromClipboard(reg, tag, cr, Direction.UP, false), "creative paste");
        h.assertTrue(holdsOnly(d.getFilter(0), Items.DIAMOND), "creative: copied filter set without a blank");
        h.assertTrue(filtersIn(cr.getInventory(), Items.IRON_INGOT) == 1
                && filtersIn(cr.getInventory(), Items.GOLD_INGOT) == 1, "creative: replaced filters returned");

        // (d) creative menu click: the cursor keeps its filter, the replaced one goes to the inventory
        HopperPlusMenu menu = new HopperPlusMenu(2, cr.getInventory(), d);
        menu.setCarried(listFilter(false, new ItemStack(Items.EMERALD)));
        menu.clicked(HopperPlusMenu.FILTER0, 0, ClickType.PICKUP, cr);
        h.assertTrue(holdsOnly(d.getFilter(0), Items.EMERALD), "creative click sets the filter");
        h.assertTrue(holdsOnly(menu.getCarried(), Items.EMERALD) && menu.getCarried().getCount() == 1, "creative: cursor not used up");
        h.assertTrue(filtersIn(cr.getInventory(), Items.DIAMOND) == 1, "creative click: replaced filter returned");
        h.succeed();
    }

    // ------------------------------------------------------------------ 14. physical filters: no duplication, refund, drop
    @GameTest(template = T)
    public static void physicalFilterIsNotDuplicated(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        ServerPlayer p = survivalPlayer(h);
        HopperPlusMenu menu = new HopperPlusMenu(1, p.getInventory(), be);
        ItemStack two = listFilter(false, new ItemStack(Items.IRON_INGOT));
        two.setCount(2);
        menu.setCarried(two);
        menu.clicked(HopperPlusMenu.FILTER0, 0, ClickType.PICKUP, p);
        h.assertTrue(menu.getCarried().getCount() == 1, "one filter item taken from the cursor");
        h.assertTrue(be.getFilter(0).is(AllItems.FILTER.get()), "filter set");
        menu.setCarried(new ItemStack(Items.STONE));
        menu.clicked(HopperPlusMenu.FILTER0, 0, ClickType.PICKUP, p);
        h.assertTrue(be.getFilter(0).is(Items.STONE), "ghost filter replaces it");
        h.assertTrue(menu.getCarried().is(Items.STONE) && menu.getCarried().getCount() == 1, "ghost filter costs nothing");
        h.assertTrue(p.getInventory().countItem(AllItems.FILTER.get()) == 1, "replaced physical filter came back");
        menu.setGhostFilter(1, AllItems.FILTER.asStack());
        h.assertTrue(be.getFilter(1).isEmpty(), "JEI path refuses filter items");
        menu.setCarried(AllItems.FILTER.asStack());
        menu.clicked(HopperPlusMenu.FILTER0 + 2, 0, ClickType.PICKUP, p);
        h.assertTrue(menu.getCarried().isEmpty(), "filter moved in");
        menu.clicked(HopperPlusMenu.FILTER0 + 2, 0, ClickType.PICKUP, p);
        h.assertTrue(menu.getCarried().is(AllItems.FILTER.get()) && be.getFilter(2).isEmpty(), "clearing gives it back to the cursor");
        menu.clicked(HopperPlusMenu.FILTER0 + 2, 0, ClickType.PICKUP, p);
        be.items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 5));
        h.getLevel().destroyBlock(h.absolutePos(H), false);
        AABB area = new AABB(h.absolutePos(H)).inflate(2);
        List<ItemEntity> drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, area);
        int filtersDropped = drops.stream().filter(e -> e.getItem().is(AllItems.FILTER.get())).mapToInt(e -> e.getItem().getCount()).sum();
        int ironDropped = drops.stream().filter(e -> e.getItem().is(Items.IRON_INGOT)).mapToInt(e -> e.getItem().getCount()).sum();
        int stoneDropped = drops.stream().filter(e -> e.getItem().is(Items.STONE)).mapToInt(e -> e.getItem().getCount()).sum();
        h.assertTrue(filtersDropped == 1, "the one physical filter drops, got " + filtersDropped);
        h.assertTrue(ironDropped == 5, "contents drop, got " + ironDropped);
        h.assertTrue(stoneDropped == 0, "ghost filters never drop");
        h.succeed();
    }

    // ------------------------------------------------------------------ 15. no loss when the target lies
    @GameTest(template = T)
    public static void noLossWhenTargetRefusesForReal(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        be.items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 20));
        be.setOutAmount(0, 20);
        IItemHandler liar = new ItemStackHandler(1) {      // says yes when simulating, takes only 5 for real
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (simulate) return ItemStack.EMPTY;
                int take = Math.min(5, stack.getCount());
                super.insertItem(slot, stack.copyWithCount(take), false);
                return stack.copyWithCount(stack.getCount() - take);
            }
        };
        h.assertTrue(be.pushInto(liar), "5 moved");
        int total = be.items.getStackInSlot(0).getCount() + count(liar);
        h.assertTrue(total == 20, "items conserved, got " + total);
        IItemHandler src = new ItemStackHandler(1) {        // gives more on simulate than for real
            { setStackInSlot(0, new ItemStack(Items.GOLD_INGOT, 30)); }
        };
        be.setInAmount(1, 64);
        int before = count(src) + count(be.items);
        be.pullFrom(src);
        h.assertTrue(count(src) + count(be.items) == before, "pull conserves items");
        h.succeed();
    }

    // ------------------------------------------------------------------ 16. save / load
    @GameTest(template = T)
    public static void saveAndLoad(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        var reg = h.getLevel().registryAccess();
        be.items.setStackInSlot(3, new ItemStack(Items.IRON_INGOT, 33));
        be.setFilterRaw(1, listFilter(false, new ItemStack(Items.DIAMOND)));
        be.setFilterRaw(4, new ItemStack(Items.DIRT));
        be.setInAmount(2, 9);
        be.setOutAmount(2, 50);
        be.setLocked(4, true);
        CompoundTag tag = be.saveWithFullMetadata(reg);
        BlockEntity copy = BlockEntity.loadStatic(be.getBlockPos(), be.getBlockState(), tag, reg);
        h.assertTrue(copy instanceof HopperPlusBlockEntity, "reload type");
        HopperPlusBlockEntity c = (HopperPlusBlockEntity) copy;
        h.assertTrue(c.items.getStackInSlot(3).getCount() == 33, "items");
        h.assertTrue(c.filterAllows(1, new ItemStack(Items.DIAMOND)) && !c.filterAllows(1, new ItemStack(Items.DIRT)), "list filter");
        h.assertTrue(c.getFilter(4).is(Items.DIRT), "ghost filter");
        h.assertTrue(c.getInAmount(2) == 9 && c.getOutAmount(2) == 50 && c.isLocked(4), "settings");
        CompoundTag bad = tag.copy();
        bad.getCompound("Items").putInt("Size", 2);                     // edited / foreign save
        HopperPlusBlockEntity b2 = (HopperPlusBlockEntity) BlockEntity.loadStatic(be.getBlockPos(), be.getBlockState(), bad, reg);
        h.assertTrue(b2 != null && b2.items.getSlots() == HopperPlusBlockEntity.SLOTS, "slot count survives a bad Size tag");
        b2.pushInto(new ItemStackHandler(1));                               // must not throw
        CompoundTag client = be.getUpdateTag(reg);
        h.assertTrue(!client.contains("Items") && !client.contains("Filters"), "client sync carries only the lamp mask");
        h.succeed();
    }

    // ------------------------------------------------------------------ 17. menu buttons (server-checked)
    @GameTest(template = T)
    public static void menuButtonsAreChecked(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        ServerPlayer p = survivalPlayer(h);
        HopperPlusMenu menu = new HopperPlusMenu(1, p.getInventory(), be);
        h.assertTrue(menu.clickMenuButton(p, HopperGuiData.amountButton(HopperGuiData.KIND_IN, 2, 33)), "set in");
        h.assertTrue(menu.clickMenuButton(p, HopperGuiData.amountButton(HopperGuiData.KIND_OUT, 4, 64)), "set out");
        h.assertTrue(be.getInAmount(2) == 33 && be.getOutAmount(4) == 64, "applied");
        h.assertTrue(!menu.clickMenuButton(p, HopperGuiData.BTN_IN + 165), "value 65 refused");
        h.assertTrue(!menu.clickMenuButton(p, HopperGuiData.BTN_IN + 200), "value 0 refused");
        h.assertTrue(!menu.clickMenuButton(p, HopperGuiData.BTN_OUT + 500 + 1), "slot 5 refused");
        h.assertTrue(!menu.clickMenuButton(p, 7), "unknown id refused");
        h.assertTrue(menu.clickMenuButton(p, HopperGuiData.lockButton(3)) && be.isLocked(3), "lock toggle");
        h.assertTrue(menu.data.get(HopperGuiData.IN + 2) == 33 && (menu.data.get(HopperGuiData.LOCKS) & 8) != 0, "container data");
        h.succeed();
    }

    // ------------------------------------------------------------------ 18. idle hopper does not retry every tick (P1)
    @GameTest(template = T, timeoutTicks = 120)
    public static void idleHopperSleeps(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        h.startSequence().thenIdle(80).thenExecute(() ->
                h.assertTrue(be.debugAttempts <= 11, "80 idle ticks should cost ≤ 11 attempts, got " + be.debugAttempts))
                .thenSucceed();
    }

    // ------------------------------------------------------------------ 19. huge source above is scanned in parts (P3)
    @GameTest(template = T)
    public static void hugeSourceScanBudget(GameTestHelper h) {
        HopperPlusBlockEntity be = hopper(h, H, Direction.DOWN);
        int[] reads = {0};
        ItemStackHandler huge = new ItemStackHandler(1000) {
            @Override public ItemStack getStackInSlot(int slot) { reads[0]++; return super.getStackInSlot(slot); }
        };
        huge.setStackInSlot(900, new ItemStack(Items.IRON_INGOT, 3));
        int attempts = 0;
        boolean got = false;
        while (!got && attempts < 20) {
            reads[0] = 0;
            got = be.pullFrom(huge);
            attempts++;
            h.assertTrue(reads[0] <= HopperPlusBlockEntity.PULL_SCAN_BUDGET + 2, "scan budget exceeded: " + reads[0]);
        }
        h.assertTrue(got, "the item is found eventually");
        h.assertTrue(attempts <= 8, "found within 8 attempts, took " + attempts);
        h.succeed();
    }

    // ------------------------------------------------------------------ 20. lamps are synced data, not block state (P6)
    @GameTest(template = T, timeoutTicks = 60)
    public static void lampsAreNotBlockState(GameTestHelper h) {
        int states = CHPRegistry.HOPPER_PLUS_BLOCK.get().getStateDefinition().getPossibleStates().size();
        h.assertTrue(states == 10, "expected 10 block states (5 facings x enabled), got " + states);
        HopperPlusBlockEntity be = hopper(h, H, Direction.NORTH);
        BlockState before = h.getBlockState(H);
        be.setLocked(0, true);       // keep the items from moving
        be.setLocked(2, true);
        be.items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT));
        be.items.setStackInSlot(2, new ItemStack(Items.IRON_INGOT));
        h.startSequence().thenIdle(10).thenExecute(() -> {
            h.assertTrue(be.getLampMask() == 0b00101, "lamp mask, got " + be.getLampMask());
            h.assertTrue(h.getBlockState(H) == before, "block state must not change with contents");
            h.assertTrue(h.getLevel().getBlockState(h.absolutePos(H)).getAnalogOutputSignal(h.getLevel(), h.absolutePos(H)) > 0,
                    "comparator output");
        }).thenSucceed();
    }
}
