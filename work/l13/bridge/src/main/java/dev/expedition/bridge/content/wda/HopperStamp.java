package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import com.google.gson.JsonObject;
import java.util.*;

/** Private server position plus a public, anonymous snapshot of custody. */
record HopperStamp(String run,int epoch,long pos,int slot,Stock stock) {
    static final String KEY="expedition_bridge:hopper_v1";
    record Stock(String host,int through,int left,DrainPlan plan) {
        Stock {
            if(!Cargo.vanilla(host)||through<1||through>=RewardReceipts.MAX||left<1||left>64||!plan.targets().isEmpty()
                    ||plan.receipts().get(plan.receipts().size()-1)>through)throw new IllegalArgumentException("Invalid custody");
        }
        CompoundTag save(){
            var tag=plan.save();
            tag.putString("Host",host);tag.putInt("Through",through);tag.putInt("Left",left);
            return tag;
        }
        static Stock read(CompoundTag tag){
            var n=tag.copy();n.remove("Host");n.remove("Through");n.remove("Left");
            var row=new Stock(tag.getString("Host"),tag.getInt("Through"),tag.getInt("Left"),DrainPlan.read(n));
            if(!row.save().equals(tag))throw new IllegalArgumentException("Invalid stock");
            return row;
        }
        void report(JsonObject n){
            plan.report(n);n.addProperty("host",host);n.addProperty("through",through);n.addProperty("left",left);
        }
    }
    HopperStamp {
        if(!run.matches("[0-9a-f]{16}")||epoch<0||epoch==Integer.MAX_VALUE||slot<0||slot>=5)
            throw new IllegalArgumentException("Invalid hopper");
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putString("Run",run);n.putLong("Pos",pos);
        n.putInt("Epoch",epoch);n.putInt("Slot",slot);n.put("Stock",stock.save());return n;
    }
    static List<HopperStamp> read(ListTag list){
        if(list.isEmpty()||list.size()>5)throw new IllegalArgumentException("Invalid hopper size");
        var slots=new BitSet(5);var loads=new HashSet<Integer>();var result=new ArrayList<HopperStamp>();
        for(int i=0;i<list.size();i++){
            var n=list.getCompound(i);
            var proof=new HopperStamp(n.getString("Run"),n.getInt("Epoch"),n.getLong("Pos"),n.getInt("Slot"),
                    Stock.read(n.getCompound("Stock")));
            if(!proof.save().equals(n)||slots.get(proof.slot))throw new IllegalArgumentException("Invalid hopper slot");
            for(int id:proof.stock.plan.receipts())if(!loads.add(id))throw new IllegalArgumentException("Overlapping loads");
            slots.set(proof.slot);result.add(proof);
        }
        return result;
    }
    boolean matches(CompoundTag nativeTag,CompoundTag item){
        if(nativeTag.contains("LootTable")||!item.contains("Count",Tag.TAG_BYTE)||item.getByte("Count")!=stock.left)return false;
        var list=nativeTag.getList("Items",Tag.TAG_COMPOUND);
        if(list.isEmpty()||list.size()>5)return false;
        var seen=new BitSet(5);
        for(int i=0;i<list.size();i++){
            var n=list.getCompound(i);int key=n.getByte("Slot");
            if(!n.contains("Slot",Tag.TAG_BYTE)||key<0||key>=5||seen.get(key))return false;
            seen.set(key);
            if(key==slot){
                var copy=n.copy();copy.remove("Slot");
                if(!copy.equals(item))return false;
            }
        }
        return seen.get(slot);
    }
    boolean valid(BuildingDiscovery d,String dimension,long block,Object chunk){
        return d.observing()&&d.id.equals(run)&&stock.host.equals(dimension)&&pos==block
                &&(epoch+1==d.epoch()||epoch==d.epoch()&&d.freight.chunks.claim(dimension,pos,chunk,KEY,save()));
    }
}
