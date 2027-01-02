package dev.expedition.exchange;

import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import static dev.expedition.exchange.StationPlan.*;
import static dev.expedition.exchange.Exchange.loaded;
import static dev.expedition.exchange.ForgeGuide.sample;

/** All reads are synchronous, after DepotTransfer has authenticated this open menu. */
final class StationSurvey {
    private StationSurvey(){}
    static boolean enabled(){return DepotDesk.enabled() && loaded.stations().enabled();}

    // Some valid production inputs (sticks, planks, kelp, etc.) deliberately have no outbound filter.
    // Having a recipe use an item must never add that item to the dispatch allowlist.
    static RefillPlan.Cell material(ServerPlayer p,ItemStack s,DepotTransfer.Goods index){
        if(s.isEmpty() || s.getTag()!=null || MidGoods.PRINT.equals(SilentParts.key(s)))return null;
        // Explicit sealed drinks may be held as finished goods, never as an advance on their empties.
        if(s.hasCraftingRemainingItem() && !(loaded.care().enabled() &&
                (s.is(net.minecraft.world.item.Items.HONEY_BOTTLE) || s.is(net.minecraft.world.item.Items.MILK_BUCKET))))return null;
        var cell=index.plain(s,SilentParts.key(s));
        if(cell.kind()!=RefillPlan.Kind.GOODS)return null;
        var food=FieldRation.of(cell.id());
        if(food!=null && (!loaded.rations() || !CampMeal.matches(food,s.copy(),p)))return null;
        return cell;
    }
    private record Shelf(Map<String,Integer> loose,Map<String,Integer> merge,int empty){}
    private static Shelf shelf(ServerPlayer p,ChestMenu menu){
        var merge=new HashMap<String,Integer>();
        int empty=0;
        var counts=new LinkedHashMap<String,Integer>();
        var index=new DepotTransfer.Goods(List.of());
        for(int i=0;i<DepotPlan.SLOTS;i++){
            var slot=menu.getSlot(i);
            if(!slot.mayPickup(p))continue;
            if(slot.getItem().isEmpty()){empty++;continue;}
            if(WorkshopBatch.drawing(slot.getItem())){
                counts.merge(MidGoods.PRINT,slot.getItem().getCount(),Integer::sum);
                continue;
            }
            var cell=material(p,slot.getItem(),index);
            if(cell==null)continue;
            counts.merge(cell.id(),cell.count(),Integer::sum);
            merge.merge(cell.id(),cell.limit()-cell.count(),Integer::sum);
        }
        return new Shelf(counts,merge,empty);
    }
    private static boolean valid(ServerPlayer p,Conversion c){
        var recipe=p.server.getRecipeManager().byKey(ResourceLocation.parse(c.output)).orElse(null);
        if(recipe==null || recipe.getClass()!=ShapelessRecipe.class || recipe.getIngredients().size()!=1)return false;
        var item=sample(c.input);
        var accepts=recipe.getIngredients().get(0);
        if(item.isEmpty() || item.hasCraftingRemainingItem() || !accepts.isSimple() || !accepts.test(item))return false;
        var out=recipe.getResultItem(p.level().registryAccess());
        return out.getCount()==c.yield && ItemStack.isSameItemSameTags(out,sample(c.output));
    }
    private static final class Workshop implements Craft {
        private final ServerPlayer player;
        private final Map<RoomPlan.Piece,List<RoomPlan.Cell>> cells=new HashMap<>();
        private final Map<String,ItemStack> examples=new HashMap<>();
        private Set<BookBinding.Route> bindings;
        Workshop(ServerPlayer p){player=p;}
        private final Map<OrchardPlan.Log,OrchardPlan.Cut> cuts=new HashMap<>();
        public boolean slabs(String species){
            String board=species+"_planks";
            return loaded.orchard() && known(new RoomPlan.Piece(species+"_slab",6,3,board,board,board));
        }
        public OrchardPlan.Cut cut(OrchardPlan.Log log){
            return loaded.orchard()?cuts.computeIfAbsent(log,k->OrchardRoutes.cut(player,k)):OrchardPlan.Cut.NONE;
        }
        public Set<BookBinding.Route> bindings(){
            if(bindings==null){
                bindings=EnumSet.noneOf(BookBinding.Route.class);
                for(var route:BookBinding.Route.values())if(route.active(player.level()))bindings.add(route);
            }
            return bindings;
        }
        public boolean known(RoomPlan.Piece piece){
            if(cells.containsKey(piece))return true;
            var grid=new ArrayList<RoomPlan.Cell>();
            if(!RoomPlan.read(player,piece,grid))return false;
            cells.put(piece,grid);
            return true;
        }
        public boolean accepts(RoomPlan.Piece part,int index,String id){
            var stack=examples.computeIfAbsent(id,ForgeGuide::sample);
            return !stack.isEmpty() && cells.get(part).get(index).accepts().test(stack);
        }
    }
    static StationTrip choose(StationTrip asked,JourneyBook live){
        if(asked.mode()!=null || live==null)return asked;
        return new StationTrip(live.mode(),live.extended());
    }
    private static void trip(ServerPlayer p,StationPlan plan,StationTrip asked){
        if(!TripCrew.enabled()){
            plan.row(Job.TRIP).notes.add("远征生产清单未启用。");
            return;
        }
        var live=asked.mode()==null && JourneyLog.enabled()?JourneyBook.get(Exchange.ledger(p),p.getUUID(),false):null;
        var selection=choose(asked,live);
        var mode=selection.mode();
        if(mode==null){
            plan.row(Job.TRIP).notes.add("没有指定行程，暂不分配远征材料。");
            return;
        }
        var bag=DepartureBag.personal(p,mode);
        var carried=JourneyLog.stock(bag,mode);
        var match=TransitDesk.match(p,selection,bag);
        selection.apply(plan,bag.target(mode,selection.extended()),carried,SupplyDesk.routes(p,mode),loaded.rations(),
            match,StationSupply.read(p,selection,bag,match));
    }
    static boolean tasksEnabled(){return enabled() && loaded.taskMinutes()>0;}
    static boolean available(DepotTask task){
        if(!tasksEnabled())return false;
        if(task.purpose()==DepotTask.Purpose.NURSERY)return loaded.orchard();
        if(task.purpose()==DepotTask.Purpose.COAST)return loaded.coast();
        if(task.purpose()==DepotTask.Purpose.CARE)return loaded.care().enabled();
        if(task.purpose()==DepotTask.Purpose.BREW)return BrewDesk.enabled();
        if(task.purpose().workshop()){
            boolean field=task.purpose()==DepotTask.Purpose.CLOTH || task.purpose()==DepotTask.Purpose.CASING;
            return MidDesk.enabled(loaded.catalog(),loaded.rations()).contains(field?MidPlan.Way.TRIP:MidPlan.Way.INDUSTRY);
        }
        if(task.purpose().atlas())return AtlasDesk.enabled();
        if(task.purpose().order())return FarmOrders.enabled(loaded.catalog());
        return task.purpose()!=DepotTask.Purpose.TRIP || TripCrew.enabled();
    }

    // Capture expensive inputs once for both the loose and unpacked variants of the same request.
    private record Evaluation(TransitDesk.Match match,java.util.function.BiConsumer<DepotTask,StationPlan> run){}
    private static Evaluation evaluator(ServerPlayer p,List<DepotTask> tasks){
        var recipes=new EnumMap<KitchenPrep.Route,Boolean>(KitchenPrep.Route.class);
        var bench=new Workshop(p);
        var first=WorkshopBatch.read(p,tasks);
        boolean mulch=tasks.stream().anyMatch(t->t.purpose()==DepotTask.Purpose.NURSERY) && OrchardRoutes.mulch(p);
        var sea=tasks.stream().anyMatch(t->t.purpose()==DepotTask.Purpose.COAST)?CoastRoutes.live(p):null;
        var brewing=tasks.stream().anyMatch(t->t.purpose()==DepotTask.Purpose.BREW || t.purpose()==DepotTask.Purpose.CARE)
            ?BrewRoutes.parts(p.level()):Set.<BrewPlan.Part>of();
        var manual=tasks.stream().anyMatch(t->t.purpose().atlas())
            ?AtlasCraft.routes(p.level()):Set.<AtlasCraft.Manual>of();
        var herds=tasks.stream().anyMatch(t->t.purpose()==DepotTask.Purpose.HERD)
            ?PastureDesk.nearby(p,loaded.stations().radius()):null;
        var journey=tasks.stream().map(DepotTask::trip).filter(t->t.mode()!=null).findFirst().orElse(null);
        var mode=journey==null?null:journey.mode();
        var bag=mode==null?null:DepartureBag.personal(p,mode);
        var goal=mode==null?null:bag.target(mode,journey.extended());
        var carried=mode==null?null:JourneyLog.stock(bag,mode);
        var routes=mode==null?null:SupplyDesk.routes(p,mode);
        var match=TransitDesk.match(p,journey,bag);
        var snapshot=StationSupply.read(p,journey,bag,match);
        boolean workshop=tasks.stream().anyMatch(t->t.purpose().workshop());
        if(workshop && journey==null)snapshot=StationSupply.home(p);
        var personal=!workshop || snapshot==null?snapshot:snapshot.reserveRepair(StudyCare.read(p,Set.of()).urgent());
        return new Evaluation(match,(task,plan)->{
            var job=task.purpose().job;
            if(task.purpose().order())task.order(plan,r->recipes.computeIfAbsent(r,k->k.active(p.level())));
            else if(job==Job.FARM)plan.farm(herds,c->valid(p,c));
            else if(task.purpose()==DepotTask.Purpose.NURSERY)OrchardPlan.nursery(plan,mulch);
            else if(task.purpose()==DepotTask.Purpose.COAST)
                CoastPlan.kitchen(plan,sea,loaded.departure().target(FieldKits.Mode.DIVE,false).meals());
            else if(task.purpose()==DepotTask.Purpose.CARE)CarePlan.kit(plan,loaded.care(),brewing);
            else if(task.purpose()==DepotTask.Purpose.BREW)BrewPlan.starter(plan,brewing);
            else if(task.purpose().workshop()){
                first.apply(plan,task.purpose(),personal);
                plan.rows.get(0).destination=mode;
            }
            else if(task.purpose().atlas())AtlasCraft.plan(plan,task.purpose(),manual,bench);
            else if(job==Job.SHOP){
                plan.build(task.pieces(task.palette(plan)),bench);
                var row=plan.rows.get(0);
                row.title=task.title();
                if(task.purpose().coloured())row.notes.add("本次选色 · "+task.colour()+"，复查沿用此色。");
            }else task.trip().apply(plan,goal,carried,routes,loaded.rations(),match,personal);
        });
    }

    record BatchReport(BatchPlan.Bill current,BatchPlan.Bill forecast,TaskStock shipments,int extraSlots,
                       TransitDesk.Match match,Map<String,Integer> tripParcels){}
    static BatchReport batch(ServerPlayer p,ChestMenu menu,String address,BatchPlan list){
        if(!BatchDesk.available(list) || !list.accepts(address))throw new IllegalArgumentException();
        var shelf=shelf(p,menu);
        var jobs=list.jobs();
        var found=TaskParcels.scan(p,menu,jobs);
        var parcels=TaskStock.count(jobs,found);
        var dedicated=new EnumMap<Job,Map<String,Integer>>(Job.class);
        for(var job:jobs)dedicated.put(job,TaskStock.count(job,found).sealed());
        var evaluation=evaluator(p,list.tasks());
        var compute=evaluation.run();
        var after=parcels.sealed().isEmpty()?null:list.run(shelf.loose(),dedicated,compute);
        var actual=(after==null?list:after.resolved()).run(shelf.loose(),Map.of(),compute);
        return new BatchReport(actual,after,parcels,
            parcels.extraSlots(shelf.empty(),shelf.merge(),id->sample(id).getMaxStackSize()),
            evaluation.match(),dedicated.getOrDefault(Job.TRIP,Map.of()));
    }

    record Report(StationPlan current,StationPlan forecast,TaskStock shipments,DepotTask selection,int extraSlots,TransitDesk.Match match){}
    static Report task(ServerPlayer p,ChestMenu menu,String address,DepotTask task){
        var job=task.purpose().job;
        if(!available(task) || !job.covers(address))throw new IllegalArgumentException();
        var shelf=shelf(p,menu);
        var stock=shelf.loose();
        var shipments=TaskParcels.collect(p,menu,job);
        var actual=new StationPlan(stock);
        var after=shipments.sealed().isEmpty()?null:StationPlan.preview(shipments.after(stock));
        var selection=task;
        if(task.purpose().coloured())selection=new DepotTask(task.purpose(),1,task.palette(after==null?actual:after),StationTrip.AUTO);
        var evaluation=evaluator(p,List.of(selection));
        var compute=evaluation.run();
        compute.accept(selection,actual);
        if(after!=null)compute.accept(selection,after);
        return new Report(actual,after,shipments,selection,
            shipments.extraSlots(shelf.empty(),shelf.merge(),id->sample(id).getMaxStackSize()),evaluation.match());
    }

    static StationPlan inspect(ServerPlayer p,ChestMenu menu,String address,StationTrip selection){
        var plan=new StationPlan(shelf(p,menu).loose());
        if(Job.FARM.covers(address))
            plan.farm(PastureDesk.nearby(p,loaded.stations().radius()),c->valid(p,c));
        if(Job.KITCHEN.covers(address)){
            if(FarmOrders.enabled(loaded.catalog()))
                plan.kitchen(loaded.stations().baskets(),route->route.active(p.level()));
            else plan.row(Job.KITCHEN).notes.add("农产收购未启用，未预留交易用料。");
        }
        if(Job.TRIP.covers(address))trip(p,plan,selection);
        if(Job.SHOP.covers(address)){
            var colours=Arrays.stream(DyeColor.values()).map(DyeColor::getName).toList();
            String colour=plan.palette(colours);
            plan.room(colour,new Workshop(p));
            plan.rows.get(plan.rows.size()-1).title+=" · "+sample("minecraft:"+colour+"_bed").getHoverName().getString();
        }
        return plan;
    }
}
