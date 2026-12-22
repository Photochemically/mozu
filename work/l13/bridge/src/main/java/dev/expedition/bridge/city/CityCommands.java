package dev.expedition.bridge.city;

import com.google.gson.GsonBuilder;
import dev.expedition.bridge.ExpeditionBridge;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;

public final class CityCommands {
    @SubscribeEvent public void register(RegisterCommandsEvent event) {
        var city=Commands.literal("city").requires(s->s.hasPermission(2));
        for(String key:new String[]{"probe","survey"}) {
            boolean export=key.equals("survey");
            city.then(Commands.literal(key)
                    .executes(c->run(c.getSource(),BlockPos.containing(c.getSource().getPosition()),export))
                    .then(Commands.argument("feet",BlockPosArgument.blockPos())
                            .executes(c->run(c.getSource(),BlockPosArgument.getBlockPos(c,"feet"),export))));
        }
        for(String key:new String[]{"pressure","watch"}) {
            boolean start=key.equals("watch");
            city.then(Commands.literal(key)
                    .executes(c->forecast(c.getSource(),BlockPos.containing(c.getSource().getPosition()),start))
                    .then(Commands.argument("feet",BlockPosArgument.blockPos())
                            .executes(c->forecast(c.getSource(),BlockPosArgument.getBlockPos(c,"feet"),start))));
        }
        city.then(Commands.literal("load").executes(c->{
            var source=c.getSource();
            source.sendSuccess(()->Component.literal(CitySpawnGuard.INSTANCE.workload(source.getLevel())),false);
            return 1;
        }));
        city.then(Commands.literal("report").executes(c->report(c.getSource())));
        city.then(Commands.literal("skyline").executes(c->{
            var source=c.getSource();
            if(source.getLevel().dimension()!=net.minecraft.world.level.Level.OVERWORLD) {
                source.sendFailure(Component.literal("城市预设调查只在主世界进行"));return 0;
            }
            var pos=BlockPos.containing(source.getPosition());
            try {
                var result=SkylineReport.inspect(source.getLevel(),pos.getX()>>4,pos.getZ()>>4);
                var path=write(source,"skyline-",result);
                source.sendSuccess(()->Component.literal(result.label()+" · "+path.getFileName()),false);
                return 1;
            } catch(IOException|RuntimeException problem) {
                ExpeditionBridge.LOGGER.error("City skyline report failed",problem);
                source.sendFailure(Component.literal("城市预设报告未能导出，详情见服务端日志"));return 0;
            }
        }));
        event.getDispatcher().register(Commands.literal("expedition").requires(s->s.hasPermission(2)).then(city));
    }
    private static Path write(CommandSourceStack source,String prefix,Object result) throws IOException {
        var dir=source.getServer().getWorldPath(LevelResource.ROOT).resolve("expedition_reports");
        Files.createDirectories(dir);
        var path=dir.resolve(prefix+UUID.randomUUID()+".json");
        var tmp=Files.createTempFile(dir,".city-",".tmp");
        try {
            Files.writeString(tmp,new GsonBuilder().setPrettyPrinting().create().toJson(result));
            try {Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,path);}
        } finally {Files.deleteIfExists(tmp);}
        return path;
    }
    static String composition(CityTrace.Preview f,CityFormation.Policy policy){
        var limit=policy.bands().get(f.band());
        if(limit==null)return "";
        var s=f.stock();
        return " · 精英 "+s.elite()+"/"+limit.elite()+"，街区精英 "+s.districtElite()+"/"+policy.districtElite()
                +" · 特殊战位 "+s.specialists()+"/"+limit.specialists()
                +"（远程 "+s.ranged()+"/"+limit.ranged()+"，爆破 "+s.blast()+"/"+limit.blast()
                +"，控制 "+s.control()+"/"+limit.control()+"，机动 "+s.flank()+"/"+limit.flank()+"）";
    }
    private static UUID observer(CommandSourceStack source){
        return source.getEntity() instanceof net.minecraft.server.level.ServerPlayer p?p.getUUID():null;
    }
    private static int forecast(CommandSourceStack source,BlockPos feet,boolean start) {
        try {
            var guard=CitySpawnGuard.INSTANCE;
            var f=start?guard.begin(source.getLevel(),feet,observer(source)):guard.preview(source.getLevel(),feet);
            if(f==null){
                source.sendFailure(Component.literal("此维度不适用 L12，或本世界已关闭城市限额。"));return 0;
            }
            var r=guard.settings(source.getLevel());
            String local=f.localLimit()<0?"无城市限额":"附近 "+f.natural().local()+"/"+f.localLimit()
                    +"，街区 "+f.natural().district()+"/"+r.district()+"，全维城市近 200 刻 "+f.natural().dimension()+"/"+r.dimension();
            source.sendSuccess(()->Component.literal("L12 "+r.mode()+" · "+f.status()+" · "+f.zone()+" · "+f.band()+" · "+local
                    +composition(f,guard.formation(source.getLevel()))
                    +" · 另层 "+f.load().otherFloor()+"，近 200 刻笼入场（街区/全维）"
                    +f.load().cages().district()+"/"+f.load().cages().dimension()
                    +" · 普通近战自然生成预判 "+f.forecast().get(CityDanger.Source.NATURAL)
                    +(start?"。观察半径 32 格、高差 10 格，最多 2400 刻。测自然刷怪请用非旁观模式离开中心 25～40 格，再用 /expedition city report 导出。":"")),false);
            return 1;
        } catch(RuntimeException|LinkageError e){
            if(e instanceof CityWindows.Full){
                source.sendFailure(Component.literal("本维度的四个观察窗口均在使用，请在窗口结束后重试。"));return 0;
            }
            ExpeditionBridge.LOGGER.warn("L12 pressure preview failed",e);
            source.sendFailure(Component.literal("城市压力预判失败，请检查日志。"));return 0;
        }
    }
    private static int report(CommandSourceStack source){
        try {
            var report=CitySpawnGuard.INSTANCE.report(source.getLevel(),observer(source));
            if(report==null){
                source.sendFailure(Component.literal("你在本维度还没有观察记录，请先用 /expedition city watch。"));return 0;
            }
            var path=write(source,"city-spawns-",report);
            int seen=0,present=0,denied=0,pending=0,departed=0;
            for(var row:report.rows())if(row.key().stage()==CityTrace.Stage.JOIN){
                seen+=row.seen();present+=row.present();pending+=row.pending();departed+=row.departed();
                if(row.key().deny())denied+=row.seen();
            }
            int bosses=report.rows().stream().filter(row->row.key().stage()==CityTrace.Stage.BOSS_REJECTED)
                    .mapToInt(CityTrace.Row::seen).sum();
            String result="L12 观察 "+(report.until()-report.start())+" 刻，入场事件 "+seen+"，入场拦截 "+denied+"，另拦截神化首领候选 "+bosses
                    +"，刻末在场 "+present+"，当刻已离场 "+departed+"，待确认 "+pending+"，超限未记 "+report.dropped()+"。已导出 "+path.getFileName();
            source.sendSuccess(()->Component.literal(result),false);
            var frames=report.night().frames().stream().filter(f->CityNight.night(f.clock())).toList();
            var phases=report.night().phases().stream().filter(r->r.key().night()&&r.key().zone().urban()).toList();
            int attempts=phases.stream().filter(r->r.key().step()==CityNight.Step.TYPE_PASS||r.key().step()==CityNight.Step.TYPE_FAIL)
                    .mapToInt(CityNight.Row::count).sum();
            int live=report.rows().stream().filter(r->r.key().night()&&r.key().zone().urban()&&r.key().stage()==CityTrace.Stage.JOIN
                    &&"NATURAL".equals(r.key().raw())&&!r.key().deny()&&!r.first().exempt()).mapToInt(CityTrace.Row::present).sum();
            source.sendSuccess(()->Component.literal("夜间中心采样 "+frames.size()+" 次，城市内怪物类型检查 "+attempts
                    +" 次，受控自然入场且刻末在场 "+live+" 只。各阶段分别计数。"),false);
            return 1;
        } catch(IOException|RuntimeException|LinkageError e) {
            ExpeditionBridge.LOGGER.warn("L12 city report failed",e);
            source.sendFailure(Component.literal("城市观察报告导出失败。"));return 0;
        }
    }
    private static String place(CitySurvey.Row row) {
        return switch(row.status()) {
            case EXCLUDED -> "此维度排除 L12，含所有口袋与边狱";
            case UNLOADED -> "区块未加载，未请求加载";
            case NO_API -> "未接入失落城市接口";
            case NO_PROFILE -> "此维度没有失落城市生成档案";
            case OUT_OF_BOUNDS -> "超出世界边界或高度";
            case INCOMPATIBLE -> "城市资料与当前世界不符或接口不兼容";
            case OK -> switch(row.zone()) {
                case OUTSIDE -> "非城市区块";
                case BELOW -> "城市层下方";
                case ABOVE -> "城市层上方";
                case CITY_OPEN -> "城市空地或道路未确认";
                case STREET -> "街道";
                case PARK -> "公园";
                case HIGHWAY -> "高架道路高度带";
                case RAIL -> "铁路高度带";
                case CELLAR -> "地下室 B"+(-row.floor());
                case BUILDING -> "建筑第 "+(row.floor()+1)+" 层";
                case RUIN -> "受损楼层";
                case ROOF -> "屋顶层";
                default -> "未知";
            };
        };
    }
    static String label(CitySurvey.Report report) {
        var room=report.room();
        String extra=switch(room.reason()) {
            case OUTSIDE -> "";
            case UNLOADED -> "边界区块或光照未就绪";
            case RADIUS, AREA -> "超过调查范围";
            case GAP -> "墙体开口或支撑不足";
            case NO_ROOF -> "露天或层高过高";
            case WET -> "有液体或危险方块";
            case OBSTRUCTION,ORIGIN -> "请站在室内平地复测";
            case TINY -> "可用空间过小";
            case DARK_SPOT -> "仍有暗角";
            case WEAK_LIGHT -> "室内光源不足";
            case NO_BED -> "已照明，未见完整床";
            case NO_WORK -> "已照明，未见工作设施";
            case THREAT -> "仍有"+(room.spawner()?"刷怪笼":"敌对生物");
            case SECURED -> "生活区候选";
        };
        return "L12 只读调查 · "+place(report.focus())+(extra.isEmpty()?"":" · "+extra)
                +(room.closed()?" · "+room.cells()+" 格，方块光 "+room.minBlockLight()+"～"+room.maxBlockLight():"");
    }
    private static int run(CommandSourceStack source,BlockPos feet,boolean export) {
        try {
            var result=CitySurvey.inspect(source.getLevel(),feet,export);
            source.sendSuccess(()->Component.literal(label(result)),false);
            if(export) {
                var path=write(source,"city-",result);
                source.sendSuccess(()->Component.literal("已导出城市调查 "+path.getFileName()+"，未改变刷怪或战利品。"),false);
            }
            return result.focus().status()==CityPlan.Status.OK?1:0;
        } catch(IOException|RuntimeException|LinkageError e) {
            ExpeditionBridge.LOGGER.warn("L12 city survey failed",e);
            source.sendFailure(Component.literal("城市调查失败，请检查日志。"));return 0;
        }
    }
}
