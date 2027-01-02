package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.*;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.*;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.*;
import net.minecraftforge.eventbus.api.*;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.MarketGoods.*;
import static dev.expedition.exchange.MarketPlan.*;
import static dev.expedition.exchange.MarketVisits.Goal;
import static dev.expedition.exchange.BrewPlan.Medicine;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.CareerOrders.id;

/** Never generate stock on interaction. Forge Open runs after discounting, before transmission. */
public final class MarketDesk {
    private MarketDesk(){}
    private static final String STAMP="expedition_exchange:travelling_stock";
    private static final WorkshopPrices.Pending<ServerPlayer,AbstractVillager> pending=new WorkshopPrices.Pending<>();
    private static final MarketVisits<ServerPlayer,MerchantMenu,AbstractVillager> visits=new MarketVisits<>();
    static void reset(){pending.clear();visits.reset();WorkshopQuote.requests.reset();MidCounter.reset();}
    @SubscribeEvent public static void leave(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p){visits.leave(p);WorkshopQuote.requests.leave(p);MidCounter.leave(p);}
    }
    @SubscribeEvent public static void clonePlayer(PlayerEvent.Clone e){
        if(e.getOriginal() instanceof ServerPlayer previous){visits.leave(previous);WorkshopQuote.requests.leave(previous);MidCounter.leave(previous);}
    }
    static MutableComponent link(Medicine med,boolean longer,boolean plus,boolean plant){
        return action(plant?"工业问价":"带单问价",new Goal(med,longer,plus,plant).key());
    }
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("market").executes(c->menu(c.getSource().getPlayerOrException()))
            .then(literal("off").executes(c->{
                var p=c.getSource().getPlayerOrException();visits.leave(p);
                p.sendSystemMessage(Component.literal("已收起问价单。"));return 1;
            }));
        root.then(route("pond",Goal.stocking()));
        root.then(route("orchard",Goal.trees(false))
            .then(route("kitchen",Goal.trees(false,true)))
            .then(route("glass",Goal.trees(true)).then(route("kitchen",Goal.trees(true,true)))));
        root.then(route("coast",Goal.shore(false)).then(route("long",Goal.shore(true))));
        root.then(route("kit",new Goal(null,false,false,false))
            .then(route("long",new Goal(null,true,false,false))));
        for(var med:Medicine.values()){
            var choice=route(med.key(),new Goal(med,false,false,false));
            if(med.ration!=null)choice.then(route("long",new Goal(med,true,false,false)));
            root.then(choice);
        }
        return root;
    }
    private static LiteralArgumentBuilder<CommandSourceStack> route(String key,Goal g){
        var cmd=literal(key).executes(c->select(c.getSource().getPlayerOrException(),g));
        if(g.medicine()!=null && !g.plant()){
            if(!g.plus())cmd.then(route("plus",new Goal(g.medicine(),g.longer(),true,false)));
            cmd.then(route("plant",new Goal(g.medicine(),g.longer(),g.plus(),true)));
        }
        return cmd;
    }
    private static boolean live(ServerPlayer p){
        return p.isAlive() && !p.isRemoved() && !p.isSpectator() && !(p instanceof FakePlayer)
            && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    private static int menu(ServerPlayer p){
        if(loaded.marketMinutes()==0)return fail(p,"未启用备药问价。");
        var goal=visits.current(p,p.server.getTickCount());
        var line=Component.literal("市集 · "+(goal==null?"选一张问价单":goal.label())).withStyle(ChatFormatting.GOLD);
        if(goal!=null)line.append(action("重算",goal.key())).append(action("收起","market off"));
        line.append("\n").append(action("三瓶底料","market kit")).append(action("长途底料","market kit long"))
            .append(action("选剂量","brew"));
        if(loaded.orchard())line.append("\n").append(action("果园补种","market orchard")).append(action("玻璃罩","market orchard glass"));
        if(loaded.coast())line.append("\n").append(action("沿海行粮","market coast")).append(action("长途鱼餐","market coast long")).append(action("活鱼放养","market pond"));
        for(var med:Medicine.values())line.append(action(med.title,"market "+med.key()));
        p.sendSystemMessage(line);
        p.sendSystemMessage(Component.literal("农民收庄稼，大师可能出售金胡萝卜和闪烁的西瓜片。牧师收空瓶和下界疣，也卖红石和萤石。流浪商人偶有药草。"));
        if(loaded.coast())p.sendSystemMessage(Component.literal("去渔夫处看本次收鱼和代煮的实价。散装河豚能酿药或做行粮，两张单选一张，活鱼另计。"));
        if(FarmOrders.enabled(catalog()))p.sendSystemMessage(Component.literal("多余的蜜脾也能搭配曲奇，交给职业房皮肤商。")
            .append(action("查农产委托","orders farm")));
        if(loaded.wandering())p.sendSystemMessage(Component.literal("流浪商人另带一单。两颗绿宝石和两份蜜脾换一条河豚，或一颗绿宝石和一瓶蜂蜜换两份发酵蛛眼。每人带一种，共两次。蜂蜜连瓶交付。"));
        return 1;
    }
    private static int select(ServerPlayer p,Goal goal){
        if(!live(p) || loaded.marketMinutes()==0 || !JourneyDesk.clearHands(p))
            return fail(p,"请启用问价，关好菜单并收好物品。");
        visits.leave(p);
        try{
            var supply=prepare(p,goal);
            var title=Component.literal("问价 · "+goal.label()).withStyle(ChatFormatting.GOLD);
            title.append(action("换单","market")).append(action("收起","market off"));
            p.sendSystemMessage(title);
            if(goal.pond())pond(p,supply.pond());
            else{
                var reserved=supply.list.reserve(supply.bag);
                if(goal.orchard())OrchardDesk.report(p,goal,supply.bag,reserved);
                details(p,supply,reserved,goal.longer());
            }
            visits.select(p,goal,p.server.getTickCount(),loaded.marketMinutes());
            p.sendSystemMessage(Component.literal("接下来 "+loaded.marketMinutes()+" 分钟内打开农民、牧师、"+(loaded.coast()?"渔夫、":"")+"流浪商人的菜单查看实价。按游戏时间计，离线或重新加载数据后清除。"));
            return 1;
        }catch(RuntimeException|LinkageError unavailable){
            visits.leave(p);
            return fail(p,"无法核实所选路线，已收起旧单。请用 /mozu check 核对组件和配方。");
        }
    }
    private record Supply(ListForTrip list,Map<String,Integer> bag,Map<String,Integer> live){
        CoastPond pond(){
            // Count containers for capture only after reserving empty pails for the care kit.
            int milk=Math.max(0,list.milk()-bag.getOrDefault(CarePlan.MILK,0));
            return new CoastPond(live,bag.getOrDefault("minecraft:water_bucket",0),
                Math.max(0,bag.getOrDefault(CarePlan.BUCKET,0)-milk),bag.getOrDefault(EM,0));
        }
    }
    private static boolean plain(ItemStack s){
        return !s.isEmpty() && !s.hasTag() && s.getCount()<=s.getMaxStackSize() && s.getMaxStackSize()<=64
            && !s.save(new net.minecraft.nbt.CompoundTag()).contains("ForgeCaps") && ItemStack.isSameItemSameTags(s,sample(id(s)));
    }
    private static Supply prepare(ServerPlayer p,Goal goal){
        var med=goal.medicine();
        var bill=ListForTrip.starter();
        if(med!=null){
            if(goal.longer() && !BrewDesk.trips())throw new IllegalArgumentException("Disabled route");
            var pack=med.ration==FieldRation.DIVE && BrewDesk.trips()?DepartureBag.personal(p,FieldKits.Mode.DIVE):DepartureBag.supplies(p);
            var stock=BrewDesk.inventory(p,pack,med);
            int target=med.ration!=null && BrewDesk.trips()?pack.goal(med.ration.mode,goal.longer()).meals():loaded.brewBatch();
            if(!BrewRoutes.matches(BrewRoutes.drink(med.id),med,med.id)
                || goal.plus() && !BrewRoutes.matches(BrewRoutes.drink(med.upgraded()),med,med.upgraded()))
                throw new IllegalArgumentException("Changed brew");
            bill=BrewPlan.plan(med,stock,target,goal.plus(),goal.plant());
        }
        if(goal.orchard() && (!loaded.orchard() || goal.glass() && !OrchardRoutes.glass(p)
                || goal.kitchen() && RationRecipes.amount(p,FieldRation.RUIN)<=0))
            throw new IllegalArgumentException("Disabled orchard");
        CoastPlan.Request coast=null;
        if(goal.pond()){
            if(!loaded.coast())throw new IllegalArgumentException("Disabled pond");
            bill=new BrewPlan.Bill(0,0,0,0,0,List.of(),Map.of());
        }
        if(goal.coast()){
            var pack=DepartureBag.personal(p,FieldKits.Mode.DIVE);
            int count=pack.goal(FieldKits.Mode.DIVE,goal.longer()).meals();
            coast=new CoastPlan.Request(count,pack.food(FieldRation.DIVE)+pack.bottles(FieldRation.DIVE),CoastRoutes.live(p));
            bill=new BrewPlan.Bill(0,0,0,0,0,List.of(),Map.of());
        }
        var bag=new HashMap<String,Integer>();
        var live=new TreeMap<String,Integer>();
        // Trade auto-fill looks only at the 36 main slots. Do not sell supplies held in the off hand.
        for(var s:p.getInventory().items){
            if(s.isEmpty())continue;
            String key=id(s);
            if(CoastPlan.LIVE.contains(key)){
                if(loaded.coast() && s.getCount()==1)live.merge(key,1,Integer::sum);
            }else if((key.startsWith("minecraft:") || goal.orchard() && OrchardPlan.DUST.equals(key) || coast!=null && CoastPlan.IMPORTS.contains(key)) && plain(s))
                bag.merge(key,s.getCount(),Integer::sum);
        }
        var off=p.getOffhandItem();
        if(loaded.coast() && off.getCount()==1 && CoastPlan.LIVE.contains(id(off)))live.merge(id(off),1,Integer::sum);
        if(goal.orchard())return new Supply(OrchardPlan.order(goal.glass(),!goal.kitchen() && FarmOrders.enabled(catalog())),bag,Map.of());
        var rule=loaded.care();
        var routes=goal.pond() || goal.coast()?new Routes(Set.of(),false,false,0,0):MarketRoutes.live(p,bill,goal.plant());
        return new Supply(new ListForTrip(bill,routes,rule.bottles(goal.longer()),rule.milk(),coast),bag,live);
    }
    private static MutableComponent amount(String key,int n){
        return Component.empty().append(sample(key).getHoverName()).append(" ×"+n);
    }
    private static MutableComponent names(Map<String,Integer> items){
        var text=Component.empty();
        for(var e:new TreeMap<>(items).entrySet()){
            if(!text.getSiblings().isEmpty())text.append("、");
            text.append(amount(e.getKey(),e.getValue()));
        }
        return text;
    }
    private static void pond(ServerPlayer p,CoastPond pond){
        var msg=Component.literal("放养备忘 · 四种活鱼各带一桶。只看随身物品，含副手活鱼，重复花色按同种算。");
        if(!pond.live().isEmpty())msg.append("\n已带 ").append(names(pond.live()));
        if(pond.absent().isEmpty())msg.append("\n四种已齐。");
        else{
            msg.append("\n还缺 ").append(names(pond.absent()));
            msg.append("\n自行捕捉 · 主背包有水桶 "+pond.water()+" 个，留出挤奶用桶后，还可装水 "+pond.toFill()+" 桶。");
            if(pond.toMake()>0)msg.append("另备水桶 "+pond.toMake()+" 个。");
            msg.append("\n也可问渔夫和流浪商人，按缺种单独算采购费。原版鲑鱼要自己捞。");
        }
        p.sendSystemMessage(msg.append(action("改备行粮","market coast")));
    }
    private static void details(ServerPlayer p,Supply s,Basket b,boolean longer){
        var coast=s.list.coast();
        if(coast!=null){
            var plan=coast.plan(s.bag);
            var msg=Component.literal("潜水行粮和水下呼吸药水已带 "+coast.packed()+"/"+coast.target()+" 份。");
            if(coast.need()>0)msg.append("补齐原料后可做 · "+plan.instructions()+"。生鱼和鲜海带需烟熏，干海带块需拆开。");
            if(plan.cod+plan.salmon>0){
                msg.append("\n每包用熟鱼一条、干海带两片、甜浆果、散装河豚和麻纤维各一份。");
                if(coast.routes().cod() && coast.routes().salmon())msg.append("熟鳕鱼与熟鲑鱼可互换。");
            }
            String ext=longer?" long":"";
            if(coast.target()<loaded.departure().target(FieldKits.Mode.DIVE,longer).meals())msg.append("已按穿戴少备一份水肺。");
            p.sendSystemMessage(msg.append("\n与备药单二选一。").append(action("改备药","market dive"+ext))
                .append(action("查供气","trip dive"+ext)).append(action("查放养","market pond")));
        }
        if(!s.live.isEmpty())p.sendSystemMessage(Component.literal("单独携带 · ").append(names(s.live))
            .append("。只报种类和桶数，含命名活鱼，不计食材、药材或空桶。"));
        var held=new TreeMap<String,Integer>();
        s.bag.forEach((id,n)->{int used=n-b.free().getOrDefault(id,0);if(used>0)held.put(id,used);});
        var line=Component.literal("随身预留 · "+(held.isEmpty()?"暂无":"")).append(names(held));
        if(!b.convert().isEmpty())line.append("\n其中留作加工 · ").append(names(b.convert()));
        if(!b.shortfall().isEmpty())line.append("\n材料还缺 · ").append(names(b.shortfall()));
        int honey=Math.max(0,s.list.honey()-s.bag.getOrDefault(CarePlan.HONEY,0));
        int milk=Math.max(0,s.list.milk()-s.bag.getOrDefault(CarePlan.MILK,0));
        if(honey+milk>0)line.append("\n另需采蜜 "+honey+" 瓶、挤奶 "+milk+" 桶，容器已计入。");
        if(s.list.brew().demand().containsKey(POWDER)){
            var r=s.list.routes();
            line.append("\n每块萤石可得的粉末 · 机械动力 "+(r.wheel()>0?"保底三份":"未核实")
                +"，沉浸工程 "+(r.crusher()>0?"四份":"未核实")+"。按较高保底量估算，需自备设备和动力。");
        }
        p.sendSystemMessage(line);
        p.sendSystemMessage(Component.literal("原料与交易只算主背包和快捷栏。药水和行粮沿用备药页。现有种苗优先留种，另备水源与设备。只提示，不会锁定物品。").withStyle(ChatFormatting.GRAY));
    }
    private static Shop role(AbstractVillager v){
        if(v.getClass()==WanderingTrader.class)return Shop.ROAD;
        if(v.getClass()!=Villager.class)return null;
        var job=((Villager)v).getVillagerData().getProfession();
        if(loaded.coast() && job==VillagerProfession.FISHERMAN)return Shop.PIER;
        return job==VillagerProfession.FARMER?Shop.FARM:job==VillagerProfession.CLERIC?Shop.TEMPLE:null;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void expect(PlayerInteractEvent.EntityInteract e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !live(p) || p.isSecondaryUseActive()
            || !(e.getTarget() instanceof AbstractVillager v) || v.level()!=p.level() || v.isBaby()
            || v.isTrading() || v.isSleeping() || !v.isAlive())return;
        var shop=role(v);
        if(shop==null || loaded.marketMinutes()==0 && !(loaded.wandering() && shop==Shop.ROAD))return;
        int tick=p.server.getTickCount();
        p.server.tell(new net.minecraft.server.TickTask(tick,pending.expect(p,v,tick)));
    }
    private static boolean bound(ServerPlayer p,AbstractVillager v,MerchantMenu menu){
        return v!=null && live(p) && menu.getClass()==MerchantMenu.class && p.containerMenu==menu
            && v.level()==p.level() && v.getTradingPlayer()==p && !v.isBaby() && v.isAlive()
            && !v.isRemoved() && menu.getOffers()==v.getOffers();
    }
    private static void addStock(AbstractVillager v,MerchantMenu menu){
        var offers=menu.getOffers();
        var tag=v.getPersistentData();
        if(!Swap.issue(tag.contains(STAMP),false,offers.size()))return;
        boolean overlap=offers.stream().anyMatch(o->Swap.collision(id(o.getBaseCostA()),
            o.getCostB().isEmpty()?"":id(o.getCostB()),id(o.getResult())));
        if(!Swap.issue(false,overlap,offers.size()))return;
        var row=Swap.choose(v.getUUID());
        var input=sample(row.input);var output=sample(row.output);
        if(!plain(input) || !plain(output))return;
        input.setCount(row.units);output.setCount(row.yield);
        offers.add(new MerchantOffer(new ItemStack(Items.EMERALD,row.cost),input,output,Swap.LIMIT,0,0.0f));
        tag.putBoolean(STAMP,true);
    }
    private static boolean protect(MerchantOffer o,int level,Shop shop){
        if(o.getClass()!=MerchantOffer.class || o.getSpecialPriceDiff()>=0 || !o.getCostB().isEmpty())return false;
        var a=o.getBaseCostA();var out=o.getResult();
        if(!plain(a) || !plain(out))return false;
        int diff=adjust(shop,level,id(a),a.getCount(),true,id(out),out.getCount(),
            o.getMaxUses(),o.getXp(),o.getPriceMultiplier(),o.getSpecialPriceDiff());
        if(diff==o.getSpecialPriceDiff())return false;
        o.setSpecialPriceDiff(diff);
        return true;
    }
    private static Offer readOffer(MerchantOffer o,int slot){
        if(o.getClass()!=MerchantOffer.class)return null;
        var a=o.getCostA();var b=o.getCostB();var out=o.getResult();var base=o.getBaseCostA();
        if(!plain(a) || !plain(base) || !plain(out) || !b.isEmpty() && !plain(b) ||
            !ItemStack.isSameItemSameTags(a,base))return null;
        return new Offer(slot,id(a),base.getCount(),a.getCount(),b.isEmpty()?"":id(b),b.getCount(),id(out),
            out.getCount(),o.getMaxUses()-o.getUses(),o.getMaxUses());
    }
    private static boolean visible(Offer o,Shop shop){
        return o!=null && (loaded.orchard() || !OrchardPlan.seed(o.result())) && (loaded.coast() || !o.displayOnly()) && o.known(shop);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void opening(PlayerContainerEvent.Open e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        var v=pending.take(p,p.server.getTickCount());
        if(v==null || !(e.getContainer() instanceof MerchantMenu menu) || !bound(p,v,menu))return;
        var shop=role(v);
        if(shop==null)return;
        try{
            if(shop==Shop.ROAD && loaded.wandering())addStock(v,menu);
            if(loaded.marketMinutes()==0)return;
            if(shop==Shop.TEMPLE || shop==Shop.PIER){
                int level=((Villager)v).getVillagerData().getLevel();
                boolean limited=false;
                for(var o:menu.getOffers())limited|=protect(o,level,shop);
                if(limited)p.displayClientMessage(Component.literal(shop==Shop.PIER?"渔获折扣下限 · 鳕鱼桶至少两颗绿宝石，收鳕鱼至少三条。":"空瓶收购折扣已到下限，每颗绿宝石至少五瓶。"),true);
            }
            var goal=visits.current(p,p.server.getTickCount());
            if(goal==null || menu.getOffers().size()>100)return;
            var supply=prepare(p,goal);
            var offers=new ArrayList<Offer>();
            int slot=0;
            for(var raw:menu.getOffers()){
                var o=readOffer(raw,++slot);
                if(visible(o,shop) && goal.relevant(shop,o))offers.add(o);
            }
            if(offers.size()>10)p.sendSystemMessage(Component.literal("本次只统计窗口里前十笔可核实的相关报价。"));
            var visible=offers.stream().limit(10).toList();
            var q=goal.pond()?supply.pond().quote(shop,visible):quote(supply.list,supply.bag,shop,visible);
            visits.start(p,menu,v,shop,goal);
            display(p,shop,goal,q);
        }catch(RuntimeException|LinkageError invalid){
            if(visits.current(p,p.server.getTickCount())!=null)
                p.sendSystemMessage(Component.literal("本次报价无法核实，以交易窗口为准。"));
        }
    }
    private static void display(ServerPlayer p,Shop shop,Goal goal,Quote q){
        var line=Component.literal(shop.title+" · "+goal.label()).withStyle(ChatFormatting.GOLD);
        if(q.rows().isEmpty())line.append("\n本店暂无可核实的补给相关项目。");
        var rows=new ArrayList<>(q.rows());
        rows.sort(Comparator.comparing(l->l.suggested()==0));
        for(var l:rows){
            var o=l.offer();
            var row=Component.literal("\n第 "+o.slot()+" 项 ").append(amount(o.first(),o.price()));
            if(o.price()!=o.base())row.append("（原 "+o.base()+"）");
            if(o.units()>0)row.append(" + ").append(amount(o.second(),o.units()));
            row.append(" → ").append(amount(o.result(),o.count()));
            if(o.left()==0)row.append(" · 售罄");
            else{
                row.append(" · 余 "+o.left()+"/"+o.max());
                if(goal.pond() && !q.start().shortfall().containsKey(o.result()))row.append(" · 已带此种");
                else if(goal.pond() && l.suggested()==0 && l.possible()>0)row.append(" · 前项已分配，未计入");
                else if(l.suggested()>0)row.append(" · "+(o.earns()?"可交 ":"补缺 ")+l.suggested()+" 次");
                else if(l.possible()==0)row.append(" · 预留后缺 ").append(names(o.missing(q.start().free())));
                else row.append(" · 单看可做 "+l.possible()+" 次");
            }
            if(o.cooks())row.append(" · 代煮与交鱼二选一，未计入合计");
            if(!goal.pond() && CoastPlan.LIVE.contains(o.result()))row.append(" · 活鱼，仅供放养参考");
            if(o.result().equals(CoastPlan.KELP))row.append(" · 可留种，未计入采购");
            if(o.result().equals(GLOW) && l.suggested()>0)row.append(" · 需另行粉碎");
            if(o.first().equals(BrewPlan.BOTTLE))row.append(" · 先留酿药和采蜜用瓶");
            if(o.second().equals(CarePlan.HONEY))row.append(" · 连瓶交付");
            line.append(row.withStyle(l.suggested()>0?ChatFormatting.GREEN:ChatFormatting.GRAY));
        }
        line.append("\n本店按顺序合计可收 "+q.income()+"、补缺需付 "+q.spent()+" 颗绿宝石。卖款不会提前抵扣。");
        if(!q.released().isEmpty())line.append("\n买成品可省下自有材料 ").append(names(q.released()));
        if((q.spent()>0 || goal.pond() || goal.orchard()) && !q.after().shortfall().isEmpty())line.append("\n按建议采购后还缺 ").append(names(q.after().shortfall()));
        line.append(shop==Shop.ROAD?"\n流浪商人不补货。":"\n村民补货可能调价，重开再查。");
        p.sendSystemMessage(line.append("自动填充仍会取用预留品，成交前核对两格。"));
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void trade(TradeWithVillagerEvent e){
        if(loaded.marketMinutes()==0 || !(e.getEntity() instanceof ServerPlayer p)
            || !(p.containerMenu instanceof MerchantMenu m))return;
        var v=e.getAbstractVillager();
        if(v==null || role(v)==null || !bound(p,v,m))return;
        try{
            var raw=e.getMerchantOffer();
            int slot=m.getOffers().indexOf(raw)+1;
            if(slot<=0 || m.getOffers().get(slot-1)!=raw)return;
            var o=readOffer(raw,slot);
            if(visible(o,role(v)))visits.trade(p,m,v,role(v),o,StockQuote.after(o.base(),raw.getBaseCostA().getMaxStackSize(),
                raw.getUses(),raw.getMaxUses(),raw.getDemand(),raw.getSpecialPriceDiff(),raw.getPriceMultiplier()));
        }catch(RuntimeException|LinkageError ignored){ /* Keep the real transaction. */ }
    }
    @SubscribeEvent
    public static void close(PlayerContainerEvent.Close e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !(e.getContainer() instanceof MerchantMenu m))return;
        var visit=visits.close(p,m);
        if(visit==null || !live(p))return;
        var r=visit.receipt();
        if(r.trades==0)return;
        var line=Component.literal(visit.shop().title+" · 已记录 "+r.trades+" 笔补给交易，绿宝石收 "+r.earned+"、付 "+r.paid);
        if(!r.inputs.isEmpty())line.append("\n交出 ").append(names(r.inputs));
        if(!r.outputs.isEmpty())line.append("\n换得 ").append(names(r.outputs));
        line.append("\n最后成交时第 "+r.lastSlot+" 项余 "+r.remaining+"/"+r.max+"。");
        if(r.projection!=null && r.projection.nextCost()!=r.last.price())
            line.append("若此时补货且折扣不变，首格约需 ").append(amount(r.last.first(),r.projection.nextCost())).append("。");
        p.sendSystemMessage(line.append(action("重查备料",visit.goal().key())));
    }
}
