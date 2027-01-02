package dev.expedition.exchange;

import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** The live crossing belongs to this body. Only a learned reply and the ending survive death. */
record EchoThread(UUID owner,BlockPos island,BlockPos shore) {
    static final String TRIP="expedition_exchange:echo_crossing";
    static final String MEMORY="expedition_exchange:seventh_step";
    private static final Set<String> FIELDS=Set.of("v","owner","end","limbo");
    enum Chapter { INVALID, UNHEARD, REPLIED, HOME }
    static Chapter chapter(CompoundTag book){
        if(book==null)return Chapter.INVALID;
        if(!book.contains(MEMORY))return Chapter.UNHEARD;
        if(!book.contains(MEMORY,Tag.TAG_BYTE))return Chapter.INVALID;
        return switch(book.getByte(MEMORY)){
            case 1 -> Chapter.REPLIED;
            case 2 -> Chapter.HOME;
            default -> Chapter.INVALID;
        };
    }
    static boolean learn(CompoundTag book,int marks){
        if(chapter(book)!=Chapter.UNHEARD || marks<1 || marks>7 && marks!=15)return false;
        book.putByte(MEMORY,(byte)1);
        return true;
    }
    static boolean finish(CompoundTag book,boolean personalWin){
        if(chapter(book)!=Chapter.REPLIED || !personalWin)return false;
        book.putByte(MEMORY,(byte)2);
        return true;
    }
    static int falling(Chapter stage,boolean won){return stage==Chapter.HOME && won?15:10;}
    static boolean outer(BlockPos p){
        return bounds(p) && p.getY()>=2 && p.getY()<=253 && WorldRules.outside(p.getX()+.5,p.getZ()+.5);
    }
    private static boolean bounds(BlockPos p){
        return p!=null && Math.abs((long)p.getX())<29999984 && Math.abs((long)p.getZ())<29999984;
    }
    boolean valid(){
        return owner!=null && outer(island) && bounds(shore) && shore.getY()>19 && shore.getY()<=253
            && Math.abs(shore.getX()-Math.floorDiv(island.getX(),4))<=160
            && Math.abs(shore.getZ()-Math.floorDiv(island.getZ(),4))<=160;
    }
    static EchoThread read(CompoundTag root,UUID id){
        if(root==null || !root.contains(TRIP,Tag.TAG_COMPOUND))return null;
        var tag=root.getCompound(TRIP);
        if(!tag.getAllKeys().equals(FIELDS) || !tag.contains("v",Tag.TAG_INT) || tag.getInt("v")!=1
                || !tag.hasUUID("owner") || !tag.getUUID("owner").equals(id)
                || !tag.contains("end",Tag.TAG_LONG) || !tag.contains("limbo",Tag.TAG_LONG))return null;
        var t=new EchoThread(id,BlockPos.of(tag.getLong("end")),BlockPos.of(tag.getLong("limbo")));
        return t.valid()?t:null;
    }
    boolean store(CompoundTag root){
        if(!valid() || root==null || root.contains(TRIP))return false;
        var tag=new CompoundTag();
        tag.putInt("v",1);tag.putUUID("owner",owner);
        tag.putLong("end",island.asLong());tag.putLong("limbo",shore.asLong());
        root.put(TRIP,tag);
        return true;
    }
    boolean release(CompoundTag root){
        if(!equals(read(root,owner)))return false;
        root.remove(TRIP);
        return true;
    }
}
