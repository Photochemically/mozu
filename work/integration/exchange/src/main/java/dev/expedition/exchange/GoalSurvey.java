package dev.expedition.exchange;

import java.util.*;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.Discovery.Site;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Exchange.*;

/** Only the immutable budget index survives a request. Never retain player objects or their notes. */
record GoalSurvey(GoalBook book,Bestiary.Journal journal,Set<String> present,Set<String> bag,GoalRoster roster) {
    private static volatile GoalRoster index=GoalRoster.EMPTY;
    static GoalRoster candidates(){return index;}
    static void reset(){index=GoalRoster.EMPTY;}
    static void reload(ResourceManager manager){
        reset();
        if((loaded.goalPage()>0 || loaded.notePage()>0 && JourneyLog.enabled()) && loaded.departure().enabled() && BestiaryDesk.enabled()
            && ModList.get().isLoaded("expedition_bridge"))
            index=GoalRoster.load(name->resource(manager,name));
    }
    private static JsonObject resource(ResourceManager manager,String name){
        var id=ResourceLocation.parse("expedition_bridge:expedition_dungeons/"+name+".json");
        var resource=manager.getResource(id).orElse(null);
        if(resource==null)return null;
        try(var in=resource.open()){
            byte[] bytes=in.readNBytes(65537);
            if(bytes.length>65536)return null;
            return JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(java.io.IOException unavailable){return null;}
    }
    static Set<Site> leads(ServerPlayer p,Set<Site> valid){
        var leads=EnumSet.noneOf(Site.class);
        for(var site:Site.values())if(DiscoveryDesk.valid(p,site)){
            valid.add(site);
            if(done(p,site.trigger()))leads.add(site);
        }
        return leads;
    }
    static GoalSurvey inspect(ServerPlayer p){return inspect(p,true);}
    static GoalSurvey inspect(ServerPlayer p,boolean includeSites){
        var tag=ledger(p);
        var owner=p.getUUID();
        var bag=DiscoveryDesk.carried(p);
        GoalBook book=null;
        Bestiary.Journal journal=null;
        var present=new HashSet<String>();
        if(includeSites && DiscoveryDesk.enabled()){
            try{
                var valid=EnumSet.noneOf(Site.class);
                var leads=leads(p,valid);
                book=GoalBook.read(loaded.discovery(),tag,owner,valid,leads,bag);
            }catch(RuntimeException bad){ /* One bad book must not erase or unlock another. */ }
        }
        if(BestiaryDesk.enabled()){
            try{
                journal=Bestiary.Journal.load(tag,owner);
                for(var id:Bestiary.IDS)if(BestiaryDesk.present(id))present.add(id);
            }catch(RuntimeException bad){journal=null;}
        }
        return new GoalSurvey(book,journal,Set.copyOf(present),Set.copyOf(bag),index);
    }
    GoalRoster.Study study(Mode mode){
        return journal==null?new GoalRoster.Study(0,List.of(),0):roster.study(mode,journal,present);
    }
    String summary(Mode mode){
        var line=new StringJoiner(" · ");
        if(book!=null){
            if(book.missing(mode)>0)line.add("未拓地点 "+book.missing(mode));
            if(book.patterns(mode)>0)line.add("缺纹 "+book.patterns(mode));
            if(book.ready(mode)>0)line.add("可拓 "+book.ready(mode));
            int work=0,ready=0;
            for(var r:book.related(mode)){
                if(r.state()==Claims.Status.READY)ready++;
                if(r.local(mode))work++;
            }
            if(work>0)line.add("可推进旧物 "+work);
            if(ready>0)line.add("待领旧物 "+ready);
            if(book.at(mode).stream().anyMatch(s->s.stage()==GoalBook.Stage.PAUSED)
                || book.related(mode).stream().anyMatch(r->r.state()==Claims.Status.INVALID))line.add("部分记录待核对");
        }
        var species=study(mode);
        if(species.open()>0)line.add("待观察 "+species.open());
        if(line.length()==0){
            if(trouble())return "部分记录待核对";
            if(book==null && species.size()==0)return "暂无已核实的路线线索";
            return "本路线暂无缺页";
        }
        return line.toString();
    }
    boolean trouble(){
        return DiscoveryDesk.enabled() && book==null || BestiaryDesk.enabled() && journal==null;
    }
}
