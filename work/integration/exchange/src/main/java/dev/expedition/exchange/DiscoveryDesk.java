package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.critereon.LootTableTrigger;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import static dev.expedition.exchange.Discovery.*;
import static dev.expedition.exchange.Exchange.*;
import static net.minecraft.commands.Commands.literal;

/** The only writes are an explicit impression and a separately confirmed, player-local choice. */
final class DiscoveryDesk {

    static boolean enabled(){return !loaded.discovery().pages().isEmpty();}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("traces").executes(c->show(c.getSource().getPlayerOrException(),null,false));
        root.then(literal("copy").executes(c->copy(c.getSource().getPlayerOrException())));
        root.then(literal("hand").executes(c->show(c.getSource().getPlayerOrException(),null,true)));
        var relics=literal("relics").executes(c->relics(c.getSource().getPlayerOrException()));
        for(var relic:Relic.values())relics.then(literal(relic.key()).then(literal("confirm")
            .executes(c->collect(c.getSource().getPlayerOrException(),relic))));
        root.then(relics);
        for(var v:Volume.values()){
            var chapter=literal(v.key()).executes(c->show(c.getSource().getPlayerOrException(),v,false));
            for(var site:v.sites())chapter.then(literal(site.key()).executes(c->page(c.getSource().getPlayerOrException(),site)));
            for(var choice:v.choices){
                var pick=literal(choice.id());
                for(var option:List.of("gear","materials"))pick.then(literal(option).then(literal("confirm")
                    .executes(c->claim(c.getSource().getPlayerOrException(),choice,option))));
                chapter.then(pick);
            }
            root.then(chapter);
        }
        return root;
    }
    static boolean valid(ServerPlayer p,Site site){
        var a=p.server.getAdvancements().getAdvancement(ResourceLocation.parse(site.trigger()));
        if(a==null || a.getCriteria().size()!=site.tables.size() || a.getRequirements().length!=1
            || !new HashSet<>(Arrays.asList(a.getRequirements()[0])).equals(a.getCriteria().keySet()))return false;
        for(var table:site.tables){
            var criterion=a.getCriteria().get(table.substring(table.lastIndexOf('/')+1));
            if(criterion==null || !(criterion.getTrigger() instanceof LootTableTrigger.TriggerInstance t)
                || !t.matches(ResourceLocation.parse(table)))return false;
        }
        return true;
    }
    static int count(ServerPlayer p){
        int count=0;
        for(var entry:loaded.discovery().pages().entrySet()){
            if(valid(p,entry.getKey()) && entry.getValue().items().stream().noneMatch(id->sample(id).isEmpty()))count++;
        }
        for(var v:Volume.values())for(var choice:v.choices)
            if(stack(choice.gear()).isEmpty() || stack(choice.materials()).isEmpty())return -1;
        for(var relic:Relic.values())if(stack(relic.node.gear()).isEmpty())return -1;
        return count;
    }
    private static ItemStack sample(String id){return stack(new Catalog.Bundle(id,1));}
    static boolean seen(ServerPlayer p,Site site){return valid(p,site) && done(p,site.trigger());}
    private static boolean eligible(ServerPlayer p){
        return !(p instanceof FakePlayer) && !p.isSpectator() && p.isAlive() && !p.isRemoved()
            && p.containerMenu==p.inventoryMenu && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    static void found(ServerPlayer p,String key){
        if(!enabled() || p.isSpectator())return;
        for(var site:Site.values())if(site.trigger().equals(key) && valid(p,site)){
            var page=loaded.discovery().pages().get(site);
            p.sendSystemMessage(Component.literal("拾遗 · "+page.place()+"留下了线索。带上实物拓印。")
                .withStyle(ChatFormatting.GOLD).append(action("看线索",link(site))));
            return;
        }
    }
    static Journal read(ServerPlayer p){
        try{return loaded.discovery().load(ledger(p),p.getUUID());}
        catch(IllegalArgumentException invalid){return null;}
    }
    private static int problem(ServerPlayer p){return fail(p,"拾遗录归属或记录异常，已保留原件。");}
    static boolean trained(ServerPlayer p,FieldKits.Mode mode){
        if(!enabled())return false;
        var journal=read(p);
        return journal!=null && journal.trained(mode);
    }
    static Set<String> carried(ServerPlayer p){
        var ids=new HashSet<String>();
        for(var stack:p.getInventory().items)if(!stack.isEmpty())ids.add(SilentParts.key(stack));
        if(!p.getOffhandItem().isEmpty())ids.add(SilentParts.key(p.getOffhandItem()));
        return ids;
    }
    static String link(Site site){return "traces "+site.volume.key()+" "+site.key();}
    static int copy(ServerPlayer p){
        if(!enabled())return fail(p,"拾遗录未启用");
        if(!eligible(p))return fail(p,"请本人关闭容器后再拓印。");
        var before=read(p);
        if(before==null)return problem(p);
        var leads=EnumSet.noneOf(Site.class);
        for(var s:Site.values())if(seen(p,s))leads.add(s);
        var after=loaded.discovery().copy(before,leads,carried(p));
        if(after==before)p.sendSystemMessage(Component.literal("没有新拓印。可拿着物件查主手，或点卷名查看还缺什么。"));
        else{
            var root=ledger(p);
            root.put(LEDGER,after.write());
            p.getPersistentData().put(Player.PERSISTED_NBT_TAG,root);
            for(var s:Site.values())if(after.sites().contains(s) && !before.sites().contains(s)){
                var page=loaded.discovery().pages().get(s);
                p.sendSystemMessage(Component.literal(page.title()+" · "+page.note()).withStyle(ChatFormatting.GOLD)
                    .append(action("翻页",link(s))));
            }
            int added=after.patterns().size()-before.patterns().size();
            if(added>0)p.sendSystemMessage(Component.literal("新拓陶纹 "+added+" 种。原件已留在包中。"));
        }
        return show(p,null,false);
    }
    private static int show(ServerPlayer p,Volume v,boolean hand){
        if(!enabled())return fail(p,"拾遗录未启用");
        var j=read(p);
        if(j==null)return problem(p);
        var data=loaded.discovery();
        if(hand){
            var stack=p.getMainHandItem();
            if(stack.isEmpty())return fail(p,"主手拿着要比对的物件。");
            String key=SilentParts.key(stack);
            var line=Component.empty().append(stack.getItem().getDescription());
            int matches=0;
            for(var s:Site.values())if(data.pages().get(s).items().contains(key)){
                line.append(action(data.pages().get(s).place(),link(s)));
                matches++;
            }
            if(matches==0)line.append(" 暂无相关线索");
            if(j.patterns().contains(key))line.append(" · 已拓陶纹");
            p.sendSystemMessage(line.append(action("目录","traces")));
            return 1;
        }
        var header=Component.literal("拾遗录 · "+j.sites().size()+"/"+Site.values().length+" 处 · 陶纹 "+j.patterns().size()+"/20")
            .withStyle(ChatFormatting.GOLD).append(action("拓印","traces copy")).append(action("查主手","traces hand")).append(OutlookDesk.link(false));
        if(v!=null)header.append(action("目录","traces"));
        p.sendSystemMessage(header);
        if(v==null){
            p.sendSystemMessage(Component.literal("主世界亲自刷沙砾或开箱，再带上同类物件。拓印不消耗实物。"));
            p.sendSystemMessage(Component.literal("副手拿刷子，蹲下举望远镜也能拓印。每卷一处、三处各选一次补给。"));
            for(var volume:Volume.values()){
                var line=Component.literal(j.count(volume)+"/"+volume.sites().size())
                    .append(action(volume.title,"traces "+volume.key()));
                int pending=0;
                for(var s:volume.sites())if(!j.sites().contains(s) && seen(p,s))pending++;
                if(pending>0)line.append(" · 待拓 "+pending);
                if(volume.choices.stream().anyMatch(n->Claims.status(ledger(p),n,j::qualifies)==Claims.Status.READY))
                    line.append(" · 有补给可领");
                if(loaded.finds())line.append(" · "+volume.mode.title+"显迹粉"+(j.trained(volume.mode)?"多辨一处":"两处增强"));
                p.sendSystemMessage(line);
            }
            long ready=Arrays.stream(Relic.values()).filter(r->Claims.status(ledger(p),r.node,j::qualifies)==Claims.Status.READY).count();
            p.sendSystemMessage(Component.literal("两组陶纹能补全一件旧物。待领 "+ready+" 件。")
                .append(action("合拓","traces relics")));
            if(loaded.finds())p.sendSystemMessage(Component.literal(j.trained(FieldKits.Mode.MINE)?
                "矿脉显迹粉已多辨一处。":"集齐二十纹，矿脉显迹粉也能多辨一处。"));
            if(j.patterns().size()==20)p.sendSystemMessage(Component.literal("二十片纹样都拓齐了。纸背多出了一只捧罐的手。"));
            return 1;
        }
        var bag=carried(p);
        for(var s:v.sites()){
            var page=data.pages().get(s);
            boolean stamped=j.sites().contains(s);
            String state=stamped?"已拓":!valid(p,s)?"缺少规则":!done(p,s.trigger())?"未访":
                page.items().stream().anyMatch(bag::contains)?"可拓印":"待比对";
            var line=Component.literal(state).append(action(page.place(),link(s)));
            long missing=page.items().stream().filter(Discovery::sherd).filter(id->!j.patterns().contains(id)).count();
            if(missing>0)line.append(" · 还缺 "+missing+" 种陶纹");
            p.sendSystemMessage(line);
        }
        if(j.count(v)==v.sites().size())p.sendSystemMessage(Component.literal(v.ending).withStyle(ChatFormatting.GOLD));
        for(var node:v.choices){
            var status=Claims.status(ledger(p),node,j::qualifies);
            var line=Component.literal(node.title()+" · ");
            if(status==Claims.Status.CLAIMED)line.append("已领");
            else if(status==Claims.Status.INVALID)line.append("领取记录异常");
            else{
                boolean ready=status==Claims.Status.READY;
                line.append(ready?"选一项，回车确认":"待解锁").append(button(v,node,"gear",ready)).append(button(v,node,"materials",ready));
            }
            p.sendSystemMessage(line);
        }
        if(loaded.finds())p.sendSystemMessage(Component.literal("拓印两处后，"+v.mode.title+"显迹粉每次可多辨一处。")
            .append(action("查用料","finds "+v.mode.key())));
        return 1;
    }
    private static int page(ServerPlayer p,Site site){
        if(!enabled())return fail(p,"拾遗录未启用");
        var j=read(p);
        if(j==null)return problem(p);
        var page=loaded.discovery().pages().get(site);
        boolean stamped=j.sites().contains(site);
        p.sendSystemMessage(Component.literal(page.place()+" · "+page.title()).withStyle(ChatFormatting.GOLD)
            .append(action(site.volume.title,"traces "+site.volume.key())).append(action("拓印","traces copy")));
        p.sendSystemMessage(Component.literal(stamped?page.note():page.hint()));
        if(!valid(p,site))return fail(p,"原版发现条件缺失或被替换，已暂停新拓印。");
        p.sendSystemMessage(Component.literal((seen(p,site)?"已有线索":"还需本人触发原表")+" · 下列任一件即可。绿色为随身物件，✓ 为已拓陶纹。"));
        var bag=carried(p);
        var line=Component.empty();
        int n=0;
        for(String id:page.items()){
            var item=sample(id);
            var label=Component.empty().append(item.isEmpty()?Component.literal(id):item.getItem().getDescription());
            if(j.patterns().contains(id))label.append("✓");
            line.append(label.withStyle(bag.contains(id)?ChatFormatting.GREEN:ChatFormatting.GRAY)).append("  ");
            if(++n%3==0){p.sendSystemMessage(line);line=Component.empty();}
        }
        if(n%3!=0)p.sendSystemMessage(line);
        return 1;
    }
    static Component button(Volume v,Catalog.Node node,String option,boolean ready){
        var prize=stack(node.reward(option));
        if(prize.isEmpty())return Component.literal(" [缺物品]").withStyle(ChatFormatting.RED);
        var line=Component.literal(" [").append(prize.getHoverName()).append(" ×"+prize.getCount()+"]");
        if(!ready)return line.withStyle(ChatFormatting.GRAY);
        return line.withStyle(s->s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent(
            ClickEvent.Action.SUGGEST_COMMAND,"/mozu traces "+v.key()+" "+node.id()+" "+option+" confirm")));
    }
    private static int claim(ServerPlayer p,Catalog.Node node,String option){
        if(!enabled())return fail(p,"拾遗录未启用");
        if(!eligible(p))return fail(p,"请本人关闭容器后再领取。");
        var journal=read(p);
        if(journal==null)return problem(p);
        return deliver(p,node,option,journal::qualifies);
    }
    private static int relics(ServerPlayer p){
        if(!enabled())return fail(p,"拾遗录未启用");
        var j=read(p);
        if(j==null)return problem(p);
        p.sendSystemMessage(Component.literal("合拓 · 拓好指定地点，每组陶纹任选其一。每人每件限领一次。")
            .withStyle(ChatFormatting.GOLD).append(action("目录","traces")));
        for(var r:Relic.values()){
            var status=Claims.status(ledger(p),r.node,j::qualifies);
            var line=Component.literal(r.name+" · ").append(stack(r.node.gear()).getHoverName()).append(" · "+r.effect);
            if(status==Claims.Status.READY)line.append(offer(r));
            else if(status==Claims.Status.CLAIMED)line.append(" · 已领");
            else if(status==Claims.Status.INVALID)line.append(" · 领取记录异常");
            p.sendSystemMessage(line);
            if(status==Claims.Status.CLAIMED || status==Claims.Status.READY){
                p.sendSystemMessage(Component.literal(r.lore).withStyle(ChatFormatting.GRAY));
                continue;
            }
            var pages=loaded.discovery().pages();
            var missing=Component.literal(j.sites().contains(r.site)?"✓":"缺").append(action(pages.get(r.site).place(),link(r.site)));
            for(var pair:r.pairs){
                if(pair.stream().anyMatch(j.patterns()::contains)){
                    missing.append(" · 陶纹✓");
                    continue;
                }
                var site=Arrays.stream(Site.values()).filter(k->pages.get(k).items().contains(pair.get(0))).findFirst().orElseThrow();
                missing.append(" · ").append(action(pages.get(site).place(),link(site)))
                    .append(sample(pair.get(0)).getHoverName()).append(" 或 ").append(sample(pair.get(1)).getHoverName());
            }
            p.sendSystemMessage(missing);
        }
        return 1;
    }
    static Component offer(Relic r){
        return Component.literal(" [领取，回车确认]").withStyle(s->
            s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,
                "/mozu traces relics "+r.key()+" confirm")));
    }
    private static int collect(ServerPlayer p,Relic r){
        if(!enabled())return fail(p,"拾遗录未启用");
        if(!eligible(p))return fail(p,"请本人关闭容器后再领取。");
        var j=read(p);
        if(j==null)return problem(p);
        var item=stack(r.node.gear());
        if(item.isEmpty())return fail(p,"缺少旧物，未发放。");
        item.setHoverName(Component.literal(r.name).withStyle(ChatFormatting.GOLD));
        var lore=new ListTag();
        lore.add(StringTag.valueOf(Component.Serializer.toJson(Component.literal(r.lore).withStyle(ChatFormatting.GRAY))));
        item.getOrCreateTagElement("display").put("Lore",lore);
        item.enchant(switch(r){
            case WELL_BRUSH -> Enchantments.UNBREAKING;
            case TIDE_ROD -> Enchantments.FISHING_LUCK;
            case HUSH -> Enchantments.BLOCK_EFFICIENCY;
        },2);
        return deliver(p,r.node,"gear",j::qualifies,item);
    }
    private DiscoveryDesk(){}
}
