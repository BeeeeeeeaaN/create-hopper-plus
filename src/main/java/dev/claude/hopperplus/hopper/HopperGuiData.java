package dev.claude.hopperplus.hopper;

/**
 * GUI data contract (shared with the design side, see docs/GUI_연동_규격.md).
 *
 * <p>Synced values (ContainerData, server → client, 16-bit each):
 * <pre>
 *  0..4   pull (input) amount of slot 0..4, 1..64
 *  5..9   push (output) amount of slot 0..4, 1..64
 *  10     lock mask   (bit i = slot i locked)
 *  11     blocked mask (bit i = slot i was skipped on the last push because the front couldn't take it)
 *  12     flags       (bit 0 = enabled, i.e. no redstone signal)
 * </pre>
 *
 * <p>Client → server goes through vanilla menu button clicks ({@code clickMenuButton}), checked on the server:
 * <pre>
 *  0..4                         toggle lock of slot 0..4
 *  1000 + slot*100 + value      set pull amount (value 1..64)
 *  2000 + slot*100 + value      set push amount (value 1..64)
 * </pre>
 * Filters are set by clicking the ghost filter slot with an item (or empty hand to clear), or by JEI drag
 * ({@link dev.claude.hopperplus.network.SetFilterPayload}, plain items only).
 */
public final class HopperGuiData {
    public static final int SLOTS = HopperPlusBlockEntity.SLOTS;
    public static final int IN = 0, OUT = 5, LOCKS = 10, BLOCKED = 11, FLAGS = 12, COUNT = 13;
    public static final int FLAG_ENABLED = 1;

    public static final int BTN_LOCK = 0, BTN_IN = 1000, BTN_OUT = 2000;
    public static final int KIND_IN = 0, KIND_OUT = 1;

    public static int lockButton(int slot) { return BTN_LOCK + slot; }
    public static int amountButton(int kind, int slot, int value) {
        return (kind == KIND_IN ? BTN_IN : BTN_OUT) + slot * 100 + HopperPlusBlockEntity.clampAmount(value);
    }

    private HopperGuiData() {}
}
