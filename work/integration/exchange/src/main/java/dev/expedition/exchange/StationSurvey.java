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
        if(s.isEmpty() || s.getTag()!=null || s.hasCraftingRemainingItem())return null;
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
        Workshop(ServerPlayer p){player=p;}
        public boolean known(RoomPlan.Piece piece){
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
        var carried=JourneyLog.stock(DepartureBag.supplies(p),mode);
        selection.apply(plan,JourneyLog.target(mode,selection.extended()),carried,SupplyDesk.routes(p,mode),loaded.rations());
    }
    static boolean tasksEnabled(){return enabled() && loaded.taskMinutes()>0;}
    static boolean available(DepotTask task){
        if(!tasksEnabled())return false;
        if(task.purpose().order())return FarmOrders.enabled(loaded.catalog());
        return task.purpose()!=DepotTask.Purpose.TRIP || TripCrew.enabled();
    }

    record Report(StationPlan current,StationPlan forecast,TaskStock shipments,DepotTask selection,int extraSlots){}
    static Report task(ServerPlayer p,ChestMenu menu,String address,DepotTask task){
        var job=task.purpose().job;
        if(!available(task) || !job.covers(address))throw new IllegalArgumentException();
        var shelf=shelf(p,menu);
        var stock=shelf.loose();
        var shipments=TaskParcels.collect(p,menu,job);
        var actual=new StationPlan(stock);
        var after=shipments.sealed().isEmpty()?null:StationPlan.preview(shipments.after(stock));
        var selection=task;
        var plans=after==null?List.of(actual):List.of(actual,after);
        if(task.purpose().order()){
            var recipes=new EnumMap<KitchenPrep.Route,Boolean>(KitchenPrep.Route.class);
            for(var plan:plans)task.order(plan,r->recipes.computeIfAbsent(r,k->k.active(p.level())));
        }else if(job==Job.FARM){
            var herds=PastureDesk.nearby(p,loaded.stations().radius());
            for(var plan:plans)plan.farm(herds,c->valid(p,c));
        }else if(job==Job.SHOP){
            var bench=new Workshop(p);
            // Fix one colour for both scenarios so that their deficits are comparable.
            String colour=task.palette(after==null?actual:after);
            if(task.purpose().coloured())selection=new DepotTask(task.purpose(),1,colour,StationTrip.AUTO);
            for(var plan:plans){
                plan.build(task.pieces(colour),bench);
                var row=plan.rows.get(0);
                row.title=task.title();
                if(task.purpose().coloured())row.notes.add("可在建造指令末尾指定颜色，例如 red。");
            }
        }else{
            var mode=task.trip().mode();
            var goal=JourneyLog.target(mode,task.trip().extended());
            var carried=JourneyLog.stock(DepartureBag.supplies(p),mode);
            var routes=SupplyDesk.routes(p,mode);
            for(var plan:plans)task.trip().apply(plan,goal,carried,routes,loaded.rations());
        }
        return new Report(actual,after,shipments,selection,
            shipments.extraSlots(shelf.empty(),shelf.merge(),id->sample(id).getMaxStackSize()));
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
