package dev.expedition.exchange;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Survey cells are computed without looking at blocks or loading a neighbouring chunk. */
final class LimboSurvey {
    private LimboSurvey(){}
    static final String KEY="expedition_exchange:limbo_folio";
    static final int SIZE=32, ALL=7, SEAL=8, DEADLINE=60;
    static final Catalog.Node BOOK=new Catalog.Node("limbo_folio","边狱 · 同行簿",
        List.of(List.of("expedition:limbo_folio")),new Catalog.Bundle("minecraft:written_book",1),
        new Catalog.Bundle("minecraft:written_book",1));

    enum Kind {
        MOTH(1,"灯腹蛾","灯芯灰","复写时为第一张缺注的书页补上异象名"),
        HART(2,"丧铃鹿","铜铃舌","校对中有一次五拍吻合也算通过"),
        GUEST(4,"跟脚客","回头针","查看本次抵达边狱的方位与距离");
        final int bit;
        final String name,relic,power;
        Kind(int bit,String name,String relic,String power){
            this.bit=bit;this.name=name;this.relic=relic;this.power=power;
        }
        boolean found(int flags){return flags>=0 && (flags&bit)!=0;}
    }
    record Cell(int x,int z){
        static Cell at(int x,int z){return new Cell(Math.floorDiv(x,SIZE),Math.floorDiv(z,SIZE));}
        Kind kind(long seed){
            // The row changes with Z and the world. Both missing species remain reachable east or west.
            long h=seed+0x9e3779b97f4a7c15L*z;
            h=(h^(h>>>30))*0xbf58476d1ce4e5b9L;
            h=(h^(h>>>27))*0x94d049bb133111ebL;
            h^=h>>>31;
            int index=(int)Math.floorMod(Math.floorMod(h,3L)+((h&1)==0?x:-x),3L);
            return Kind.values()[index];
        }
        String bearings(long seed,int mask){
            StringBuilder text=new StringBuilder();
            for(int step:new int[]{1,-1}){
                Kind k=new Cell(x+step,z).kind(seed);
                if(!k.found(mask)){
                    if(text.length()>0)text.append("，");
                    int start=(x+step)*SIZE;
                    text.append(k.name).append(step>0?" 向东 X ":" 向西 X ").append(start).append("～").append(start+SIZE-1);
                }
            }
            return text.toString();
        }
    }
    static int read(CompoundTag tag){
        if(tag==null)return -1;
        if(!tag.contains(KEY))return 0;
        if(!tag.contains(KEY,Tag.TAG_INT))return -1;
        int flags=tag.getInt(KEY);
        return (flags>=0 && flags<=ALL)||flags==(ALL|SEAL)?flags:-1;
    }
    static boolean record(CompoundTag tag,Kind kind){
        int old=read(tag);
        if(old<0 || kind.found(old))return false;
        tag.putInt(KEY,old|kind.bit);
        return true;
    }
    static boolean complete(int mask){return mask>=0 && (mask&ALL)==ALL;}
    static boolean imprint(CompoundTag tag){
        if(read(tag)!=ALL)return false;
        tag.putInt(KEY,ALL|SEAL);
        return true;
    }
    static String heading(double dx,double dz){
        long distance=Math.round(Math.hypot(dx,dz));
        if(distance<2)return "就在脚下附近";
        String[] directions={"南","东南","东","东北","北","西北","西","西南"};
        return directions[Math.floorMod(Math.round(Math.atan2(dx,dz)*4/Math.PI),8)]+"方约 "+distance+" 格";
    }
    /** One activation per continuous hold. A menu, jump or loss of the book interrupts it. */
    static final class Reading {
        private int held;
        void consume(){held=8;}
        boolean ready(boolean reading){
            if(!reading){held=0;return false;}
            if(held>=8)return false;
            return ++held==8;
        }
    }
    record Input(double x,double y,double z,float yaw,float pitch,boolean standing,boolean crouch,boolean light,boolean empty){}
    enum Outcome { ACTIVE, FOUND, EXPIRED, OUTSIDE, CAUGHT }
    static final class Observation {
        final Kind kind;
        final Input origin;
        private int age,progress,phase,closing;
        private Outcome result=Outcome.ACTIVE;
        Observation(Kind kind,Input origin){ this.kind=kind;this.origin=origin; }
        int phase(){return phase;}
        int age(){return age;}
        int left(){return (DEADLINE-age+3)/4;}
        int closing(){return closing;}
        boolean low(){return phase==0 || phase==2;}
        String prompt(){
            return switch(kind){
                case MOTH -> phase==0?"主手举火把或提灯，等它靠近":"收起灯，主手留空，等它落下";
                case HART -> low()?"低铃 · 潜行，保持一秒":"高铃 · 起身，保持一秒";
                case GUEST -> phase==0?"背对它，等它靠近":"立刻转回正面，盯住它一秒";
            };
        }
        Outcome step(Input s){
            if(result!=Outcome.ACTIVE)return result;
            double dx=s.x-origin.x,dy=s.y-origin.y,dz=s.z-origin.z;
            if(dx*dx+dy*dy+dz*dz>36)return result=Outcome.OUTSIDE;
            age++;
            double facing=Math.cos(Math.toRadians(s.yaw-origin.yaw));
            boolean right=s.standing && switch(kind){
                case MOTH -> phase==0?s.light:s.empty;
                case HART -> s.crouch==low();
                case GUEST -> phase==0?facing<=-0.7:facing>=0.7 && Math.abs(s.pitch)<=45;
            };
            int need=kind==Kind.HART || phase>0?4:6;
            if(right)progress++;else progress=0;
            if(kind==Kind.GUEST && phase==1 && !right && ++closing>=16)return result=Outcome.CAUGHT;
            if(progress>=need){
                phase++; progress=0;
                if(phase==(kind==Kind.HART?3:2))return result=Outcome.FOUND;
            }
            if(age>=DEADLINE)return result=Outcome.EXPIRED;
            return result;
        }
    }
}
