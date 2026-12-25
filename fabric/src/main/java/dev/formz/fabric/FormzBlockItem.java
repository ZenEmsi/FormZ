package dev.formz.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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
        if(!super.canPlace(context,state)) {
            obstruction(context, context.getClickedPos(), "Tidak cukup ruang untuk menempatkan konten ini.");
            return false;
        }
        var size=block.size();
        if(!size.multi()) return true;
        var level=context.getLevel(); var origin=context.getClickedPos(); var player=context.getPlayer();
        var collision=player==null?CollisionContext.empty():CollisionContext.of(player);
        BlockState part=state.setValue(FormzBlock.STRUCTURE,2);
        for(var cell:size.cells(turns(state))) {
            BlockPos pos=origin.offset(cell.x(),cell.y(),cell.z());
            if(pos.equals(origin)) continue;
            if(!level.isInWorldBounds(pos) || !level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)) {
                obstruction(context, pos, "Sebagian konten berada di luar area yang bisa dibangun."); return false;
            }
            if(!level.getBlockState(pos).isAir() || !level.isUnobstructed(part,pos,collision)) {
                obstruction(context, pos, "Terhalang di posisi " + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "."); return false;
            }
            if(player!=null && !player.mayUseItemAt(pos,context.getClickedFace(),context.getItemInHand())) {
                obstruction(context, pos, "Kamu tidak punya izin untuk menempatkan konten di posisi ini."); return false;
            }
        }
        return true;
    }
    private static void obstruction(BlockPlaceContext context, BlockPos pos, String message) {
        var player = context.getPlayer();
        if (player instanceof ServerPlayer serverPlayer) serverPlayer.sendOverlayMessage(Component.literal(message));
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
