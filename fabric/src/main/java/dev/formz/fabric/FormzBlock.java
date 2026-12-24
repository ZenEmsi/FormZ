package dev.formz.fabric;

import dev.formz.core.content.Box;
import dev.formz.core.content.HeightMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** A placeable piece of furniture or decoration, facing the player who placed it. */
public final class FormzBlock extends HorizontalDirectionalBlock {
    private static final Direction[] TURNS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private record Shapes4(Map<Direction, VoxelShape> outline, Map<Direction, VoxelShape> collision) {}

    // Replaced on reload, and read by both the client and the server thread.
    private volatile Shapes4 shapes;

    public FormzBlock(Properties properties) {
        super(properties);
        update(List.of(), Box.footprint(HeightMode.FULL_BLOCK));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    /** The block needs {@code dynamicShape()} properties, or Minecraft would cache the old shapes. */
    public void update(List<Box> collisionBoxes, Box hitbox) {
        Map<Direction, VoxelShape> outline = new EnumMap<>(Direction.class);
        Map<Direction, VoxelShape> collision = new EnumMap<>(Direction.class);
        for (int turn = 0; turn < TURNS.length; turn++) {
            outline.put(TURNS[turn], shape(hitbox.rotate(turn)));
            VoxelShape solid = Shapes.empty();
            for (Box box : collisionBoxes) solid = Shapes.or(solid, shape(box.rotate(turn)));
            collision.put(TURNS[turn], solid);
        }
        shapes = new Shapes4(outline, collision);
    }

    private static VoxelShape shape(Box b) {
        return Shapes.box(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.outline().get(state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.collision().get(state.getValue(FACING));
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state) {
        return true;
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        return List.of(new ItemStack(this));
    }
}
