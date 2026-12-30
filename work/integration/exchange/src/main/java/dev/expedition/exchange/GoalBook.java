package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Claims.Status;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.FieldKits.Mode;

/** Personal itinerary. Reduce to known pages and anonymous counts before building any chat links. */
record GoalBook(List<Stop> stops,List<Legacy> relics) {
    GoalBook { stops=List.copyOf(stops); relics=List.copyOf(relics); }
    static Mode route(Site site){
        // A volume groups stories. Routes instead group places one could visit together.
        return switch(site){
            case WELL,CRYPT,LANE,HEARTH,VAULT,VINE -> Mode.RUIN;
            case COLD,WARM,WRECK,QUAY,HEART -> Mode.DIVE;
            case LIBRARY,ECHO -> Mode.MINE;
            case GATE -> Mode.PATH;
        };
    }
    private static String rumor(Site site){
        return switch(site){
            case WELL -> "井绳晒裂了，水底的沙还留着指痕。";
            case CRYPT -> "沙丘下有间小屋，正门通不到那里。";
            case LANE -> "陶瓦露出了头。沿着旧街，刷一刷石子。";
            case HEARTH -> "街坊都走了。余烬底下还有一桌没收的碗。";
            case COLD -> "冷海的石砖缝里，沙砾偶尔会响。";
            case WARM -> "海水暖起来的地方，浅色石墙下积着细沙。";
            case WRECK -> "船早沉了，舱里还有信在等人来取。";
            case QUAY -> "潮水没过了屋檐。柜子里的东西还在。";
            case HEART -> "褪色海图上的红记号，正压在我的脉搏上。";
            case VAULT -> "沙下那间正厅，底下还有一层。小心落脚。";
            case VINE -> "藤蔓后面有一根绷紧的线。别碰它。";
            case GATE -> "脚印在那道烧黑的门框前断了。";
            case LIBRARY -> "地下石廊深处，偶尔传来翻书声。";
            case ECHO -> "地底的街道很静。别让它听见你开箱。";
        };
    }
    enum Stage { UNVISITED, SAMPLE, READY, STAMPED, PAUSED }
    record Stop(Mode mode,Site known,Stage stage,boolean stamped,int missing,List<String> carriedPieces,
                String rumor,List<String> reveal){
        Stop {
            carriedPieces=List.copyOf(carriedPieces);
            reveal=List.copyOf(reveal);
            require(known!=null || reveal.isEmpty() && carriedPieces.isEmpty(),"Hidden samples");
        }
        boolean needsWork(){return !stamped || missing>0;}
        boolean canCopy(){return stage==Stage.READY;}
    }
    // A pair is one requirement. Either pattern satisfies it. Only show a place after a personal lead.
    record Need(Mode mode,Site known,boolean pattern,boolean ready,boolean paused,List<String> choices){
        Need {
            choices=List.copyOf(choices);
            require(choices.isEmpty() || pattern && known!=null && choices.size()==2,"Hidden alternatives");
        }
    }
    record Legacy(Mode home,Relic revealed,Status state,List<Need> needs){
        Legacy {needs=List.copyOf(needs);}
        boolean relevant(Mode mode){
            return home==mode || needs.stream().anyMatch(n->n.mode==mode);
        }
        boolean local(Mode mode){return needs.stream().anyMatch(n->n.mode==mode && !n.paused);}
        boolean canCopy(Mode mode){return needs.stream().anyMatch(n->n.mode==mode && n.ready);}
    }
    List<Stop> at(Mode mode){return stops.stream().filter(s->s.mode==mode).toList();}
    int patterns(Mode mode){return at(mode).stream().mapToInt(Stop::missing).sum();}
    List<Legacy> related(Mode mode){return relics.stream().filter(r->r.relevant(mode)).toList();}
    int ready(Mode mode){return (int)at(mode).stream().filter(Stop::canCopy).count();}
    int missing(Mode mode){return (int)at(mode).stream().filter(s->!s.stamped).count();}
    static GoalBook read(Discovery data,CompoundTag ledger,UUID owner,Set<Site> valid,Set<Site> leads,Set<String> bag){
        return plan(data,ledger,data.load(ledger,owner),valid,leads,bag);
    }
    static GoalBook plan(Discovery data,CompoundTag ledger,Journal j,Set<Site> valid,Set<Site> leads,Set<String> bag){
        var stops=new EnumMap<Site,Stop>(Site.class);
        var deposits=new HashMap<String,Site>();
        for(var site:Site.values()){
            var items=data.pages().get(site).items();
            boolean stamped=j.sites().contains(site);
            boolean fresh=valid.contains(site) && leads.contains(site);
            boolean copy=false;
            int missing=0;
            var pieces=new ArrayList<String>();
            var reveal=new ArrayList<String>();
            for(String id:items){
                boolean pattern=sherd(id);
                if(pattern)require(deposits.put(id,site)==null,"Repeated find");
                boolean newPattern=pattern && !j.patterns().contains(id);
                if(newPattern){
                    missing++;
                    if(stamped && fresh)reveal.add(id);
                }
                if(fresh && bag.contains(id) && (!stamped || newPattern)){
                    copy=true;
                    if(newPattern)pieces.add(id);
                }
            }
            Stage stage=stamped && missing==0?Stage.STAMPED:!valid.contains(site)?Stage.PAUSED:
                !fresh?Stage.UNVISITED:copy?Stage.READY:Stage.SAMPLE;
            stops.put(site,new Stop(route(site),fresh || stamped?site:null,stage,stamped,missing,pieces,
                stage==Stage.UNVISITED && !stamped?rumor(site):"",reveal));
        }
        var relics=new ArrayList<Legacy>();
        for(var r:Relic.values()){
            var state=Claims.status(ledger,r.node,j::qualifies);
            if(state==Status.CLAIMED && (!r.ready(j) ||
                !"gear".equals(ledger.getCompound(Claims.KEY).getString(r.node.id()))))state=Status.INVALID;
            var needs=new ArrayList<Need>();
            if(state==Status.LOCKED){
                var anchor=stops.get(r.site);
                if(!anchor.stamped)needs.add(need(anchor,List.of(),anchor.canCopy()));
                for(var pair:r.pairs){
                    if(pair.stream().anyMatch(j.patterns()::contains))continue;
                    Site origin=deposits.get(pair.get(0));
                    require(origin!=null && pair.stream().allMatch(id->deposits.get(id)==origin),"Inconsistent pair");
                    var source=stops.get(origin);
                    needs.add(need(source,pair,pair.stream().anyMatch(source.carriedPieces::contains)));
                }
            }
            relics.add(new Legacy(route(r.site),state==Status.LOCKED || state==Status.INVALID?null:r,state,needs));
        }
        return new GoalBook(List.copyOf(stops.values()),relics);
    }
    private static Need need(Stop stop,List<String> pair,boolean ready){
        return new Need(stop.mode,stop.known,!pair.isEmpty(),ready,stop.stage==Stage.PAUSED,
            stop.reveal.containsAll(pair)?pair:List.of());
    }
    // At most one suggestion per route. Having an example takes priority over heading back out.
    record Advice(Mode mode,int priority,int count){}
    Advice advice(Mode mode){
        var active=at(mode).stream().filter(s->s.stage!=Stage.PAUSED && s.needsWork()).toList();
        if(ready(mode)>0)return new Advice(mode,0,ready(mode));
        int canClaim=(int)related(mode).stream().filter(r->r.state==Status.READY).count();
        if(canClaim>0)return new Advice(mode,1,canClaim);
        int last=(int)related(mode).stream().filter(r->r.local(mode) && r.needs.size()==1).count();
        if(last>0)return new Advice(mode,2,last);
        int compare=(int)active.stream().filter(s->s.stage==Stage.SAMPLE).count();
        if(compare>0)return new Advice(mode,3,compare);
        return active.isEmpty()?null:new Advice(mode,4,active.size());
    }
    Optional<Advice> suggest(){
        return Arrays.stream(Mode.values()).map(this::advice).filter(Objects::nonNull)
            .min(Comparator.comparingInt(Advice::priority).thenComparing(Comparator.comparingInt(Advice::count).reversed()));
    }
}
