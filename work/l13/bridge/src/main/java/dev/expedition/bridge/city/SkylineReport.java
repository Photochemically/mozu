package dev.expedition.bridge.city;

import dev.expedition.bridge.content.wda.CityFootprint;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import dev.expedition.bridge.worldgen.NaturalEntryConfig;
import net.minecraft.server.level.ServerLevel;
import java.util.*;

record SkylineReport(int version,String profile,boolean enabled,CityTiming.Sample timing,
                     List<Tower> recent,int pendingSections,String localStatus,Tower local,RoofSite.Spot possibleSite,
                     RoofSite.Survey inspection,RoofCoverage.Stats coverage,int spacingBlocks,boolean observedHere,
                     Run run,Geometry geometry,RoofAudit physical) {
    record Run(UUID session,UUID seedGroup,long gameTime,int chunkX,int chunkZ,int view,int simulation,
               boolean naturalEnabled,int players) {
        static Run capture(ServerLevel level,int x,int z){
            var server=level.getServer();var players=server.getPlayerList();
            var group=UUID.nameUUIDFromBytes(("city-layout/"+level.getSeed()).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new Run(CityRoofs.session(server),group,level.getGameTime(),x,z,players.getViewDistance(),
                    players.getSimulationDistance(),NaturalEntryConfig.enabled(),players.getPlayerCount());
        }
    }
    record Geometry(int rootX,int rootZ,int width,int depth,int ground,int floors,Integer ruinY) {
        static Geometry of(CityPlan.Column c){
            if(c==null||c.footprint()==null)return null;
            var root=c.footprint();
            return new Geometry(root.x(),root.z(),root.width(),root.depth(),c.ground(),c.floors(),c.ruinY());
        }
    }
    record Tower(int x,int z,int plannedRoofY,int floors,String building,String proposedDoor,
                 String state,Integer entranceX,Integer entranceY,Integer entranceZ){}
    private static Tower tower(ServerLevel level,ExpeditionSavedData data,RoofBook.Section s){
        var r=s.root();var p=Skyline.candidate(level.getSeed(),r.x(),r.z(),0,0);
        var existing=data.get(p.id());
        var pending=data.roofs().get(s.chunk());
        var state=existing!=null?existing.phase().name():data.naturalAttempted(p.id())?"ATTEMPTED":
                !NaturalEntryConfig.enabled()?"PREVIEW":pending==null?"UNTRACKED":pending.state().name();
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
        String status=sample.status().name();Tower local=null;RoofSite.Survey inspection=null;
        boolean observedHere=false;RoofAudit physical=null;
        if(c!=null&&active&&c.footprint()!=null&&Skyline.rooftop(c.floors(),c.ruinY()==null?-1:c.ruinY())) {
            var s=new RoofBook.Section(c.footprint(),x,z,c.ground(),c.floors(),c.ruinY()==null?-1:c.ruinY());
            local=tower(level,data,s);
            var record=data.get(s.id(level.getSeed()));
            if(record!=null)physical=RoofAudit.inspect(level,s,record,
                    dev.expedition.bridge.domain.NaturalEntryPlan.Type.valueOf(local.proposedDoor()));
            var chunk=level.getChunkSource().getChunkNow(x,z);
            observedHere=CityRoofs.observed(level,s);
            if(chunk!=null&&local.entranceX()==null&&!data.naturalAttempted(s.id(level.getSeed())))
                inspection=CityRoofs.survey(level,chunk,s,data);
            status="TOWER";
        } else if(c!=null)status=!active?"OTHER_PROFILE":c.footprint()==null?"NOT_TOWER":
                c.floors()!=Skyline.MAX_FLOORS?"NOT_MAXIMUM":"RUIN";
        return new SkylineReport(2,profile,enabled,CityFootprint.timing(level),recent,
                data.roofs().size(),status,local,inspection==null?null:inspection.site(),
                inspection,data.roofCoverage().stats(),CityRoofs.spacing(data),observedHere,
                Run.capture(level,x,z),Geometry.of(c),physical);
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
                case "PREVIEW"->!observedHere?"本次未记录新楼，不能放验收门":
                        inspection==null?"无法检查门位":inspection.result().message;
                case "OCCUPIED"->"有实体占用门位";
                case "ATTEMPTED"->"已有尝试记录";case "UNTRACKED"->"未登记";
                case "WAITING"->"待放置";case "NO_SITE"->"屋面不安全";case "SPACING"->"与已有门过近";
                case "NEW"->"已放置";case "READY"->"已生成";case "CLOSED","CLOSING"->"已关闭或关闭中";
                case "FAILED","WRITE_ERROR"->"异常待查";case "PREPARING","RESERVED","GENERATING"->"生成中";
                default->"未确认";
            };
            if(physical!=null)status+="，"+switch(physical){
                case INTACT->"上下门体与连接一致";
                case CLOSED_CLEAR->"原门已移除";
                case OTHER_SECTION->"请到入口所在分区核对门体";
                case UNLOADED->"门位尚未加载";
                case RECORD_MISMATCH->"门型或位置与记录不符";
                case BROKEN_HALVES->"门体不完整或朝向异常";
                case NO_RIFT->"未读到门的裂隙";
                case WRONG_TARGET->"门指向不符";
                case CLOSED_REMNANT->"关闭后仍有门体或裂隙";
            };
            details=" · 当前 "+local.floors()+" 层，"+door+"（"+status+"）";
        }
        return "城市预设 "+(profile.isEmpty()?"未启用":profile)+(enabled?" · 待办屋面 "+pendingSections:" · 仅观察")
                +time+where+details;
    }
}
