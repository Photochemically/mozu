import com.google.gson.*;
import dev.expedition.bridge.domain.BuildingBudget;
import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.GemBudget;
import dev.expedition.bridge.domain.TierCatalog;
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
    static class ExtendedStats extends Stats {
        int restrictedOffered,restrictedKept,nuggetBoxes,nuggets,residualEmpty,residualPriority;
    }
    static final Map<String,Stats> stats=new TreeMap<>();
    static final GemBudget.Rules rules=new GemBudget.Rules(15,true);

    static void run(Sample s,int tier,boolean reverse,boolean control) {
        var key=(control?"control/":"")+s.target.substring(15)+"-"+tier+(reverse?"-priorityLast":"-priorityFirst");
        boolean extended=TierCatalog.supports(s.target);
        var out=stats.computeIfAbsent(key,k->extended?new ExtendedStats():new Stats());
        var roots=s.sites.stream().map(Site::root).sorted().toList();
        if(extended && !roots.stream().allMatch(root->TierCatalog.eligible(s.target,root)))
            throw new AssertionError("Unknown source "+s.target);
        int units=extended?TierCatalog.units(s.target,tier,roots.size()):GemBudget.units(s.target,tier);
        var cap=BuildingBudget.limits(units,tier,BuildingBudget.gates(roots,tier,s.seed));
        int gemLimit=units*rules.percent()/3600;
        int future=roots.stream().mapToInt(BuildingBudget::weight).sum();
        var used=Usage.ZERO;
        int gems=0;
        var order=new ArrayList<>(s.sites);
        if(reverse)Collections.reverse(order);
        for(var site:order) {
            int weight=BuildingBudget.weight(site.root);
            future-=weight;
            int remaining=(cap.units()-used.units())/UNIT-gems;
            if(GemBudget.decide(tier,Math.min(remaining,gemLimit-gems),site.gem)==GemBudget.Decision.HOLD)
                gems+=site.gem;
            var lines=site.items.stream().map(i->new Line(BuildingBudget.quote(tier,i.id,i.level,i.treasure,i.rarity,extended),i.count)).toList();
            var plan=BuildingBudget.plan(lines,cap,used,gems,weight,future,extended && !control?s.target:null);
            if(plan.nuggets()>0) {
                if(lines.isEmpty() || Arrays.stream(plan.kept()).sum()!=0 || plan.nuggets()>3 ||
                        plan.held().units()!=plan.nuggets()*24)throw new AssertionError("unfunded fragments");
                var ex=(ExtendedStats)out;
                ex.nuggetBoxes++;
                ex.nuggets+=plan.nuggets();
            }
            used=used.plus(plan.held());
            if(!used.fits(cap) || used.units()+gems*UNIT>cap.units() || gems>gemLimit)
                throw new AssertionError("budget exceeded");
            for(int i=0;i<lines.size();i++) {
                var line=lines.get(i);
                int count=plan.kept()[i];
                if(out instanceof ExtendedStats ex && BuildingBudget.restricted(1,site.items.get(i).id,true)) {
                    ex.restrictedOffered+=line.count();
                    ex.restrictedKept+=count;
                    if(tier<3 && count>0)throw new AssertionError("cross-tier release");
                }
                if(count<0 || count>line.count() || (line.offer()==Offer.PASS && count!=line.count()))
                    throw new AssertionError("modified unmanaged stack");
            }
            if(!lines.isEmpty()) {
                out.nonempty++;
                if(weight>1)out.priority++;
                // Do not let an extra gem mask a box losing its original contents.
                if(Arrays.stream(plan.kept()).sum()==0) {
                    out.emptied++;
                    if(out instanceof ExtendedStats ex && plan.nuggets()==0) {
                        ex.residualEmpty++;
                        if(weight>1)ex.residualPriority++;
                    }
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
            for(int i=1;i<=5;i++)for(boolean reverse:new boolean[]{false,true}) {
                run(s,i,reverse,false);
                if(TierCatalog.supports(s.target))run(s,i,reverse,true);
            }
        }
        System.out.println(gson.toJson(stats));
    }
}
