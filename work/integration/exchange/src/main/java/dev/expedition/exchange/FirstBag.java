package dev.expedition.exchange;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import static dev.expedition.exchange.FirstSteps.Good.*;

/** Only on request. The selected stack is already in items. Never count a free offhand as a loot slot. */
final class FirstBag {
    private FirstBag(){}
    static FirstSteps.Bag read(ServerPlayer p,boolean nearby){
        var b=new FirstSteps.Bag();
        for(var s:p.getInventory().items){
            if(s.isEmpty())b.add(SPACE,1);
            else collect(p,b,s);
        }
        for(var s:p.getInventory().offhand)collect(p,b,s);
        var head=p.getItemBySlot(EquipmentSlot.HEAD);
        if(SilentParts.key(head).equals("create:goggles"))collect(p,b,head);
        if(nearby)stations(p,b);
        return b;
    }
    private static void collect(ServerPlayer p,FirstSteps.Bag b,ItemStack s){
        if(s.isEmpty()||!RepairWatch.safe(s)||s.getCount()>64||s.getCount()>s.getMaxStackSize())return;
        var id=SilentParts.key(s);
        if(s.is(ItemTags.PICKAXES)||id.equals("create:goggles")||id.equals("minecraft:shield")){
            if(FieldWear.usable(s.copy()))b.add(id.equals("create:goggles")?GOGGLES:id.equals("minecraft:shield")?SHIELD:PICK,1);
            return;
        }
        var ration=FieldRation.of(id);
        if(ration!=null){
            if(Exchange.loaded.rations()&&CampMeal.matches(ration,s.copy(),p))b.add(MEAL,s.getCount());
        }else if(!s.hasTag())b.plain(id,s.getCount());
    }
    // Up to 75 positions in already loaded chunks. No claim of ownership, fuel, or accessibility.
    private static void stations(ServerPlayer p,FirstSteps.Bag b){
        var level=p.serverLevel();
        var center=p.blockPosition();
        var pos=new BlockPos.MutableBlockPos();
        int left=center.getX()-2,right=center.getX()+2,back=center.getZ()-2,front=center.getZ()+2;
        for(int cx=left>>4;cx<=right>>4;cx++)for(int cz=back>>4;cz<=front>>4;cz++){
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            if(chunk==null)continue;
            for(int x=Math.max(left,cx<<4);x<=Math.min(right,(cx<<4)+15);x++)
                for(int z=Math.max(back,cz<<4);z<=Math.min(front,(cz<<4)+15);z++)
                    for(int y=center.getY()-1;y<=center.getY()+1;y++){
                        if(level.isOutsideBuildHeight(y))continue;
                        var state=chunk.getBlockState(pos.set(x,y,z));
                        if(state.is(Blocks.CRAFTING_TABLE))b.add(BENCH,1);
                        if(state.is(Blocks.FURNACE))b.add(FURNACE,1);
                        if(b.has(BENCH)&&b.has(FURNACE))return;
                    }
        }
    }
}
