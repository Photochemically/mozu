package dev.expedition.exchange;

import java.util.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraftforge.fml.ModList;
import static net.minecraft.world.entity.EquipmentSlot.*;
import static dev.expedition.exchange.GearDecision.*;
import static dev.expedition.exchange.LoadoutFrame.Pick;
import static dev.expedition.exchange.PartFitPlan.Input;

/** One server command, one inventory capture. Lists never execute a recipe. */
final class GearPlanScan {
    final LoadoutScan scan;
    final LoadoutFrame<ItemStack> start;
    final EquipmentSlot target;
    final boolean held,mix,points,free;
    final ItemStack original;
    final SilentParts.View view;
    final Map<Integer,Weaves.Part> parts;
    final List<Spare> spares;
    final LoadoutReview.Effects current;

    // A pickaxe, a shovel and a hoe share a hand but not a job.
    enum Tool { PICK,SHOVEL,HOE }
    static Tool tool(ItemStack item){
        String id=SilentParts.key(item);
        if(id.equals("silentgear:pickaxe") || item.getItem() instanceof PickaxeItem)return Tool.PICK;
        if(id.equals("silentgear:shovel") || item.getItem() instanceof ShovelItem)return Tool.SHOVEL;
        if(id.equals("silentgear:hoe") || item.getItem() instanceof HoeItem)return Tool.HOE;
        return null;
    }
    static boolean suitable(EquipmentSlot slot,ItemStack raw){
        try{
            if(slot==null || raw.isEmpty() || raw.getCount()!=1 || !RepairWatch.safe(raw))return false;
            var item=raw.copy();
            return slot==LoadoutScan.target(item) && RepairWatch.inspect(item)!=null && !SuitBag.bound(item)
                && (slot!=MAINHAND || tool(item)!=null);
        }catch(RuntimeException invalid){return false;}
    }
    static boolean sameKind(EquipmentSlot slot,ItemStack before,ItemStack after){
        return suitable(slot,before) && suitable(slot,after)
            && (slot!=MAINHAND || tool(before)==tool(after));
    }
    GearPlanScan(LoadoutScan scan,EquipmentSlot requested,boolean mix){
        this.scan=scan;
        this.mix=mix;
        held=requested==null;
        if(held){
            // An armour piece held for the workbench is first previewed as worn.
            // The displaced armour remains in hand in ALL three alternatives.
            var pick=scan.candidate(scan.before.selected());
            if(pick==null || !pick.target().isArmor())throw new IllegalArgumentException("Not held armour");
            target=pick.target();
            start=scan.before.preview(List.of(pick));
        }else{
            target=requested;
            start=scan.before;
        }
        original=start.at(target);
        if(!suitable(target,original))throw new IllegalArgumentException("Not supported");
        points=ModList.get().isLoaded("apotheosis");
        free=scan.player.getAbilities().instabuild;
        current=scan.inspect(start);
        view=PartFit.enabled() && target!=OFFHAND?SilentParts.inspect(original,true):null;
        parts=view==null?Map.of():PartFit.stock(scan.before,!held && target.isArmor());
        var available=new ArrayList<Spare>();
        for(int i=0;i<=LoadoutFrame.OFFHAND;i++){
            if(held && i==start.selected())continue;
            var pick=scan.candidate(i);
            if(pick==null || pick.target()!=target)continue;
            try{
                var raw=start.source(i);
                if(raw==original || !sameKind(target,original,raw))continue;
                available.add(new Spare(i,RepairWatch.inspect(raw.copy())));
            }catch(RuntimeException invalid){/* Skip this slot only. */}
        }
        available.sort(ORDER);
        spares=List.copyOf(available);
    }
    int spare(int number){
        if(number==0)return spares.isEmpty()?-1:spares.get(0).index();
        return spares.stream().anyMatch(s->s.index()==number-1)?number-1:-1;
    }
    List<Input> automatic(){
        if(view==null || parts.isEmpty())return List.of();
        var job=view.layout().tool()?current.job():null;
        if(view.layout().tool() && job==null)return List.of();
        var suggestions=PartGuide.options(scan.rules,view.layout(),job,new HashSet<>(parts.values()));
        for(var pick:suggestions){
            if(!view.layout().tool() && pick.result().rate(pick.rule())<=current.guard(scan.rules,scan.guard,pick.rule().effect()))
                continue;
            var selected=PartFitPlan.locate(pick.needed(),parts);
            if(!selected.isEmpty())return selected;
        }
        return List.of();
    }
    List<Input> select(int first,int other){
        if(first==0)return automatic();
        var selection=new ArrayList<Input>();
        for(int number:new int[]{first,other})if(number!=0){
            var part=parts.get(number-1);
            if(part==null || !part.slot().accepts(view.layout().tool()))return List.of();
            selection.add(new Input(number-1,part));
        }
        return List.copyOf(selection);
    }
    record Fitting(PartFitPlan plan,PartRecipe.Result result,FitReceipt.Sample old,FitReceipt.Sample now){}
    Fitting fit(List<Input> inputs){
        if(view==null || inputs.isEmpty())return null;
        var plan=target.isArmor() && !held?PartFitPlan.worn(view.layout(),inputs):
            PartFitPlan.build(start.selected(),view.layout(),inputs);
        var result=PartRecipe.run(scan,original,plan);
        if(result==null || !suitable(target,result.product()) || !result.product().copy().canEquip(target,scan.player))return null;
        var old=FitReceipt.Sample.read(original,view);
        var now=FitReceipt.Sample.read(result.product(),result.view());
        return old.accepts(now)?new Fitting(plan,result,old,now):null;
    }
    record Choice(Facts facts,LoadoutFrame<ItemStack> frame,LoadoutCost.Bill bill,LoadoutReview.Effects equipped,
                  RepairWatch.Wear wear,int after,List<LoadoutReview.Change> changes,RepairRoster.Fees fees) {}
    Choice assess(Way way,int index,Fitting fit){
        var frame=switch(way){
            case KEEP->start;
            case SWAP->start.preview(List.of(new Pick(index,target)));
            case FIT->start.refit(fit.result.product(),target,fit.result.leftover());
        };
        var equipped=way==Way.KEEP?current:scan.inspect(frame);
        var bill=LoadoutCost.Bill.read(scan.player,frame,mix);
        var plan=bill.plan();
        var later=serviced(equipped,plan,LoadoutCost.lowFaraday(scan,frame,equipped));
        var changes=LoadoutReview.diff(current,later,scan.rules,scan.guard);
        var wear=RepairWatch.inspect(frame.at(target).copy());
        int after=projected(wear,plan,RepairWatch.place(target));
        var fees=plan.fees(points?ServiceAnvil::points:n->n);
        var facts=Facts.of(way,plan,after<0 || !bill.shelf().notes.isEmpty(),
            way==Way.FIT?fit.plan.inputs():List.of(),fees,points,free,changes.stream().anyMatch(LoadoutReview.Change::lost));
        return new Choice(facts,frame,bill,equipped,wear,after,changes,fees);
    }
    void remember(Choice fitted,Fitting fit){
        if(fitted.facts.way()!=Way.FIT)throw new IllegalArgumentException("Missing fit");
        // The 0.48 receipt compares the as-crafted item before any subsequent service.
        var bill=fitted.bill();
        var estimate=new LoadoutDesk.Estimate(fitted.equipped,scan.guard,
            LoadoutCost.Summary.of(bill.plan(),points,free,!bill.shelf().notes.isEmpty()));
        FitReceipt.save(scan,target,fit.old,fit.now,fit.plan,estimate,mix);
    }
}
