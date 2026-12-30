package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Claims.Status;
import static dev.expedition.exchange.FieldKits.Mode;

/** Simulate the exact non-consuming impression once. No claim, inventory or journal is mutated. */
record OutlookResearch(GoalBook remaining,List<Sample> samples,List<Reward> rewards,
                       Set<Mode> training,Set<Volume> endings,Set<Mode> checkFirst,List<Step> steps,int sites,int patterns,int unlocks,boolean uncertain) {
    static final OutlookResearch EMPTY=new OutlookResearch(null,List.of(),List.of(),Set.of(),Set.of(),Set.of(),List.of(),0,0,0,false);
    enum Source { NET, BAG, CHECK }
    record Sample(String id,Source source,List<Site> sites){
        Sample {sites=List.copyOf(sites);}
    }
    // Do not expose a projected relic name until the player actually records it.
    record Reward(Volume volume,Catalog.Node node,Relic relic,boolean projected){}
    // Several physical routes can advance one volume. Count the milestone once, never once per route.
    record Step(Set<Mode> routes,String label,boolean powder){
        Step {routes=Set.copyOf(routes);}
    }
    private static List<Step> steps(Discovery data,CompoundTag tag,Journal after,Set<Site> valid){
        var steps=new ArrayList<Step>();
        for(var v:Volume.values()){
            var sites=v.sites();
            int n=after.count(v);
            if(n==0 || n==sites.size())continue;
            var routes=EnumSet.noneOf(Mode.class);
            for(var site:sites)if(valid.contains(site) && !after.sites().contains(site))routes.add(GoalBook.route(site));
            if(routes.isEmpty())continue;
            if(n==1)steps.add(new Step(routes,"「"+v.title+"」再拓一处，"+v.mode.title+"显迹粉可多辨一处",true));
            if(n==2 && Claims.status(tag,v.choices.get(1),after::qualifies)==Status.LOCKED)
                steps.add(new Step(routes,"再拓一处，可选「"+v.title+"」三处补给",false));
            if(n+1==sites.size())steps.add(new Step(routes,"再拓一处，可读完「"+v.title+"」卷",false));
        }
        if(after.patterns().size()==19){
            for(var site:Site.values())if(valid.contains(site) && data.pages().get(site).items().stream()
                .anyMatch(id->sherd(id) && !after.patterns().contains(id))){
                steps.add(new Step(Set.of(GoalBook.route(site)),"再拓最后一种陶纹，矿脉显迹粉可多辨一处",true));
                break;
            }
        }
        return steps;
    }
    OutlookResearch {
        steps=List.copyOf(steps);
        samples=List.copyOf(samples);rewards=List.copyOf(rewards);
        training=Set.copyOf(training);endings=Set.copyOf(endings);checkFirst=Set.copyOf(checkFirst);
    }
    int samples(Source source){return (int)samples.stream().filter(s->s.source()==source).count();}
    int portable(){return samples.size()-samples(Source.CHECK);}
    int ready(){return (int)rewards.stream().filter(r->!r.projected()).count();}
    static OutlookResearch read(Discovery data,CompoundTag tag,UUID owner,Set<Site> valid,Set<Site> leads,
                                Set<String> bag,OutlookHistory history){
        var before=data.load(tag,owner);
        var personal=EnumSet.noneOf(Site.class);
        personal.addAll(leads);
        personal.retainAll(valid);
        var after=data.copy(before,personal,bag);
        var related=new TreeMap<String,List<Site>>();
        for(var site:personal)for(var id:data.pages().get(site).items()){
            boolean held=bag.contains(id);
            if(!held && !history.carried().contains(id))continue;
            // Once a site can be stamped with a carried sample, do not send the player to storage
            // for another ordinary alternative. A missing pattern still has value on its own.
            var j=held?before:after;
            if(j.sites().contains(site) && (!sherd(id) || j.patterns().contains(id)))continue;
            related.computeIfAbsent(id,k->new ArrayList<>()).add(site);
        }
        var samples=new ArrayList<Sample>();
        related.forEach((id,sites)->{
            var src=!bag.contains(id)?Source.CHECK:history.net().contains(id)?Source.NET:Source.BAG;
            samples.add(new Sample(id,src,sites));
        });
        samples.sort(Comparator.comparing(Sample::source));
        // Compute outstanding needs from the hypothetical journal without re-reading or writing the NBT.
        var remaining=GoalBook.plan(data,tag,after,valid,personal,Set.of());
        var rewards=new ArrayList<Reward>();
        boolean bad=valid.size()!=Site.values().length;
        for(var v:Volume.values())for(var node:v.choices){
            var state=Claims.status(tag,node,before::qualifies);
            if(state==Status.INVALID || state==Status.CLAIMED && !before.qualifies(node.id()))bad=true;
            else if(state==Status.READY || state==Status.LOCKED && after.qualifies(node.id()))
                rewards.add(new Reward(v,node,null,state==Status.LOCKED));
        }
        int unlocks=0;
        for(var r:Relic.values()){
            var state=Claims.status(tag,r.node,before::qualifies);
            if(state==Status.INVALID || state==Status.CLAIMED && (!r.ready(before) ||
                !"gear".equals(tag.getCompound(Claims.KEY).getString(r.node.id()))))bad=true;
            else if(state==Status.READY)rewards.add(new Reward(null,r.node,r,false));
            else if(state==Status.LOCKED && r.ready(after))unlocks++;
        }
        var training=EnumSet.noneOf(Mode.class);
        for(var m:Mode.values())if(!before.trained(m) && after.trained(m))training.add(m);
        var endings=EnumSet.noneOf(Volume.class);
        for(var v:Volume.values())if(before.count(v)<v.sites().size() && after.count(v)==v.sites().size())endings.add(v);
        // A past manifest is a hint to check storage. It never contributes to unlocks or actual coverage.
        var checkFirst=EnumSet.noneOf(Mode.class);
        if(samples.stream().anyMatch(s->s.source()==Source.CHECK)){
            var possible=data.copy(after,personal,history.carried());
            var ifFound=GoalBook.plan(data,tag,possible,valid,personal,Set.of());
            for(var mode:Mode.values()){
                boolean changes=remaining.at(mode).stream().anyMatch(GoalBook.Stop::needsWork);
                if(changes && ifFound.at(mode).stream().noneMatch(GoalBook.Stop::needsWork))checkFirst.add(mode);
            }
            for(var relic:Relic.values()){
                if(relic.ready(after) || !relic.ready(possible))continue;
                var entry=remaining.relics().get(relic.ordinal());
                if(entry.state()==Status.LOCKED && entry.needs().size()==1)
                    checkFirst.add(entry.needs().get(0).mode());
            }
        }
        return new OutlookResearch(remaining,samples,rewards,training,endings,checkFirst,steps(data,tag,after,valid),after.sites().size()-before.sites().size(),
            after.patterns().size()-before.patterns().size(),unlocks,bad);
    }
}
