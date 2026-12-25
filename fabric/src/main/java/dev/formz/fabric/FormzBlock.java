package dev.formz.fabric;

import dev.formz.core.content.Action;
import dev.formz.core.content.Box;
import dev.formz.core.content.BodyLockConfig;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.HeightMode;
import dev.formz.core.content.SittingConfig;
import dev.formz.core.content.StructureSize;
import dev.formz.core.content.HitboxConfig;
import dev.formz.core.sitting.SeatSelector;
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
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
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
public final class FormzBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final IntegerProperty STRUCTURE=IntegerProperty.create("structure",0,2);
    private static final Direction[] TURNS = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    private record Shapes4(Map<Direction, VoxelShape> outline, Map<Direction, VoxelShape> collision,
                           Map<Direction, VoxelShape> interaction) {}

    // Replaced on reload, and read by both the client and the server thread.
    private volatile Shapes4 shapes;
    private volatile ContentDefinition content;
    private volatile String key;
    private volatile List<Box> structureCollision = List.of();

    public FormzBlock(Properties properties) {
        super(properties);
        update(List.of(), Box.footprint(HeightMode.FULL_BLOCK));
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(STRUCTURE,0));
    }

    /** The block needs {@code dynamicShape()} properties, or Minecraft would cache the old shapes. */
    public void update(List<Box> collisionBoxes, Box hitbox) {
        update(collisionBoxes,hitbox,List.of());
    }
    public void update(List<Box> collisionBoxes, Box hitbox, List<HitboxConfig> boxes) {
        Map<Direction, VoxelShape> outline = new EnumMap<>(Direction.class);
        Map<Direction, VoxelShape> collision = new EnumMap<>(Direction.class);
        Map<Direction, VoxelShape> interaction = new EnumMap<>(Direction.class);
        boolean global = collisionBoxes.stream().anyMatch(b ->
                b.minX() < 0 || b.minY() < 0 || b.minZ() < 0 || b.maxX() > 1 || b.maxY() > 1 || b.maxZ() > 1);
        StructureSize dimensions=size();
        boolean multi=dimensions.width()>1||dimensions.height()>1||dimensions.depth()>1;
        structureCollision = (global||multi) && boxes.stream().noneMatch(b -> b.kind() == HitboxConfig.Kind.COLLISION)
                ? List.copyOf(collisionBoxes) : List.of();
        for (int turn = 0; turn < TURNS.length; turn++) {
            outline.put(TURNS[turn], configured(boxes,HitboxConfig.Kind.SELECTION,turn,shape(hitbox.rotate(turn))));
            VoxelShape solid = Shapes.empty();
            if ((!global&&!multi) || structureCollision.isEmpty()) for (Box box : collisionBoxes)
                if (box.minX() >= 0 && box.minY() >= 0 && box.minZ() >= 0
                        && box.maxX() <= 1 && box.maxY() <= 1 && box.maxZ() <= 1)
                    solid = Shapes.or(solid, shape(box.rotate(turn)));
            collision.put(TURNS[turn], configured(boxes,HitboxConfig.Kind.COLLISION,turn,solid));
            interaction.put(TURNS[turn],configured(boxes,HitboxConfig.Kind.INTERACTION,turn,Shapes.empty()));
        }
        shapes = new Shapes4(outline, collision, interaction);
    }
    private static VoxelShape configured(List<HitboxConfig> boxes,HitboxConfig.Kind kind,int turn,VoxelShape fallback) {
        if(boxes.stream().noneMatch(b->b.kind()==kind)) return fallback;
        VoxelShape result=Shapes.empty();
        for(var b:boxes) if(b.kind()==kind && b.enabled()) {
            Box v=b.bounds();
            Box clamped=new Box(Math.max(0,v.minX()),Math.max(0,v.minY()),Math.max(0,v.minZ()),
                    Math.min(1,v.maxX()),Math.min(1,v.maxY()),Math.min(1,v.maxZ()));
            result=Shapes.or(result,shape(clamped.rotate(turn)));
        }
        return result;
    }

    private static VoxelShape shape(Box b) {
        return Shapes.box(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
    }

    void content(String contentKey, ContentDefinition definition) {
        key = contentKey;
        content = definition;
    }

    StructureSize size() {
        return switch(content) {
            case ContentDefinition.Furniture f -> f.size();
            case ContentDefinition.Block b -> b.size();
            case null, default -> StructureSize.SINGLE;
        };
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(STRUCTURE)==0 ? null : new FormzStructureEntity(pos,state);
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if(level.isClientSide() || state.getValue(STRUCTURE)==0 || type!=FormzContent.structureType()) return null;
        return (l,p,s,e)-> { if(e instanceof FormzStructureEntity structure) FormzStructureEntity.tick(l,p,s,structure); };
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
        SoundType builtin=switch (name) {
            case "wood" -> SoundType.WOOD;
            case "metal" -> SoundType.METAL;
            case "wool" -> SoundType.WOOL;
            case "glass" -> SoundType.GLASS;
            case "sand" -> SoundType.SAND;
            case "gravel" -> SoundType.GRAVEL;
            case "grass" -> SoundType.GRASS;
            case "amethyst" -> SoundType.AMETHYST;
            default -> null;
        };
        if(builtin!=null)return builtin;
        try {
            var event=net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT
                    .getOptional(net.minecraft.resources.Identifier.parse(name)).orElse(null);
            return event==null?SoundType.STONE:new SoundType(1,1,event,event,event,event,event);
        } catch(IllegalArgumentException invalid) {return SoundType.STONE;}
    }

    /** Right click: sit on a free seat, otherwise run the content's actions. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        ContentDefinition definition = content;
        String contentKey = key;
        if (definition == null || player.isSpectator()) return InteractionResult.PASS;
        SittingConfig sitting = definition instanceof ContentDefinition.Furniture f ? f.sitting()
                : definition instanceof ContentDefinition.Block b ? b.sitting() : SittingConfig.DISABLED;
        BodyLockConfig lock = definition instanceof ContentDefinition.Furniture f ? f.bodyLock()
                : definition instanceof ContentDefinition.Block b ? b.bodyLock() : BodyLockConfig.DEFAULT;
        boolean sittable = sitting.enabled();
        List<Action> actions = definition instanceof ContentDefinition.Furniture f ? f.onUse()
                : definition instanceof ContentDefinition.Block b ? b.onUse() : List.of();
        if (!sittable && actions.isEmpty() && !FormzApi.hasCallbacks(FormzApi.Trigger.USE, contentKey)) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer server) {
            BlockPos origin=pos;
            BlockState originState=state;
            if(state.getValue(STRUCTURE)==2 && level.getBlockEntity(pos) instanceof FormzStructureEntity part
                    && part.validAnchor(level)) {
                origin=part.anchor(); originState=level.getBlockState(origin);
            }
            if (sittable && originState.is(this) && originState.getValue(STRUCTURE)!=2
                    && sit(sitting, lock, originState, (ServerLevel) level, origin, server, hit)) {
                return InteractionResult.SUCCESS;
            }
            FormzActions.run(FormzApi.Trigger.USE, server, contentKey, actions);
        }
        return InteractionResult.SUCCESS;
    }

    private boolean sit(SittingConfig sitting, BodyLockConfig lock, BlockState state, ServerLevel level, BlockPos pos,
                        ServerPlayer player, BlockHitResult hit) {
        if (player.isPassenger()) return false;
        Map<Integer, Long> taken = level.getEntitiesOfClass(FormzSeat.class, new AABB(pos).inflate(8),
                        seat -> pos.equals(seat.furniturePos()) && !seat.getPassengers().isEmpty())
                .stream().collect(Collectors.groupingBy(FormzSeat::index, Collectors.counting()));
        Map<Integer, Integer> counts = new java.util.HashMap<>();
        taken.forEach((i, n) -> counts.put(i, n.intValue()));
        Direction facing = state.getValue(FACING);
        double hx = hit.getLocation().x-pos.getX(), hy = hit.getLocation().y-pos.getY(), hz = hit.getLocation().z-pos.getZ();
        int clicked = -1;
        double nearest = Double.POSITIVE_INFINITY;
        for (int n=0;n<sitting.points().size();n++) {
            Box b = sitting.points().get(n).interactionBox().rotate(turns(facing));
            if (hx>=b.minX() && hx<=b.maxX() && hy>=b.minY() && hy<=b.maxY() && hz>=b.minZ() && hz<=b.maxZ()) {
                double distance = Math.pow(hx-(b.minX()+b.maxX())/2,2)
                        + Math.pow(hy-(b.minY()+b.maxY())/2,2) + Math.pow(hz-(b.minZ()+b.maxZ())/2,2);
                if (distance < nearest) { nearest = distance; clicked = n; }
            }
        }
        int i = SeatSelector.select(sitting.points(), clicked, counts, n -> {
            var point = sitting.points().get(n);
            var p = point.position();
            Box at = new Box(p.x(),p.y(),p.z(),p.x(),p.y(),p.z()).rotate(turns(facing));
            double dx=player.getX()-pos.getX()-at.minX(), dy=player.getY()-pos.getY()-at.minY();
            double dz=player.getZ()-pos.getZ()-at.minZ();
            return dx*dx+dy*dy+dz*dz <= point.range()*point.range();
        });
        if (i >= 0) {
            var point = sitting.points().get(i);
            SittingConfig.Position p = point.position();
            boolean lockBody=point.lockBody()==null?lock.lockBody():point.lockBody();
            BodyLockConfig appliedLock = new BodyLockConfig(lock.enabled(),lock.leftLimit(),lock.rightLimit(),
                    lock.verticalLimit(),lockBody,lock.allowHeadRotation(),lock.smoothCamera(),lock.allowBackLook());
            // Positions are written for a north-facing model, like collision boxes.
            Box at = new Box(p.x(), p.y(), p.z(), p.x(), p.y(), p.z()).rotate(turns(facing));
            FormzSeat seat = new FormzSeat(FormzContent.seatType(), level);
            seat.setPos(pos.getX() + at.minX(), pos.getY() + at.minY(), pos.getZ() + at.minZ());
            seat.setup(this, pos, facing, i, facing.toYRot() + (float) point.rotation(), appliedLock);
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
        builder.add(FACING,STRUCTURE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(STRUCTURE,size().multi()?1:0);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.or(shapes.outline().get(state.getValue(FACING)), collisionAt(state, level, pos));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return collisionAt(state, level, pos);
    }

    private VoxelShape collisionAt(BlockState state, BlockGetter level, BlockPos pos) {
        VoxelShape result = shapes.collision().get(state.getValue(FACING));
        if (structureCollision.isEmpty()) return result;
        int cellX = 0, cellY = 0, cellZ = 0;
        if (state.getValue(STRUCTURE) == 2 && level.getBlockEntity(pos) instanceof FormzStructureEntity part
                && part.anchor() != null) {
            var cell = part.localCell(pos);
            cellX = cell.x(); cellY = cell.y(); cellZ = cell.z();
        }
        int turn = turns(state.getValue(FACING));
        // Outer cells also carry the parts that hang over the side of the footprint.
        StructureSize size = size();
        double side = StructureSize.OVERHANG;
        double fromX = cellX == 0 ? -side : cellX, fromZ = cellZ == 0 ? -side : cellZ;
        double toX = cellX + 1 + (cellX == size.width() - 1 ? side : 0);
        double toZ = cellZ + 1 + (cellZ == size.depth() - 1 ? side : 0);
        for (Box box : structureCollision) {
            double minX = Math.max(box.minX(), fromX), minY = Math.max(box.minY(), cellY), minZ = Math.max(box.minZ(), fromZ);
            double maxX = Math.min(box.maxX(), toX), maxY = Math.min(box.maxY(), cellY + 1), maxZ = Math.min(box.maxZ(), toZ);
            if (minX < maxX && minY < maxY && minZ < maxZ) {
                Box local = new Box(minX - cellX, minY - cellY, minZ - cellZ,
                        maxX - cellX, maxY - cellY, maxZ - cellZ);
                result = Shapes.or(result, shape(local.rotate(turn)));
            }
        }
        return result;
    }
    @Override protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return shapes.interaction().get(state.getValue(FACING));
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
