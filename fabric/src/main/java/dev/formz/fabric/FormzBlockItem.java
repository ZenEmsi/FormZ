package dev.formz.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import java.util.UUID;

/** Places a complete structure only after every secondary cell passes preflight. */
final class FormzBlockItem extends BlockItem {
    private final FormzBlock block;
    FormzBlockItem(FormzBlock block, Item.Properties properties) { super(block,properties); this.block=block; }
    private int turns(BlockState state) {
        return switch(state.getValue(FormzBlock.FACING)) {
            case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0;
        };
    }
    @Override protected boolean canPlace(BlockPlaceContext context, BlockState state) {
        if(!super.canPlace(context,state)) return false;
        var size=block.size();
        if(!size.multi()) return true;
        var level=context.getLevel(); var origin=context.getClickedPos(); var player=context.getPlayer();
        var collision=player==null?CollisionContext.empty():CollisionContext.of(player);
        BlockState part=state.setValue(FormzBlock.STRUCTURE,2);
        for(var cell:size.cells(turns(state))) {
            BlockPos pos=origin.offset(cell.x(),cell.y(),cell.z());
            if(pos.equals(origin)) continue;
            if(!level.isInWorldBounds(pos) || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.getBlockState(pos).isAir() || !level.isUnobstructed(part,pos,collision)) return false;
            if(player!=null && !player.mayUseItemAt(pos,context.getClickedFace(),context.getItemInHand())) return false;
        }
        return true;
    }
    @Override protected boolean placeBlock(BlockPlaceContext context, BlockState state) {
        if(!super.placeBlock(context,state)) return false;
        var level=context.getLevel(); var size=block.size();
        if(level.isClientSide() || !size.multi()) return true;
        BlockPos origin=context.getClickedPos();
        UUID id=UUID.randomUUID();
        if(!(level.getBlockEntity(origin) instanceof FormzStructureEntity main)) {
            level.setBlock(origin,Blocks.AIR.defaultBlockState(),3); return false;
        }
        main.link(origin,id,size);
        BlockState part=state.setValue(FormzBlock.STRUCTURE,2);
        for(var cell:size.cells(turns(state))) {
            BlockPos pos=origin.offset(cell.x(),cell.y(),cell.z());
            if(pos.equals(origin)) continue;
            if(!level.getBlockState(pos).isAir() || !level.setBlock(pos,part,3)) {
                level.setBlock(origin,Blocks.AIR.defaultBlockState(),3); return false;
            }
            if(level.getBlockEntity(pos) instanceof FormzStructureEntity entity) entity.link(origin,id,size);
            else {
                level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
                level.setBlock(origin,Blocks.AIR.defaultBlockState(),3); return false;
            }
        }
        return true;
    }
}
