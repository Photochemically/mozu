package dev.expedition.bridge.content.wda;

import java.util.*;
import java.lang.ref.WeakReference;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;

/** Only bind a basin's own deserialized input slots. Never persist the
 * handler, the level, the player's identity, or an undelivered pump offer. */
public final class TankRecovery {
    static final String KEY="expedition_bridge:input_liquid_v1";
    record Stamp(String run,int epoch,String host,long pos,int slot,int through,FluidBill.Lot lot){
        Stamp{
            if(!run.matches("[0-9a-f]{16}")||epoch<0||epoch==Integer.MAX_VALUE||!Cargo.vanilla(host)
                    ||slot<2||slot>3||through<lot.previous()||through>=RewardReceipts.MAX)
                throw new IllegalArgumentException("Invalid fluid stamp");
        }
        boolean matches(CompoundTag n){
            var tanks=n.getList("InputTanks",Tag.TAG_COMPOUND);
            if(tanks.size()!=2)return false;
            var data=tanks.getCompound(slot-2).getCompound("TankContent");
            return lot.fluid().equals(data.getString("FluidName"))&&data.contains("Amount",Tag.TAG_INT)
                    &&data.getInt("Amount")==lot.amount()&&!data.contains("Tag");
        }
        CompoundTag save(){
            var n=new CompoundTag();n.putString("Run",run);n.putInt("Epoch",epoch);n.putString("Host",host);
            n.putLong("Block",pos);n.putInt("Index",slot);n.putInt("Through",through);n.put("Lot",lot.save());return n;
        }
        static Stamp read(CompoundTag n){
            var s=new Stamp(n.getString("Run"),n.getInt("Epoch"),n.getString("Host"),n.getLong("Block"),
                    n.getInt("Index"),n.getInt("Through"),FluidBill.Lot.read(n.getCompound("Lot")));
            if(!s.save().equals(n))throw new IllegalArgumentException("Invalid saved liquid");
            return s;
        }
        boolean valid(BuildingDiscovery d,String dimension,long block,Object chunk){
            var book=d.rewards.receipts;
            if(!d.observing()||!run.equals(d.id)||!host.equals(dimension)||pos!=block
                    ||book.size()<through||!book.trail.unspent(host,lot))return false;
            if(epoch==d.epoch())return d.freight.chunks.claim(host,pos,chunk,KEY,save());
            return epoch+1==d.epoch()&&(lot.previous()>0||d.initialFillAtResume(through));
        }
    }
    private record Row(Stamp stamp,BasinWater.Mark mark){}
    private final List<Row> rows=new ArrayList<>();
    private TankRecovery(){}
    public static void write(BlockEntity tile,CompoundTag n,TankRecovery waiting){
        if(!(tile instanceof BasinFreight.Slots b))return;
        n.remove(KEY);
        if(tile.isRemoved()||!(tile.getLevel() instanceof ServerLevel l))return;
        var d=NaturalBuildings.pendingSave(l,waiting==null||waiting.rows.isEmpty()?null:
                waiting.rows.get(0).stamp.run());
        if(d==null)return;
        try{
            String host=l.dimension().location().toString();long pos=tile.getBlockPos().asLong();
            var store=b.expedition$fluids();if(!BasinWater.basin(store))return;
            var marks=d.freight.basins.water.ready.get(store);var data=new ListTag();
            if(marks!=null){
                for(var m:marks.values()){
                    var r=d.rewards.receipts;
                    if(!m.matches(store)||!r.trail.unspent(host,m.lot()))continue;
                    var s=new Stamp(d.id,d.epoch(),host,pos,m.slot(),r.size(),m.lot());
                    if(s.matches(n))data.add(s.save());
                }
            }else if(waiting!=null&&!d.observing()){
                for(var row:waiting.rows){
                    var s=row.stamp;
                    if(s.run.equals(d.id)&&s.epoch==d.epoch()&&s.host.equals(host)&&s.pos==pos
                            &&s.through<=d.rewards.receipts.size()&&d.rewards.receipts.trail.unspent(host,s.lot)
                            &&s.matches(n)&&row.mark.matches(store))data.add(s.save());
                }
            }
            if(!data.isEmpty())n.put(KEY,data);
        }catch(RuntimeException|LinkageError ignored){}
    }
    public static TankRecovery read(BlockEntity tile,CompoundTag n){
        if(!(tile instanceof BasinFreight.Slots b)||!n.contains(KEY))return null;
        try{
            var store=b.expedition$fluids();if(!BasinWater.basin(store))return null;
            var list=n.getList(KEY,Tag.TAG_COMPOUND);if(list.isEmpty()||list.size()>2)return null;
            var state=new TankRecovery();var slots=new HashSet<Integer>();var fluids=new HashSet<String>();
            for(int i=0;i<list.size();i++){
                var s=Stamp.read(list.getCompound(i));
                if(!slots.add(s.slot)||!fluids.add(s.lot.fluid())||!s.matches(n))return null;
                var mark=new BasinWater.Mark(s.slot,new WeakReference<>(store.getFluidInTank(s.slot)),s.lot);
                if(!mark.matches(store))return null;
                state.rows.add(new Row(s,mark));
            }
            return state;
        }catch(RuntimeException|LinkageError bad){return null;}
    }
    public boolean done(BlockEntity tile){
        if(tile.isRemoved()||!(tile instanceof BasinFreight.Slots b)||!(tile.getLevel() instanceof ServerLevel l))return true;
        var d=NaturalBuildings.tracking(l);if(d==null)return false;
        try{
            var pos=tile.getBlockPos();var chunk=l.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk==null||chunk.getBlockEntities().get(pos)!=tile)return true;
            var store=b.expedition$fluids();if(!BasinWater.basin(store))return true;
            var w=d.freight.basins.water;
            for(var row:rows){
                var s=row.stamp;
                if(!row.mark.matches(store)||!s.valid(d,l.dimension().location().toString(),pos.asLong(),chunk))continue;
                w.ready.computeIfAbsent(store,k->new HashMap<>()).putIfAbsent(s.slot,
                        new BasinWater.Mark(s.slot,row.mark.live(),s.lot.reload()));
            }
        }catch(RuntimeException|LinkageError bad){GroundSensors.skipped(d);}
        return true;
    }
}
