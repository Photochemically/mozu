package dev.expedition.bridge.city;

import dev.expedition.bridge.content.wda.CityFootprint;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import dev.expedition.bridge.worldgen.NaturalEntryConfig;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

record SkylineReport(int version,String profile,boolean enabled,CityTiming.Sample timing,
                     List<Tower> recent,int pendingSections,String localStatus,Tower local,RoofSite.Spot possibleSite) {
    record Tower(int x,int z,int plannedRoofY,int floors,String building,String proposedDoor,
                 String state,Integer entranceX,Integer entranceY,Integer entranceZ){}
    private static Tower tower(ServerLevel level,ExpeditionSavedData data,RoofBook.Section s){
        var r=s.root();var p=Skyline.candidate(level.getSeed(),r.x(),r.z(),0,0);
        var existing=data.get(p.id());
        var pending=data.roofs().get(s.chunk());
        var state=existing!=null?existing.phase().name():!NaturalEntryConfig.enabled()?"PREVIEW":
                data.naturalAttempted(p.id())?"ATTEMPTED":pending==null?"UNTRACKED":pending.state().name();
        var site=existing==null?null:existing.entrance();
        return new Tower(s.x()*16+8,s.z()*16+8,s.roof(),s.floors(),r.id(),p.type().name(),state,
                site==null?null:site.x(),site==null?null:site.y(),site==null?null:site.z());
    }
    static SkylineReport inspect(ServerLevel level,int x,int z) {
        var profile=SkylineHooks.selected(level);
        boolean active=Skyline.NAME.equals(profile);
        boolean enabled=active&&NaturalEntryConfig.enabled();
        var data=ExpeditionSavedData.get(level.getServer());
        var recent=CityRoofs.recent(level.getServer()).stream().map(s->tower(level,data,s)).toList();
        var sample=CityFootprint.survey(level,x,z);
        var c=sample.column();
        String status=sample.status().name();Tower local=null;RoofSite.Spot site=null;
        if(c!=null&&active&&c.footprint()!=null&&Skyline.rooftop(c.floors(),c.ruinY()==null?-1:c.ruinY())) {
            var s=new RoofBook.Section(c.footprint(),x,z,c.ground(),c.floors(),c.ruinY()==null?-1:c.ruinY());
            local=tower(level,data,s);
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if(chunk!=null&&local.entranceX()==null)site=CityRoofs.find(level,chunk,s).orElse(null);
            status="TOWER";
        } else if(c!=null)status=!active?"OTHER_PROFILE":c.footprint()==null?"NOT_TOWER":
                c.floors()!=Skyline.MAX_FLOORS?"NOT_MAXIMUM":"RUIN";
        return new SkylineReport(1,profile,enabled,CityFootprint.timing(level),recent,
                data.roofs().size(),status,local,site);
    }
    String label() {
        String time="OK".equals(timing.status())?" · 最近 "+timing.window()+" 次地形生成，P95 "+timing.p95Millis()+" 毫秒":
                " · 无可比耗时样本";
        String where=recent.isEmpty()?"":" · 最近新楼 X "+recent.get(recent.size()-1).x()+" Z "+recent.get(recent.size()-1).z();
        String details="";
        if("NOT_MAXIMUM".equals(localStatus))details=" · 未达到地上八层，不设楼顶门";
        if("RUIN".equals(localStatus))details=" · 残楼不设楼顶门";
        if(local!=null){
            String door=switch(local.proposedDoor()){
                case "CRIMSON"->"绯红门";case "GOLD"->"奖励门";default->"混乱门";
            };
            String status=switch(local.state()){
                case "PREVIEW"->possibleSite==null?"未找到安全位置":"候选位置可用";
                case "WAITING"->"待放置";case "NO_SITE"->"屋面不安全";case "SPACING"->"与已有门过近";
                case "NEW"->"已放置";case "READY"->"已生成";case "CLOSED","CLOSING"->"已关闭或关闭中";
                case "FAILED","WRITE_ERROR"->"异常待查";case "PREPARING","RESERVED","GENERATING"->"生成中";
                default->"未确认";
            };
            details=" · 当前 "+local.floors()+" 层，"+door+"（"+status+"）";
        }
        return "城市预设 "+(profile.isEmpty()?"未启用":profile)+(enabled?" · 待办屋面 "+pendingSections:" · 仅观察")
                +time+where+details;
    }
}
