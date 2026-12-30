package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.TravelFrame.*;
import static dev.expedition.exchange.TravelFrame.Field.*;
import static dev.expedition.exchange.TravelRecord.Focus;

/** Compare permanent, personal records. A row is a story, not an item count or an entitlement. */
record TravelReport(List<Goal> goals,List<Gain> gains,List<String> warnings) {
    enum Metric {
        PLACE(Focus.SITES,"地点拓印"), PIECE(Focus.POTTERY,"陶纹"), STEP(Focus.RELICS,"合拓条件"),
        PICKUP(Focus.RELICS,"出发时待领"), STUDY(Focus.WILD,"辨明生物"),
        ANOMALY(Focus.LIMBO,"异常与遗物"), ECHO(Focus.LIMBO,"合影"), RUIN(Focus.LIMBO,"遗址与奇遇");
        final Focus focus;
        final String label;
        Metric(Focus focus,String label){this.focus=focus;this.label=label;}
    }
    record Goal(Metric metric,int needed,int done){
        Goal {require(needed>0 && done>=0 && done<=needed,"Invalid objective");}
    }
    enum Topic {
        LEAD("新线索"), PRINT("新拓印"), FOUND("新线索与拓印"), PATTERN("新陶纹"),
        PROGRESS("合拓推进"), UNLOCK("新合拓 · 待领"), CLAIM("已领取"), BOTH("新合拓并领取"),
        FIRST("初见"), IDENTIFIED("新辨明"), ENCOUNTER("初见并辨明"),
        THREE("三异与遗物"), HUNT("潮汐与遗物"), PHOTO("新合影"), STORY("遗址残章"), RARE("潮间奇遇");
        final String label;
        Topic(String label){this.label=label;}
    }
    // An incomplete relic receives an anonymous progress string, never its key or a list of hidden ingredients.
    record Gain(Topic topic,String key,boolean related){}
    TravelReport {
        goals=List.copyOf(goals);gains=List.copyOf(gains);warnings=List.copyOf(warnings);
    }
    int count(Topic... types){
        var include=Set.of(types);
        return (int)gains.stream().filter(g->include.contains(g.topic)).count();
    }
    String headline(){
        var text=new StringJoiner(" · ");
        int sites=count(Topic.LEAD,Topic.PRINT,Topic.FOUND);
        int patterns=count(Topic.PATTERN);
        int relics=count(Topic.PROGRESS,Topic.UNLOCK,Topic.CLAIM,Topic.BOTH);
        int creatures=count(Topic.FIRST,Topic.IDENTIFIED,Topic.ENCOUNTER);
        int limbo=count(Topic.THREE,Topic.HUNT,Topic.PHOTO,Topic.STORY,Topic.RARE);
        if(sites>0)text.add("地点 "+sites);
        if(patterns>0)text.add("陶纹 "+patterns);
        if(relics>0)text.add("旧物进展 "+relics);
        if(creatures>0)text.add("生物 "+creatures);
        if(limbo>0)text.add("边狱 "+limbo);
        if(text.length()==0)text.add("暂无可核实的新见闻");
        if(!warnings.isEmpty())text.add("部分待核");
        return text.toString();
    }
    // Show the actual milestones as well as the distinct entries. Never add these overlapping counts together.
    String milestones(){
        var text=new StringJoiner(" · ");
        add(text,"新拓印",count(Topic.PRINT,Topic.FOUND));
        add(text,"新陶纹",count(Topic.PATTERN));
        add(text,"新合拓",count(Topic.UNLOCK,Topic.BOTH));
        add(text,"领旧物",count(Topic.CLAIM,Topic.BOTH));
        add(text,"初见",count(Topic.FIRST,Topic.ENCOUNTER));
        add(text,"辨明",count(Topic.IDENTIFIED,Topic.ENCOUNTER));
        add(text,"异常遗物",count(Topic.THREE,Topic.HUNT));
        add(text,"合影",count(Topic.PHOTO));
        add(text,"遗址",count(Topic.STORY));
        add(text,"奇遇",count(Topic.RARE));
        return text.toString();
    }
    private static void add(StringJoiner text,String label,int n){if(n>0)text.add(label+" "+n);}
    static TravelReport compare(Mode route,Focus focus,Paper paper,TravelFrame start,TravelFrame end){
        var b=new Builder(route,focus,start,end);
        b.traces(paper);
        b.animals();
        b.other(FOLIO,"三异",Metric.ANOMALY,Topic.THREE);
        b.other(TIDE,"潮汐",Metric.ANOMALY,Topic.HUNT);
        b.other(PAIRS,"合影",Metric.ECHO,Topic.PHOTO);
        b.other(ARCHIVE,"遗址",Metric.RUIN,Topic.STORY);
        return b.build();
    }
    private static final class Builder {
        final Mode mode;
        final Focus focus;
        final TravelFrame a,b;
        final EnumMap<Metric,Goal> goals=new EnumMap<>(Metric.class);
        final List<Gain> gains=new ArrayList<>();
        final Set<String> warnings=new LinkedHashSet<>();
        Builder(Mode mode,Focus focus,TravelFrame a,TravelFrame b){
            this.mode=mode;this.focus=focus;this.a=a;this.b=b;
        }
        TravelReport build(){
            var rows=new ArrayList<>(goals.values());
            rows.sort(Comparator.comparing(g->g.metric.focus!=focus));
            gains.sort(Comparator.comparing(g->!g.related));
            return new TravelReport(rows,gains,List.copyOf(warnings));
        }
        boolean both(Field field,String name){
            if(a.get(field)>=0 && b.get(field)>=0)return true;
            if(a.get(field)!=OFF || b.get(field)!=OFF)warnings.add(name+"记录不全");
            return false;
        }
        boolean consistent(Field... fields){
            for(var f:fields)if(!subset(a.get(f),b.get(f)))return false;
            return true;
        }
        boolean has(int value,int index){return (value&bit(index))!=0;}
        int delta(Field field){return b.get(field)&~a.get(field);}
        boolean local(Site s){return GoalBook.route(s)==mode;}
        void target(Metric m,int eligible,int completed){
            if(eligible==0)return;
            goals.merge(m,new Goal(m,Integer.bitCount(eligible),Integer.bitCount(eligible&completed)),
                (x,y)->new Goal(m,x.needed+y.needed,x.done+y.done));
        }
        void traces(Paper paper){
            if(!both(VALID,"拾遗"))return;
            if(paper==null || !paper.matches(a) || !paper.matches(b)){
                warnings.add("陶纹出处有变化或记录不一致");return;
            }
            if(!consistent(STAMPS,PATTERNS,READY)){
                warnings.add("拓印记录回退");return;
            }
            int enabled=a.get(VALID)&b.get(VALID);
            if(a.get(VALID)!=b.get(VALID) || enabled!=VALID.limit)warnings.add("部分地点规则待核");
            int reliable=enabled&~(a.get(LEADS)&~b.get(LEADS));
            if(reliable!=enabled)warnings.add("部分线索回退");
            int places=mask(PLACES,this::local)&reliable;
            target(Metric.PLACE,places&~a.get(STAMPS),b.get(STAMPS));
            for(var site:PLACES){
                int n=site.ordinal();
                if(!has(reliable,n))continue;
                boolean lead=has(delta(LEADS),n) && !has(a.get(STAMPS),n);
                boolean stamped=has(delta(STAMPS),n);
                if(lead || stamped)gains.add(new Gain(stamped?(lead?Topic.FOUND:Topic.PRINT):Topic.LEAD,
                    site.key(),local(site)));
            }
            int patterns=mask(paper.ids(),id->has(places,paper.origins().get(id).ordinal()));
            target(Metric.PIECE,patterns&~a.get(PATTERNS),b.get(PATTERNS));
            for(int n=0;n<paper.ids().size();n++)if(has(delta(PATTERNS),n)){
                var id=paper.ids().get(n);
                var site=paper.origins().get(id);
                if(has(reliable,site.ordinal()))gains.add(new Gain(Topic.PATTERN,id,local(site)));
            }
            for(var r:OLD)relic(paper,r,reliable);
        }
        void relic(Paper paper,Relic r,int reliable){
            int n=r.ordinal();
            if(has(a.get(INVALID)|b.get(INVALID),n) || has(a.get(CLAIMED)&~b.get(CLAIMED),n)){
                warnings.add("部分旧物领取记录待核");return;
            }
            if(has(a.get(CLAIMED),n))return;
            boolean home=local(r.site);
            boolean ready=has(a.get(READY),n);
            boolean taken=has(b.get(CLAIMED),n);
            if(ready){
                if(home)target(Metric.PICKUP,1,taken?1:0);
                if(taken)gains.add(new Gain(Topic.CLAIM,r.key(),home));
                return;
            }
            int prior=0,after=0;
            boolean helped=false,uncertain=false;
            for(int i=-1;i<r.pairs.size();i++){
                Site source=i<0?r.site:paper.origins().get(r.pairs.get(i).get(0));
                int needed=i<0?bit(source.ordinal()):paper.pair(r.pairs.get(i));
                Field field=i<0?STAMPS:PATTERNS;
                boolean had=(a.get(field)&needed)!=0,got=(b.get(field)&needed)!=0;
                if(had)prior++;
                if(got)after++;
                if(!had && got && !has(reliable,source.ordinal()))uncertain=true;
                if(!had && local(source) && has(reliable,source.ordinal())){
                    target(Metric.STEP,1,got?1:0);
                    helped|=got;
                }
            }
            if(uncertain){warnings.add("部分合拓来源待核");return;}
            if(after==3)gains.add(new Gain(taken?Topic.BOTH:Topic.UNLOCK,r.key(),home || helped));
            else if(after>prior)gains.add(new Gain(Topic.PROGRESS,prior+"/3 → "+after+"/3",home || helped));
        }
        void animals(){
            if(!both(PRESENT,"异闻"))return;
            if(!consistent(SEEN,STUDIED)){warnings.add("异闻记录回退");return;}
            int visible=a.get(PRESENT)&b.get(PRESENT);
            if(a.get(PRESENT)!=b.get(PRESENT))warnings.add("生物名册变动，仅比较两端都有的条目");
            // Targets are fixed at departure. A newly eligible destination is not retroactive.
            int scope=focus==Focus.WILD?visible:a.get(LOCAL)&visible;
            target(Metric.STUDY,scope&~a.get(STUDIED),b.get(STUDIED));
            for(int i=0;i<SPECIES.size();i++)if(has(visible,i)){
                boolean first=has(delta(SEEN),i),studied=has(delta(STUDIED),i);
                if(first || studied)gains.add(new Gain(studied?(first?Topic.ENCOUNTER:Topic.IDENTIFIED):Topic.FIRST,
                    SPECIES.get(i),has(scope,i)));
            }
        }
        void other(Field f,String title,Metric metric,Topic topic){
            if(!both(f,title))return;
            if(!consistent(f)){warnings.add(title+"记录回退");return;}
            boolean aim=focus==Focus.LIMBO;
            if(aim)target(metric,f.limit&~a.get(f),b.get(f));
            for(int i=1;i<=f.limit;i<<=1)if((delta(f)&i)!=0){
                var kind=f==ARCHIVE && (i&LimboArchive.RARE)!=0?Topic.RARE:topic;
                gains.add(new Gain(kind,Integer.toString(i),aim));
            }
        }
    }
}
