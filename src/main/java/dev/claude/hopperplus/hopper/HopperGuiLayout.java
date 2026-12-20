package dev.claude.hopperplus.hopper;

/**
 * GUI layout contract (pixels, relative to the GUI's top-left corner). The menu (slot positions) and the screen
 * (drawing, hit boxes) both read these, and the design side draws the background texture to match them.
 * See docs/GUI_연동_규격.md for the picture and the texture regions.
 */
public final class HopperGuiLayout {
    public static final int WIDTH = 196, HEIGHT = 210;

    /** background texture: assets/create_hopper_plus/textures/gui/hopper_plus.png (256x256 sheet) */
    public static final String TEXTURE = "textures/gui/hopper_plus.png";
    public static final int TEX_SIZE = 256;

    public static final int TITLE_X = 8, TITLE_Y = 6;
    /** "?" help hover area */
    public static final int HELP_X = WIDTH - 17, HELP_Y = 4, HELP_W = 11, HELP_H = 11;

    /** five columns, one per slot */
    public static final int COL0 = 12, COL_W = 36;
    public static int colX(int slot) { return COL0 + slot * COL_W; }

    /** slot number label */
    public static final int NUM_DX = 5, NUM_Y = 20;
    /** lock toggle button */
    public static final int LOCK_DX = 21, LOCK_Y = 19, LOCK_W = 10, LOCK_H = 10;
    /** filter ghost slot: item at (colX+ITEM_DX, FILTER_Y); 18x18 frame one pixel up-left of it */
    public static final int ITEM_DX = 9, FILTER_Y = 32;
    /** stock slot */
    public static final int STOCK_Y = 56;
    /** pull (input) / push (output) amount boxes */
    public static final int BOX_DX = 3, BOX_W = 30, BOX_H = 11, IN_Y = 78, OUT_Y = 91;
    /** fill bar 0..64 */
    public static final int BAR_DX = 3, BAR_Y = 105, BAR_W = 30, BAR_H = 3;

    /** player inventory */
    public static final int INV_LABEL_X = 17, INV_LABEL_Y = 115, INV_X = 17, INV_Y = 126, HOTBAR_Y = 184;

    /** extra sprites on the texture sheet (outside the 196x210 background) */
    public static final int SPR_LOCK_OPEN_U = 200, SPR_LOCK_OPEN_V = 0;
    public static final int SPR_LOCK_CLOSED_U = 210, SPR_LOCK_CLOSED_V = 0;
    public static final int SPR_HELP_U = 220, SPR_HELP_V = 0;
    public static final int SPR_BLOCKED_U = 200, SPR_BLOCKED_V = 12, SPR_BLOCKED_W = 18, SPR_BLOCKED_H = 18;

    private HopperGuiLayout() {}
}
