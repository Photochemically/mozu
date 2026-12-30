package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.Catalog.require;

/** One private, short-lived checklist. No hidden names or site keys escape the survey. */
record PackingPlan(Mode mode,boolean extended,Focus focus,int field,int atHome,int observations,
                   boolean brush,boolean handLight,boolean uncertain) {
    static final Set<String> HAND_LIGHTS=Set.of("minecraft:torch","minecraft:soul_torch",
        "minecraft:lantern","minecraft:soul_lantern");
    PackingPlan {
        require(focus.available(mode,true,true,true) && field>=0 && atHome>=0 && observations>=0,
            "Invalid packing plan");
    }
    boolean observe(){return observations>0;}
    // Mineral powder reveals ore, and path powder marks doors/rails, not old site chests.
    boolean powder(){
        return switch(focus){
            case ALL -> true;
            case WILD,LIMBO -> false;
            case SITES,POTTERY,RELICS -> field>0 && (mode==Mode.RUIN || mode==Mode.DIVE);
        };
    }
    boolean glass(boolean finds){return observe() || (finds && powder());}
    JourneyBook.Stock target(JourneyBook.Stock standard){
        return new JourneyBook.Stock(standard.lights(),standard.meals(),powder()?standard.powders():0);
    }
    static PackingPlan project(Mode mode,boolean longer,Focus focus,GoalBook book,GoalRoster.Study animals,
                               GoalLimbo limbo,boolean trouble){
        int field=0,home=0;
        boolean brush=false;
        if(book!=null && (focus==Focus.SITES || focus==Focus.POTTERY || focus==Focus.ALL)){
            // Stops have a fixed enum order. Classify the task without revealing the site.
            for(var site:Discovery.Site.values()){
                if(GoalBook.route(site)!=mode)continue;
                var stop=book.stops().get(site.ordinal());
                if(stop.stage()==GoalBook.Stage.PAUSED){trouble=true;continue;}
                boolean stamp=focus!=Focus.POTTERY && !stop.stamped();
                int patterns=focus==Focus.SITES?0:stop.missing()-stop.carriedPieces().size();
                if(stop.canCopy() && (stamp || focus!=Focus.SITES && !stop.carriedPieces().isEmpty()))home++;
                if(patterns>0 || stamp && !stop.canCopy()){
                    field++;
                    if(site.tables.stream().anyMatch(t->t.startsWith("minecraft:archaeology/")))brush=true;
                }
            }
        }
        if(book!=null && focus==Focus.RELICS){
            for(var relic:book.related(mode)){
                if(relic.state()==Claims.Status.INVALID)trouble=true;
                for(var need:relic.needs())if(need.mode()==mode){
                    if(need.paused())trouble=true;
                    else if(need.ready())home++;
                    else{field++;brush|=need.pattern();}
                }
            }
        }
        int watch=(focus==Focus.WILD || focus==Focus.ALL) && animals!=null?animals.open():0;
        boolean light=focus==Focus.LIMBO && limbo!=null && limbo.missing()>0;
        if(focus==Focus.LIMBO && (limbo==null || !limbo.valid()))trouble=true;
        return new PackingPlan(mode,longer,focus,field,home,watch,brush,light,trouble);
    }
    static PackingPlan inspect(net.minecraft.server.level.ServerPlayer p,Mode mode,boolean longer,Focus focus){
        var s=GoalSurvey.inspect(p);
        var limbo=focus==Focus.LIMBO?GoalLimbo.read(Exchange.ledger(p),LimboField.hazards(),
            LimboField.shore(),LimboField.archive()):null;
        return project(mode,longer,focus,s.book(),s.study(focus==Focus.WILD?null:mode),limbo,s.trouble());
    }
    // A plain book held back for observation can still be used to stamp a library page.
    void tools(HaulPlan.Planner planner,boolean quill,String offhand){
        if(observe() && !quill && !"minecraft:book".equals(offhand) && planner.free("minecraft:book")>0)
            planner.hold("minecraft:book",1,HaulPlan.Reason.TOOL);
    }
}
