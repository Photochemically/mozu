package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.LimboTide.*;

/** Three permanent corners and one tide-dependent corner. All coordinates are block centres of cells. */
final class LimboArchive {
    static final String KEY="expedition_exchange:limbo_archive";
    static final int CLOSE=PERIOD-300, REGULAR=7, RARE=24, ALL=REGULAR|RARE;
    enum Site {
        PLATFORM(1,"还乡站","跟着提灯，依次注视它停靠的三处。",
            "灯移过去，我才看清站牌。底下那行小字是我家的住址。很旧了，连拆掉的半截门牌也钉在上面。"),
        BELFRY(2,"丧钟廊","记住三声钟的方位，钟停后按原顺序注视。",
            "头两声隔得很远。我等第三声，等得牙酸。后来我把牙关松了松。第三声就响了。"),
        STACKS(4,"遗书库","注视三卷中图案不同的那一卷，连找三次。",
            "两封遗书一模一样，劝我别找了。第三封纸薄，垫在底下。我拿指甲一刮，刮出两个字来。还找。"),
        TRAIN(8,"末班空车","看两次车灯经过的位置，再注视空站台。共两班。",
            "我趴在窗上找他。一排，一排，都是空座。车开远了我才想起来，刚才那层雾气是谁从里头呵上去的？"),
        BORROWER(16,"牵影人","它伸向哪一侧，就注视另一侧。居中时潜行注视中央。",
            "从前我们并排走，嫌路窄，我总让他走在前面。这东西来牵我的影子。我让开半步。它也让了半步。");
        final int bit;
        final String title,rule,story;
        Site(int bit,String title,String rule,String story){this.bit=bit;this.title=title;this.rule=rule;this.story=story;}
        boolean rare(){return bit>REGULAR;}
        boolean found(int mask){return valid(mask) && (mask&bit)!=0;}
    }
    private static final Site[] FIXED={Site.PLATFORM,Site.BELFRY,Site.STACKS};
    record SitePoint(int x,int z){
        boolean contains(int bx,int bz){return Math.floorDiv(bx,32)==Math.floorDiv(x,32) && Math.floorDiv(bz,32)==Math.floorDiv(z,32);}
        long distanceSquared(int bx,int bz){
            long dx=(long)bx-x,dz=(long)bz-z;
            return dx*dx+dz*dz;
        }
    }
    record Stop(Site site,SitePoint point,int waitTicks,int remaining){
        boolean open(){return waitTicks==0;}
        boolean here(int x,int z){return open() && point.contains(x,z);}
    }
    private static int index(long seed,Region r){
        return Math.floorMod(Math.floorDiv(r.x(),160)+3*Math.floorDiv(r.z(),160)+Math.floorMod(seed,9),9);
    }
    static SitePoint point(long seed,Region r,int slot){
        int turn=Math.floorMod((int)(seed>>>24)+Math.floorDiv(r.x(),160)-Math.floorDiv(r.z(),160)+slot,4);
        return new SitePoint(r.x()+(turn==0||turn==3?-64:64),r.z()+(turn<2?-64:64));
    }
    // Any 3 x 3 area contains exactly one of each rare show per ebb. A fixed corner sees both in nine tides.
    static Stop schedule(long seed,Region r,Site site,long now){
        var pt=point(seed,r,3);
        if(!site.rare())throw new IllegalArgumentException("permanent site");
        int phase=Math.floorMod(now,PERIOD);
        int slot=index(seed,r)+(site==Site.TRAIN?0:4);
        int ahead=Math.floorMod(slot-Math.floorMod(Math.floorDiv(now,PERIOD),9),9);
        if(ahead==0 && phase>=HIGH && phase<CLOSE)return new Stop(site,pt,0,CLOSE-phase);
        if(ahead==0 && phase>=CLOSE)ahead=9;
        return new Stop(site,pt,ahead*PERIOD+HIGH-phase,0);
    }
    static Stop here(long seed,int x,int z,long now){
        var area=zone(seed,x,z,now);
        if(area.distance()!=4)return null;
        var r=area.region();
        for(int i=0;i<3;i++){
            var pt=point(seed,r,i);
            if(pt.contains(x,z))return new Stop(FIXED[i],pt,0,0);
        }
        var train=schedule(seed,r,Site.TRAIN,now);
        if(train.open())return train;
        var guest=schedule(seed,r,Site.BORROWER,now);
        return guest.open()?guest:null;
    }
    /** A faint sign outside the destination. Never solicit movement in danger or just before closing. */
    static Stop nearby(long seed,int x,int z,long now,int mask){
        int phase=Math.floorMod(now,PERIOD);
        if(!valid(mask) || phase<HIGH || phase>=CLOSE-200 || (mask&RARE)==RARE)return null;
        var area=zone(seed,x,z,now);
        if(area.distance()<2 || area.distance()==4)return null;
        var r=area.region();
        Stop best=null;
        long limit=56L*56;
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++){
            var other=zone(seed,r.x()+160*i,r.z()+160*j,now).region();
            var pt=point(seed,other,3);
            long d=pt.distanceSquared(x,z);
            if(d>limit)continue;
            var s=schedule(seed,other,Site.TRAIN,now);
            if(!s.open())s=schedule(seed,other,Site.BORROWER,now);
            if(s.open() && !s.site.found(mask)){best=s;limit=d;}
        }
        return best;
    }
    /** Only called on a map request. Prefer an open window, then earliest, then nearest. */
    static List<Stop> guide(long seed,int x,int z,long now){
        var r=zone(seed,x,z,now).region();
        var candidates=new ArrayList<Stop>();
        for(int i=-1;i<=1;i++)for(int j=-1;j<=1;j++){
            var area=zone(seed,r.x()+i*160,r.z()+j*160,now).region();
            for(int k=0;k<3;k++)candidates.add(new Stop(FIXED[k],point(seed,area,k),0,0));
            candidates.add(schedule(seed,area,Site.TRAIN,now));
            candidates.add(schedule(seed,area,Site.BORROWER,now));
        }
        var byTime=Comparator.comparingInt(Stop::waitTicks).thenComparingLong(s->s.point.distanceSquared(x,z));
        var out=new ArrayList<Stop>();
        for(var site:Site.values())out.add(candidates.stream().filter(s->s.site==site).min(byTime).orElseThrow());
        return List.copyOf(out);
    }
    static boolean valid(int n){return n>=0 && n<=ALL;}
    static boolean bound(int n){return valid(n) && (n&REGULAR)==REGULAR;}
    static int read(CompoundTag tag){
        if(tag==null)return -1;
        if(!tag.contains(KEY))return 0;
        int n=tag.getInt(KEY);
        return tag.contains(KEY,Tag.TAG_INT) && valid(n)?n:-1;
    }
    static boolean record(CompoundTag tag,Site site){
        int n=read(tag);
        if(n<0 || site.found(n))return false;
        tag.putInt(KEY,n|site.bit);
        return true;
    }
    private LimboArchive(){}
}
