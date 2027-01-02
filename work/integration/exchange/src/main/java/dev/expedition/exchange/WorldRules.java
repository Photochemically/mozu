package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.WorldChapter.Mark;

final class WorldRules {
    static final String SHADE="expedition_afterglow", RELIC="expedition_weightless_echo";
    static Mark boss(boolean guardian,boolean overworld,boolean netherOrEnd,boolean credited){
        if(!credited)return null;
        if(guardian)return overworld?Mark.SEA:null;
        return overworld || netherOrEnd?Mark.ASH:null;
    }
    record Bonus(Mark mark,int seconds){}
    static Bonus bonus(FieldRation ration,WorldChapter state){
        var bonus=switch(ration){
            case MINE -> new Bonus(Mark.NAME,45);
            case DIVE -> new Bonus(Mark.SEA,60);
            case PATH -> new Bonus(Mark.END,30);
            case RUIN -> new Bonus(Mark.ASH,20);
        };
        return state.has(bonus.mark())?bonus:null;
    }
    static boolean improves(int level,int ticks,int seconds){
        return level==0 && ticks>=0 && ticks<seconds*20;
    }
    static boolean mark(CompoundTag tag){
        if(tag.contains(SHADE))return false;
        tag.putByte(SHADE,(byte)1);
        return true;
    }
    static boolean shade(CompoundTag tag){
        return tag.contains(SHADE,Tag.TAG_BYTE) && (tag.getByte(SHADE)==1 || tag.getByte(SHADE)==2);
    }
    static boolean outside(double x,double z){
        return Double.isFinite(x) && Double.isFinite(z) && x*x+z*z>=1024.0*1024.0;
    }
    static boolean faded(CompoundTag tag){return shade(tag) && tag.getByte(SHADE)==2;}
    static boolean fade(CompoundTag tag,float hp,float max,float hit){
        if(!shade(tag) || tag.getByte(SHADE)!=1 || !(hit>0 && hit<hp && hp<=max && hp-hit<=max*.5f))return false;
        tag.putByte(SHADE,(byte)2);
        return true;
    }
    static boolean take(CompoundTag tag){
        if(!shade(tag))return false;
        tag.putByte(SHADE,(byte)3);
        return true;
    }
    static boolean relic(CompoundTag tag){
        return tag!=null && tag.contains(RELIC,Tag.TAG_BYTE) && tag.getByte(RELIC)==1;
    }
    enum Power {
        TIDE(Mark.SEA,30), CINDER(Mark.ASH,45), DRIFT(Mark.END,45);
        final Mark mark;
        final int seconds;
        Power(Mark mark,int seconds){this.mark=mark;this.seconds=seconds;}
        boolean available(WorldChapter state,boolean crouching,boolean submerged,boolean burning){
            if(!state.has(mark))return false;
            return switch(this){
                case TIDE -> crouching && submerged;
                case CINDER -> crouching && burning;
                case DRIFT -> true;
            };
        }
        int delay(WorldChapter state){return this==DRIFT?cooldown(state):seconds;}
    }
    static int cooldown(WorldChapter state){return state.resonance()?25:45;}
}
