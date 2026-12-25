package dev.claude.hopperplus.gametest;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllDataComponents;
import com.simibubi.create.AllItems;
import dev.claude.hopperplus.client.HopperPlusScreen;
import dev.claude.hopperplus.hopper.HopperGuiLayout;
import dev.claude.hopperplus.hopper.HopperPlusBlock;
import dev.claude.hopperplus.hopper.HopperPlusBlockEntity;
import dev.claude.hopperplus.registry.CHPRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.items.IItemHandler;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCharModsCallback;
import org.lwjgl.glfw.GLFWCursorPosCallback;
import org.lwjgl.glfw.GLFWKeyCallback;
import org.lwjgl.glfw.GLFWMouseButtonCallback;
import org.slf4j.Logger;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Dev-only client smoke run (./gradlew runClientSmoke under Xvfb): makes a world, places a configured Hopper Plus,
 * opens the GUI, drives it through the real screen input path (click / type / wheel / lock), checks the server got the
 * values, and takes screenshots (GUI en/ko, lamps in the world). Log lines start with [CHP-SMOKE].
 */
@EventBusSubscriber(modid = "chptest", value = Dist.CLIENT)
public final class ClientSmoke {
    private static final Logger LOG = LogUtils.getLogger();
    private static final boolean ON = Boolean.getBoolean("chp.smoke");
    private record Step(String name, int timeout, int waitAfter, BooleanSupplier run) {}
    private static final ArrayDeque<Step> QUEUE = new ArrayDeque<>();
    private static final List<String> failures = new ArrayList<>();
    private static int checks, tick, wait, polls, shot;
    private static boolean started;
    private static BlockPos hopperPos, hopper2, hopper3;
    private static double dragX, dragY;

    private static void add(String name, int waitAfter, Runnable r) { QUEUE.add(new Step(name, 1, waitAfter, () -> { r.run(); return true; })); }
    private static void until(String name, int timeout, BooleanSupplier s) { QUEUE.add(new Step(name, timeout, 5, s)); }
    private static void check(boolean ok, String msg) {
        checks++;
        LOG.info("[CHP-SMOKE] {} {}", ok ? "PASS" : "FAIL", msg);
        if (!ok) failures.add(msg);
    }

    private static void shoot(String name) {
        Minecraft mc = Minecraft.getInstance();
        try (NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            File dir = new File(mc.gameDirectory, "smoke_screens");
            dir.mkdirs();
            img.writeToFile(new File(dir, String.format("%02d_%s.png", ++shot, name)));
            LOG.info("[CHP-SMOKE] screenshot {}", name);
        } catch (Exception e) {
            LOG.error("[CHP-SMOKE] screenshot failed {}", name, e);
        }
    }

    private static ServerPlayer sp() {
        var srv = Minecraft.getInstance().getSingleplayerServer();
        return srv == null || srv.getPlayerList().getPlayers().isEmpty() ? null : srv.getPlayerList().getPlayers().get(0);
    }
    /** read on the server thread (Level.getBlockEntity returns null off-thread) */
    private static HopperPlusBlockEntity serverBe() {
        ServerPlayer p = sp();
        if (p == null) return null;
        return Minecraft.getInstance().getSingleplayerServer().submit(() ->
                p.level().getBlockEntity(hopperPos) instanceof HopperPlusBlockEntity be ? be : null).join();
    }
    private static HopperPlusScreen screen() { return Minecraft.getInstance().screen instanceof HopperPlusScreen s ? s : null; }
    private static void onServer(Runnable r) { Minecraft.getInstance().getSingleplayerServer().executeBlocking(r); }

    /** screen coordinates of a GUI-relative point */
    private static double gx(int x) { return (screen().width - HopperGuiLayout.WIDTH) / 2.0 + x; }
    private static double gy(int y) { return (screen().height - HopperGuiLayout.HEIGHT) / 2.0 + y; }

    private static HopperPlusBlockEntity serverBe(BlockPos pos) {
        ServerPlayer p = sp();
        return Minecraft.getInstance().getSingleplayerServer().submit(() ->
                p.level().getBlockEntity(pos) instanceof HopperPlusBlockEntity be ? be : null).join();
    }
    private static <T> T onServerGet(java.util.function.Supplier<T> s) { return Minecraft.getInstance().getSingleplayerServer().submit(s).join(); }

    /** stand two blocks south of a block and look at its upper body (the crosshair is then on it) */
    private static void aimAt(BlockPos target) {
        onServer(() -> {
            ServerPlayer p = sp();
            Vec3 feet = Vec3.atBottomCenterOf(target.south(2));
            Vec3 eye = feet.add(0, p.getEyeHeight(), 0);
            Vec3 d = new Vec3(target.getX() + .5, target.getY() + .75, target.getZ() + .5).subtract(eye);
            float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
            p.connection.teleport(feet.x, feet.y, feet.z, yaw, pitch);
        });
    }
    private static boolean crosshairOn(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        return mc.hitResult instanceof BlockHitResult b && b.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && b.getBlockPos().equals(pos);
    }

    // real GLFW mouse callbacks (the same entry points the window system calls), in GUI-scaled coordinates
    private static void glfwMove(double guiX, double guiY) {
        Minecraft mc = Minecraft.getInstance();
        long w = mc.getWindow().getWindow();
        double sc = mc.getWindow().getGuiScale();
        GLFWCursorPosCallback cb = GLFW.glfwSetCursorPosCallback(w, null);
        GLFW.glfwSetCursorPosCallback(w, cb);
        cb.invoke(w, guiX * sc, guiY * sc);
    }
    private static void glfwButton(int action) {
        long w = Minecraft.getInstance().getWindow().getWindow();
        GLFWMouseButtonCallback cb = GLFW.glfwSetMouseButtonCallback(w, null);
        GLFW.glfwSetMouseButtonCallback(w, cb);
        cb.invoke(w, GLFW.GLFW_MOUSE_BUTTON_LEFT, action, 0);
    }

    // real GLFW keyboard callbacks (key press + release, typed character)
    private static void glfwKey(int key) {
        long w = Minecraft.getInstance().getWindow().getWindow();
        GLFWKeyCallback cb = GLFW.glfwSetKeyCallback(w, null);
        GLFW.glfwSetKeyCallback(w, cb);
        cb.invoke(w, key, 0, GLFW.GLFW_PRESS, 0);
        cb.invoke(w, key, 0, GLFW.GLFW_RELEASE, 0);
    }
    private static void glfwType(String text) {
        long w = Minecraft.getInstance().getWindow().getWindow();
        GLFWCharModsCallback cb = GLFW.glfwSetCharModsCallback(w, null);
        GLFW.glfwSetCharModsCallback(w, cb);
        for (char ch : text.toCharArray()) cb.invoke(w, ch, 0);
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post e) {
        if (!ON) return;
        Minecraft mc = Minecraft.getInstance();
        tick++;
        if (!started) {
            if (mc.screen instanceof TitleScreen) { started = true; plan(); }
            else if (mc.screen != null && tick % 200 == 0) LOG.info("[CHP-SMOKE] waiting on screen {}", mc.screen.getClass().getName());
            return;
        }
        if (tick > 20 * 60 * 8) { failures.add("timeout"); finish(); return; }
        if (wait > 0) { wait--; return; }
        Step s = QUEUE.peek();
        if (s == null) { finish(); return; }
        try {
            if (s.run().getAsBoolean()) { QUEUE.poll(); polls = 0; wait = s.waitAfter(); }
            else if (++polls > s.timeout()) { check(false, "wait timed out: " + s.name()); QUEUE.poll(); polls = 0; }
        } catch (Throwable t) {
            LOG.error("[CHP-SMOKE] exception in {}", s.name(), t);
            failures.add("exception " + s.name() + ": " + t);
            shoot("exception");
            finish();
        }
    }

    private static void finish() {
        LOG.info("[CHP-SMOKE] DONE checks={} failures={} {}", checks, failures.size(), failures);
        QUEUE.clear();
        Minecraft.getInstance().stop();
    }

    private static void plan() {
        add("create world", 0, () -> {
            Minecraft mc = Minecraft.getInstance();
            GameRules rules = new GameRules();
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            mc.createWorldOpenFlows().createFreshLevel("chp_smoke",
                    new LevelSettings("chp_smoke", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, rules, WorldDataConfiguration.DEFAULT),
                    WorldOptions.defaultWithRandomSeed(), WorldPresets::createNormalWorldDimensions, mc.screen);
        });
        until("enter world", 20 * 180, () -> Minecraft.getInstance().player != null && sp() != null);
        add("build scene", 60, () -> onServer(() -> {
            ServerPlayer p = sp();
            ServerLevel lvl = p.serverLevel();
            BlockPos base = p.blockPosition().above(20);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.connection.teleport(base.getX() + 1.6, base.getY() + 1.2, base.getZ() + .2, 150f, 30f);   // look north, down
            for (int x = -3; x <= 3; x++) for (int z = -6; z <= 1; z++) lvl.setBlock(base.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            hopperPos = base.offset(0, 0, -3);
            lvl.setBlock(hopperPos, CHPRegistry.HOPPER_PLUS_BLOCK.get().defaultBlockState().setValue(HopperPlusBlock.FACING, Direction.NORTH), 3);
            lvl.setBlock(hopperPos.north(), Blocks.CHEST.defaultBlockState(), 3);
            IItemHandler chest = lvl.getCapability(Capabilities.ItemHandler.BLOCK, hopperPos.north(), Direction.SOUTH);
            for (int i = 0; i < 27; i++) chest.insertItem(i, new ItemStack(Items.DIRT, 64), false);   // full → slots blocked
            HopperPlusBlockEntity be = (HopperPlusBlockEntity) lvl.getBlockEntity(hopperPos);
            be.setFilterRaw(0, new ItemStack(Items.IRON_INGOT));
            ItemStack lf = AllItems.FILTER.asStack();
            lf.set(AllDataComponents.FILTER_ITEMS, ItemContainerContents.fromItems(List.of(new ItemStack(Items.GOLD_INGOT))));
            be.setFilterRaw(1, lf);
            be.setLocked(4, true);
            be.items.setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 64));
            be.items.setStackInSlot(1, new ItemStack(Items.GOLD_INGOT, 20));
            be.items.setStackInSlot(3, new ItemStack(Items.COBBLESTONE, 5));
            be.setOutAmount(0, 16);
        }));
        add("world shot (lamps)", 20, () -> shoot("world_lamps"));
        add("open gui", 20, () -> onServer(() -> sp().openMenu((HopperPlusBlockEntity) sp().level().getBlockEntity(hopperPos), hopperPos)));
        until("screen open", 100, () -> screen() != null);
        add("gui shot en", 5, () -> {
            check(screen() != null, "Hopper Plus screen opened");
            shoot("gui_en");
        });
        planAmountInput();
        if ("amount".equals(System.getenv("CHP_SMOKE_ONLY"))) return;   // only the amount box cases
        add("type pull amount 33 into slot 3", 10, () -> {
            HopperPlusScreen s = screen();
            int c = HopperGuiLayout.colX(2);
            s.mouseClicked(gx(c + HopperGuiLayout.BOX_DX + 5), gy(HopperGuiLayout.IN_Y + 4), GLFW.GLFW_MOUSE_BUTTON_LEFT);
            for (int k = 0; k < 2; k++) s.keyPressed(GLFW.GLFW_KEY_BACKSPACE, 0, 0);
            s.charTyped('3', 0); s.charTyped('3', 0);
            s.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
        });
        // D-C (PC-090 2026-12-21): typing right after the click must replace the shown value, not append to it
        add("type 32 over the shown 1 (pull, slot 4), no Backspace", 10, () -> {
            HopperPlusScreen s = screen();
            int c = HopperGuiLayout.colX(3);
            s.mouseClicked(gx(c + HopperGuiLayout.BOX_DX + 5), gy(HopperGuiLayout.IN_Y + 4), GLFW.GLFW_MOUSE_BUTTON_LEFT);
            s.charTyped('3', 0); s.charTyped('2', 0);
            s.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
        });
        add("type 7 over the shown 1 (push, slot 3), no Backspace", 10, () -> {
            HopperPlusScreen s = screen();
            int c = HopperGuiLayout.colX(2);
            s.mouseClicked(gx(c + HopperGuiLayout.BOX_DX + 5), gy(HopperGuiLayout.OUT_Y + 4), GLFW.GLFW_MOUSE_BUTTON_LEFT);
            s.charTyped('7', 0);
            s.keyPressed(GLFW.GLFW_KEY_ENTER, 0, 0);
        });
        add("type 5 then Esc (pull, slot 2) leaves the value", 10, () -> {
            HopperPlusScreen s = screen();
            int c = HopperGuiLayout.colX(1);
            s.mouseClicked(gx(c + HopperGuiLayout.BOX_DX + 5), gy(HopperGuiLayout.IN_Y + 4), GLFW.GLFW_MOUSE_BUTTON_LEFT);
            s.charTyped('5', 0);
            s.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
        });
        add("wheel push amount of slot 2 (+8 with ctrl not held → +1)", 10, () -> {
            HopperPlusScreen s = screen();
            int c = HopperGuiLayout.colX(1);
            s.mouseScrolled(gx(c + HopperGuiLayout.BOX_DX + 5), gy(HopperGuiLayout.OUT_Y + 4), 0, 1);
            s.mouseScrolled(gx(c + HopperGuiLayout.BOX_DX + 5), gy(HopperGuiLayout.OUT_Y + 4), 0, 1);
        });
        add("right click push amount of slot 4 (1 → 64)", 10, () -> {
            HopperPlusScreen s = screen();
            int c = HopperGuiLayout.colX(3);
            s.mouseClicked(gx(c + HopperGuiLayout.BOX_DX + 5), gy(HopperGuiLayout.OUT_Y + 4), GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        });
        add("click lock of slot 1", 10, () -> {
            HopperPlusScreen s = screen();
            int c = HopperGuiLayout.colX(0);
            s.mouseClicked(gx(c + HopperGuiLayout.LOCK_DX + 3), gy(HopperGuiLayout.LOCK_Y + 3), GLFW.GLFW_MOUSE_BUTTON_LEFT);
        });
        until("server got the values", 60, () -> {
            HopperPlusBlockEntity be = serverBe();
            return be != null && be.getInAmount(2) == 33 && be.getOutAmount(1) == 3 && be.getOutAmount(3) == 64 && be.isLocked(0)
                    && be.getInAmount(3) == 32 && be.getOutAmount(2) == 7;
        });
        add("verify values", 5, () -> {
            HopperPlusBlockEntity be = serverBe();
            check(be.getInAmount(2) == 33, "typed pull amount reached the server (33), got " + be.getInAmount(2));
            check(be.getOutAmount(1) == 3, "wheel x2 on push amount: 1 → 3, got " + be.getOutAmount(1));
            check(be.getOutAmount(3) == 64, "right click 1 → 64, got " + be.getOutAmount(3));
            check(be.isLocked(0), "lock button reached the server");
            check(screen().getMenu().inAmount(2) == 33 && screen().getMenu().locked(0), "client menu shows the synced values");
            check((be.getBlockedMask() & 0b1011) != 0 && screen().getMenu().blocked(0), "blocked mask shown (front chest is full)");
            check(!screen().tooltipAt((int) gx(HopperGuiLayout.HELP_X + 3), (int) gy(HopperGuiLayout.HELP_Y + 3)).isEmpty(), "help tooltip");
            check(!screen().tooltipAt((int) gx(HopperGuiLayout.colX(0) + HopperGuiLayout.ITEM_DX + 4), (int) gy(HopperGuiLayout.FILTER_Y + 4)).isEmpty(),
                    "filter tooltip");
            check(be.getInAmount(3) == 32, "D-C: typed 32 over 1 → 32 (not 13), got " + be.getInAmount(3));
            check(be.getOutAmount(2) == 7, "D-C: typed 7 over 1 → 7 (not 17), got " + be.getOutAmount(2));
            check(be.getInAmount(1) == 1, "D-C: Esc keeps the old value 1, got " + be.getInAmount(1));
            shoot("gui_en_after_input");
        });
        // D-D (PC-090 2026-12-21): a filled filter slot must show one tooltip, not ours on top of the item's own
        // the window may warp the cursor back to the centre after a screen opens: move until the screen itself sees it
        until("D-D: hover the list-filter slot (real cursor)", 100, () -> {
            HopperPlusScreen s = screen();
            glfwMove(gx(HopperGuiLayout.colX(1) + HopperGuiLayout.ITEM_DX + 8), gy(HopperGuiLayout.FILTER_Y + 8));
            return s.getSlotUnderMouse() == s.getMenu().slots.get(dev.claude.hopperplus.hopper.HopperPlusMenu.FILTER0 + 1);
        });
        add("D-D: one merged tooltip on a filled filter slot", 5, () -> {
            HopperPlusScreen s = screen();
            int mx = (int) gx(HopperGuiLayout.colX(1) + HopperGuiLayout.ITEM_DX + 8), my = (int) gy(HopperGuiLayout.FILTER_Y + 8);
            check(!s.showsSlotTooltipAt(mx, my), "D-D: the item's own tooltip is not drawn as a second box on a filter slot");
            List<String> lines = s.tooltipAt(mx, my).stream().map(net.minecraft.network.chat.Component::getString).toList();
            String gold = Items.GOLD_INGOT.getDescription().getString();
            check(lines.stream().anyMatch(l -> l.contains(gold) && !l.equals(lines.get(0))),
                    "D-D: the list filter's own content line (" + gold + ") is kept inside the one tooltip: " + lines);
            int ix = (int) gx(HopperGuiLayout.colX(0) + HopperGuiLayout.ITEM_DX + 8), sy = (int) gy(HopperGuiLayout.STOCK_Y + 8);
            check(s.showsSlotTooltipAt(ix, sy) && s.tooltipAt(ix, sy).isEmpty(), "D-D: a stock slot still shows the normal item tooltip");
            check(s.getSlotUnderMouse() == s.getMenu().slots.get(dev.claude.hopperplus.hopper.HopperPlusMenu.FILTER0 + 1),
                    "D-D: the cursor is still on the list-filter slot for the screenshot");
            shoot("gui_filter_tooltip");
        });
        add("switch to Korean", 0, () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.setScreen(null);
            mc.options.languageCode = "ko_kr";
            mc.getLanguageManager().setSelected("ko_kr");
            mc.reloadResourcePacks();
        });
        until("resource reload done", 20 * 120, () -> Minecraft.getInstance().getOverlay() == null);
        add("reopen gui (ko)", 40, () -> onServer(() -> sp().openMenu((HopperPlusBlockEntity) sp().level().getBlockEntity(hopperPos), hopperPos)));
        until("screen open (ko)", 200, () -> screen() != null);
        add("gui shot ko", 5, () -> {
            check(net.minecraft.client.resources.language.I18n.get("gui.create_hopper_plus.in_short").equals("입"), "Korean lang loaded");
            shoot("gui_ko");
        });
        add("close", 20, () -> Minecraft.getInstance().setScreen(null));
        add("world shot 2", 5, () -> shoot("world_lamps_2"));
        planItemsInHand();
    }

    /** amount box, pull and push: what is typed → what the server stores (over 64 → 64, 0 → 1, empty / Esc → unchanged) */
    private static void planAmountInput() {
        for (int kind = 0; kind < 2; kind++) {
            amountCase(kind, "1", 1, false);
            amountCase(kind, "32", 32, false);
            amountCase(kind, "64", 64, false);
            amountCase(kind, "65", 64, false);
            amountCase(kind, "100", 64, false);
            amountCase(kind, "", 20, false);
            amountCase(kind, "0", 1, false);
            amountCase(kind, "100", 20, true);
            amountCase(kind, "0100", 64, false);
            amountCase(kind, "99999999999", 64, false);
        }
        add("amount cases: back to 1", 10, () -> onServer(() -> {
            HopperPlusBlockEntity be = (HopperPlusBlockEntity) sp().level().getBlockEntity(hopperPos);
            be.setInAmount(2, 1);
            be.setOutAmount(2, 1);
        }));
    }

    private static void amountCase(int kind, String typed, int expected, boolean esc) {
        String what = (kind == 0 ? "pull" : "push") + " 20, typed \"" + typed + "\" + " + (esc ? "Esc" : "Enter");
        add("set 20 before: " + what, 10, () -> onServer(() -> {
            HopperPlusBlockEntity be = (HopperPlusBlockEntity) sp().level().getBlockEntity(hopperPos);
            be.setInAmount(2, 20);
            be.setOutAmount(2, 20);
        }));
        add(what, 5, () -> {
            check(shown(kind) == 20, "before: the screen shows 20, got " + shown(kind));
            screen().mouseClicked(gx(HopperGuiLayout.colX(2) + HopperGuiLayout.BOX_DX + 5),
                    gy((kind == 0 ? HopperGuiLayout.IN_Y : HopperGuiLayout.OUT_Y) + 4), GLFW.GLFW_MOUSE_BUTTON_LEFT);
            if (typed.isEmpty()) glfwKey(GLFW.GLFW_KEY_BACKSPACE);
            else glfwType(typed);
        });
        add("confirm: " + what, 10, () -> {
            if (typed.equals("100") && !esc) shoot("amount_typing_100_" + (kind == 0 ? "pull" : "push"));
            glfwKey(esc ? GLFW.GLFW_KEY_ESCAPE : GLFW.GLFW_KEY_ENTER);
        });
        add("verify: " + what, 0, () -> {
            HopperPlusBlockEntity be = serverBe();
            int got = kind == 0 ? be.getInAmount(2) : be.getOutAmount(2), other = kind == 0 ? be.getOutAmount(2) : be.getInAmount(2);
            check(got == expected && screen() != null && shown(kind) == expected && other == 20,
                    "AMOUNT " + what + " → " + expected + ", server " + got + ", screen " + (screen() == null ? "closed" : shown(kind)) + ", other box " + other);
        });
    }
    private static int shown(int kind) { return kind == 0 ? screen().getMenu().inAmount(2) : screen().getMenu().outAmount(2); }

    /** survival: Create wrench, Create clipboard and JEI drag through the real key / mouse paths */
    private static void planItemsInHand() {
        add("survival scene", 40, () -> onServer(() -> {
            ServerPlayer p = sp();
            ServerLevel lvl = p.serverLevel();
            p.setGameMode(GameType.SURVIVAL);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            hopper2 = hopperPos.offset(8, 0, 0);
            hopper3 = hopper2.east(2);
            for (int x = -3; x <= 5; x++) for (int z = -3; z <= 4; z++) lvl.setBlock(hopper2.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState(), 3);
            for (int x = -3; x <= 5; x++) for (int z = -3; z <= 4; z++) for (int y = 0; y <= 3; y++) lvl.setBlock(hopper2.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
            lvl.setBlock(hopper2, CHPRegistry.HOPPER_PLUS_BLOCK.get().defaultBlockState(), 3);
            lvl.setBlock(hopper3, CHPRegistry.HOPPER_PLUS_BLOCK.get().defaultBlockState(), 3);
            HopperPlusBlockEntity a = (HopperPlusBlockEntity) lvl.getBlockEntity(hopper2);
            a.setFilterRaw(0, new ItemStack(Items.IRON_INGOT));
            ItemStack diamonds = AllItems.FILTER.asStack();
            diamonds.set(AllDataComponents.FILTER_ITEMS, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIAMOND))));
            a.setFilterRaw(1, diamonds);
            a.setInAmount(2, 7);
            a.setLocked(3, true);
            HopperPlusBlockEntity b = (HopperPlusBlockEntity) lvl.getBlockEntity(hopper3);
            ItemStack gold = AllItems.FILTER.asStack();
            gold.set(AllDataComponents.FILTER_ITEMS, ItemContainerContents.fromItems(List.of(new ItemStack(Items.GOLD_INGOT))));
            b.setFilterRaw(1, gold);
            p.getInventory().clearContent();
            p.getInventory().selected = 0;
            p.getInventory().setItem(0, AllItems.WRENCH.asStack());
            p.getInventory().setItem(1, AllBlocks.CLIPBOARD.asStack());
            p.getInventory().setItem(2, AllItems.FILTER.asStack());
            p.inventoryMenu.broadcastChanges();
        }));
        add("aim at hopper 2", 10, () -> aimAt(hopper2));
        until("crosshair on hopper 2", 60, () -> crosshairOn(hopper2));
        add("wrench: right click", 20, () -> KeyMapping.click(Minecraft.getInstance().options.keyUse.getKey()));
        until("wrench turned it", 40, () -> onServerGet(() -> sp().level().getBlockState(hopper2).getValue(HopperPlusBlock.FACING)) == Direction.NORTH);
        add("verify wrench", 5, () -> {
            Direction f = onServerGet(() -> sp().level().getBlockState(hopper2).getValue(HopperPlusBlock.FACING));
            check(f == Direction.NORTH, "real wrench right click: down → north, got " + f);
            check(Minecraft.getInstance().screen == null, "wrench click did not open the GUI, screen=" + Minecraft.getInstance().screen);
            check(serverBe(hopper2) != null && serverBe(hopper2).getInAmount(2) == 7, "block entity kept its settings after the wrench");
            Minecraft.getInstance().setScreen(null);
        });
        add("hold clipboard", 10, () -> onServer(() -> { sp().getInventory().selected = 1; sp().connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(1)); }));
        until("clipboard in hand", 40, () -> AllBlocks.CLIPBOARD.isIn(Minecraft.getInstance().player.getMainHandItem()));
        until("crosshair on hopper 2 (again)", 60, () -> crosshairOn(hopper2));
        add("clipboard: right click = copy", 20, () -> KeyMapping.click(Minecraft.getInstance().options.keyUse.getKey()));
        until("clipboard holds values", 40, () -> onServerGet(() -> sp().getMainHandItem()
                .getOrDefault(AllDataComponents.CLIPBOARD_CONTENT, com.simibubi.create.content.equipment.clipboard.ClipboardContent.EMPTY).copiedValues().isPresent()));
        add("no GUI after copy", 5, () -> check(Minecraft.getInstance().screen == null, "clipboard copy did not open the GUI"));
        add("aim at hopper 3", 10, () -> aimAt(hopper3));
        until("crosshair on hopper 3", 60, () -> crosshairOn(hopper3));
        add("clipboard: left click = paste", 20, () -> KeyMapping.click(Minecraft.getInstance().options.keyAttack.getKey()));
        until("pasted", 60, () -> { HopperPlusBlockEntity b = serverBe(hopper3); return b != null && b.getInAmount(2) == 7; });
        add("verify paste", 5, () -> {
            HopperPlusBlockEntity b = serverBe(hopper3);
            check(b != null, "hopper 3 still there after the left click");
            check(b.getFilter(0).is(Items.IRON_INGOT) && b.isLocked(3) && b.getInAmount(2) == 7, "real clipboard paste: ghost filter, lock and amount");
            check(b.getFilter(1).is(AllItems.FILTER.get()) && b.filterAllows(1, new ItemStack(Items.DIAMOND)), "real clipboard paste: list filter (diamond)");
            int blanks = onServerGet(() -> { int n = 0; for (ItemStack s : sp().getInventory().items) if (s.is(AllItems.FILTER.get()) && s.isComponentsPatchEmpty()) n += s.getCount(); return n; });
            int golds = onServerGet(() -> { int n = 0; for (ItemStack s : sp().getInventory().items) {
                var c = s.get(AllDataComponents.FILTER_ITEMS);
                if (s.is(AllItems.FILTER.get()) && c != null && c.nonEmptyStream().anyMatch(x -> x.is(Items.GOLD_INGOT))) n += s.getCount(); } return n; });
            check(blanks == 0, "the blank filter was used for the pasted list filter, blanks left " + blanks);
            check(golds == 1, "the replaced gold list filter came back to the inventory, got " + golds);
        });
        if (!ModList.get().isLoaded("jei")) { add("no JEI", 0, () -> LOG.info("[CHP-SMOKE] JEI not loaded: drag test skipped")); return; }
        add("open GUI of hopper 3", 20, () -> onServer(() -> sp().openMenu((HopperPlusBlockEntity) sp().level().getBlockEntity(hopper3), hopper3)));
        until("screen open (3)", 100, () -> screen() != null);
        until("JEI list shown", 100, SmokeJeiPlugin::ready);
        add("JEI search diamond", 20, () -> SmokeJeiPlugin.search(Items.DIAMOND.getDescription().getString()));   // localized name
        until("find diamond in the JEI list", 20, () -> {
            Minecraft mc = Minecraft.getInstance();
            int w = mc.getWindow().getGuiScaledWidth(), h = mc.getWindow().getGuiScaledHeight();
            java.util.Set<String> seen = new java.util.TreeSet<>();
            if (polls == 0) { shoot("jei_search"); LOG.info("[CHP-SMOKE] gui {}x{} scale {} screen.width {}", w, h, mc.getWindow().getGuiScale(), screen().width); }
            for (int y = 2; y < h; y += 4)
                for (int x = (screen().width + HopperGuiLayout.WIDTH) / 2 + 2; x < w; x += 4) {
                    glfwMove(x, y);
                    var it = SmokeJeiPlugin.itemUnderMouse();
                    it.ifPresent(st -> seen.add(st.getItem().toString()));
                    if (it.isPresent() && it.get().is(Items.DIAMOND)) { dragX = x; dragY = y; LOG.info("[CHP-SMOKE] diamond at {},{}", x, y); return true; }
                }
            if (polls == 0) LOG.info("[CHP-SMOKE] JEI items under the scan: {} mouse {} {}", seen, mc.mouseHandler.xpos(), mc.mouseHandler.ypos());
            return false;
        });
        add("press on the diamond", 3, () -> { glfwMove(dragX, dragY); glfwButton(GLFW.GLFW_PRESS); });
        add("drag", 3, () -> glfwMove(dragX - 40, dragY + 10));
        add("drag over filter of slot 5", 3, () -> {
            var r = screen().filterRect(4);
            glfwMove(r.getX() + r.getWidth() / 2.0, r.getY() + r.getHeight() / 2.0);
        });
        add("drop", 10, () -> {
            var r = screen().filterRect(4);
            glfwMove(r.getX() + r.getWidth() / 2.0, r.getY() + r.getHeight() / 2.0);
            glfwButton(GLFW.GLFW_RELEASE);
        });
        until("server got the JEI filter", 60, () -> { HopperPlusBlockEntity b = serverBe(hopper3); return b != null && b.getFilter(4).is(Items.DIAMOND); });
        add("verify JEI", 5, () -> {
            HopperPlusBlockEntity b = serverBe(hopper3);
            check(b.getFilter(4).is(Items.DIAMOND), "real JEI drag set the filter of slot 5 to diamond");
            check(b.getFilter(1).is(AllItems.FILTER.get()), "other filters untouched by the drag");
            check(Minecraft.getInstance().player.containerMenu.getCarried().isEmpty(), "nothing left on the cursor after the drag");
            shoot("gui_after_jei_drag");
        });
        add("close 3", 10, () -> Minecraft.getInstance().setScreen(null));
        add("world shot 3", 5, () -> shoot("world_items_in_hand"));
    }
}
