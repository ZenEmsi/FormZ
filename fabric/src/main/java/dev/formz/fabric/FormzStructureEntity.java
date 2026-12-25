package dev.formz.fabric;

import dev.formz.core.content.StructureSize;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import java.util.UUID;

/** Persistent membership. A UUID prevents cleanup from touching a newer structure. */
public final class FormzStructureEntity extends BlockEntity {
    private static final ThreadLocal<Boolean> REMOVING=ThreadLocal.withInitial(()->false);
    private BlockPos anchor;
    private UUID identity;
    private StructureSize size=StructureSize.SINGLE;

    public FormzStructureEntity(BlockPos pos, BlockState state) {
        super(FormzContent.structureType(),pos,state);
    }
    void link(BlockPos anchor, UUID identity, StructureSize size) {
        this.anchor=anchor.immutable(); this.identity=identity; this.size=size; setChanged();
    }
    BlockPos anchor() { return anchor; }
    StructureSize.Cell localCell(BlockPos pos) {
        int dx = pos.getX() - anchor.getX(), dz = pos.getZ() - anchor.getZ();
        int turn = turns();
        int x = switch (turn) { case 1 -> dz; case 2 -> -dx; case 3 -> -dz; default -> dx; };
        int z = switch (turn) { case 1 -> -dx; case 2 -> -dz; case 3 -> dx; default -> dz; };
        return new StructureSize.Cell(x, pos.getY() - anchor.getY(), z);
    }
    boolean validAnchor(Level level) {
        return anchor!=null && level.hasChunkAt(anchor) && matches(level.getBlockEntity(anchor));
    }
    private boolean matches(Object other) {
        return other instanceof FormzStructureEntity e && identity!=null && identity.equals(e.identity);
    }
    @Override protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        if(anchor!=null && identity!=null) {
            out.putLong("anchor",anchor.asLong()); out.putString("identity",identity.toString());
            out.putInt("width",size.width()); out.putInt("height",size.height()); out.putInt("depth",size.depth());
        }
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        try {
            identity=UUID.fromString(in.getStringOr("identity",""));
            anchor=BlockPos.of(in.getLongOr("anchor",worldPosition.asLong()));
            size=new StructureSize(in.getIntOr("width",1),in.getIntOr("height",1),in.getIntOr("depth",1));
        } catch(IllegalArgumentException invalid) { identity=null; anchor=null; size=StructureSize.SINGLE; }
    }
    private int turns() {
        Direction facing=getBlockState().getValue(FormzBlock.FACING);
        return switch(facing) { case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0; };
    }
    /** Remove only loaded members with this identity. Unloaded members self-clean on tick. */
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos,state);
        if(level==null || level.isClientSide() || anchor==null || identity==null || REMOVING.get()) return;
        REMOVING.set(true);
        try {
            for(var cell:size.cells(turns())) {
                BlockPos p=anchor.offset(cell.x(),cell.y(),cell.z());
                if(p.equals(pos) || !level.hasChunkAt(p)) continue;
                if(matches(level.getBlockEntity(p))) level.setBlock(p,Blocks.AIR.defaultBlockState(),3);
            }
        } finally { REMOVING.remove(); }
    }
    static void tick(Level level, BlockPos pos, BlockState state, FormzStructureEntity entity) {
        if(level.isClientSide() || (level.getGameTime()+pos.asLong())%100!=0) return;
        if(entity.anchor==null || entity.identity==null) {
            level.setBlock(pos,Blocks.AIR.defaultBlockState(),3); return;
        }
        if(!level.hasChunkAt(entity.anchor)) return;
        if(!entity.matches(level.getBlockEntity(entity.anchor))) {
            level.setBlock(pos,Blocks.AIR.defaultBlockState(),3); return;
        }
        if(!pos.equals(entity.anchor)) return;
        for(var cell:entity.size.cells(entity.turns())) {
            BlockPos p=entity.anchor.offset(cell.x(),cell.y(),cell.z());
            if(level.hasChunkAt(p) && !entity.matches(level.getBlockEntity(p))) {
                level.setBlock(pos,Blocks.AIR.defaultBlockState(),3); return;
            }
        }
    }
}
