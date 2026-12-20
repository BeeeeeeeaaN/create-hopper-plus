package dev.claude.hopperplus.hopper;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.equipment.wrench.IWrenchable;
import dev.claude.hopperplus.registry.CHPRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Hopper Plus block. Block state = output direction (down/north/east/south/west) x ENABLED (redstone) = 10 states.
 * The side lamps are NOT block state (no chunk re-render when slots fill/empty): the block entity syncs a lamp mask
 * and a block entity renderer draws them.
 */
public class HopperPlusBlock extends BaseEntityBlock implements IWrenchable {
    public static final DirectionProperty FACING = BlockStateProperties.FACING_HOPPER;
    public static final BooleanProperty ENABLED = BlockStateProperties.ENABLED;
    public static final MapCodec<HopperPlusBlock> CODEC = simpleCodec(HopperPlusBlock::new);

    /** wrench order: down → north → east → south → west → down */
    private static final Direction[] WRENCH_ORDER = {Direction.DOWN, Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private static final VoxelShape BODY = Shapes.or(box(0, 6, 0, 16, 16, 16), box(4, 2, 4, 12, 6, 12));
    private static final VoxelShape SHAPE_DOWN = Shapes.or(BODY, box(5.5, 0, 5.5, 10.5, 2, 10.5));
    private static final VoxelShape SHAPE_NORTH = Shapes.or(BODY, box(6, 2, 0, 10, 6, 4));
    private static final VoxelShape SHAPE_SOUTH = Shapes.or(BODY, box(6, 2, 12, 10, 6, 16));
    private static final VoxelShape SHAPE_WEST = Shapes.or(BODY, box(0, 2, 6, 4, 6, 10));
    private static final VoxelShape SHAPE_EAST = Shapes.or(BODY, box(12, 2, 6, 16, 6, 10));

    public HopperPlusBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.DOWN).setValue(ENABLED, true));
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(FACING, ENABLED); }

    /** like a vanilla hopper: click a side = output into that block, click top/bottom = output down */
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction d = ctx.getClickedFace().getOpposite();
        return defaultBlockState()
                .setValue(FACING, d.getAxis() == Direction.Axis.Y ? Direction.DOWN : d)
                .setValue(ENABLED, !ctx.getLevel().hasNeighborSignal(ctx.getClickedPos()));
    }

    @Override protected VoxelShape getShape(BlockState s, BlockGetter w, BlockPos p, CollisionContext c) {
        return switch (s.getValue(FACING)) {
            case NORTH -> SHAPE_NORTH;
            case SOUTH -> SHAPE_SOUTH;
            case WEST -> SHAPE_WEST;
            case EAST -> SHAPE_EAST;
            default -> SHAPE_DOWN;
        };
    }

    @Override protected RenderShape getRenderShape(BlockState s) { return RenderShape.MODEL; }

    @Override protected BlockState rotate(BlockState s, Rotation r) {
        Direction f = s.getValue(FACING);
        return f == Direction.DOWN ? s : s.setValue(FACING, r.rotate(f));
    }
    @Override protected BlockState mirror(BlockState s, Mirror m) {
        Direction f = s.getValue(FACING);
        return f == Direction.DOWN ? s : s.setValue(FACING, m.mirror(f));
    }

    // ------------------------------------------------------------------ Create wrench
    /** Create wrench right click cycles the output: down → north → east → south → west → down. */
    @Override public BlockState getRotatedBlockState(BlockState original, Direction targetedFace) {
        return original.setValue(FACING, nextFacing(original.getValue(FACING)));
    }

    public static Direction nextFacing(Direction f) {
        for (int i = 0; i < WRENCH_ORDER.length; i++)
            if (WRENCH_ORDER[i] == f) return WRENCH_ORDER[(i + 1) % WRENCH_ORDER.length];
        return Direction.DOWN;
    }

    @Override public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        InteractionResult r = IWrenchable.super.onWrenched(state, context);
        if (!context.getLevel().isClientSide && context.getLevel().getBlockEntity(context.getClickedPos()) instanceof HopperPlusBlockEntity be)
            be.onFacingChanged();
        return r;
    }

    // ------------------------------------------------------------------ block entity
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new HopperPlusBlockEntity(pos, state); }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, CHPRegistry.HOPPER_PLUS_BE.get(), HopperPlusBlockEntity::serverTick);
    }

    /** a Create wrench must reach WrenchItem.useOn (turn / pick up) instead of opening the menu */
    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState s, Level level, BlockPos pos, Player player,
                                                        InteractionHand hand, BlockHitResult hit) {
        if (AllItems.WRENCH.isIn(stack)) return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, s, level, pos, player, hand, hit);
    }

    @Override protected InteractionResult useWithoutItem(BlockState s, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof HopperPlusBlockEntity be && player instanceof ServerPlayer sp)
            sp.openMenu(be, pos);
        return InteractionResult.CONSUME;
    }

    // ------------------------------------------------------------------ redstone: powered = locked (vanilla hopper)
    @Override protected void neighborChanged(BlockState s, Level level, BlockPos pos, Block b, BlockPos from, boolean moving) {
        boolean en = !level.hasNeighborSignal(pos);
        if (en != s.getValue(ENABLED)) {
            level.setBlock(pos, s.setValue(ENABLED, en), Block.UPDATE_CLIENTS);
            if (en && level.getBlockEntity(pos) instanceof HopperPlusBlockEntity be) be.wake();
        }
    }

    @Override protected void onPlace(BlockState s, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (!old.is(s.getBlock())) neighborChanged(s, level, pos, this, pos, moving);
    }

    /** contents and physical filters (Create filter items) drop when the block goes away; ghost filters don't */
    @Override protected void onRemove(BlockState s, Level level, BlockPos pos, BlockState n, boolean moving) {
        if (!s.is(n.getBlock()) && level.getBlockEntity(pos) instanceof HopperPlusBlockEntity be)
            be.dropContents();
        super.onRemove(s, level, pos, n, moving);
    }

    @Override protected boolean hasAnalogOutputSignal(BlockState s) { return true; }
    @Override protected int getAnalogOutputSignal(BlockState s, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof HopperPlusBlockEntity be ? ItemHandlerHelper.calcRedstoneFromInventory(be.items) : 0;
    }
}
