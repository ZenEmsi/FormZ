package dev.formz.fabric;

import dev.formz.core.content.BodyLockConfig;
import dev.formz.core.sitting.BodyLock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * The invisible thing a player rides while sitting. It exists only while occupied. Minecraft refuses
 * riders on unsaveable entity types, so it can be saved; a seat loaded that way removes itself at once.
 * Body Lock is applied here on both sides: the client limits the camera, the server limits what it
 * accepts and shows to other players.
 */
public final class FormzSeat extends Entity {
    private static final EntityDataAccessor<Float> YAW = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> LEFT = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> RIGHT = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> VERTICAL = data(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> LOCKED = data(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> LOCK_BODY = data(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BACK_LOOK = data(EntityDataSerializers.BOOLEAN);

    private static <T> EntityDataAccessor<T> data(net.minecraft.network.syncher.EntityDataSerializer<T> type) {
        return SynchedEntityData.defineId(FormzSeat.class, type);
    }

    // Server only.
    private Block furniture;
    private BlockPos furniturePos;
    private Direction front = Direction.NORTH;
    private int index;

    // Each side tracks the last permitted yaw of its own passenger.
    private Entity rider;
    private float lastYaw;

    public FormzSeat(EntityType<? extends FormzSeat> type, Level level) {
        super(type, level);
    }

    void setup(Block block, BlockPos pos, Direction facing, int seat, float yaw, BodyLockConfig lock) {
        furniture = block;
        furniturePos = pos.immutable();
        front = facing;
        index = seat;
        getEntityData().set(YAW, yaw);
        getEntityData().set(LOCKED, lock.enabled());
        getEntityData().set(LEFT, lock.allowHeadRotation() ? (float) lock.leftLimit() : 0);
        getEntityData().set(RIGHT, lock.allowHeadRotation() ? (float) lock.rightLimit() : 0);
        getEntityData().set(VERTICAL, (float) lock.verticalLimit());
        getEntityData().set(LOCK_BODY, lock.lockBody());
        getEntityData().set(BACK_LOOK, lock.allowBackLook());
    }

    BlockPos furniturePos() {
        return furniturePos;
    }

    int index() {
        return index;
    }

    public float seatYaw() {
        return getEntityData().get(YAW);
    }

    private BodyLockConfig lock() {
        return new BodyLockConfig(getEntityData().get(LOCKED), getEntityData().get(LEFT), getEntityData().get(RIGHT),
                getEntityData().get(VERTICAL), getEntityData().get(LOCK_BODY), true, true,
                getEntityData().get(BACK_LOOK));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(YAW, 0f).define(LEFT, 90f).define(RIGHT, 90f).define(VERTICAL, 45f)
                .define(LOCKED, true).define(LOCK_BODY, true).define(BACK_LOOK, false);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) return;
        // Stands the player up when they leave, or the furniture is broken or replaced.
        if (getPassengers().isEmpty() || furniturePos == null
                || !level().getBlockState(furniturePos).is(furniture)) {
            ejectPassengers();
            discard();
        }
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction move) {
        super.positionRider(passenger, move);
        if (passenger != rider) {
            rider = passenger;
            lastYaw = seatYaw();
            passenger.setYRot(lastYaw);
            passenger.yRotO = lastYaw;
            passenger.setYHeadRot(lastYaw);
        }
        limit(passenger);
    }

    @Override
    public void onPassengerTurned(Entity passenger) {
        limit(passenger);
    }

    private void limit(Entity passenger) {
        BodyLockConfig lock = lock();
        if (lock.lockBody() && passenger instanceof LivingEntity living) {
            living.setYBodyRot(seatYaw());
        }
        if (!lock.enabled() || passenger != rider) return;
        float yaw = (float) BodyLock.clampYaw(lock, seatYaw(), lastYaw, passenger.getYRot());
        float correction = yaw - passenger.getYRot();
        if (Math.abs(correction) > 1.0e-4f) {
            passenger.setYRot(yaw);
            passenger.yRotO += correction;
            passenger.setYHeadRot(yaw);
        }
        lastYaw = yaw;
        float pitch = (float) BodyLock.clampPitch(lock, passenger.getXRot());
        if (pitch != passenger.getXRot()) {
            passenger.xRotO += pitch - passenger.getXRot();
            passenger.setXRot(pitch);
        }
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float scale) {
        return Vec3.ZERO;
    }

    /** In front of the furniture if there is room, otherwise on top of it. */
    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        if (furniturePos == null) return super.getDismountLocationForPassenger(passenger);
        // Step out from the seat's own column until past the furniture.
        BlockPos ahead = new BlockPos(getBlockX(), furniturePos.getY(), getBlockZ());
        for (int i = 0; i <= 6 && level().getBlockState(ahead).is(furniture); i++) ahead = ahead.relative(front);
        boolean clear = level().getBlockState(ahead).getCollisionShape(level(), ahead).isEmpty()
                && level().getBlockState(ahead.above()).getCollisionShape(level(), ahead.above()).isEmpty();
        return Vec3.atBottomCenterOf(clear ? ahead : furniturePos.above());
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {}

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {}
}
