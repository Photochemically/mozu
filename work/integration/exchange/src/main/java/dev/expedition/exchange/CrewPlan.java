package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.FieldKits.Mode;

/** A roster-scoped note. Only fixed, expressly volunteered choices can enter this object. */
record CrewPlan(UUID revision,Map<UUID,Wish> wishes,Map<Job,List<UUID>> duties,Set<UUID> checked) {
    enum Wish {
        SURVEY("沿途勘察"), SITES("寻访旧址"), PATTERNS("找陶纹"), RELICS("合拓旧物"), WATCH("记录生物");
        final String label;
        Wish(String label){this.label=label;}
        List<Job> tools(Mode mode){
            return switch(this){
                case WATCH -> List.of(Job.GLASS,Job.BOOK);
                case PATTERNS -> List.of(Job.BRUSH);
                case SURVEY -> mode==Mode.PATH?List.of(Job.GLASS,Job.COMPASS):List.of(Job.GLASS);
                case SITES,RELICS -> List.of();
            };
        }
    }
    enum Job {
        GLASS("望远镜",false), BOOK("观测用书",false), BRUSH("刷子",false), COMPASS("普通指南针",false),
        LIGHTS("照明",true), MEALS("行粮",true), POWDERS("显迹粉",true);
        final String label;
        final boolean supply;
        Job(String label,boolean supply){this.label=label;this.supply=supply;}
    }
    enum Change { SHARE, HIDE, TAKE, RELEASE, CLEAR, READ, UNREAD }
    record Edit(Change change,Wish wish,Job job){
        Edit {
            Objects.requireNonNull(change);
            require((change==Change.SHARE)==(wish!=null),"Unexpected direction");
            require((change==Change.TAKE || change==Change.RELEASE)==(job!=null),"Unexpected duty");
        }
        static Edit share(Wish wish){return new Edit(Change.SHARE,wish,null);}
        static Edit duty(Job job,boolean take){return new Edit(take?Change.TAKE:Change.RELEASE,null,job);}
        static Edit check(boolean read){return new Edit(read?Change.READ:Change.UNREAD,null,null);}
        static Edit hide(){return new Edit(Change.HIDE,null,null);}
        static Edit clear(){return new Edit(Change.CLEAR,null,null);}
        boolean allowed(CrewRules.Options options){
            return (wish==null || options.wishes().contains(wish)) && (job==null || options.jobs().contains(job));
        }
    }
    CrewPlan {
        Objects.requireNonNull(revision);
        wishes=Map.copyOf(wishes);
        checked=Set.copyOf(checked);
        var copy=new EnumMap<Job,List<UUID>>(Job.class);
        duties.forEach((job,ids)->{
            require(ids.size()==new HashSet<>(ids).size(),"Duplicate volunteer");
            if(!ids.isEmpty())copy.put(job,List.copyOf(ids));
        });
        duties=Map.copyOf(copy);
    }
    static CrewPlan fresh(){return new CrewPlan(UUID.randomUUID(),Map.of(),Map.of(),Set.of());}
    List<UUID> volunteers(Job job){return duties.getOrDefault(job,List.of());}
    boolean takes(UUID id,Job job){return volunteers(job).contains(id);}
    boolean has(UUID id){return wishes.containsKey(id) || duties.values().stream().anyMatch(v->v.contains(id));}
    boolean fits(List<UUID> ids){
        return ids.containsAll(checked) && ids.containsAll(wishes.keySet()) && duties.values().stream().allMatch(ids::containsAll);
    }
    List<Job> openTools(Mode mode,CrewRules.Options options){
        var tools=EnumSet.noneOf(Job.class);
        for(var wish:wishes.values())tools.addAll(wish.tools(mode));
        tools.retainAll(options.jobs());
        return tools.stream().filter(job->volunteers(job).isEmpty()).toList();
    }
    CrewPlan depart(UUID id){
        var left=edit(id,Edit.clear());
        // Headcount changes the bill even when the departing member had not signed up.
        return new CrewPlan(UUID.randomUUID(),left.wishes,left.duties,Set.of());
    }
    CrewPlan edit(UUID id,Edit edit){
        var next=new HashMap<>(wishes);
        var jobs=new EnumMap<Job,List<UUID>>(Job.class);
        jobs.putAll(duties);
        switch(edit.change){
            case READ, UNREAD -> {
                var read=new HashSet<>(checked);
                if(edit.change==Change.READ)read.add(id);
                else if(!read.remove(id))return this;
                // Different members may acknowledge the same plan concurrently. A withdrawal retires old links.
                return new CrewPlan(edit.change==Change.READ?revision:UUID.randomUUID(),wishes,duties,read);
            }
            case SHARE -> next.put(id,edit.wish);
            case HIDE -> next.remove(id);
            case TAKE, RELEASE -> {
                var list=new ArrayList<>(volunteers(edit.job));
                if(edit.change==Change.RELEASE)list.remove(id);
                else if(!list.contains(id))list.add(id);
                jobs.put(edit.job,list);
            }
            case CLEAR -> {
                next.remove(id);
                jobs.replaceAll((job,ids)->ids.stream().filter(other->!id.equals(other)).toList());
            }
        }
        jobs.values().removeIf(List::isEmpty);
        if(next.equals(wishes) && jobs.equals(duties))
            return edit.change==Change.CLEAR?edit(id,Edit.check(false)):this;
        return new CrewPlan(UUID.randomUUID(),next,jobs,Set.of());
    }
    // Ties are joint suggestions. Silence never counts as a vote or a readiness report.
    List<Wish> leading(){
        int best=0;
        var result=new ArrayList<Wish>();
        for(var wish:Wish.values()){
            int votes=Collections.frequency(wishes.values(),wish);
            if(votes>best){result.clear();best=votes;}
            if(votes>0 && votes==best)result.add(wish);
        }
        return List.copyOf(result);
    }
}
