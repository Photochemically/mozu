package dev.expedition.bridge.worldgen;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;

/** Coordinates in the pinned rigid mini_ferma template. Only original entities in paired or approved settlement generation get a stamp. */
public record FarmSite(BlockPos origin,Rotation rotation) {
    public static final String FARM="expedition_bridge:c1_v1", FARMER="expedition_bridge.c1_farmer";
    public static final String SPIRIT="born_in_chaos_v1:pumpkin_spirit";
    static final String SPIRIT_TAG="expedition_bridge.c1_spirit";
    static final BlockPos FARMER_POS=new BlockPos(12,2,4),SPIRIT_POS=new BlockPos(7,1,10);
    public BlockPos at(int x,int y,int z){return origin.offset(new BlockPos(x,y,z).rotate(rotation));}
    BlockPos station(){return at(9,1,4);}
    BlockPos home(){return at(13,2,9);}
    BlockPos crate(){return at(11,2,9);}
    BlockPos water(){return at(4,0,6);}
    static boolean tilled(int x,int z){
        return x>=2&&x<=6&&z>=3&&z<=10&&!(z==3&&(x==2||x==4))&&!(z==6&&x==4);
    }
    private BlockPos local(BlockPos at){
        return at.subtract(origin).rotate(switch(rotation){
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        });
    }
    boolean workingArea(BlockPos at){
        var cell=local(at);
        return cell.getX()>=0&&cell.getX()<18&&cell.getZ()>=0&&cell.getZ()<13
                &&cell.getY()>=1&&cell.getY()<=4;
    }
    public boolean crop(BlockPos at){
        if(at==null||at.getY()!=origin.getY()+1)return false;
        var local=local(at);
        return tilled(local.getX(),local.getZ());
    }
    public static FarmSite read(CompoundTag data){
        var tag=data.getCompound(FARM);
        int[] o=tag.getIntArray("origin");
        if(o.length!=3)return null;
        try{return new FarmSite(new BlockPos(o[0],o[1],o[2]),Rotation.valueOf(tag.getString("rotation")));}
        catch(IllegalArgumentException bad){return null;}
    }
    static boolean original(CompoundTag brain,String key,int... coords){
        var value=brain.getCompound(key).getCompound("value");
        if(!"minecraft:overworld".equals(value.getString("dimension")))return false;
        if(value.contains("pos",Tag.TAG_INT_ARRAY))return Arrays.equals(coords,value.getIntArray("pos"));
        var list=value.getList("pos",Tag.TAG_INT);
        return list.size()==3&&list.getInt(0)==coords[0]&&list.getInt(1)==coords[1]&&list.getInt(2)==coords[2];
    }
    /** Copy-on-write. Never write a guessed POI, reset trades or claim the bed on behalf of the resident. */
    CompoundTag stamp(CompoundTag current,BlockPos local,boolean routed){
        boolean farmer=FARMER_POS.equals(local)&&current.getString("id").equals("minecraft:villager")
                &&current.getCompound("VillagerData").getString("profession").equals("minecraft:farmer");
        if(!farmer&&!(SPIRIT_POS.equals(local)&&current.getString("id").equals(SPIRIT)))return current;
        if(current.contains("ForgeData")&&!current.contains("ForgeData",Tag.TAG_COMPOUND)
                ||current.getCompound("ForgeData").contains(FARM)
                ||current.contains("Tags")&&(!(current.get("Tags") instanceof ListTag tags)
                    ||!tags.isEmpty()&&tags.getElementType()!=Tag.TAG_STRING))return current;
        var copy=current.copy();
        var data=copy.getCompound("ForgeData");
        var mark=new CompoundTag();
        mark.putIntArray("origin",new int[]{origin.getX(),origin.getY(),origin.getZ()});
        mark.putString("rotation",rotation.name());
        mark.putBoolean("routed",routed);
        if(farmer){
            var memories=copy.getCompound("Brain").getCompound("memories");
            boolean job=original(memories,"minecraft:job_site",-5,4,305);
            boolean bed=original(memories,"minecraft:home",-1,5,310);
            mark.putBoolean("jobCleared",job&&routed);
            mark.putBoolean("homeCleared",bed&&routed);
            if(job&&routed)mark.putString("arrival","PENDING");
            if(job&&routed)memories.remove("minecraft:job_site");
            if(job&&bed&&routed)mark.putString("lodging","PENDING");
            if(bed&&routed)memories.remove("minecraft:home");
        }
        var tags=copy.getList("Tags",Tag.TAG_STRING);
        var label=StringTag.valueOf(farmer?FARMER:SPIRIT_TAG);
        if(!tags.contains(label))tags.add(label);
        copy.put("Tags",tags);
        data.put(FARM,mark);
        copy.put("ForgeData",data);
        return copy;
    }
}
