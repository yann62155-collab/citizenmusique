package fr.citizen.musique;

import com.mojang.serialization.MapCodec;
import fr.citizen.musique.client.ClientAcces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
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
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Harpe royale : meuble de deux blocs de haut, posé au sol, orientable sur 4 directions. */
public class HarpeBlock extends BaseEntityBlock {

    public static final MapCodec<HarpeBlock> CODEC = simpleCodec(HarpeBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final EnumProperty<DoubleBlockHalf> HALF = BlockStateProperties.DOUBLE_BLOCK_HALF;
    /** Vrai pendant la lecture : les cordes fixes laissent place aux cordes animées. */
    public static final BooleanProperty JOUE = BooleanProperty.create("joue");

    /** Volumes du modèle orienté au nord, en pixels sur les deux blocs : x0, y0, z0, x1, y1, z1. */
    private static final double[][] VOLUMES = {
            {-1.7, 0, 4.0, 15.5, 3.3, 12.0},      // socle
            {-0.7, 3.3, 6.3, 2.7, 24, 9.7},       // colonne
            {-1.3, 24, 5.7, 3.3, 33, 10.3},       // chapiteau et couronne
            {3.3, 24, 6.8, 19, 29, 9.2},          // console
            {4.0, 3.3, 4.8, 9.9, 7, 11.2},        // caisse, par paliers
            {6.3, 7, 5.0, 12.4, 11, 11.0},
            {8.8, 11, 5.3, 14.8, 15, 10.7},
            {11.2, 15, 5.6, 16.9, 19, 10.4},
            {13.7, 19, 6.0, 18.6, 24, 10.0},
            {2.7, 3.3, 7.5, 4.0, 7, 8.5},         // plan des cordes, pour pouvoir cliquer dessus
            {2.7, 7, 7.5, 6.3, 11, 8.5},
            {2.7, 11, 7.5, 8.8, 15, 8.5},
            {2.7, 15, 7.5, 11.2, 19, 8.5},
            {2.7, 19, 7.5, 13.7, 24, 8.5},
    };
    private static final VoxelShape[] BAS = new VoxelShape[4];
    private static final VoxelShape[] HAUT = new VoxelShape[4];

    static {
        for (int quart = 0; quart < 4; quart++) {
            BAS[quart] = forme(quart, 0);
            HAUT[quart] = forme(quart, 16);
        }
    }

    private static VoxelShape forme(int quarts, double base) {
        VoxelShape total = Shapes.empty();
        for (double[] v : VOLUMES) {
            double y0 = Math.max(v[1], base) - base;
            double y1 = (base == 0 ? Math.min(v[4], 16) : v[4]) - base;
            if (y1 <= y0) continue;
            double x0 = v[0], z0 = v[2], x1 = v[3], z1 = v[5];
            for (int i = 0; i < quarts; i++) { // quart de tour horaire vu de dessus
                double nx0 = 16 - z1, nx1 = 16 - z0, nz0 = x0, nz1 = x1;
                x0 = nx0; x1 = nx1; z0 = nz0; z1 = nz1;
            }
            total = Shapes.or(total, Shapes.box(x0 / 16, y0 / 16, z0 / 16, x1 / 16, y1 / 16, z1 / 16));
        }
        return total.optimize();
    }

    public HarpeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
                .setValue(HALF, DoubleBlockHalf.LOWER).setValue(JOUE, false));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, HALF, JOUE);
    }

    /** Nombre de quarts de tour horaires depuis le nord. */
    public static int quarts(BlockState state) {
        return switch (state.getValue(FACING)) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    public static BlockPos base(BlockState state, BlockPos pos) {
        return state.getValue(HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return (state.getValue(HALF) == DoubleBlockHalf.LOWER ? BAS : HAUT)[quarts(state)];
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? RenderShape.MODEL : RenderShape.INVISIBLE;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    // ---------- Pose et casse ----------

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        if (pos.getY() >= level.getMaxBuildHeight() - 1 || !level.getBlockState(pos.above()).canBeReplaced(context)) return null;
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        level.setBlock(pos.above(), state.setValue(HALF, DoubleBlockHalf.UPPER), 3);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof HarpeBlockEntity harpe) {
            harpe.setProprietaire(player.getUUID());
        }
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos dessous = pos.below();
        BlockState sol = level.getBlockState(dessous);
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? sol.isFaceSturdy(level, dessous, Direction.UP) : sol.is(this);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState voisin,
                                     LevelAccessor level, BlockPos pos, BlockPos posVoisin) {
        DoubleBlockHalf moitie = state.getValue(HALF);
        Direction versAutre = moitie == DoubleBlockHalf.LOWER ? Direction.UP : Direction.DOWN;
        if (direction == versAutre) {
            return voisin.is(this) && voisin.getValue(HALF) != moitie ? state : Blocks.AIR.defaultBlockState();
        }
        if (moitie == DoubleBlockHalf.LOWER && direction == Direction.DOWN && !state.canSurvive(level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, voisin, level, pos, posVoisin);
    }

    /** En créatif, casser le haut ne doit pas faire tomber l'objet par le bas. */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && player.isCreative() && state.getValue(HALF) == DoubleBlockHalf.UPPER) {
            BlockPos bas = pos.below();
            BlockState autre = level.getBlockState(bas);
            if (autre.is(this) && autre.getValue(HALF) == DoubleBlockHalf.LOWER) {
                level.setBlock(bas, Blocks.AIR.defaultBlockState(), 35);
                level.levelEvent(player, 2001, bas, Block.getId(autre));
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    // ---------- Utilisation ----------

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) ClientAcces.ouvrirHarpe(base(state, pos));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(HALF) == DoubleBlockHalf.LOWER ? new HarpeBlockEntity(pos, state) : null;
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (state.getValue(HALF) != DoubleBlockHalf.LOWER) return null;
        return createTickerHelper(type, Registre.HARPE_BE.get(),
                level.isClientSide ? (l, p, s, be) -> ClientAcces.tickHarpe(be) : (l, p, s, be) -> be.tickServeur());
    }
}
