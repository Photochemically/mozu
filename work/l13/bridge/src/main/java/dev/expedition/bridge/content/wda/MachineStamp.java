package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import java.util.*;

/** Server-only, beside (never inside) the native inventory. Match machine
 * family and inventory bank as well as the physical slot and the run. */
record MachineStamp(Bank bank,BeltStamp ticket) {
    static final String KEY="expedition_bridge:machine_v1";
    enum Bank {
        BASIN_SIDE("Overflow"),BASIN_IN("InputItems"),BASIN_OUT("OutputItems"),MILL_IN("InputInventory"),MILL_OUT("OutputInventory"),
        CRUSH("Inventory"),SAW("Inventory"),TUNNEL("StackToDistribute");
        RewardReceipts.Action resume(){
            return switch(this){
                case BASIN_IN,BASIN_OUT,BASIN_SIDE -> RewardReceipts.Action.RESUME_BASIN;
                case MILL_IN,MILL_OUT -> RewardReceipts.Action.RESUME_MILL;
                case TUNNEL -> RewardReceipts.Action.RESUME_TUNNEL;
                case CRUSH -> RewardReceipts.Action.RESUME_CRUSH;
                case SAW -> RewardReceipts.Action.RESUME_SAW;
            };
        }
        final String tag;
        Bank(String tag){this.tag=tag;}
        boolean matches(CompoundTag data,int slots,int index,CompoundTag actual){
            if(index<0||index>=slots||slots>64||actual.isEmpty())return false;
            if(this==BASIN_SIDE){
                var list=data.getList(tag,Tag.TAG_COMPOUND);
                return list.size()==slots&&list.getCompound(index).equals(actual);
            }
            var buffer=data.getCompound(tag);
            if(this==TUNNEL)return slots==1&&buffer.equals(actual);
            var entries=buffer.getList("Items",Tag.TAG_COMPOUND);
            if(buffer.getInt("Size")!=slots||entries.isEmpty()||entries.size()>slots)return false;
            var seen=new BitSet(slots);boolean found=false;
            for(int i=0;i<entries.size();i++){
                var n=entries.getCompound(i);
                if(!n.contains("Slot",Tag.TAG_INT))return false;
                int slot=n.getInt("Slot");
                if(slot<0||slot>=slots||seen.get(slot))return false;
                seen.set(slot);
                if(slot==index){
                    var copy=n.copy();copy.remove("Slot");
                    if(!actual.equals(copy))return false;
                    found=true;
                }
            }
            return found;
        }
    }
    CompoundTag save(){
        var tag=new CompoundTag();
        tag.putString("Bank",bank.name());tag.put("Proof",ticket.save());return tag;
    }
    static List<MachineStamp> read(ListTag tags,Set<Bank> allowed){
        if(tags.isEmpty()||tags.size()>64)throw new IllegalArgumentException("Invalid machine ticket count");
        var slots=new EnumMap<Bank,BitSet>(Bank.class);var ids=new HashSet<Integer>();
        var result=new ArrayList<MachineStamp>();
        for(int i=0;i<tags.size();i++){
            var n=tags.getCompound(i);
            var bank=Bank.valueOf(n.getString("Bank"));
            var proof=BeltStamp.read(n.getCompound("Proof"));
            var occupied=slots.computeIfAbsent(bank,k->new BitSet(64));
            var entry=new MachineStamp(bank,proof);
            if(!allowed.contains(bank)||!entry.save().equals(n)||proof.index()>=64||occupied.get(proof.index())
                    ||!ids.add(proof.bundle()))throw new IllegalArgumentException("Invalid machine slot");
            occupied.set(proof.index());result.add(entry);
        }
        return result;
    }
}
