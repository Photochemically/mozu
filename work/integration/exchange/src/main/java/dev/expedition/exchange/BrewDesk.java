package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraftforge.common.util.FakePlayer;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.BrewPlan.*;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.DepotRules.MC;

/** No world search, tick handler or remote stock. View a single route on request. */
final class BrewDesk {
    private BrewDesk(){}
    static boolean enabled(){return loaded.brewBatch()>0;}
    static boolean trips(){return enabled() && loaded.departure().enabled();}
    static MutableComponent link(FieldKits.Mode mode,boolean longer){
        return action("备药","brew "+mode.key()+(longer?" long":""));
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("brew").executes(c->open(c.getSource().getPlayerOrException(),null,false,false,false));
        root.then(literal("garden").executes(c->open(c.getSource().getPlayerOrException(),null,false,false,true)));
        for(var med:Medicine.values()){
            var choice=route(med,false);
            if(med.ration!=null)choice.then(route(med,true));
            root.then(choice);
        }
        return root;
    }
    private static LiteralArgumentBuilder<CommandSourceStack> route(Medicine med,boolean longer){
        return literal(longer?"long":med.key())
            .executes(c->open(c.getSource().getPlayerOrException(),med,longer,false,false))
            .then(literal("plus").executes(c->open(c.getSource().getPlayerOrException(),med,longer,true,false)));
    }
    private static int open(ServerPlayer p,Medicine med,boolean longer,boolean plus,boolean herbs){
        if(!enabled())return fail(p,"未启用备药清单。");
        if(!p.isAlive() || p.isRemoved() || p.isSpectator() || p instanceof FakePlayer
                || p.server.getPlayerList().getPlayer(p.getUUID())!=p || !JourneyDesk.clearHands(p))
            return fail(p,"请先关闭菜单、清空合成格并停止使用物品。");
        try{
            if(herbs)garden(p,DepartureBag.supplies(p));
            else if(med==null)menu(p);
            else if(longer && !trips())return fail(p,"请先启用远征出发清单。");
            else show(p,med,longer,plus);
            return 1;
        }catch(RuntimeException|LinkageError invalid){return fail(p,"未能核对这条备药路线。请查当前世界配方。");}
    }
    private static void menu(ServerPlayer p){
        var title=Component.literal("备药 · 选择用途").withStyle(ChatFormatting.GOLD).append(action("药圃和花汤","brew garden"));
        if(loaded.care().enabled())title.append(CareDesk.link(false));
        if(StationSurvey.tasksEnabled())title.append(action("对准工坊桶查底料","depot plan build brew"));
        p.sendSystemMessage(title);
        for(var med:Medicine.values()){
            var line=Component.literal(med.ration==null?med.title+" · ":DepartureDesk.title(med.ration.mode)+" · ");
            String command="brew "+med.key();
            line.append(action(med.label(false),command)).append(action(med.label(true),command+" plus"));
            if(trips() && med.ration!=null)line.append(action("长途",command+" long"));
            p.sendSystemMessage(line);
        }
        p.sendSystemMessage(Component.literal("长途增加备货数量。延时或加强只算对应成品，不拿行粮凑数。只查个人背包与副手。"));
    }
    static Stock inventory(ServerPlayer p,DepartureBag bag,Medicine med){
        int regular=0,upgraded=0,clean=0,awkward=0,water=0;
        for(var items:List.of(p.getInventory().items,p.getInventory().offhand))for(var s:items){
            if(!s.is(Items.POTION) || s.getCount()!=1 || !RepairWatch.safe(s))continue;
            var tag=s.getTag();
            if(tag==null || !tag.contains("Potion",8) || tag.contains("CustomPotionEffects"))continue;
            String id=tag.getString("Potion");
            boolean plain=tag.size()==1 && !s.save(new net.minecraft.nbt.CompoundTag()).contains("ForgeCaps");
            if(WATER.equals(id) || AWKWARD.equals(id)){
                if(plain && BrewRoutes.one(s,BrewRoutes.drink(id),1)){
                    if(WATER.equals(id))water++;else awkward++;
                }
            }else if(BrewRoutes.matches(s,med,id)){
                if(med.upgraded().equals(id))upgraded++;
                else{
                    regular++;
                    if(plain && BrewRoutes.one(s,BrewRoutes.drink(id),1))clean++;
                }
            }
        }
        return new Stock(med.ration==null?0:bag.food(med.ration),regular,upgraded,clean,awkward,water);
    }
    private static void show(ServerPlayer p,Medicine med,boolean longer,boolean plus){
        boolean expedition=med.ration!=null && trips();
        var bag=expedition && med.ration==FieldRation.DIVE?DepartureBag.personal(p,FieldKits.Mode.DIVE):DepartureBag.supplies(p);
        var s=inventory(p,bag,med);
        int goal=expedition?bag.goal(med.ration.mode,longer).meals():loaded.brewBatch();
        String key="brew "+med.key();
        String path=key+(longer?" long":"");
        var title=Component.literal(med.label(plus)+" · "+(expedition?longer?"长途":"短途":"日常")+
            " · 现有 "+s.available(plus)+" / 目标 "+goal).withStyle(ChatFormatting.GOLD);
        title.append(action(med.label(!plus),path+(plus?"":" plus")));
        if(expedition && bag.advice(med.ration.mode,longer).savesMeal())title.append("（气源已抵一份备用）");
        if(expedition)title.append(action(longer?"短途":"长途",key+(longer?"":" long")+(plus?" plus":"")));
        title.append(action("药圃","brew garden")).append(action("换药","brew"));
        if(loaded.marketMinutes()>0)title.append(MarketDesk.link(med,longer,plus,false));
        p.sendSystemMessage(title);
        var base=Component.literal("普通 "+s.ordinary()+" 瓶 · "+(med==Medicine.HEAL?"加强 ":"延时 ")+s.upgraded()+" 瓶");
        if(med.ration!=null)base.append(" · 行粮 "+s.meals()+" 包");
        if(plus)base.append("（只看指定成品）");
        if(expedition)base.append(action("查行装","trip "+med.key()+(longer?" long":"")));
        p.sendSystemMessage(base);
        var manual=plan(med,s,goal,plus,false);
        if(manual.need()==0){
            p.sendSystemMessage(Component.literal("已备足。饮用后带回空瓶，下次可以直接灌装。"));
            return;
        }
        if(!BrewRoutes.matches(BrewRoutes.drink(med.id),med,med.id) ||
                plus && !BrewRoutes.matches(BrewRoutes.drink(med.upgraded()),med,med.upgraded()))
            throw new IllegalArgumentException("Changed effect");
        var plant=plan(med,s,goal,plus,true);
        var routes=BrewRoutes.parts(p.level());
        var raw=new LinkedHashMap<String,Integer>();
        for(var part:Part.values())for(String id:part.inputs)raw.put(id,bag.raw(id));
        for(var crop:BrewGarden.Crop.values()){
            raw.put(crop.seed,bag.raw(crop.seed));
            raw.put(crop.output,bag.raw(crop.output));
        }
        for(var bill:List.of(manual,plant))for(String id:bill.demand().keySet())raw.put(id,bag.raw(id));
        if(BrewRoutes.stand(manual)){
            var msg=Component.literal("酿造台 · 补 "+manual.need()+" 瓶 · "+manual.operations()+" 次酿造").withStyle(ChatFormatting.AQUA);
            int bases=manual.steps().stream().filter(step->step.from().equals(AWKWARD)).mapToInt(Step::volume).sum();
            int fresh=manual.waterBottles()+manual.newBottles();
            msg.append("\n续用普通药 "+(manual.need()-bases)+"、粗制 "+(bases-fresh)+"、水瓶 "+manual.waterBottles()+
                "。另装水 "+manual.newBottles()+" 瓶。燃料按空台算。");
            send(p,msg,manual,raw,routes);
        }else p.sendSystemMessage(Component.literal("未核实酿造台的完整步骤，请先查世界配方。"));
        boolean heated=BrewRoutes.heated(plant);
        long power=BrewRoutes.mixerEnergy(p.level(),plant);
        if(heated || power>=0){
            String choices=(heated?"机械动力热搅拌":"")+(heated && power>=0?" 或 ":"")+
                (power>=0?"沉浸工程搅拌（约 "+power+" FE，不含灌装和输送）":"");
            var msg=Component.literal(choices).withStyle(ChatFormatting.AQUA);
            msg.append("\n清水起做 "+plant.waterMB()+" mB · 每步 "+plant.batches()+" 批，灌 "+plant.need()+
                " 瓶，余 "+plant.surplus()+" mB。分步出料，按原厂分别存放。");
            if(loaded.marketMinutes()>0)msg.append(MarketDesk.link(med,longer,plus,true));
            send(p,msg,plant,raw,routes);
        }else p.sendSystemMessage(Component.literal("未核实整条工业调配与灌装路线。"));
        if(med==Medicine.HIDE)p.sendSystemMessage(Component.literal("先酿夜视，再加发酵蛛眼。随身的夜视药水为下矿保留。"));
        p.sendSystemMessage(Component.literal("各路线单独估算，悬停看投料顺序和种植建议。先用半成品，完成后再查。")
            .withStyle(ChatFormatting.GRAY));
        if(med.ration!=null)p.sendSystemMessage(Component.literal("手作行粮也要用").append(sample(med.ingredient).getHoverName())
            .append("，若决定做行粮，成品入包后再查。药水不抵照明或储气。"));
    }
    private static MutableComponent amounts(Map<String,Integer> items){
        var result=Component.empty();
        for(var e:new TreeMap<>(items).entrySet()){
            if(!result.getSiblings().isEmpty())result.append("、");
            result.append(sample(e.getKey()).getHoverName()).append(" ×"+e.getValue());
        }
        return result;
    }
    private static void send(ServerPlayer p,MutableComponent msg,Bill bill,Map<String,Integer> raw,Set<Part> routes){
        var m=materials(bill,raw,routes);
        msg.append(m.missing().isEmpty()?"\n随身材料足够，另备水与设备。":"\n还需 ").append(amounts(m.missing()));
        var detail=Component.literal("总用料 · ").append(amounts(bill.demand()));
        if(!m.make().isEmpty())detail.append("\n先做 · ").append(amounts(m.make()));
        if(!m.extra().isEmpty())detail.append("\n多做 · ").append(amounts(m.extra()));
        if(!m.take().isEmpty())detail.append("\n取用 · ").append(amounts(m.take()));
        for(var step:bill.steps())detail.append("\n").append(sample(step.ingredient()).getHoverName())
            .append(" ×"+step.runs()+" · "+(bill.batches()>0?step.volume()*250+" mB":step.volume()+" 瓶"));
        for(String id:List.of(WART,MC+"carrot",MC+"sugar_cane"))
            if(m.take().containsKey(id) && m.take().get(id)>=raw.getOrDefault(id,0))
                detail.append("\n若需留种，另备一份").append(sample(id).getHoverName()).append("作种。");
        int sugar=m.make().getOrDefault(MC+"sugar",0)+m.missing().getOrDefault(MC+"sugar",0);
        if(sugar>0 && loaded.care().enabled() && CareProcessing.sugar(p)){
            var reserve=CarePlan.Pack.of(loaded.care(),true,CareDesk.stock(p));
            var option=CarePlan.substitute(sugar,reserve.honey().spare());
            if(option.bottles()>0){
                detail.append("\n另选 · 留够长途蜂蜜后，可用 "+option.bottles()+" 瓶制糖，替代 "+
                    option.replaced()+" 份"+(m.make().containsKey(MC+"sugar")?"甘蔗":"糖")+"，余糖 "+option.extra()+"。");
                detail.append("\n手作后再清点空瓶，不和上面的用料相加。");
            }
        }
        growing(p,detail,m.missing(),raw);
        msg.withStyle(style->style.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,detail)));
        p.sendSystemMessage(msg);
    }
    private static void growing(ServerPlayer p,MutableComponent detail,Map<String,Integer> missing,Map<String,Integer> raw){
        for(var crop:BrewGarden.Crop.values()){
            int want=missing.getOrDefault(crop.output,0);
            if(crop==BrewGarden.Crop.MELON && missing.containsKey(MC+"melon_slice") && BrewRoutes.unpackMelon(p.level())){
                var cut=harvest(missing.get(MC+"melon_slice"),9);
                int held=Math.min(cut.runs(),raw.getOrDefault(crop.output,0));
                want=cut.runs()-held;
                detail.append("\n拆包压模 · 整瓜 "+cut.runs()+" 个（现有 "+held+"），切片后余 "+cut.extra()+" 片。");
            }
            if(want<=0)continue;
            int n=BrewGarden.harvest(p.level(),crop);
            if(n<=0)continue;
            var h=harvest(want,n);
            detail.append("\n种植罩 · ").append(sample(crop.seed).getHoverName())
                .append(" 配 ").append(sample(crop.soil).getHoverName())
                .append("，需 "+h.runs()+" 轮，余 "+h.extra()+"。种苗另留。");
        }
    }
    private static void garden(ServerPlayer p,DepartureBag bag){
        p.sendSystemMessage(Component.literal("药圃 · 种苗和土壤 → 种植罩每轮收成").withStyle(ChatFormatting.GOLD)
            .append(action("查备药","brew")));
        var common=new LinkedHashMap<String,Integer>();
        for(String key:List.of("bowl","red_mushroom","brown_mushroom"))common.put(MC+key,bag.raw(MC+key));
        for(var crop:BrewGarden.Crop.values()){
            int n=BrewGarden.harvest(p.level(),crop);
            var line=Component.empty().append(sample(crop.seed).getHoverName()).append(" ×"+bag.raw(crop.seed));
            if(n>0)line.append(" 配 ").append(sample(crop.soil).getHoverName()).append(" → ")
                .append(sample(crop.output).getHoverName()).append(" ×"+n);
            else line.append(" · 种植罩未核实");
            if(crop.effect!=null){
                var effect=BrewGarden.soup(p.level(),crop);
                common.put(crop.seed,bag.raw(crop.seed));
                if(effect!=null)line.append(" · 花汤 ").append(effect).append("，可做 "+BrewGarden.possible(common,crop)+" 碗");
            }
            p.sendSystemMessage(line);
        }
        p.sendSystemMessage(Component.literal("每碗取一朵花、红棕蘑菇各一个和木碗。各行单算，花汤不抵远征药水。留好种苗，水、电另备。"));
    }
}
