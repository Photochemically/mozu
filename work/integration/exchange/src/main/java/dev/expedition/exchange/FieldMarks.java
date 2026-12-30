package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.BlockPos;

/** The mark is a bearing to an old position. It never reads the destination or moves a player. */
final class FieldMarks {
    static final int TTL=12000;
    record Mark(String dimension,BlockPos pos,int since){}
    record Bearing(String arrow,int horizontal,int vertical){
        String text(){
            if(horizontal==0 && vertical==0)return "已到标记处";
            String along=horizontal==0?"同一列":arrow+" "+horizontal+" 格";
            return along+(vertical==0?" · 同高":vertical>0?" · 上方 "+vertical+" 格":" · 下方 "+(-vertical)+" 格");
        }
    }
    private static final String[] ARROWS={"↑","↗","→","↘","↓","↙","←","↖"};
    static Bearing bearing(BlockPos here,float yaw,BlockPos there){
        double dx=there.getX()-here.getX(),dz=there.getZ()-here.getZ();
        double angle=Math.toDegrees(Math.atan2(-dx,dz))-(yaw%360);
        int index=Math.floorMod((int)Math.floor((angle+22.5)/45.0),8);
        return new Bearing(ARROWS[index],(int)Math.round(Math.hypot(dx,dz)),there.getY()-here.getY());
    }
    private final Map<UUID,Mark> entries=new HashMap<>();
    void remember(UUID owner,String dimension,BlockPos pos,int tick){
        entries.put(owner,new Mark(dimension,pos.immutable(),tick));
    }
    Mark current(UUID owner,String dimension,int tick) {
        var mark=entries.get(owner);
        if(mark==null)return null;
        // Subtraction also works when the server tick counter wraps during these ten minutes.
        int age=tick-mark.since;
        if(age<0 || age>=TTL || !dimension.equals(mark.dimension)){
            entries.remove(owner);return null;
        }
        return mark;
    }
    boolean clear(UUID owner){return entries.remove(owner)!=null;}
    boolean empty(){return entries.isEmpty();}
    void reset(){entries.clear();}
}
