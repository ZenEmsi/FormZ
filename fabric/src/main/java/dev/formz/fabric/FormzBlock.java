package dev.formz.fabric;

import dev.formz.core.content.Action;
import dev.formz.core.content.Box;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.HeightMode;
import dev.formz.core.content.SittingConfig;
import dev.formz.fabric.api.FormzApi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** A placeable piece of furniture or decoration, facing the player who placed it. */
public final class FormzBlock extends HorizontalDirectionalBlock {
    private static final Direction[] TURNS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private record Shapes4(Map<Direction, VoxelShape> outline, Map<Direction, VoxelShape> collision) {}

    // Replaced on reload, and read by both the client and the server thread.
    private volatile Shapes4 shapes;
    private volatile ContentDefinition content;
    private volatile String key;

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

    void content(String contentKey, ContentDefinition definition) {
        key = contentKey;
        content = definition;
    }

    @Override
    protected SoundType getSoundType(BlockState state) {
        return switch (content) {
            case ContentDefinition.Furniture f -> sound(f.sound());
            case ContentDefinition.Block b -> sound(b.sound());
            case null, default -> super.getSoundType(state);
        };
    }

    private static SoundType sound(String name) {
        return switch (name) {
            case "wood" -> SoundType.WOOD;
            case "metal" -> SoundType.METAL;
            case "wool" -> SoundType.WOOL;
            case "glass" -> SoundType.GLASS;
            case "sand" -> SoundType.SAND;
            case "gravel" -> SoundType.GRAVEL;
            case "grass" -> SoundType.GRASS;
            case "amethyst" -> SoundType.AMETHYST;
            default -> SoundType.STONE;
        };
    }

    /** Right click: sit on a free seat, otherwise run the content's actions. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        ContentDefinition definition = content;
        String contentKey = key;
        if (definition == null || player.isSpectator()) return InteractionResult.PASS;
        boolean sittable = definition instanceof ContentDefinition.Furniture f && f.sitting().enabled();
        List<Action> actions = definition instanceof ContentDefinition.Furniture f ? f.onUse()
                : definition instanceof ContentDefinition.Block b ? b.onUse() : List.of();
        if (!sittable && actions.isEmpty() && !FormzApi.hasCallbacks(FormzApi.Trigger.USE, contentKey)) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer server) {
            if (sittable && sit((ContentDefinition.Furniture) definition, state, (ServerLevel) level, pos, server)) {
                return InteractionResult.SUCCESS;
            }
            FormzActions.run(FormzApi.Trigger.USE, server, contentKey, actions);
        }
        return InteractionResult.SUCCESS;
    }

    private boolean sit(ContentDefinition.Furniture furniture, BlockState state, ServerLevel level, BlockPos pos,
                        ServerPlayer player) {
        if (player.isPassenger()) return false;
        Set<Integer> taken = level.getEntitiesOfClass(FormzSeat.class, new AABB(pos).inflate(1),
                        seat -> pos.equals(seat.furniturePos()) && !seat.getPassengers().isEmpty())
                .stream().map(FormzSeat::index).collect(Collectors.toSet());
        SittingConfig sitting = furniture.sitting();
        Direction facing = state.getValue(FACING);
        for (int i = 0; i < sitting.maxOccupants(); i++) {
            if (taken.contains(i)) continue;
            SittingConfig.Position p = sitting.positions().get(i);
            // Positions are written for a north-facing model, like collision boxes.
            Box at = new Box(p.x(), p.y(), p.z(), p.x(), p.y(), p.z()).rotate(turns(facing));
            FormzSeat seat = new FormzSeat(FormzContent.seatType(), level);
            seat.setPos(pos.getX() + at.minX(), pos.getY() + at.minY(), pos.getZ() + at.minZ());
            seat.setup(this, pos, facing, i, facing.toYRot() + (float) sitting.rotation(), furniture.bodyLock());
            level.addFreshEntity(seat);
            if (player.startRiding(seat)) return true;
            seat.discard();
            return false;
        }
        return false;
    }

    private static int turns(Direction facing) {
        for (int turn = 0; turn < TURNS.length; turn++) if (TURNS[turn] == facing) return turn;
        return 0;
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
