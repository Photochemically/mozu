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
               Bestiary.Journal journal,boolean badNotes,Production made) {
    record Production(Departure.LightPlan lights,FieldRation.Batch meals,int powders,List<PackingTool.Bill> tools,ResupplyPlan supply){}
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
        return inspect(p,trip,null,DepartureBag.personal(p,trip.mode()));
    }
    record Base(HaulPlan.Planner planner,Map<String,List<Site>> samples,boolean bad,String other){}
    static Base collect(ServerPlayer p,JourneyBook trip,PackingPlan next,DepartureBag bag){
        require(trip==null?next!=null:p.getUUID().equals(trip.owner()),"Not the owner");
        return collect(p,trip,next,bag,next==null?trip.mode():next.mode());
    }
    // No destination or receipt. Use only the shared stock and specimen checks, never reserve a fictitious trip.
    static Base atHome(ServerPlayer p){
        return collect(p,null,null,null,Mode.PATH);
    }
    private static Base collect(ServerPlayer p,JourneyBook trip,PackingPlan next,DepartureBag bag,Mode mode){
        var stock=new HashMap<Bundle,Integer>();
        var carried=new HashMap<String,Integer>();
        for(var s:p.getInventory().items){
            if(s.isEmpty())continue;
            var id=SilentParts.key(s);
            if(s.getCount()<=64)carried.merge(id,s.getCount(),Integer::sum);
            var key=key(s);
            if(key!=null)stock.merge(key,s.getCount(),Integer::sum);
        }
        var planner=new HaulPlan.Planner(trip,mode,stock,carried);
        String other=p.getOffhandItem().isEmpty()?"":SilentParts.key(p.getOffhandItem());
        if(next!=null)next.tools(planner,bag.ready("minecraft:writable_book")>0,other);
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
                    if(!carried.containsKey(id) && !other.equals(id))continue;
                    samples.computeIfAbsent(id,k->new ArrayList<>()).add(site);
                }
            }
            // Without a route, all candidate specimens are equally valuable. Avoid using an offhand
            // item as proof that a sample in the main inventory can be spent.
            if(trip==null && next==null)samples.keySet().forEach(planner::sample);
            else for(String id:SampleCover.select(samples,k->planner.sampleCost(k,other)))planner.sample(id);
        }
        return new Base(planner,samples,bad,other);
    }
    static JourneyBook.Stock protect(Base base,DepartureBag bag,FieldKits.Mode mode,
                                             JourneyBook.Stock target,PackingPlan next){
        var planner=base.planner();
        var carried=JourneyLog.stock(bag,mode);
        planner.packed(planner.remainingTarget(target,carried),loaded.rations(),loaded.finds(),
            next!=null && next.handLight() && !PackingPlan.HAND_LIGHTS.contains(base.other()));
        return carried;
    }
    // A refill needs no previous receipt, resale bid or tool recipe. Always protect the same
    // specimens and hand light before estimating how many finished items can be made.
    static ResupplyPlan supplies(ServerPlayer p,PackingPlan next,DepartureBag bag){
        return supplies(p,next,bag,collect(p,null,next,bag));
    }
    static ResupplyPlan supplies(ServerPlayer p,PackingPlan next,DepartureBag bag,Base base){
        require(!base.bad() && !next.uncertain() && bag.skipped==0,"Unverified supply inventory");
        var mode=next.mode();
        var target=next.target(bag.target(mode,next.extended()));
        var ready=protect(base,bag,mode,target,next);
        return ResupplyPlan.reserve(mode,target,ready,base.planner(),SupplyDesk.routes(p,mode));
    }
    static HaulBag inspect(ServerPlayer p,JourneyBook trip,PackingPlan next,DepartureBag bag){
        var base=collect(p,trip,next,bag);
        boolean bad=base.bad();
        var planner=base.planner();
        var mode=next==null?trip.mode():next.mode();
        var target=bag.target(mode,next==null?trip.extended():next.extended());
        if(next!=null)target=next.target(target);
        var carried=protect(base,bag,mode,target,next);
        var supply=next!=null && TripCrew.enabled()
            ?ResupplyPlan.reserve(mode,target,carried,planner,SupplyDesk.routes(p,mode)):null;
        int packed=bag.light.packed(mode==Mode.DIVE);
        var lamps=supply!=null?supply.order().lamps:packed<target.lights()?planner.lamps(packed,target.lights(),DepartureLights.routes(p)):
            new Departure.LightPlan(0,0,0,0,0);
        List<PackingTool.Bill> tools=next==null?List.of():PackingTool.prepare(p,next,CrewPersonal.Kit.read(bag),planner);
        var meals=supply!=null?supply.order().food:new FieldRation.Batch(0,0);
        int powders=supply!=null?supply.order().powderOutput():0;
        var recipes=EnumSet.noneOf(FieldRation.Route.class);
        if(supply==null && loaded.rations()){
            var r=FieldRation.valueOf(mode.name());
            if(RationRecipes.food(p,r)){
                for(var route:FieldRation.Route.values())if(RationRecipes.valid(p,r,route))recipes.add(route);
                meals=planner.meals(r,Math.max(0,target.meals()-bag.food(r)-bag.bottles(r)),
                    recipes.contains(FieldRation.Route.HAND),recipes.contains(FieldRation.Route.MIX));
            }
        }
        var grinds=new LinkedHashMap<String,FieldFind.Supply>();
        if(loaded.finds()){
            for(var f:FieldFind.values()){
                var applicable=new ArrayList<FieldFind.Supply>();
                for(var s:f.sources){
                    int n=planner.free(s.id());
                    if(n<=0 || f.mode!=mode && (trip==null || trip.available(s.id(),n,0)==0))continue;
                    FieldFind.Supply route;
                    if(supply!=null && f.mode==mode){
                        var mill=supply.routes().mills().stream().filter(row->row.source().equals(s)).findFirst().orElseThrow();
                        route=new FieldFind.Supply(s,n,mill.mill(),mill.energy());
                    }else route=FindShelf.supply(p,f,s,n);
                    grinds.put(s.id(),route);
                    applicable.add(route);
                }
                if(supply==null && f.mode==mode)powders=planner.powders(Math.max(0,target.powders()-bag.powders(f)),applicable);
            }
        }
        Bestiary.Journal journal=null;
        if(BestiaryDesk.enabled()){
            try{journal=Bestiary.Journal.load(ledger(p),p.getUUID());}
            catch(IllegalArgumentException invalid){bad=true;}
        }
        return new HaulBag(planner.finish(),base.samples(),grinds,journal,bad,new Production(lamps,meals,powders,tools,supply));
    }
    List<String> sources(String id){
        if(journal==null)return List.of();
        return BestiaryDesk.matching(journal,id).stream().filter(BestiaryDesk::present).toList();
    }
    boolean keep(String id){
        return HaulPlan.treasure(id) || plan.unsorted(id)>0 ||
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
