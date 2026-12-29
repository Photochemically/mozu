package dev.expedition.exchange;

import static dev.expedition.exchange.LimboTide.*;
import static dev.expedition.exchange.LimboEffect.*;

/** A purely horizontal weather report. Never infers a floor, a path, player eligibility or a future answer. */
final class LimboHorizon {
    private LimboHorizon(){}
    static final int REACH=8;
    record Edge(double x,double z,int dx,int dz,int cue,double distance){
        float yaw(){return LimboRole.facing(dx,dz);}
    }
    record View(LimboEffect air,int cue,int water,Edge edge){}
    static String legend(View v){
        String sign=switch(v.air){
            case HUSH,CINDER -> (v.air==HUSH?"横墨 · "+Kind.KNOCK.weather:"斜灰 · "+Kind.MIRROR.weather)
                +switch(v.cue){
                    case 1 -> "核心";
                    case 2 -> v.water==2?"潮眼":"涨潮浅滩";
                    case 3 -> v.water==1?"潮眼将开":"浅滩将涨";
                    default -> v.water==3?"余潮":v.water==0?"凝聚":"静区";
                };
            case SHORE -> switch(v.cue){
                case 0 -> "灯和铃 · "+LimboShore.Pair.BELL.title;
                case 1 -> "垂线和铃 · "+LimboShore.Pair.SHADOW.title;
                default -> "灯和垂线 · "+LimboShore.Pair.RETURN.title;
            };
            case LANDMARK -> switch(v.cue){
                case 0 -> "提灯 · "+LimboArchive.Site.PLATFORM.title;
                case 1 -> "悬钟 · "+LimboArchive.Site.BELFRY.title;
                default -> "散页 · "+LimboArchive.Site.STACKS.title;
            };
            case PORTENT -> ((v.cue&1)==0?"车窗 · "+LimboArchive.Site.TRAIN.title:
                "双线 · "+LimboArchive.Site.BORROWER.title)+(v.cue>=2?"即将停止入场":"");
            default -> throw new IllegalArgumentException("not a landscape");
        };
        if(v.edge==null)return sign;
        return sign+(v.edge.cue<2?"。红刺标出危险侧":"。双金纹标出即将涨潮或张开的区域");
    }
    private record Cell(Zone area,int water){
        boolean warning(){return water==1 || LimboShore.warning(area);}
        int risk(){return area.dangerous()?2:warning()?1:0;}
        int paint(){return area.region().kind()==Kind.KNOCK?0:1;}
    }
    private static Cell cell(long seed,int x,int z,long now){
        var area=LimboDrift.at(seed,x,z,now);
        int water=area.distance()==2?water(LimboDrift.eye(seed,area.region(),now),x,z):-1;
        return new Cell(area,water);
    }
    // Normal points into the dangerous side even after the observer crosses. The mark is wholly
    // inside the shared 32-block segment. No ray casts, biome queries, or loading adjacent chunks.
    private static Edge boundary(long seed,double x,double z,long now,Cell here){
        int bx=(int)Math.floor(x),bz=(int)Math.floor(z);
        int west=Math.floorDiv(bx,32)*32,north=Math.floorDiv(bz,32)*32;
        Edge best=null;
        for(int axis=0;axis<2;axis++){
            int face=axis==0?west:north;
            double along=axis==0?x:z;
            int out=along-face<16?-1:1;
            if(out>0)face+=32;
            double distance=Math.abs(along-face);
            if(distance>REACH)continue;
            int sample=face+(out>0?0:-1);
            Cell there=cell(seed,axis==0?sample:bx,axis==1?sample:bz,now);
            if(here.risk()==there.risk())continue;
            boolean inward=there.risk()>here.risk();
            Cell hot=inward?there:here;
            int cue=hot.paint()+(hot.warning()?2:0);
            if(best!=null && (cue/2>best.cue/2 || cue/2==best.cue/2 && distance>=best.distance))continue;
            int side=inward?out:-out;
            double centre=axis==0?north:west;
            double tangent=Math.max(centre+3,Math.min(centre+29,axis==0?z:x));
            best=new Edge(axis==0?face:tangent,axis==1?face:tangent,
                axis==0?side:0,axis==1?side:0,cue,distance);
        }
        return best;
    }
    static View read(long seed,double x,double z,long now){
        int bx=(int)Math.floor(x),bz=(int)Math.floor(z);
        Cell here=cell(seed,bx,bz,now);
        Zone area=here.area;
        Edge edge=boundary(seed,x,z,now,here);
        LimboEffect air=here.paint()==0?HUSH:CINDER;
        if(area.dangerous())return new View(air,area.distance()==0?1:2,here.water,edge);
        if(here.warning())return new View(air,3,here.water,edge);
        var pair=LimboShore.available(area,bx,bz);
        if(pair!=null)return new View(SHORE,pair.ordinal(),-1,edge);
        if(area.distance()==4){
            var stop=LimboArchive.here(seed,bx,bz,now);
            if(stop!=null){
                if(!stop.site().rare())return new View(LANDMARK,stop.site().ordinal(),-1,edge);
                int cue=(stop.site()==LimboArchive.Site.TRAIN?0:1)+(stop.remaining()<=200?2:0);
                return new View(PORTENT,cue,-1,edge);
            }
        }
        return new View(air,0,here.water,edge);
    }
    // Only already completed steps reach the lintel. No dependence on the hidden order or gaze.
    static LimboEffect arch(LimboArchive.Site site){
        return switch(site){
            case PLATFORM -> CANOPY;
            case BELFRY -> CARILLON;
            case STACKS -> LEAVES;
            case TRAIN -> SIGNAL;
            case BORROWER -> THREAD;
        };
    }
    static int receipt(int before,int after){
        if(!LimboArchive.valid(before) || !LimboArchive.valid(after)
            || (before&after)!=before || Integer.bitCount(after^before)!=1)return -1;
        if(!LimboArchive.bound(before)&&LimboArchive.bound(after))return 1;
        if((before&LimboArchive.RARE)!=LimboArchive.RARE && (after&LimboArchive.RARE)==LimboArchive.RARE)return 2;
        return 0;
    }
    // Use one soft accent on entry, never a loop or a simulated knock. Rapidly crossing a
    // boundary cannot queue sounds. Returning to the same scene later is a new visit.
    static final class Accent {
        private int last=-1;
        private long next=Long.MIN_VALUE;
        boolean changed(View v,long now){
            int key=v.air.key(v.cue);
            if(last==key)return false;
            last=key;
            if(now<next || (v.air==HUSH || v.air==CINDER) && v.cue==0)return false;
            next=now+120;
            return true;
        }
    }
}
