package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Weaves.Effect;

/** Compare the same rules used by the active event handlers. Percentages from different
 * handlers are deliberately kept separate. A higher material grade is never a suit bonus. */
final class LoadoutReview {
    static final int PAGE=6;
    private LoadoutReview(){}
    static boolean read(com.google.gson.JsonElement file){
        var root=file.getAsJsonObject();
        Catalog.fields(root,"schema","page","slots");
        Catalog.integer(root,"schema",1);
        Catalog.require(Catalog.integer(root,"page",PAGE)==PAGE && Catalog.integer(root,"slots",2)==2,
                "Unexpected comparison limits");
        return true;
    }
    record Effects(ArmorSets.Result suit,Weaves.Worn armor,Weaves.Layout tool,Weaves.Job job,
                   Set<FieldKits.Mode> surveys,FieldSupplies.Gauge air){
        Effects {surveys=Set.copyOf(surveys);}
        int guard(Weaves table,LimboGuard notes,Effect e){
            return notes.strongest(armor.protection(table,e),suit,e);
        }
        int work(Weaves table){return tool==null?0:table.chance(tool,job);}
    }
    record Change(String text,boolean lost){}
    private static void rate(List<Change> out,String name,int left,int right){
        if(left!=right)out.add(new Change(name+" "+left+"% → "+right+"%",left>right));
    }
    private static int potential(Weaves table,Weaves.Layout tool,Effect effect){
        if(tool==null)return 0;
        int best=0;
        for(var rule:table.rules())if(rule.effect()==effect)best=Math.max(best,tool.rate(rule));
        return best;
    }
    static List<Change> diff(Effects a,Effects b,Weaves table,LimboGuard notes){
        return diff(a,b,table,notes,notes);
    }
    static List<Change> diff(Effects a,Effects b,Weaves table,LimboGuard notes,LimboGuard current){
        var out=new ArrayList<Change>();
        for(var family:ArmorSets.Family.values()){
            int from=a.suit.power(family),to=b.suit.power(family);
            if(from!=to)out.add(new Change(family.title+" · "+(from==0?"无":family.effect(from))+" → "+
                (to==0?"无":family.effect(to)),from>to));
        }
        if(a.suit.linked()!=b.suit.linked())out.add(new Change(b.suit.linked()?"科技与神秘两对联动":"失去科技与神秘两对联动",a.suit.linked()));
        for(var e:Effect.values()){
            if(e.tool)rate(out,"省耗条件 · "+e.label,potential(table,a.tool,e),potential(table,b.tool,e));
            else {
                int from=a.guard(table,notes,e),to=b.guard(table,current,e);
                int left=a.armor.protection(table,e),right=b.armor.protection(table,e);
                int oldGuard=notes.protection(a.suit,e),newGuard=current.protection(b.suit,e);
                if(left!=right || oldGuard!=newGuard)out.add(new Change(e.label+"减伤 "+from+"% → "+to+
                    "%（材料 "+left+" → "+right+"，合影 "+oldGuard+" → "+newGuard+"，取高）",from>to));
            }
        }
        rate(out,"当前环境主手省耗",a.work(table),b.work(table));
        for(var mode:FieldKits.Mode.values()){
            boolean had=a.surveys.contains(mode),has=b.surveys.contains(mode);
            if(had!=has)out.add(new Change((had?"失去":"获得")+"观测 · "+mode.title,had));
        }
        if(!a.air.equals(b.air))out.add(new Change("储气 · "+a.air.text()+" → "+b.air.text(),
            b.air.stored()<a.air.stored() || b.air.capacity()<a.air.capacity()));
        out.sort(Comparator.comparing(Change::lost).reversed());
        return List.copyOf(out);
    }

    // A tool's low-durability benefit and Faraday's half-durability requirement can
    // change after service, even with the same items and no change of material grade.
    static List<String> maintenance(Effects state,Weaves table,Set<String> faradaySlots,RepairRoster.Plan plan){
        var result=new ArrayList<String>();
        var suit=state.suit();
        boolean partial=suit.mixed() && suit.pair(true)==ArmorSets.Family.FARADAY
            && !suit.ready().contains(ArmorSets.Family.FARADAY);
        int checked=0;
        var missing=new StringJoiner("、");
        for(var row:plan.rows()){
            var job=row.job();
            if(partial && faradaySlots.contains(job.place()) && job.left()<job.max()-job.max()/2){
                checked++;
                int shortfall=job.max()-job.max()/2-row.advised();
                if(shortfall>0)missing.add(job.place()+"差 "+shortfall+" 点耐久");
            }
            if(state.tool()!=null && job.place().equals(RepairWatch.place(net.minecraft.world.entity.EquipmentSlot.MAINHAND))){
                var here=state.job();
                if(here.remaining()!=job.left() || here.max()!=job.max())continue;
                var later=new Weaves.Job(here.y(),here.wet(),here.away(),row.advised(),job.max());
                int now=state.work(table),next=table.chance(state.tool(),later);
                if(now!=next)result.add("主手修后省耗 "+now+"% → "+next+"%（低耐久条件改变）");
            }
        }
        if(partial && checked>0 && checked==faradaySlots.size()){
            if(missing.length()>0)result.add("法拉第服修后距半耐久仍有缺口 · "+missing);
            else result.add(suit.ready().contains(suit.pair(false))?
                "法拉第服修后可恢复两对联动，交互距离加成 +0.5 → +0.75 格":
                "法拉第服修后满足半耐久，神秘一对仍需一件附耐久");
        }
        return List.copyOf(result);
    }

    record StockChange(RepairRoster.Supply key,RepairRoster.Need before,RepairRoster.Need after) {
        boolean worse(){return after.missing()>before.missing();}
    }
    static List<StockChange> materials(RepairRoster.Plan left,RepairRoster.Plan right){
        return materials(left.needs(),right.needs());
    }
    static List<StockChange> materials(Map<RepairRoster.Supply,RepairRoster.Need> left,Map<RepairRoster.Supply,RepairRoster.Need> right){
        var keys=new LinkedHashSet<>(left.keySet());
        keys.addAll(right.keySet());
        var none=new RepairRoster.Need(0,0);
        var result=new ArrayList<StockChange>();
        for(var key:keys){
            var a=left.getOrDefault(key,none);
            var b=right.getOrDefault(key,none);
            if(!a.equals(b))result.add(new StockChange(key,a,b));
        }
        result.sort(Comparator.comparing(StockChange::worse).reversed());
        return List.copyOf(result);
    }
    static String wear(RepairWatch.Wear wear){
        long percent=(long)wear.left()*100/wear.max();
        return wear.label()+"（"+(percent==0 && wear.left()>0?"<1":Long.toString(percent))+"%）";
    }
}
