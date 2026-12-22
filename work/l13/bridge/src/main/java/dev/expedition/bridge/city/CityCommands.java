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
        event.getDispatcher().register(Commands.literal("expedition").requires(s->s.hasPermission(2)).then(city));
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
                var dir=source.getServer().getWorldPath(LevelResource.ROOT).resolve("expedition_reports");
                Files.createDirectories(dir);
                var path=dir.resolve("city-"+UUID.randomUUID()+".json");
                var tmp=Files.createTempFile(dir,".city-",".tmp");
                try {
                    Files.writeString(tmp,new GsonBuilder().setPrettyPrinting().create().toJson(result));
                    try {Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE);}
                    catch(AtomicMoveNotSupportedException e){Files.move(tmp,path);}
                } finally {Files.deleteIfExists(tmp);}
                source.sendSuccess(()->Component.literal("已导出城市调查 "+path.getFileName()+"，未改变刷怪或战利品。"),false);
            }
            return result.focus().status()==CityPlan.Status.OK?1:0;
        } catch(IOException|RuntimeException|LinkageError e) {
            ExpeditionBridge.LOGGER.warn("L12 city survey failed",e);
            source.sendFailure(Component.literal("城市调查失败，请检查日志。"));return 0;
        }
    }
}
