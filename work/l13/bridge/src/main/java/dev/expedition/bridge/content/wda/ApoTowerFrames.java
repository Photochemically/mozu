package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BlockBounds;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureEntityInfo;
import net.minecraft.world.phys.Vec3;
import java.util.*;
import java.util.function.*;

final class ApoTowerFrames {
    interface Processor {
        StructureEntityInfo apply(StructureEntityInfo info,long seed);
    }

    record Frame(BlockPos anchor,Direction facing,CompoundTag item) {
        Frame {
            item=item.copy();
        }
        @Override public CompoundTag item() { return item.copy(); }

        Frame relocate(BlockPos origin,Rotation rotation,BlockBounds bounds) {
            var pos=anchor.rotate(rotation).offset(origin);
            var direction=rotation.rotate(facing);
            var backing=pos.relative(direction.getOpposite());
            if(!bounds.contains(pos.getX(),pos.getY(),pos.getZ()) ||
                    !bounds.contains(backing.getX(),backing.getY(),backing.getZ()))
                throw new IllegalStateException("Tower frame outside reservation");
            return new Frame(pos,direction,item);
        }
    }

    static boolean gem(CompoundTag item) {
        String id=item.getCompound("tag").getString("gem");
        return "apotheosis:gem".equals(item.getString("id")) && item.getByte("Count")==1
                && !id.isBlank() && ResourceLocation.tryParse(id)!=null;
    }

    static List<Frame> roll(CompoundTag template,long seed,Processor processor) {
        var entries=template.getList("entities",Tag.TAG_COMPOUND);
        if(entries.size()!=4)throw new IllegalArgumentException("Expected exactly four tower frames");
        var anchors=new HashSet<BlockPos>();
        var result=new ArrayList<Frame>();
        for(Tag entry:entries) {
            var entity=(CompoundTag)entry;
            var pos=entity.getList("pos",Tag.TAG_DOUBLE);
            var block=entity.getList("blockPos",Tag.TAG_INT);
            var tag=entity.getCompound("nbt").copy();
            var anchor=new BlockPos(block.getInt(0),block.getInt(1),block.getInt(2));
            int dir=tag.getByte("Facing");
            if(pos.size()!=3 || block.size()!=3 || !anchors.add(anchor) || dir<2 || dir>5 ||
                    !"minecraft:item_frame".equals(tag.getString("id")) || tag.contains("Item") ||
                    tag.getBoolean("Fixed") || tag.getBoolean("Invisible") || tag.contains("Passengers"))
                throw new IllegalArgumentException("Invalid original tower frame at "+anchor);
            var location=new Vec3(pos.getDouble(0),pos.getDouble(1),pos.getDouble(2));
            var info=processor.apply(new StructureEntityInfo(location,anchor,tag),seed ^ anchor.asLong());
            if(info==null || !anchor.equals(info.blockPos) || info.nbt.getByte("Facing")!=dir ||
                    !"minecraft:item_frame".equals(info.nbt.getString("id")) ||
                    !anchor.equals(new BlockPos(info.nbt.getInt("TileX"),info.nbt.getInt("TileY"),info.nbt.getInt("TileZ"))) ||
                    !gem(info.nbt.getCompound("Item")))
                throw new IllegalStateException("Apotheosis did not produce a valid dungeon gem at "+anchor);
            result.add(new Frame(anchor,Direction.from3DDataValue(dir),info.nbt.getCompound("Item")));
        }
        return List.copyOf(result);
    }

    // The four original frames are ordinary, visible, unfixed, with no preset items. Fresh
    // entities avoid importing the template's UUIDs, source dimension coordinates and yaw.
    static void attach(ServerLevel world,List<Frame> frames,BlockPos origin,Rotation rotation,BlockBounds bounds) {
        var staged=new ArrayList<ItemFrame>();
        var specs=new ArrayList<Frame>();
        for(var local:frames) {
            var spec=local.relocate(origin,rotation,bounds);
            var frame=new ItemFrame(world,spec.anchor(),spec.facing());
            boolean empty=spec.item().isEmpty();
            var item=empty?ItemStack.EMPTY:ItemStack.of(spec.item());
            if((!empty && item.isEmpty()) || !frame.survives())
                throw new IllegalStateException("Missing tower gem or backing at "+spec.anchor());
            if(!empty)frame.setItem(item,false);
            specs.add(spec);
            staged.add(frame);
        }
        attachBatch(staged,world::addFreshEntity,(i,frame)->{
            var spec=specs.get(i);
            return frame.isAddedToWorld() && !frame.isRemoved() && frame.level()==world
                    && world.getEntity(frame.getUUID())==frame && spec.anchor().equals(frame.getPos())
                    && spec.facing()==frame.getDirection() && !frame.isInvisible() && frame.survives()
                    && (spec.item().isEmpty()?frame.getItem().isEmpty():spec.item().equals(frame.getItem().serializeNBT()));
        },frame->{
            // Never discard a different entity occupying the same UUID.
            if(frame.isAddedToWorld() || world.getEntity(frame.getUUID())==frame)frame.discard();
        });
    }

    // A later join listener can invalidate an earlier frame. Recheck the full batch before
    // allowing the job to proceed. Cleanup is best effort, not a world-save transaction.
    static <T> void attachBatch(List<T> staged,Predicate<T> add,BiPredicate<Integer,T> valid,Consumer<T> discard) {
        if(staged.size()!=4)throw new IllegalArgumentException("Expected exactly four staged tower frames");
        int attempted=0;
        try {
            for(int i=0;i<staged.size();i++) {
                T frame=staged.get(i);
                attempted++;
                if(!add.test(frame) || !valid.test(i,frame))
                    throw new IllegalStateException("Rejected or changed tower frame #"+i);
            }
            for(int i=0;i<staged.size();i++) {
                if(!valid.test(i,staged.get(i)))
                    throw new IllegalStateException("Tower frame changed during batch #"+i);
            }
        } catch(RuntimeException failure) {
            for(int i=attempted-1;i>=0;i--) {
                try { discard.accept(staged.get(i)); }
                catch(RuntimeException cleanup) { if(cleanup!=failure)failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }
}
