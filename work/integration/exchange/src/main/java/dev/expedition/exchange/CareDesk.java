package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.CarePlan.*;
import static dev.expedition.exchange.Exchange.*;

/** Advice only. The Forge cure query is run on a copy; never simulate an actual drink on the player. */
public final class CareDesk {
    private CareDesk(){}
    private static boolean eligible(ServerPlayer p){
        return loaded.care().enabled() && p.isAlive() && !p.isRemoved() && !p.isSpectator()
            && !(p instanceof FakePlayer) && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    static MutableComponent link(boolean longer){
        return action("解毒备品","care"+(longer?" long":""));
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("care").executes(c->view(c.getSource().getPlayerOrException(),false,false));
        root.then(literal("farm").executes(c->farm(c.getSource().getPlayerOrException())));
        for(boolean longer:List.of(false,true)){
            var work=literal("works").executes(c->view(c.getSource().getPlayerOrException(),longer,true));
            if(longer)root.then(literal("long").executes(c->view(c.getSource().getPlayerOrException(),true,false)).then(work));
            else root.then(work);
        }
        return root;
    }
    private record Reading(Risk risk,List<Component> removes,List<Component> also,List<Component> keeps){}
    private static Reading read(ServerPlayer p,ItemStack milk){
        var effects=p.getActiveEffects();
        var checks=new ArrayList<Effect>();
        var removes=new ArrayList<Component>();
        var also=new ArrayList<Component>();
        var keeps=new ArrayList<Component>();
        for(var instance:effects){
            if(checks.size()==32)break;
            boolean poison=instance.getEffect()==MobEffects.POISON;
            boolean harm=instance.getEffect().getCategory()==MobEffectCategory.HARMFUL;
            boolean accepts;
            try{
                if(instance.getClass()!=MobEffectInstance.class){
                    checks.add(new Effect(poison,harm,false,false));
                    continue;
                }
                accepts=new MobEffectInstance(instance).isCurativeItem(milk.copy());
            }catch(RuntimeException|LinkageError unsupported){
                checks.add(new Effect(poison,harm,false,false));
                continue;
            }
            checks.add(new Effect(poison,harm,accepts,true));
            (accepts?(harm?removes:also):keeps).add(instance.getEffect().getDisplayName());
        }
        return new Reading(assess(checks,effects.size()-checks.size()),removes,also,keeps);
    }
    private static MutableComponent names(String title,List<Component> list){
        var text=Component.literal(title);
        for(int i=0;i<Math.min(4,list.size());i++){
            if(i>0)text.append("、");
            text.append(list.get(i));
        }
        if(list.size()>4)text.append(" 等 "+list.size()+" 项");
        return text;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void starting(LivingEntityUseItemEvent.Start event){
        if(!(event.getEntity() instanceof ServerPlayer p) || !event.getItem().is(Items.MILK_BUCKET)
                || !eligible(p) || p.getAbilities().instabuild || p.getActiveEffects().isEmpty())return;
        try{
            if(!RepairWatch.safe(event.getItem()))return;
            var view=read(p,event.getItem());
            if(!view.also.isEmpty()){
                var line=names("喝奶也可能清除",view.also);
                if(view.risk.poison())line.append(" · 只解中毒可用蜂蜜");
                p.displayClientMessage(line.withStyle(ChatFormatting.YELLOW),true);
            }
        }catch(RuntimeException|LinkageError invalid){ /* Never interrupt item use. */ }
    }
    private static void status(ServerPlayer p){
        var v=read(p,new ItemStack(Items.MILK_BUCKET));
        p.sendSystemMessage(Component.literal(v.risk.hint()));
        if(!v.removes.isEmpty())p.sendSystemMessage(names("牛奶可能解除 · ",v.removes).withStyle(ChatFormatting.GREEN));
        if(!v.also.isEmpty())p.sendSystemMessage(names("也可能消失 · ",v.also).withStyle(ChatFormatting.YELLOW));
        if(!v.keeps.isEmpty())p.sendSystemMessage(names("不接受牛奶 · ",v.keeps));
        if(v.risk.unknown()>0)p.sendSystemMessage(Component.literal("未核实效果 ×"+v.risk.unknown()));
    }

    static Map<String,Integer> stock(ServerPlayer p){
        var items=new HashMap<String,Integer>();
        var plain=new DepotTransfer.Goods(List.of());
        for(var section:List.of(p.getInventory().items,p.getInventory().offhand))for(var item:section){
            if(item.isEmpty() || item.hasTag())continue;
            String id=SilentParts.key(item);
            if(!CareProcessing.interested(id))continue;
            var cell=plain.plain(item,id);
            if(cell.kind()==RefillPlan.Kind.GOODS)items.merge(id,cell.count(),Integer::sum);
        }
        return items;
    }
    private static int view(ServerPlayer p,boolean longer,boolean works){
        if(!eligible(p))return fail(p,"当前不能查看解毒备品。");
        if(!JourneyDesk.clearHands(p))return fail(p,"请先关闭菜单、清空合成格并停止使用物品。");
        try{
            var stock=stock(p);
            var pack=Pack.of(loaded.care(),longer,stock);
            String key=longer?"care long":"care";
            var header=Component.literal((longer?"长途":"短途")+" · 蜂蜜与牛奶").withStyle(ChatFormatting.GOLD)
                .append(action(longer?"短途":"长途",(longer?"care":"care long")+(works?" works":"")))
                .append(action(works?"查背包":"余料加工",key+(works?"":" works")))
                .append(action("查蜂场与牧场","care farm"));
            if(loaded.brewBatch()>0)header.append(action("备药","brew"));
            if(loaded.marketMinutes()>0)header.append(action("市集","market"));
            p.sendSystemMessage(header);
            if(works)CareProcessing.show(p,pack,stock);
            else{
                status(p);
                var routes=BrewRoutes.parts(p.level());
                line(p,"蜂蜜瓶",pack.honey(),EMPTY,GLASS,3,stock,routes.contains(BrewPlan.Part.BOTTLES));
                line(p,"奶桶",pack.milk(),BUCKET,IRON,1,stock,routes.contains(BrewPlan.Part.BUCKET));
                if(pack.honey().gap()>0 && stock.getOrDefault(BLOCK,0)>0 && CareProcessing.bottles(p))
                    p.sendSystemMessage(Component.literal("也可用一块蜂蜜块配四个空瓶手作四瓶。另需空瓶 ×"+
                        Math.max(0,4-stock.getOrDefault(EMPTY,0))+"。"));
                var text=Component.literal("只看随身普通物品。按当前效果预估，模组可阻止解除。备品不抵行粮或供气。");
                if(StationSurvey.tasksEnabled())text.append(action("工坊桶备长途","depot plan build care"));
                p.sendSystemMessage(text.withStyle(ChatFormatting.GRAY));
            }
            return 1;
        }catch(RuntimeException|LinkageError unsupported){return fail(p,"备品或加工路线无法核实，请检查当前配方。");}
    }
    private static void line(ServerPlayer p,String title,Need n,String empty,String material,int yield,
                             Map<String,Integer> items,boolean valid){
        var text=Component.literal(title+" · 现有 "+(n.held()+n.spare())+" / 建议 "+n.target());
        var v=Vessel.plan(n.gap(),items.getOrDefault(empty,0),items.getOrDefault(material,0),yield,valid);
        if(n.gap()>0){
            text.append(yield==3?" · 另采蜜 ×":" · 另挤奶 ×").append(""+n.gap());
            text.append(yield==3?"，可用空瓶 ×":"，可用空桶 ×").append(""+v.held());
            if(v.material()>0){
                text.append("，另用").append(ForgeGuide.sample(material).getHoverName()).append(" ×"+v.material());
                if(v.missing()>0)text.append("（缺 "+v.missing()+"）");
                if(v.extra()>0)text.append("，做完余 "+v.extra()+" 个空瓶");
            }else if(v.missing()>0)text.append("，另缺容器 ×"+v.missing());
        }else text.append(" · 可另用 "+n.spare());
        p.sendSystemMessage(text);
    }

    private static int farm(ServerPlayer p){
        if(!eligible(p) || !JourneyDesk.clearHands(p))return fail(p,"请先收起菜单并停止使用物品。");
        var world=p.serverLevel();
        var center=p.blockPosition();
        // Check a bounded loaded area before ray casts or the campfire column test.
        if(!world.hasChunksAt(center.offset(-8,0,-8),center.offset(8,0,8)))return fail(p,"附近区块还未就绪。");
        var hit=p.pick(5,1,false);
        var title=Component.literal("蜂场与牧场").withStyle(ChatFormatting.GOLD).append(link(false));
        p.sendSystemMessage(title);
        boolean hive=false;
        if(hit instanceof BlockHitResult result && hit.getType()==HitResult.Type.BLOCK){
            var pos=result.getBlockPos();
            var state=world.getBlockState(pos);
            if(state.is(Blocks.BEE_NEST) || state.is(Blocks.BEEHIVE)){
                hive=true;
                int n=state.getValue(BeehiveBlock.HONEY_LEVEL);
                boolean smoke=CampfireBlock.isSmokeyPos(world,pos);
                p.sendSystemMessage(Component.literal("蜜量 "+n+"/5"+(smoke?" · 有营火烟雾":" · 未见营火烟雾，小心惊动蜜蜂")
                    +(n==5?"。用空瓶取一瓶蜜或用剪刀取蜜脾，二选一。":"。等满五级再收。")));
            }
        }
        if(!hive)p.sendSystemMessage(Component.literal("对准五格内的蜂巢或蜂箱再查蜜量。"));
        boolean cow=world.getEntitiesOfClass(Cow.class,p.getBoundingBox().inflate(6),
            c->(c.getType()==EntityType.COW || c.getType()==EntityType.MOOSHROOM)
                && c.isAlive() && !c.isBaby() && !c.isInvisibleTo(p) && p.distanceToSqr(c)<=36)
            .stream().limit(16).anyMatch(p::hasLineOfSight);
        p.sendSystemMessage(Component.literal(cow?"附近有可见的成年牛，可拿空桶尝试挤奶。":"六格内暂未确认可见的成年牛。"));
        return 1;
    }
}
