import com.google.gson.*;
import dev.expedition.bridge.domain.BuildingBudget;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.GemBudget;
import java.io.*;
import java.util.*;
import static dev.expedition.bridge.domain.BuildingBudget.UNIT;

/** Standalone dry run. Exercise the compiled production allocator in both directions. */
class Replay {
    record Item(String id,int count,int level,boolean treasure,String rarity) {}
    record Site(String root,int gem,List<Item> items) {}
    record Sample(String target,long seed,List<Site> sites) {}
    static class Stats {
        int samples,nonempty,emptied,priority,emptyPriority,withGems;
        long units,capacity;
        Map<String,Integer> emptyCauses=new TreeMap<>();
    }
    static final Map<String,Stats> stats=new TreeMap<>();
    static final GemBudget.Rules rules=new GemBudget.Rules(15,true);

    static void run(Sample s,int tier,boolean reverse) {
        var key=s.target.substring(15)+"-"+tier+(reverse?"-priorityLast":"-priorityFirst");
        var out=stats.computeIfAbsent(key,k->new Stats());
        var roots=s.sites.stream().map(Site::root).sorted().toList();
        var cap=BuildingBudget.limits(s.target,tier,BuildingBudget.gates(roots,tier,s.seed));
        int future=roots.stream().mapToInt(BuildingBudget::weight).sum();
        var used=Usage.ZERO;
        int gems=0;
        var order=new ArrayList<>(s.sites);
        if(reverse)Collections.reverse(order);
        for(var site:order) {
            int weight=BuildingBudget.weight(site.root);
            future-=weight;
            int remaining=(cap.units()-used.units())/UNIT-gems;
            if(GemBudget.decide(tier,Math.min(remaining,rules.cap(s.target,tier)-gems),site.gem)==GemBudget.Decision.HOLD)
                gems+=site.gem;
            var lines=site.items.stream().map(i->new Line(BuildingBudget.quote(tier,i.id,i.level,i.treasure,i.rarity),i.count)).toList();
            var plan=BuildingBudget.plan(lines,cap,used,gems,weight,future);
            used=used.plus(plan.held());
            if(!used.fits(cap) || used.units()+gems*UNIT>cap.units() || gems>rules.cap(s.target,tier))
                throw new AssertionError("budget exceeded");
            for(int i=0;i<lines.size();i++) {
                var line=lines.get(i);
                int count=plan.kept()[i];
                if(count<0 || count>line.count() || (line.offer()==Offer.PASS && count!=line.count()))
                    throw new AssertionError("modified unmanaged stack");
            }
            if(!lines.isEmpty()) {
                out.nonempty++;
                if(weight>1)out.priority++;
                // Do not let an extra gem mask a box losing its original contents.
                if(Arrays.stream(plan.kept()).sum()==0) {
                    out.emptied++;
                    int available=cap.units()-used.units()-gems*UNIT;
                    boolean affordable=lines.stream().anyMatch(l->l.offer()!=Offer.BLOCK && l.offer().price()<=available);
                    String reason=site.root.substring(site.root.lastIndexOf('_')+1)
                            +(affordable?"-allocationOrTier":"-balanceOrQuality");
                    out.emptyCauses.merge(reason,1,Integer::sum);
                    if(weight>1)out.emptyPriority++;
                }
            }
        }
        if(future!=0)throw new AssertionError();
        out.samples++;
        if(gems>0)out.withGems++;
        out.units+=used.units()+gems*UNIT;
        out.capacity+=cap.units();
    }

    public static void main(String[] args) throws Exception {
        var gson=new Gson();
        var in=new BufferedReader(new InputStreamReader(System.in,java.nio.charset.StandardCharsets.UTF_8));
        for(String line;(line=in.readLine())!=null;) {
            var s=gson.fromJson(line,Sample.class);
            for(int i=1;i<=5;i++){run(s,i,false);run(s,i,true);}
        }
        System.out.println(gson.toJson(stats));
    }
}
