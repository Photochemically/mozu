package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.WorkFloor.*;

/** One view of the local workshop. A building block is not proof of a connected line. */
final class MidWorkshop {
    private MidWorkshop(){}
    static Map<String,Site> sites(WorkFloor floor,boolean blueprint){
        var sites=new HashMap<String,Site>();
        sites.put(HAND,new Site("手工",Level.READY,null,""));
        sites.put(LOOM,floor.site(Tool.WEAVE));
        sites.put(BENCH,floor.site(Tool.TABLE));
        sites.put(OVEN,floor.site(Tool.SMELT));
        sites.put(RAM,floor.site(Tool.PRESS));
        sites.put(SPOUT,floor.site(Tool.POUR));
        sites.put(FURNACE,floor.site(Tool.BLAST));
        sites.put(PRESS_LINE,floor.site(Tool.COMPACT));
        sites.put(MIX_LINE,floor.site(Tool.HEAT));
        sites.put(CRAFTER,floor.site(Tool.PARTS));
        var desk=floor.site(Tool.DESK);
        if(!blueprint&&desk.level()==Level.VERIFY)
            desk=new Site(desk.station(),Level.ADJUST,desk.pos(),"未随身带制作组件蓝图，先查台内");
        sites.put(BLUEPRINT,desk);
        return Map.copyOf(sites);
    }
    static Site site(Map<String,Site> sites,List<Job> jobs,String station){
        var site=sites.get(station);
        if(site==null)return null;
        if(station.equals(BLUEPRINT)&&site.level()==Level.ADJUST
                &&jobs.stream().anyMatch(j->j.product().equals(PRINT)))
            return new Site(site.station(),Level.VERIFY,site.pos(),"做好蓝图后核对装配台");
        if(station.equals(LOOM)&&jobs.stream().anyMatch(j->j.product().equals(LOOM)))
            return new Site(site.station(),Level.PLACE,null,"建好后摆放");
        return site;
    }
    static Level setup(Stock stock,List<Job> jobs){
        var level=Level.READY;
        boolean building=false;
        for(var job:jobs){
            var site=site(stock.sites(),jobs,job.station());
            if(site!=null&&!(building&&job.station().equals(LOOM))&&site.level().compareTo(level)>0)level=site.level();
            if(job.product().equals(LOOM))building=true;
        }
        return level;
    }
    static List<String> held(Stock s,Quote q,Set<String> pending){
        var out=new ArrayList<String>();
        if(pending.contains("materials")&&s.has(DARK)&&s.count(FABRIC_ID)>=4){
            out.add(FABRIC_ID);
            out.add(DARK);
        }
        collect(s,pending,out,"component",IRON_ID,STEEL_ID);
        collect(s,pending,out,"tube",TUBE_ID);
        collect(s,pending,out,"pearl",PEARL_ID);
        collect(s,pending,out,"table",CUTTER,SALVAGE);
        collect(s,pending,out,"cloth",CLOTH_ID);
        collect(s,pending,out,"casing",CASING);
        if(pending.contains("ration")&&q.meal()!=null&&s.has(q.meal().item))out.add(q.meal().item);
        return List.copyOf(out);
    }
    private static void collect(Stock s,Set<String> pending,List<String> list,String key,String... ids){
        if(pending.contains(key))for(var id:ids)if(s.owns(id)){list.add(id);break;}
    }
    // Size the first executable run from actual stock. Never credit a planned intermediate.
    record Step(Job job,Site site,int runs){}
    static int batches(Stock s,Job job,Quote q,boolean baseDone){
        int n=job.runs();
        for(var e:job.bill().entrySet()){
            String key=e.getKey();
            int have=s.count(key);
            if(key.equals(HEMP))have+=Math.max(0,s.count(FieldRation.WRAP)-q.total().getOrDefault(FieldRation.WRAP,0));
            if(!baseDone&&q.way()!=Way.BASE){
                if(key.equals(FABRIC_ID))have=Math.max(0,have-4);
                if(key.equals(THREAD))have-=MidReserve.before(s.count(FABRIC_ID),have).threads();
            }
            n=Math.min(n,have/(e.getValue()/job.runs()));
        }
        return n;
    }
    static Step first(Stock s,Quote q,boolean baseDone){
        Step best=null;
        for(var job:q.jobs()){
            if(job.station().equals(BLUEPRINT)&&!s.sees(PRINT)&&q.jobs().stream().anyMatch(j->j.product().equals(PRINT)))continue;
            var site=s.sites().get(job.station());
            if(site==null)continue;
            if(job.station().equals(LOOM)&&!s.sees(LOOM)&&q.jobs().stream().anyMatch(j->j.product().equals(LOOM)))continue;
            int runs=batches(s,job,q,baseDone);
            if(runs<1)continue;
            if(best==null||site.level().compareTo(best.site.level())<0)best=new Step(job,site,runs);
        }
        return best;
    }
    // Preserve the order of the plan. Consolidate consecutive visits, never move a
    // downstream operation ahead of a dependency to save a line of chat.
    static List<List<Job>> visits(List<Job> jobs){
        var visits=new ArrayList<List<Job>>();
        for(var job:jobs){
            if(visits.isEmpty()||!visits.get(visits.size()-1).get(0).station().equals(job.station()))
                visits.add(new ArrayList<>());
            visits.get(visits.size()-1).add(job);
        }
        return visits;
    }
}
