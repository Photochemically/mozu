package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraftforge.common.util.FakePlayer;
import static net.minecraft.commands.Commands.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldAtlas.*;

/** Explicitly requested, server-authored plain text. Never invokes a book, a map update or a survey action. */
final class AtlasDesk {
    private AtlasDesk(){}
    static final Pending pending=new Pending();
    static boolean enabled(){return loaded.atlasPoints()>0;}
    static boolean allowed(ServerPlayer p){
        return enabled() && p.isAlive() && !p.isRemoved() && !p.isSpectator() && !p.getAbilities().instabuild
            && !(p instanceof FakePlayer) && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    private static long now(){return System.nanoTime()/1_000_000L;}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("atlas").executes(c->show(c.getSource().getPlayerOrException(),null,null));
        for(var k:Kind.values())root.then(literal(k.name().toLowerCase(Locale.ROOT))
            .executes(c->show(c.getSource().getPlayerOrException(),k,null)));
        root.then(literal("confirm").then(argument("ticket",UuidArgument.uuid()).executes(c->
            show(c.getSource().getPlayerOrException(),null,UuidArgument.getUuid(c,"ticket")))));
        return root;
    }

    private static Reading read(ServerPlayer p,ItemStack map,String dimension){
        if(!map.is(Items.FILLED_MAP) || map.getCount()!=1 || !ordinary(map.getTag()))
            throw new Notice("每只持图的手请只拿一张普通已绘地图。探险图、待加工地图和特殊标记图请另存。");
        var id=MapItem.getMapId(map);
        var data=MapItem.getSavedData(id,p.level());
        if(data==null || data.isExplorationMap() || !data.dimension.equals(p.level().dimension()))
            throw new Notice("只能核对当前维度的普通地图。未读取探险目标。");
        return new Reading(new Sheet(dimension,id,data.centerX,data.centerZ,data.scale,data.locked),coverage(data.colors));
    }
    private static List<Point> measurements(ServerPlayer p,Sheet sheet){
        ItemStack tool=null;
        for(int i=0;i<9;i++){
            var stack=p.getInventory().getItem(i);
            if(stack.isEmpty() || !"immersiveengineering:survey_tools".equals(CareerOrders.id(stack)))continue;
            if(tool!=null || stack.getCount()!=1)throw new Notice("快捷栏请只留一件沉浸工程测绘工具。");
            tool=stack;
        }
        if(tool==null)throw new Notice("请把已有实测记录的沉浸工程测绘工具放到快捷栏。");
        var points=samples(tool.getTag(),sheet);
        if(points.isEmpty())throw new Notice("工具里没有落在这张图内的有效采样记录。");
        return points;
    }
    private record Reading(Sheet sheet,Coverage coverage){}
    private static Reading inspect(ServerPlayer p,String dim){
        var result=read(p,p.getMainHandItem(),dim);
        if(result.coverage.total()==0)throw new Notice("图面还没有着色，请展开地图走一段再试。");
        return result;
    }
    private static Draft draft(ServerPlayer p,Kind kind,Set<Lesson> skills){
        String dim=p.level().dimension().location().toString();
        if(kind==Kind.REPORT){
            if(!skills.contains(Lesson.RETURN))throw new Notice("先与图书管理员完成一次纸、书、墨囊或书架等相关交易。");
            if(!JourneyLog.enabled())throw new Notice("未启用远征记录。");
            var tag=ledger(p);
            var trip=JourneyBook.get(tag,p.getUUID(),true);
            if(trip==null)throw new Notice("先完成一次登记过的远征，再来编写纪要。");
            var notes=TravelDesk.enabled()?TravelRecord.find(tag,trip,true):null;
            var report=notes==null?null:TravelView.LAST.report(notes,TravelDesk.paper(),null);
            return new Draft(kind,dim,trip.key().toString(),report(trip,report));
        }
        var map=inspect(p,dim);
        var sheet=map.sheet;
        var sites=kind==Kind.SURVEY?measurements(p,sheet):List.<Point>of();
        return new Draft(kind,dim,Integer.toString(sheet.id()),chart(sheet,map.coverage,skills.contains(Lesson.TILES),sites,loaded.atlasPoints()));
    }
    private static boolean unused(ItemStack stack){
        return stack.is(Items.WRITABLE_BOOK) && stack.getCount()==1 && blank(stack.getTag())
            && !stack.save(new net.minecraft.nbt.CompoundTag()).contains("ForgeCaps");
    }
    private static void copyAdvice(ServerPlayer p,ItemStack held){
        // Deliberately ignore title, author and executable page components.
        var tag=held.getTag();
        if(tag==null || tag.contains("generation") && !tag.contains("generation",Tag.TAG_INT))return;
        int generation=tag.getInt("generation");
        int blanks=0;
        for(var s:p.getInventory().items)if(unused(s))blanks++;
        if(unused(p.getOffhandItem()))blanks++;
        p.sendSystemMessage(Component.literal(copies(generation,blanks)+" 写过的草稿请另存。"));
    }
    private static void menu(ServerPlayer p,Set<Lesson> skills){
        var line=Component.literal("测绘手记 · 主手地图，副手全新书与笔").withStyle(ChatFormatting.GOLD);
        line.append(action("图幅草稿","atlas draft")).append(action("附实测点","atlas survey"));
        if(skills.contains(Lesson.RETURN) && JourneyLog.enabled())line.append(action("上次远征纪要","atlas report"));
        p.sendSystemMessage(line);
        if(StationSurvey.tasksEnabled())p.sendSystemMessage(Component.literal("对准工坊或基地分拣桶")
            .append(BatchDesk.enabled()?action("合备一图一册","depot batch chart scribe"):
                action("备图","depot plan build chart").append(action("备书与笔","depot plan build scribe"))));
        p.sendSystemMessage(Component.literal("手持纸张打开交易界面可看余料报价。制图师 · "+
            (skills.contains(Lesson.TILES)?"已学接图":"交易纸、玻璃板、指南针或地图学习接图")+"。图书管理员 · "+
            (skills.contains(Lesson.RETURN)?"已学纪要":"交易纸、墨囊或书籍学习纪要")+"。"));
        var held=p.getMainHandItem();
        if(held.is(Items.WRITTEN_BOOK))copyAdvice(p,held);
        if(held.is(Items.FILLED_MAP)){
            var map=inspect(p,p.level().dimension().location().toString());
            var sheet=map.sheet;
            var pt=new Point(p.getBlockX(),p.getBlockZ());
            var cov=map.coverage;
            var hint=sheet.locked()?"已锁图，不能续绘。":cov.quiet().isEmpty()?"图面已满。":
                "着色最少 · "+String.join("、",cov.quiet())+"。";
            p.sendSystemMessage(Component.literal("图幅 "+sheet.width()+" 格见方 · "+
                (sheet.contains(pt)?"你在"+REGIONS.get(sheet.quadrant(pt)):"你在图幅外，仍可抄录")+
                " · 着色 "+cov.percent()+"%（不代表探索完成度）。"+hint));
            if(skills.contains(Lesson.TILES) && p.getOffhandItem().is(Items.FILLED_MAP)){
                var other=read(p,p.getOffhandItem(),sheet.dimension());
                p.sendSystemMessage(Component.literal(join(sheet,other.sheet)));
            }else p.sendSystemMessage(Component.literal("制图台加空地图可复制。"+
                (sheet.locked()?"":"加玻璃板可锁图。"+(sheet.scale()<4?"加纸可扩大范围。":""))+
                (skills.contains(Lesson.TILES)?"双手各拿一张地图可对照接缝。":"")));
        }
    }

    private static final class Notice extends RuntimeException {Notice(String s){super(s);}}
    private static int show(ServerPlayer p,Kind kind,UUID ticket){
        if(!enabled())return fail(p,"测绘手记未启用。");
        if(!allowed(p) || !JourneyDesk.clearHands(p))return fail(p,"请在生存或冒险模式收起菜单、清空合成格并停止使用物品。");
        try{
            var skills=learned(ledger(p),p.getUUID());
            if(ticket==null){
                pending.forget(p.getUUID());
                if(kind==null){menu(p,skills);return 1;}
                var draft=draft(p,kind,skills);
                var nonce=pending.preview(p.getUUID(),now(),draft);
                for(var page:draft.pages())p.sendSystemMessage(Component.literal(page.replace("\n"," · ")));
                p.sendSystemMessage(Component.literal("仅把以上内容写入副手全新书与笔，可编辑。含坐标的手记请谨慎分享。60 秒内有效。")
                    .append(action("确认抄写","atlas confirm "+nonce)));
                return 1;
            }
            var before=pending.claim(p.getUUID(),now(),ticket);
            if(before==null)return fail(p,"草稿已失效，请重新预览。");
            var book=p.getOffhandItem();
            if(!unused(book))
                return fail(p,"副手须为一册全新书与笔。已有内容、改名和特殊数据均保留，请换书重新预览。");
            if(!before.equals(draft(p,before.kind(),skills)))return fail(p,"图面、采样或行程已变，请重新预览。");
            var copy=book.copy();
            copy.setTag(before.manuscript());
            p.setItemInHand(InteractionHand.OFF_HAND,copy);
            p.sendSystemMessage(Component.literal("已写入副手书与笔，可继续编辑。签名后可制作副本，请先检查坐标。"));
            return 1;
        }catch(Notice issue){return fail(p,issue.getMessage());}
        catch(RuntimeException|LinkageError invalid){return fail(p,"无法核实手记资料，请检查地图、工具或个人记录。");}
    }
}
