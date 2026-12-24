package dev.formz.fabric;

import dev.formz.core.content.Action;
import dev.formz.core.content.Box;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.HeightMode;
import dev.formz.core.content.SittingConfig;
import dev.formz.core.content.Size;
import dev.formz.fabric.api.FormzApi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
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
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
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

    /** Which block of a big piece this is; 0 is the one the player placed. */
    public static final IntegerProperty CELL = IntegerProperty.create("cell", 0, Size.MAX_CELLS - 1);

    private record Shapes4(Size size, Map<Direction, VoxelShape[]> outline, Map<Direction, VoxelShape[]> collision) {}

    // Replaced on reload, and read by both the client and the server thread.
    private volatile Shapes4 shapes;
    private volatile ContentDefinition content;
    private volatile String key;

    public FormzBlock(Properties properties) {
        super(properties);
        update(List.of(), Box.footprint(HeightMode.FULL_BLOCK), Size.ONE);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(CELL, 0));
    }

    /** The block needs {@code dynamicShape()} properties, or Minecraft would cache the old shapes. */
    public void update(List<Box> collisionBoxes, Box hitbox, Size size) {
        Map<Direction, VoxelShape[]> outline = new EnumMap<>(Direction.class);
        Map<Direction, VoxelShape[]> collision = new EnumMap<>(Direction.class);
        boolean single = size.cells() == 1;
        for (int turn = 0; turn < TURNS.length; turn++) {
            VoxelShape[] outlines = new VoxelShape[size.cells()];
            VoxelShape[] solids = new VoxelShape[size.cells()];
            for (int cell = 0; cell < size.cells(); cell++) {
                VoxelShape solid = Shapes.empty();
                for (Box box : collisionBoxes) solid = Shapes.or(solid, part(box, size, cell, turn));
                solids[cell] = solid;
                // Big furniture is targeted where it is solid, so the gaps under it stay open.
                outlines[cell] = single || collisionBoxes.isEmpty() ? part(hitbox, size, cell, turn) : solid;
            }
            outline.put(TURNS[turn], outlines);
            collision.put(TURNS[turn], solids);
        }
        shapes = new Shapes4(size, outline, collision);
    }

    private static VoxelShape part(Box box, Size size, int cell, int turn) {
        Box inside = box.cell(size.x(cell), size.y(cell), size.z(cell));
        return inside == null ? Shapes.empty() : shape(inside.rotate(turn));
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

    private Size size() {
        return shapes.size();
    }

    /** Where cell 0 of the piece containing this block is. */
    private BlockPos origin(BlockState state, BlockPos pos) {
        int cell = state.getValue(CELL);
        if (cell >= size().cells()) return pos;
        int[] o = size().offset(cell, turns(state.getValue(FACING)));
        return pos.offset(-o[0], -o[1], -o[2]);
    }

    private BlockPos cellPos(BlockPos origin, Direction facing, int cell) {
        int[] o = size().offset(cell, turns(facing));
        return origin.offset(o[0], o[1], o[2]);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        for (int cell = 1; cell < size().cells(); cell++) {
            level.setBlock(cellPos(pos, state.getValue(FACING), cell), state.setValue(CELL, cell), 3);
        }
    }

    /** Removing any part, by hand, explosion or command, removes the whole piece. */
    @Override
    public void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        if (size().cells() > 1 && state.getValue(CELL) < size().cells()) {
            BlockPos origin = origin(state, pos);
            for (int cell = 0; cell < size().cells(); cell++) {
                BlockPos other = cellPos(origin, state.getValue(FACING), cell);
                BlockState there = level.getBlockState(other);
                if (there.is(this) && there.getValue(CELL) == cell && there.getValue(FACING) == state.getValue(FACING)) {
                    level.removeBlock(other, false);
                }
            }
        }
        super.affectNeighborsAfterRemoval(state, level, pos, moved);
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
            if (sittable && sit((ContentDefinition.Furniture) definition, state, (ServerLevel) level,
                    origin(state, pos), hit.getLocation(), server)) {
                return InteractionResult.SUCCESS;
            }
            FormzActions.run(FormzApi.Trigger.USE, server, contentKey, actions);
        }
        return InteractionResult.SUCCESS;
    }

    private boolean sit(ContentDefinition.Furniture furniture, BlockState state, ServerLevel level, BlockPos pos,
                        Vec3 clicked, ServerPlayer player) {
        if (player.isPassenger()) return false;
        Set<Integer> taken = level.getEntitiesOfClass(FormzSeat.class, new AABB(pos).inflate(Size.MAX_SIDE + 1),
                        seat -> pos.equals(seat.furniturePos()) && !seat.getPassengers().isEmpty())
                .stream().map(FormzSeat::index).collect(Collectors.toSet());
        SittingConfig sitting = furniture.sitting();
        Direction facing = state.getValue(FACING);
        // Turn the clicked point back to the north-facing model the seats are written for.
        double cx = clicked.x - pos.getX(), cy = clicked.y - pos.getY(), cz = clicked.z - pos.getZ();
        Box local = new Box(cx, cy, cz, cx, cy, cz).rotate(-turns(facing));
        int i = sitting.seatFor(local.minX(), local.minY(), local.minZ(), taken);
        if (i < 0) return false;
        SittingConfig.Position p = sitting.positions().get(i);
        Box at = new Box(p.x(), p.y(), p.z(), p.x(), p.y(), p.z()).rotate(turns(facing));
        FormzSeat seat = new FormzSeat(FormzContent.seatType(), level);
        seat.setPos(pos.getX() + at.minX(), pos.getY() + at.minY(), pos.getZ() + at.minZ());
        seat.setup(this, pos, facing, i, facing.toYRot() + (float) sitting.rotation(), furniture.bodyLock());
        level.addFreshEntity(seat);
        if (player.startRiding(seat)) return true;
        seat.discard();
        return false;
    }

    private static int turns(Direction facing) {
        for (int turn = 0; turn < TURNS.length; turn++) if (TURNS[turn] == facing) return turn;
        return 0;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, CELL);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getHorizontalDirection().getOpposite();
        // Every other block of a big piece needs room too.
        for (int cell = 1; cell < size().cells(); cell++) {
            BlockPos other = cellPos(context.getClickedPos(), facing, cell);
            if (context.getLevel().isOutsideBuildHeight(other)
                    || !context.getLevel().getBlockState(other).canBeReplaced(context)) return null;
        }
        return defaultBlockState().setValue(FACING, facing);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Shapes4 current = shapes;
        int cell = state.getValue(CELL);
        // A leftover of a piece that changed size stays targetable, so it can be broken.
        return cell < current.size().cells() ? current.outline().get(state.getValue(FACING))[cell] : Shapes.block();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        Shapes4 current = shapes;
        int cell = state.getValue(CELL);
        return cell < current.size().cells() ? current.collision().get(state.getValue(FACING))[cell] : Shapes.empty();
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
