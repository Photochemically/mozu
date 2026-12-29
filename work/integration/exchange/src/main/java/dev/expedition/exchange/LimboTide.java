package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** World-time hazards, deterministic on both sides of zero. No chunk lookups or block edits. */
final class LimboTide {
    private LimboTide(){}
    static final String KEY="expedition_exchange:limbo_tide";
    static final int PERIOD=2400,HIGH=600,GRACE=600,REST=1800;
    enum Kind {
        KNOCK(1,"静潮","叫门的","哑门轴","工程防具和潜水装"),
        MIRROR(2,"灰雨","捧脸的","缝脸线","维度门和以太防具");
        final int bit;
        final String weather, creature, relic, use;
        Kind(int bit,String weather,String creature,String relic,String use){
            this.bit=bit;this.weather=weather;this.creature=creature;this.relic=relic;this.use=use;
        }
        boolean earned(int mask){return mask>0 && mask<=3 && (mask&bit)!=0;}
    }
    record Region(int x,int z,Kind kind){
        String location(){return kind.weather+" X "+x+" Z "+z;}
    }
    record Zone(Region region,int distance,boolean surge,int ticksToChange,boolean eye){
        Zone(Region region,int distance,boolean surge,int ticksToChange){this(region,distance,surge,ticksToChange,false);}
        boolean dangerous(){return eye || distance==0 || surge && distance==1;}
    }
    static Zone zone(long seed,int x,int z,long tick){
        int a=Math.floorMod(seed,5),b=Math.floorMod(seed>>>8,5);
        int col=Math.floorDiv(Math.floorDiv(x,32)-a,5),row=Math.floorDiv(Math.floorDiv(z,32)-b,5);
        int cx=col*5+a+2,cz=row*5+b+2;
        var kind=((col+row+(seed>>>16))&1)==0?Kind.KNOCK:Kind.MIRROR;
        int distance=Math.abs(Math.floorDiv(x,32)-cx)+Math.abs(Math.floorDiv(z,32)-cz);
        int phase=Math.floorMod(tick,PERIOD);
        return new Zone(new Region(cx*32+16,cz*32+16,kind),distance,phase<HIGH,(phase<HIGH?HIGH:PERIOD)-phase);
    }
    static Region other(Region r,int x,int z){
        int dx=x-r.x,dz=z-r.z;
        int sx=0,sz=0;
        if(Math.abs(dx)>=Math.abs(dz))sx=dx>0?160:-160;
        else sz=dz>0?160:-160;
        return new Region(r.x+sx,r.z+sz,r.kind==Kind.KNOCK?Kind.MIRROR:Kind.KNOCK);
    }
    static int read(CompoundTag tag){
        if(tag==null)return -1;
        if(!tag.contains(KEY))return 0;
        int n=tag.getInt(KEY);
        return tag.contains(KEY,Tag.TAG_INT) && n>=0 && n<=3?n:-1;
    }
    static boolean collect(CompoundTag tag,Kind k){
        int old=read(tag);
        if(old<0 || k.earned(old))return false;
        tag.putInt(KEY,old|k.bit);
        return true;
    }
    static Kind affinity(String target){
        if(RelicWorkshop.accepts(target))return Kind.MIRROR;
        return GradedCare.finish(target).isEmpty()?null:Kind.KNOCK;
    }
    // Adjust the ordinary repair before computing grade effects. Never grant a new pair or a free repair.
    static Maintenance.Rule mend(int mask,String target,Maintenance.Rule base){
        if(base==null || mask<=0 || mask>3)return base;
        Kind k=affinity(target);
        if(k==null || !k.earned(mask))return base;
        return new Maintenance.Rule(base.material(),Math.min(50,base.percent()*11/10),
            base.cap()*11/10,base.levels(),base.limit());
    }

    enum Result { ACTIVE, ESCAPED, CLEARED, HIT }
    /** Each phase is sampled at 4 Hz. A warning always precedes a response window. */
    static final class Hunt {
        static final int WARNING=24,REPLY=28;
        final Region site;
        final float yaw;
        final int knocks;
        final boolean eye;
        final String request=java.util.UUID.randomUUID().toString();
        private int age,turned,steady,answers;
        private boolean crouched;
        private Result result=Result.ACTIVE;
        Hunt(Region site,float yaw,int knocks){this(site,yaw,knocks,false);}
        Hunt(Region site,float yaw,int knocks,boolean eye){
            this.eye=eye;
            if(knocks<1 || knocks>3)throw new IllegalArgumentException("invalid rhythm");
            this.site=site;this.yaw=yaw;this.knocks=knocks;
        }
        boolean accepts(String token,Zone here){return result==Result.ACTIVE && request.equals(token) && matches(here);}
        boolean matches(Zone here){return here.dangerous() && site.equals(here.region) && eye==here.eye;}
        int age(){return age;}
        int answers(){return answers;}
        boolean beat(){return age>=5 && age<=5+4*(knocks-1) && (age-5)%4==0;}
        boolean warning(){return age<=WARNING;}
        // A single visible strike per audible knock. Never reveal the count in advance.
        int visualCue(){
            if(site.kind==Kind.KNOCK)return beat()?1:0;
            return warning()?0:Math.min(3,age-WARNING);
        }
        String hint(){
            if(warning())return site.kind==Kind.KNOCK?"听敲门 "+Math.min(knocks,Math.max(0,(age-1)/4))+" 次，稍后按次数潜行":"等它摘面，再低头避开";
            if(site.kind==Kind.KNOCK)return "按下再松开潜行 "+answers+"/"+knocks+" · 不要多按";
            return turned<5?"低头看脚，藏住脸":"抬头看向来处，主手留空";
        }
        int seconds(){return ((warning()?WARNING:WARNING+REPLY)-age+3)/4;}
        Result step(Zone here,LimboSurvey.Input s){
            if(result!=Result.ACTIVE)return result;
            if(!matches(here))return result=Result.ESCAPED;
            age++;
            if(warning()){crouched=s.crouch();return result;}
            if(site.kind==Kind.KNOCK){
                if(s.crouch() && !crouched && s.standing())answers++;
                crouched=s.crouch();
                if(answers==knocks && s.standing() && !crouched)steady++;else steady=0;
                if(steady>=4)return result=Result.CLEARED;
            }else if(turned<5){
                if(s.standing() && s.pitch()>=55)turned++;else turned=0;
            }else{
                boolean facing=Math.cos(Math.toRadians(s.yaw()-yaw))>=0.7 && Math.abs(s.pitch())<=35;
                if(s.standing() && facing && s.empty())steady++;else steady=0;
                if(steady>=5)return result=Result.CLEARED;
            }
            if(age>=WARNING+REPLY)return result=Result.HIT;
            return result;
        }
    }
    static float harm(float health,boolean boss){
        if(!Float.isFinite(health))return 0;
        return Math.min(boss?2f:4f,Math.max(0,health-6));
    }
}
