package dev.expedition.exchange;

import com.google.gson.JsonElement;
import java.util.*;
import static dev.expedition.exchange.StationPlan.Job;
import static dev.expedition.exchange.Catalog.*;

/** One explicit target. A task never arms a delivery or changes the player's selected journey. */
record DepotTask(Purpose purpose,int rounds,String colour,StationTrip trip) {
    enum Purpose {
        HERD(Job.FARM,"herd","配种"),
        ENGINEER(Job.KITCHEN,"order engineer","工程师 · 面包和烤马铃薯"),
        MACHINIST(Job.KITCHEN,"order machinist","机械师 · 南瓜派和干海带"),
        OUTFITTER(Job.KITCHEN,"order outfitter","皮肤商 · 蜜脾和曲奇"),
        SEEDS(Job.FARM,"order seeds","种子换肥料"),
        APPLE(Job.KITCHEN,"order apple","苹果裹蜜"),
        BERRIES(Job.KITCHEN,"order berries","甜浆果裹巧克力"),
        ROOM(Job.SHOP,"build room","新屋"),
        BED(Job.SHOP,"build bed","床"),
        CARPET(Job.SHOP,"build carpet","地毯"),
        CANDLE(Job.SHOP,"build candle","蜡烛"),
        FRAME(Job.SHOP,"build frame","展示框"),
        STUDY(Job.SHOP,"build study","书房"),
        WINDOW(Job.SHOP,"build window","玻璃窗"),
        NURSERY(Job.SHOP,"build nursery","露天果园"),
        COAST(Job.KITCHEN,"build coast","沿海备餐"),
        CARE(Job.SHOP,"build care","蜂蜜与牛奶"),
        BREW(Job.SHOP,"build brew","酿造底料"),
        CHART(Job.SHOP,"build chart","空地图"),
        SCRIBE(Job.SHOP,"build scribe","书与笔"),
        CLOTH(Job.SHOP,"build cloth","麻布"),
        CASING(Job.SHOP,"build casing","黄铜机壳"),
        TUBE(Job.SHOP,"build tube","电子管"),
        DRAWING(Job.SHOP,"build drawing","制作组件蓝图"),
        TRIP(Job.TRIP,"trip","远征");
        final Job job;
        final String command,title;
        Purpose(Job job,String command,String title){this.job=job;this.command=command;this.title=title;}
        boolean workshop(){return !WorkshopBatch.methods(this).isEmpty();}
        boolean atlas(){return this==CHART || this==SCRIBE;}
        boolean coloured(){return this==ROOM || this==BED || this==CARPET;}
        boolean order(){return command.startsWith("order ");}
        String profession(){
            return switch(this){
                case ENGINEER,SEEDS -> "engineer";
                case MACHINIST,APPLE -> "machinist";
                case OUTFITTER,BERRIES -> "outfitter";
                default -> throw new IllegalArgumentException();
            };
        }
    }
    static final List<String> COLOURS=List.of("white","orange","magenta","light_blue","yellow","lime","pink","gray",
        "light_gray","cyan","purple","blue","brown","green","red","black");
    DepotTask {
        Objects.requireNonNull(purpose);
        Objects.requireNonNull(trip);
        if(rounds<1 || rounds>(purpose.order()?2:1) || (purpose==Purpose.TRIP)!=(trip.mode()!=null) ||
                !(colour.isEmpty() || purpose.coloured() && COLOURS.contains(colour)))throw new IllegalArgumentException();
    }
    DepotTask(Purpose purpose){this(purpose,1,"",StationTrip.AUTO);}
    static DepotTask travel(StationTrip trip){return new DepotTask(Purpose.TRIP,1,"",trip);}
    String command(){
        return "depot plan "+purpose.command+(purpose==Purpose.TRIP?" "+trip.key():
            rounds==2?" 2":colour.isEmpty()?"":" "+colour);
    }
    String title(){
        return purpose==Purpose.TRIP?trip.title():purpose.title+(purpose.order()?" ×"+rounds:"");
    }
    static int read(JsonElement data){
        var list=entries(data,"tasks");
        require(list.size()==1,"One task policy required");
        var row=list.get(0).getAsJsonObject();
        fields(row,"minutes");
        return integer(row,"minutes",10);
    }
    void order(StationPlan plan,java.util.function.Predicate<KitchenPrep.Route> active){
        switch(purpose){
            case ENGINEER,MACHINIST,OUTFITTER -> {
                var basket=FarmOrders.BASKETS.stream().filter(b->b.job().equals(purpose.profession())).findFirst().orElseThrow();
                plan.kitchen(rounds,active,basket);
            }
            case SEEDS,APPLE,BERRIES -> {
                var service=FarmOrders.SERVICES.stream().filter(o->o.job().equals(purpose.profession())).findFirst().orElseThrow();
                var r=plan.row(purpose.job);
                var input=service.input();
                String id=input.item();
                int keep=plan.reserveDue(id);
                int amount=input.count()*rounds;
                r.gap(id,plan.draw(r,id,amount+keep));
                r.gap(CURRENCY,plan.draw(r,CURRENCY,service.emeralds()*rounds));
                r.title=title();
                r.targets.put(id,amount+keep);
                r.targets.put(CURRENCY,service.emeralds()*rounds);
                if(keep>0)r.notes.add("需求中含留种或自用 "+keep+" 份。");
                r.notes.add("按常价备料，另查村民报价和补货。预计换回 "+service.result().count()*rounds+" 件，不算现货。");
            }
            default -> throw new IllegalArgumentException();
        }
    }
    List<RoomPlan.Piece> pieces(String dye){
        return switch(purpose){
            case ROOM -> RoomPlan.room(dye);
            case BED -> List.of(RoomPlan.room(dye).get(0));
            case CARPET -> List.of(RoomPlan.room(dye).get(1));
            case CANDLE -> List.of(RoomPlan.room(dye).get(2));
            case FRAME -> List.of(RoomPlan.room(dye).get(3));
            case STUDY -> List.of(
                new RoomPlan.Piece("bookshelf",1,3,"oak_planks","oak_planks","oak_planks","book","book","book","oak_planks","oak_planks","oak_planks"),
                new RoomPlan.Piece("chiseled_bookshelf",1,3,"oak_planks","oak_planks","oak_planks","oak_slab","oak_slab","oak_slab","oak_planks","oak_planks","oak_planks"),
                new RoomPlan.Piece("crafting_table",1,2,"oak_planks","oak_planks","oak_planks","oak_planks"));
            case WINDOW -> List.of(new RoomPlan.Piece("glass_pane",16,3,"glass","glass","glass","glass","glass","glass"));
            default -> throw new IllegalArgumentException();
        };
    }
    String palette(StationPlan plan){
        if(!colour.isEmpty())return colour;
        if(!purpose.coloured())return "white";
        return plan.palette(COLOURS,purpose!=Purpose.CARPET,purpose!=Purpose.BED);
    }
}
