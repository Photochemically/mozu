package dev.expedition.exchange;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import static dev.expedition.exchange.Bestiary.*;
import static dev.expedition.exchange.Exchange.*;
import static net.minecraft.commands.Commands.*;

/** Entries are private. No specimen names in command suggestions or links for missing pages. */
final class BestiaryDesk {
    private BestiaryDesk(){}
    static boolean enabled(){return !loaded.bestiary().pages().isEmpty();}
    private static boolean present(String id){
        return loaded.bestiary().pages().containsKey(id)
            && BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(id));
    }
    static long count(){return IDS.stream().filter(BestiaryDesk::present).count();}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("notes").executes(c->index(c.getSource().getPlayerOrException()));
        root.then(literal("hand").executes(c->show(c.getSource().getPlayerOrException(),null,-1)));
        for(var section:Section.values())root.then(literal(section.key())
            .executes(c->show(c.getSource().getPlayerOrException(),section,0))
            .then(argument("page",IntegerArgumentType.integer(1,section.ids.size()))
                .executes(c->show(c.getSource().getPlayerOrException(),section,IntegerArgumentType.getInteger(c,"page")))));
        return root;
    }
    static int index(ServerPlayer p){return show(p,null,0);}
    private static Component name(String id){
        return BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(id)).getDescription();
    }
    private static String folder(Section s){return "notes "+s.key();}
    private static String link(Section s,String id){return folder(s)+" "+(s.ids.indexOf(id)+1);}
    static void discovered(ServerPlayer p,Journal journal,String id){
        var s=Section.of(id);
        var page=loaded.bestiary().pages().get(id);
        boolean complete=journal.rank(id)==Rank.STUDIED;
        var line=Component.literal(complete?"异闻录 · 辨明 ":"异闻录 · 初见 ").append(name(id))
            .withStyle(ChatFormatting.GOLD).append(action("翻阅",link(s,id)));
        if(complete && s.ids.stream().filter(BestiaryDesk::present).allMatch(key->journal.rank(key)==Rank.STUDIED))
            line.append(" · "+s.title+"卷已集齐");
        p.sendSystemMessage(line);
        p.sendSystemMessage(Component.literal(complete?page.detail():page.note()).withStyle(ChatFormatting.GRAY));
    }
    private static int show(ServerPlayer p,Section s,int page){
        if(!enabled())return fail(p,"异闻录未启用");
        Journal journal;
        try{journal=Journal.load(ledger(p),p.getUUID());}
        catch(IllegalArgumentException invalid){return fail(p,"异闻录归属或内容异常，已保留原记录");}
        if(s==null && page==-1){
            var stack=p.getMainHandItem();
            if(stack.isEmpty())return fail(p,"主手拿着想查的材料，再点查主手");
            String item=SilentParts.key(stack);
            var matches=matching(journal,item).stream().filter(BestiaryDesk::present).toList();
            var line=Component.literal("异闻录 · ").append(stack.getItem().getDescription())
                .append(action("目录","notes"));
            for(String key:matches)line.append(action(name(key),link(Section.of(key),key)));
            if(matches.isEmpty())line.append(" 已辨明的条目中暂无这份材料的线索");
            p.sendSystemMessage(line);
            if(!matches.isEmpty())materials(p,matches.get(0));
            return 1;
        }
        if(s==null){
            p.sendSystemMessage(Component.literal("异闻录 · 副手持书，主手举镜。蹲下朝空处举镜可翻目录。").withStyle(ChatFormatting.GOLD));
            p.sendSystemMessage(Component.literal("再次观察时，它若盯上你、生命不超过一半或距你八格以内，就能辨明。"));
            p.sendSystemMessage(Component.literal("辨明后可看生命、防具和地牢机制。普通观测 24 格。"));
            if(FieldWear.available())p.sendSystemMessage(Component.literal("配齐一套观测装备可提前辨读，距离延长至 32 格。")
                .append(action("看搭配","gear field")));
            p.sendSystemMessage(Component.literal("主手拿材料，查已辨明的来处。").append(action("查主手","notes hand")));
            for(var chapter:Section.values()){
                var ids=chapter.ids.stream().filter(BestiaryDesk::present).toList();
                if(ids.isEmpty())continue;
                long seen=ids.stream().filter(id->journal.rank(id)!=Rank.UNKNOWN).count();
                long done=ids.stream().filter(id->journal.rank(id)==Rank.STUDIED).count();
                p.sendSystemMessage(Component.empty().append(action(chapter.title,folder(chapter)))
                    .append(" 已见 "+seen+"/"+ids.size()+" · 辨明 "+done+"/"+ids.size()));
            }
            return 1;
        }
        if(page==0){
            p.sendSystemMessage(Component.literal("异闻录 · "+s.title).withStyle(ChatFormatting.GOLD).append(action("目录","notes")));
            if(s.ids.stream().anyMatch(BestiaryDesk::present)
                && s.ids.stream().filter(BestiaryDesk::present).allMatch(k->journal.rank(k)==Rank.STUDIED))
                p.sendSystemMessage(Component.literal(epilogue(s)).withStyle(ChatFormatting.DARK_PURPLE));
            for(int i=0;i<s.ids.size();i++){
                String id=s.ids.get(i);
                if(!present(id))continue;
                var line=Component.literal((i+1)+"  ");
                var rank=journal.rank(id);
                if(rank==Rank.UNKNOWN)line.append(Component.literal("墨迹未干").withStyle(ChatFormatting.DARK_GRAY));
                else line.append(action(name(id),link(s,id))).append(rank==Rank.STUDIED?" 已辨明":" 初见");
                p.sendSystemMessage(line);
            }
            return 1;
        }
        String id=s.ids.get(page-1);
        if(!present(id)||journal.rank(id)==Rank.UNKNOWN)return fail(p,"纸上还没有能认出的字迹");
        var row=loaded.bestiary().pages().get(id);
        p.sendSystemMessage(Component.literal(s.title+" · ").append(name(id)).withStyle(ChatFormatting.GOLD)
            .append(action("同卷",folder(s))).append(action("目录","notes")));
        p.sendSystemMessage(Component.literal(row.note()).withStyle(ChatFormatting.GRAY));
        if(journal.rank(id)!=Rank.STUDIED){
            p.sendSystemMessage(Component.literal("再举一次镜。它盯上你、生命不超过一半或距离不超过八格时可补全。"));
            return 1;
        }
        p.sendSystemMessage(Component.literal(row.detail()).withStyle(ChatFormatting.GRAY));
        p.sendSystemMessage(Component.literal("留意 · "+row.warning()).withStyle(ChatFormatting.YELLOW));
        materials(p,id);
        return 1;
    }
    private static String epilogue(Section s){
        return switch(s){
            case NIGHT -> "天亮后我核对了脚印。昨夜有五个访客，只有四个离开。";
            case IRON -> "我把铁锈扫进纸袋。过了一夜，袋底多出一颗温热的铆钉。";
            case ASH -> "最后一点火熄灭时，有人趁黑在页脚替我签了名。";
            case GIANTS -> "合上书，门框上的刻痕又高了一寸。";
        };
    }
    static List<String> matching(Journal journal,String item){
        if(item.isEmpty())return List.of();
        return IDS.stream().filter(id->journal.rank(id)==Rank.STUDIED && item.equals(clue(id))).toList();
    }
    static String clue(String id){
        return switch(id){
            case "minecraft:zombie" -> "minecraft:rotten_flesh";
            case "minecraft:skeleton","born_in_chaos_v1:skeleton_demoman" -> "minecraft:bone";
            case "born_in_chaos_v1:skeleton_thrasher" -> "born_in_chaos_v1:shattered_skull";
            case "born_in_chaos_v1:nightmare_stalker" -> "born_in_chaos_v1:monster_flesh";
            case "born_in_chaos_v1:firelight" -> "born_in_chaos_v1:fire_dust";
            case "born_in_chaos_v1:restless_spirit" -> "born_in_chaos_v1:ethereal_spirit";
            case "born_in_chaos_v1:zombie_bruiser","born_in_chaos_v1:door_knight",
                "born_in_chaos_v1:fallen_chaos_knight" -> "born_in_chaos_v1:pieceofdarkmetal";
            default -> "";
        };
    }
    private static void materials(ServerPlayer p,String id){
        var item=clue(id);
        if(item.isEmpty() || !FieldWear.known(item))return;
        var line=Component.literal("若拾到 ").append(BuiltInRegistries.ITEM.get(ResourceLocation.parse(item)).getDescription());
        if(loaded.finds())for(var f:FieldFind.values())for(var source:f.sources)if(source.id().equals(item)){
            var supply=FindShelf.supply(p,f,source,1);
            if(supply.possible()>0)p.sendSystemMessage(line.append(" · 每件可制 "+supply.possible()+" 份"+f.mode.title+"粉")
                .append(action("查工艺","finds "+f.mode.key())));
            return;
        }
        if(loaded.rations())for(var r:FieldRation.values())if(r.basin.equals(item)){
            if(RationRecipes.valid(p,r,FieldRation.Route.MIX))
                p.sendSystemMessage(line.append(" · 加热搅拌可备"+r.label+"行粮").append(action("查备料","food "+r.mode.key())));
            return;
        }
        if(item.equals("born_in_chaos_v1:pieceofdarkmetal")){
            var recipes=p.server.getRecipeManager();
            if(recipes.byKey(ResourceLocation.parse("expedition:dark_metal_pile_compacting")).isPresent()
                && recipes.byKey(ResourceLocation.parse("expedition:dark_metal_arc_smelting")).isPresent())
                p.sendSystemMessage(line.append(" · 查工作盆压制暗金属堆，再查电弧炉冶炼。"));
            return;
        }
        if(loaded.catalog().demand().stream().anyMatch(d->d.support().item().equals("minecraft:bone")
            && d.goods().item().equals("minecraft:rotten_flesh")))
            p.sendSystemMessage(line.append(" · 骨头和腐肉可一同交给职业房商人。").append(action("查背包","orders bag")));
    }
}
