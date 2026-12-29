package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Personal charges. One collection across all sources per world tide. Never spend permanent discoveries. */
record LimboReserve(int stock,long last) {
    static final String KEY="expedition_exchange:limbo_crystals";
    static final int CAP=4;
    enum Source { HUNT, EYE, SILT }
    enum Status { READY, INVALID, CLOCK, COLLECTED, FULL, NEED_RELIC }
    static LimboReserve read(CompoundTag tag){
        if(tag==null)return null;
        if(!tag.contains(KEY))return new LimboReserve(0,-1);
        if(!tag.contains(KEY,Tag.TAG_COMPOUND))return null;
        var data=tag.getCompound(KEY);
        if(data.size()!=2 || !data.contains("stock",Tag.TAG_INT) || !data.contains("last",Tag.TAG_LONG))return null;
        int stock=data.getInt("stock");
        long last=data.getLong("last");
        return stock<0 || stock>CAP || last<0?null:new LimboReserve(stock,last);
    }
    static Status status(CompoundTag tag,LimboTide.Kind kind,long now){
        var balance=read(tag);
        int relics=LimboTide.read(tag);
        if(balance==null || relics<0 || now<0)return Status.INVALID;
        if(balance.last>Math.floorDiv(now,LimboTide.PERIOD))return Status.CLOCK;
        if(!kind.earned(relics))return Status.NEED_RELIC;
        if(balance.stock>=CAP)return Status.FULL;
        return balance.last==Math.floorDiv(now,LimboTide.PERIOD)?Status.COLLECTED:Status.READY;
    }
    private void write(CompoundTag tag){
        var data=new CompoundTag();
        data.putInt("stock",stock);
        data.putLong("last",last);
        tag.put(KEY,data);
    }
    static int gain(CompoundTag tag,LimboTide.Kind kind,long now,Source source){
        if(status(tag,kind,now)!=Status.READY)return 0;
        int before=read(tag).stock;
        int added=Math.min(CAP-before,source==Source.EYE?2:1);
        new LimboReserve(before+added,Math.floorDiv(now,LimboTide.PERIOD)).write(tag);
        return added;
    }
    static boolean canSpend(CompoundTag tag,long now){
        var b=read(tag);
        return b!=null && b.stock>0 && b.last<=Math.floorDiv(now,LimboTide.PERIOD) && LimboTide.read(tag)>0;
    }
    static boolean spend(CompoundTag tag,long now){
        if(!canSpend(tag,now))return false;
        var b=read(tag);
        new LimboReserve(b.stock-1,b.last).write(tag);
        return true;
    }
}
