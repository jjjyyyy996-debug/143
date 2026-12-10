package com.example.videoscreens.block;

import com.example.videoscreens.ModRegistry;
import com.example.videoscreens.client.ClientHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.Material;
import net.minecraft.world.level.material.MaterialColor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

public class ScreenBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    private static final VoxelShape SHAPE_N = Block.box(0, 0, 14, 16, 16, 16);
    private static final VoxelShape SHAPE_E = Block.box(0, 0, 0, 2, 16, 16);
    private static final VoxelShape SHAPE_S = Block.box(0, 0, 0, 16, 16, 2);
    private static final VoxelShape SHAPE_W = Block.box(14, 0, 0, 16, 16, 16);

    public ScreenBlock() {
        super(BlockBehaviour.Properties.of(Material.METAL, MaterialColor.COLOR_BLACK).strength(2.0F, 6.0F).noOcclusion());
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (state.getValue(FACING)) {
            case EAST -> SHAPE_E;
            case SOUTH -> SHAPE_S;
            case WEST -> SHAPE_W;
            default -> SHAPE_N;
        };
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ScreenBlockEntity(pos, state);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.openGui(pos));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** При присоединении нового блока состояние (ссылка/время) переходит на новый «левый нижний» блок. */
    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moving) {
        super.onPlace(state, level, pos, oldState, moving);
        if (level.isClientSide || oldState.is(state.getBlock())) return;
        ScreenGroup g = ScreenGroup.compute(level, pos);
        if (g == null) return;
        if (level.getBlockEntity(g.origin()) instanceof ScreenBlockEntity origin && origin.url.isEmpty()) {
            for (BlockPos m : g.members()) {
                if (!m.equals(g.origin()) && level.getBlockEntity(m) instanceof ScreenBlockEntity other && !other.url.isEmpty()) {
                    origin.adoptState(other);
                    other.clearState();
                    break;
                }
            }
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moving) {
        if (!level.isClientSide && !state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof ScreenBlockEntity removed && !removed.url.isEmpty()) {
            Direction right = state.getValue(FACING).getCounterClockWise();
            for (Direction d : new Direction[]{right, right.getOpposite(), Direction.UP, Direction.DOWN}) {
                BlockPos n = pos.relative(d);
                BlockState ns = level.getBlockState(n);
                if (ns.is(this) && ns.getValue(FACING) == state.getValue(FACING)) {
                    ScreenGroup g = ScreenGroup.compute(level, n);
                    if (g != null && level.getBlockEntity(g.origin()) instanceof ScreenBlockEntity o && o.url.isEmpty()) {
                        o.adoptState(removed);
                        break;
                    }
                }
            }
        }
        super.onRemove(state, level, pos, newState, moving);
    }

    /** Сервер следит за концом видео: повтор или пауза в конце. */
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, ModRegistry.SCREEN_BE.get(), ScreenBlockEntity::serverTick);
    }
}
