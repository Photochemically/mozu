package dev.expedition.exchange;

import java.util.*;
import net.minecraft.world.entity.EquipmentSlot;
import static dev.expedition.exchange.RepairRoster.*;

/** Independent alternatives for a single destination. Never sum the three bills. */
final class GearDecision {
    private GearDecision(){}
    enum Way {
        KEEP("修原件"), FIT("换部件"), SWAP("换整件");
        final String label;
        Way(String label){this.label=label;}
    }
    static boolean read(com.google.gson.JsonElement file){
        var obj=file.getAsJsonObject();
        Catalog.fields(obj,"schema","page","parts","spares");
        Catalog.integer(obj,"schema",1);
        Catalog.require(Catalog.integer(obj,"page",LoadoutReview.PAGE)==LoadoutReview.PAGE
                && Catalog.integer(obj,"parts",2)==2 && Catalog.integer(obj,"spares",1)==1,"Unexpected decision limits");
        return true;
    }
    // A spare with more wear left is a reproducible example, not a recommendation.
    record Spare(int index,RepairWatch.Wear wear){
        Spare {
            if(index<0 || index>LoadoutFrame.OFFHAND || wear==null || wear.max()<=0 || wear.left()<=0 || wear.damage()<0)
                throw new IllegalArgumentException("Not a usable spare");
        }
    }
    static final Comparator<Spare> ORDER=(a,b)->{
        int fraction=Long.compare((long)b.wear.left()*a.wear.max(),(long)a.wear.left()*b.wear.max());
        if(fraction!=0)return fraction;
        int left=Integer.compare(b.wear.left(),a.wear.left());
        return left!=0?left:Integer.compare(a.index,b.index);
    };

    // Compare the exact maintenance requirements, including grade and kit slot.
    // A new part or a spare is shown separately. It is not an ordinary repair input.
    static boolean lighter(Plan a,Plan b){
        if(a.limited() || b.limited() || a.unresolved()!=0 || b.unresolved()!=0
                || a.missing()!=0 || b.missing()!=0)return false;
        boolean saved=a.needs().size()<b.needs().size();
        for(var entry:a.needs().entrySet()){
            var other=b.needs().get(entry.getKey());
            if(other==null || entry.getValue().units()>other.units())return false;
            saved|=entry.getValue().units()<other.units();
        }
        return saved;
    }
    static String upgrades(net.minecraft.nbt.CompoundTag original,net.minecraft.nbt.CompoundTag candidate){
        if(original==null)return "";
        var changes=new StringJoiner("、");
        for(var key:List.of("Enchantments","affix_data")){
            var tag=original.get(key);
            if(tag==null || tag instanceof net.minecraft.nbt.ListTag l && l.isEmpty()
                || tag instanceof net.minecraft.nbt.CompoundTag c && c.isEmpty())continue;
            if(candidate==null || !tag.equals(candidate.get(key)))
                changes.add(key.equals("Enchantments")?"附魔":"神化数据（含词缀、孔位和宝石）");
        }
        return changes.toString();
    }
    static Row row(Plan plan,String place){
        for(var row:plan.rows())if(row.job().place().equals(place))return row;
        return null;
    }
    static int projected(RepairWatch.Wear wear,Plan plan,String place){
        if(wear==null)return -1;
        if(wear.damage()==0)return wear.left();
        var row=row(plan,place);
        if(row==null || row.job().damage()!=wear.damage() || row.job().max()!=wear.max())return -1;
        return row.advised();
    }
    static LoadoutReview.Effects serviced(LoadoutReview.Effects now,Plan plan,Set<String> lowFaraday){
        var suit=now.suit();
        if(suit.mixed() && suit.pair(true)==ArmorSets.Family.FARADAY && !lowFaraday.isEmpty()
                && lowFaraday.stream().allMatch(place->{
                    var r=row(plan,place);
                    return r!=null && r.job().left()*2L<r.job().max() && r.advised()*2L>=r.job().max();
                })){
            var ready=EnumSet.noneOf(ArmorSets.Family.class);
            ready.addAll(suit.ready());
            ready.add(ArmorSets.Family.FARADAY);
            suit=new ArmorSets.Result(suit.counts(),Set.copyOf(ready));
        }
        var job=now.job();
        var main=row(plan,RepairWatch.place(EquipmentSlot.MAINHAND));
        if(now.tool()!=null && job!=null && main!=null && job.remaining()==main.job().left() && job.max()==main.job().max())
            job=new Weaves.Job(job.y(),job.wet(),job.away(),main.advised(),job.max());
        return new LoadoutReview.Effects(suit,now.armor(),now.tool(),job,now.surveys(),now.air());
    }

    // Precious inputs cannot be traded off against each other at an invented exchange rate.
    record Reserve(int gradedParts,int gradedUnits,int stones,int kits){
        static Reserve count(Plan plan,List<PartFitPlan.Input> inputs){
            int parts=0,grades=0,stones=0,kits=0;
            for(var pick:inputs)if(pick.part().grade()!=Weaves.Quality.NONE)parts++;
            for(var row:plan.rows())for(var draw:row.draws()){
                var s=draw.step();
                if(s.method()==Method.KIT)kits+=draw.allocated();
                else if(s.method()==Method.STONE)stones+=draw.allocated();
                else if(s.material().grade()!=Weaves.Quality.NONE)grades+=draw.allocated();
            }
            return new Reserve(parts,grades,stones,kits);
        }
        boolean spared(){return gradedParts+gradedUnits+stones+kits==0;}
        String text(){
            var list=new StringJoiner("、");
            if(gradedParts>0)list.add("分级部件 ×"+gradedParts);
            if(gradedUnits>0)list.add("分级料 ×"+gradedUnits);
            if(stones>0)list.add("备用法石 ×"+stones);
            if(kits>0)list.add("维修包 ×"+kits);
            return list.toString();
        }
    }
    record Facts(Way way,boolean complete,boolean limited,Reserve reserve,long xp,boolean loss){
        static Facts of(Way way,Plan plan,boolean unsafe,List<PartFitPlan.Input> parts,
                        Fees fees,boolean points,boolean free,boolean loss){
            boolean complete=!unsafe && plan.unresolved()==0 && plan.missing()==0 && plan.ready()==plan.rows().size();
            return new Facts(way,complete,plan.limited(),Reserve.count(plan,parts),
                free?0:points?fees.points():fees.levels(),loss);
        }
    }
    static String names(List<Facts> list){
        return String.join("、",list.stream().map(f->f.way.label).toList());
    }
    static List<String> hints(List<Facts> choices,boolean points,boolean free){
        var ready=choices.stream().filter(Facts::complete).toList();
        var lines=new ArrayList<String>();
        if(ready.isEmpty())return List.of("没有确认能用现有材料修满整套的方案。先看缺料和未核算项。");
        lines.add((ready.size()==choices.size() && choices.size()>1?"已列方案的材料都够":"材料足够修满整套 · "+names(ready))
            +(ready.stream().anyMatch(Facts::limited)?"（仅已查分法）":""));
        if(ready.size()>1){
            var spare=ready.stream().filter(f->f.reserve.spared()).toList();
            if(!spare.isEmpty() && spare.size()!=ready.size())lines.add("可留分级料、分级部件、法石与维修包 · "+names(spare));
            var keep=ready.stream().filter(f->!f.loss).toList();
            if(!keep.isEmpty() && keep.size()!=ready.size())lines.add("已核算的套装、专长与观测无损失 · "+names(keep));
            if(!free && ready.stream().allMatch(f->f.xp>=0 && !f.limited)){
                long min=ready.stream().mapToLong(Facts::xp).min().orElseThrow();
                var least=ready.stream().filter(f->f.xp==min).toList();
                if(least.size()!=ready.size())
                    lines.add("上述可修满方案中预计上砧费用较低 · "+names(least)+"（"+min+(points?" 点":" 级")+"）");
            }
        }
        return List.copyOf(lines);
    }
}
