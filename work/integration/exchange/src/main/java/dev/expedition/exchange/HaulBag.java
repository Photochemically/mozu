package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.Discovery.Site;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;

/** Built for a single request. No menu cursor, equipment, nearby storage or companion inventory. */
record HaulBag(HaulPlan plan,Map<String,List<Site>> samples,Map<String,FieldFind.Supply> grinding,
               Bestiary.Journal journal,boolean badNotes) {
    static Bundle key(ItemStack s){
        if(s.isEmpty() || !RepairWatch.safe(s) || s.getCount()>64 || s.getCount()>s.getMaxStackSize()
                || s.getMaxStackSize()<=1 || s.isDamageableItem())return null;
        var grade=GradedMarket.quality(s.getTag());
        if(grade==null)return null;
        var unit=new Bundle(SilentParts.key(s),1,grade);
        if(grade!=Weaves.Quality.NONE && !GradedMarket.recognized(unit))return null;
        var canonical=stack(unit);
        return !canonical.isEmpty() && ItemStack.isSameItemSameTags(canonical,s)?unit:null;
    }
    static HaulBag inspect(ServerPlayer p,JourneyBook trip){
        require(p.getUUID().equals(trip.owner()),"Not the owner");
        var stock=new HashMap<Bundle,Integer>();
        var carried=new HashMap<String,Integer>();
        for(var s:p.getInventory().items){
            if(s.isEmpty())continue;
            var id=SilentParts.key(s);
            if(s.getCount()<=64)carried.merge(id,s.getCount(),Integer::sum);
            var key=key(s);
            if(key!=null)stock.merge(key,s.getCount(),Integer::sum);
        }
        var planner=new HaulPlan.Planner(trip,stock,carried);
        var samples=new HashMap<String,List<Site>>();
        boolean bad=false;
        if(DiscoveryDesk.enabled()){
            var record=DiscoveryDesk.read(p);
            bad=record==null;
            for(var site:Site.values()){
                var page=loaded.discovery().pages().get(site);
                if(bad){
                    for(String id:page.items())planner.sample(id);
                    continue;
                }
                if(!DiscoveryDesk.seen(p,site))continue;
                for(String id:page.items()){
                    if(record.sites().contains(site) && (!Discovery.sherd(id) || record.patterns().contains(id)))continue;
                    if(!carried.containsKey(id) && !SilentParts.key(p.getOffhandItem()).equals(id))continue;
                    samples.computeIfAbsent(id,k->new ArrayList<>()).add(site);
                    planner.sample(id);
                }
            }
        }
        var bag=new DepartureBag(p,false);
        var mode=trip.mode();
        var target=JourneyLog.target(mode,trip.extended());
        planner.packed(target,loaded.rations(),loaded.finds());
        int packed=bag.light.packed(mode==Mode.DIVE);
        if(packed<target.lights())planner.lamps(packed,target.lights(),DepartureLights.routes(p));
        var recipes=EnumSet.noneOf(FieldRation.Route.class);
        if(loaded.rations()){
            var r=FieldRation.valueOf(mode.name());
            if(RationRecipes.food(p,r)){
                for(var route:FieldRation.Route.values())if(RationRecipes.valid(p,r,route))recipes.add(route);
                planner.meals(r,Math.max(0,target.meals()-bag.food(r)-bag.bottles(r)),
                    recipes.contains(FieldRation.Route.HAND),recipes.contains(FieldRation.Route.MIX));
            }
        }
        var grinds=new LinkedHashMap<String,FieldFind.Supply>();
        if(loaded.finds()){
            for(var f:FieldFind.values()){
                var applicable=new ArrayList<FieldFind.Supply>();
                for(var s:f.sources){
                    int n=planner.free(s.id());
                    if(n<=0 || f.mode!=mode && trip.available(s.id(),n,0)==0)continue;
                    var route=FindShelf.supply(p,f,s,n);
                    grinds.put(s.id(),route);
                    applicable.add(route);
                }
                if(f.mode==mode)planner.powders(Math.max(0,target.powders()-bag.powders(f)),applicable);
            }
        }
        Bestiary.Journal journal=null;
        if(BestiaryDesk.enabled()){
            try{journal=Bestiary.Journal.load(ledger(p),p.getUUID());}
            catch(IllegalArgumentException invalid){bad=true;}
        }
        return new HaulBag(planner.finish(),samples,grinds,journal,bad);
    }
    List<String> sources(String id){
        if(journal==null)return List.of();
        return BestiaryDesk.matching(journal,id).stream().filter(BestiaryDesk::present).toList();
    }
    boolean keep(String id){
        return HaulPlan.treasure(id) || samples.containsKey(id) || plan.unsorted(id)>0 ||
            plan.holds().stream().anyMatch(h->h.id().equals(id));
    }
    static FieldRation food(String id){
        if(!loaded.rations())return null;
        for(var r:FieldRation.values())
            if(id.equals(r.hand) || id.equals(r.food) || id.equals(r.basin))return r;
        return null;
    }
    static boolean industrial(String id){
        return id.startsWith("minecraft:raw_") || id.endsWith("_ore") || id.startsWith("immersiveengineering:raw_")
            || id.startsWith("immersiveengineering:wirecoil_") || id.startsWith("immersiveengineering:steel_scaffolding_")
            || id.startsWith("immersiveengineering:alu_scaffolding_") || id.equals("born_in_chaos_v1:pieceofdarkmetal");
    }
    boolean work(String id){
        return plan.raw(id)>0 && (grinding.containsKey(id) || food(id)!=null || industrial(id)
            || loaded.rations() && FieldRation.WRAP.equals(id));
    }
}
