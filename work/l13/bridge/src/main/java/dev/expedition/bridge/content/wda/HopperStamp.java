package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import com.google.gson.JsonObject;
import java.util.*;

/** Private server position plus a public, anonymous snapshot of custody. */
record HopperStamp(String run,int epoch,long pos,int slot,Stock stock,List<Receiver> receivers) {
    HopperStamp(String run,int epoch,long pos,int slot,Stock stock){this(run,epoch,pos,slot,stock,List.of());}
    // Private only. A new chest of the same type at the same address is not a receipt.
    record Receiver(long block,UUID token,int held){
        Receiver{if(token==null||held<1||held>65536)throw new IllegalArgumentException("Invalid receiver");}
        CompoundTag save(){
            var row=new CompoundTag();row.putLong("Block",block);row.putUUID("Token",token);row.putInt("Held",held);return row;
        }
    }
    static final String KEY="expedition_bridge:hopper_v1";
    record Stock(String host,int through,int left,DrainPlan plan,List<Integer> delivered) {
        Stock(String host,int through,int left,DrainPlan plan){this(host,through,left,plan,List.of());}
        int sent(){return delivered.stream().mapToInt(Integer::intValue).sum();}
        boolean follows(List<Integer> counts){
            if(counts.size()<delivered.size())return false;
            for(int i=0;i<delivered.size();i++)if(delivered.get(i)>counts.get(i))return false;
            return true;
        }
        Stock {
            delivered=List.copyOf(delivered);
            if(delivered.size()>8||delivered.stream().anyMatch(n->n<1||n>=64)
                    ||delivered.stream().mapToInt(Integer::intValue).sum()+left>64)
                throw new IllegalArgumentException("Invalid delivered quantities");
            if(!Cargo.vanilla(host)||through<1||through>=RewardReceipts.MAX||left<1||left>64||!plan.targets().isEmpty()
                    ||plan.receipts().get(plan.receipts().size()-1)>through)throw new IllegalArgumentException("Invalid custody");
        }
        CompoundTag save(){
            var tag=plan.save();
            if(!delivered.isEmpty())tag.putIntArray("Delivered",delivered.stream().mapToInt(Integer::intValue).toArray());
            tag.putString("Host",host);tag.putInt("Through",through);tag.putInt("Left",left);
            return tag;
        }
        static Stock read(CompoundTag tag){
            var n=tag.copy();n.remove("Host");n.remove("Through");n.remove("Left");n.remove("Delivered");
            var row=new Stock(tag.getString("Host"),tag.getInt("Through"),tag.getInt("Left"),DrainPlan.read(n),Arrays.stream(tag.getIntArray("Delivered")).boxed().toList());
            if(!row.save().equals(tag))throw new IllegalArgumentException("Invalid stock");
            return row;
        }
        void report(JsonObject n){
            if(!delivered.isEmpty()){
                var rows=new com.google.gson.JsonArray();delivered.forEach(rows::add);n.add("delivered",rows);
            }
            plan.report(n);n.addProperty("host",host);n.addProperty("through",through);n.addProperty("left",left);
        }
    }
    HopperStamp {
        receivers=List.copyOf(receivers);
        var blocks=new HashSet<Long>();var tokens=new HashSet<UUID>();
        if(receivers.size()!=stock.delivered().size())throw new IllegalArgumentException("Missing receiver");
        for(int i=0;i<receivers.size();i++){
            var r=receivers.get(i);
            if(!blocks.add(r.block)||!tokens.add(r.token)||r.block==pos||r.held<stock.delivered().get(i))
                throw new IllegalArgumentException("Ambiguous receiver");
        }
        if(!run.matches("[0-9a-f]{16}")||epoch<0||epoch==Integer.MAX_VALUE||slot<0||slot>=5)
            throw new IllegalArgumentException("Invalid hopper");
    }
    CompoundTag save(){
        var n=new CompoundTag();n.putString("Run",run);
        if(!receivers.isEmpty()){
            var rows=new ListTag();for(var receiver:receivers)rows.add(receiver.save());n.put("Receivers",rows);
        }n.putLong("Pos",pos);
        n.putInt("Epoch",epoch);n.putInt("Slot",slot);n.put("Stock",stock.save());return n;
    }
    static List<HopperStamp> read(ListTag list){
        if(list.isEmpty()||list.size()>5)throw new IllegalArgumentException("Invalid hopper size");
        var slots=new BitSet(5);var loads=new HashSet<Integer>();var result=new ArrayList<HopperStamp>();
        for(int i=0;i<list.size();i++){
            var n=list.getCompound(i);
            var rows=n.getList("Receivers",Tag.TAG_COMPOUND);var destinations=new ArrayList<Receiver>();
            if(rows.size()>8)throw new IllegalArgumentException("Too many receivers");
            for(int z=0;z<rows.size();z++){
                var row=rows.getCompound(z);
                destinations.add(new Receiver(row.getLong("Block"),row.getUUID("Token"),row.getInt("Held")));
            }
            var proof=new HopperStamp(n.getString("Run"),n.getInt("Epoch"),n.getLong("Pos"),n.getInt("Slot"),
                    Stock.read(n.getCompound("Stock")),destinations);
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
