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
    static void reset(){pending.clear();visits.reset();}
    @SubscribeEvent public static void leave(PlayerEvent.PlayerLoggedOutEvent e){
        if(e.getEntity() instanceof ServerPlayer p)visits.leave(p);
    }
    @SubscribeEvent public static void clonePlayer(PlayerEvent.Clone e){
        if(e.getOriginal() instanceof ServerPlayer previous)visits.leave(previous);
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
        for(var med:Medicine.values())line.append(action(med.title,"market "+med.key()));
        p.sendSystemMessage(line);
        p.sendSystemMessage(Component.literal("农民收庄稼，大师可能出售金胡萝卜和闪烁的西瓜片。牧师收空瓶和下界疣，也卖红石和萤石。流浪商人偶有药草。"));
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
            var quote=supply.list.reserve(supply.bag);
            visits.select(p,goal,p.server.getTickCount(),loaded.marketMinutes());
            var title=Component.literal("问价 · "+goal.label()).withStyle(ChatFormatting.GOLD);
            title.append(action("换单","market")).append(action("收起","market off"));
            p.sendSystemMessage(title);
            details(p,supply,quote);
            p.sendSystemMessage(Component.literal("接下来 "+loaded.marketMinutes()+" 分钟内打开农民、牧师或流浪商人的菜单查看实价。每次单独重算，按游戏时间计，离线或重新加载数据后清除。"));
            return 1;
        }catch(RuntimeException|LinkageError unavailable){
            return fail(p,"无法核实所选路线，已收起旧单。请先查备药配方。");
        }
    }
    private record Supply(ListForTrip list,Map<String,Integer> bag){}
    private static boolean plain(ItemStack s){
        return !s.isEmpty() && !s.hasTag() && s.getCount()<=s.getMaxStackSize() && s.getMaxStackSize()<=64
            && !s.save(new net.minecraft.nbt.CompoundTag()).contains("ForgeCaps") && ItemStack.isSameItemSameTags(s,sample(id(s)));
    }
    private static Supply prepare(ServerPlayer p,Goal goal){
        var med=goal.medicine();
        var bill=ListForTrip.starter();
        if(med!=null){
            if(goal.longer() && !BrewDesk.trips())throw new IllegalArgumentException("Disabled route");
            var stock=BrewDesk.inventory(p,DepartureBag.supplies(p),med);
            int target=med.ration!=null && BrewDesk.trips()?loaded.departure().target(med.ration.mode,goal.longer()).meals():loaded.brewBatch();
            if(!BrewRoutes.matches(BrewRoutes.drink(med.id),med,med.id)
                || goal.plus() && !BrewRoutes.matches(BrewRoutes.drink(med.upgraded()),med,med.upgraded()))
                throw new IllegalArgumentException("Changed brew");
            bill=BrewPlan.plan(med,stock,target,goal.plus(),goal.plant());
        }
        var bag=new HashMap<String,Integer>();
        // Trade auto-fill looks only at the 36 main slots. Do not sell supplies held in the off hand.
        for(var s:p.getInventory().items)if(!s.isEmpty() && id(s).startsWith("minecraft:") && plain(s))
            bag.merge(id(s),s.getCount(),Integer::sum);
        var rule=loaded.care();
        var routes=MarketRoutes.live(p,bill,goal.plant());
        return new Supply(new ListForTrip(bill,routes,rule.bottles(goal.longer()),rule.milk()),bag);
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
    private static void details(ServerPlayer p,Supply s,Basket b){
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
    private static boolean protect(MerchantOffer o,int level){
        if(o.getClass()!=MerchantOffer.class || o.getSpecialPriceDiff()>=0 || !o.getCostB().isEmpty())return false;
        var a=o.getBaseCostA();var out=o.getResult();
        if(!plain(a) || !plain(out))return false;
        int diff=adjust(Shop.TEMPLE,level,id(a),a.getCount(),true,id(out),out.getCount(),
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
            if(shop==Shop.TEMPLE){
                int level=((Villager)v).getVillagerData().getLevel();
                boolean limited=false;
                for(var o:menu.getOffers())limited|=protect(o,level);
                if(limited)p.displayClientMessage(Component.literal("空瓶收购折扣已到下限，每颗绿宝石至少五瓶。"),true);
            }
            var goal=visits.current(p,p.server.getTickCount());
            if(goal==null || menu.getOffers().size()>100)return;
            var supply=prepare(p,goal);
            var offers=new ArrayList<Offer>();
            int slot=0;
            for(var raw:menu.getOffers()){
                var o=readOffer(raw,++slot);
                if(o!=null && o.known(shop))offers.add(o);
            }
            if(offers.size()>10)p.sendSystemMessage(Component.literal("本次只统计窗口里前十笔可核实的相关报价。"));
            var q=quote(supply.list,supply.bag,shop,offers.stream().limit(10).toList());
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
                if(l.suggested()>0)row.append(" · "+(o.earns()?"可交 ":"补缺 ")+l.suggested()+" 次");
                else if(l.possible()==0)row.append(" · 预留后缺 ").append(names(o.missing(q.start().free())));
                else row.append(" · 单看可做 "+l.possible()+" 次");
            }
            if(o.result().equals(GLOW) && l.suggested()>0)row.append(" · 需另行粉碎");
            if(o.first().equals(BrewPlan.BOTTLE))row.append(" · 先留酿药和采蜜用瓶");
            if(o.second().equals(CarePlan.HONEY))row.append(" · 连瓶交付");
            line.append(row.withStyle(l.suggested()>0?ChatFormatting.GREEN:ChatFormatting.GRAY));
        }
        line.append("\n本店按顺序合计可收 "+q.income()+"、补缺需付 "+q.spent()+" 颗绿宝石。卖款不会提前抵扣。");
        if(!q.released().isEmpty())line.append("\n买成品可省下自有材料 ").append(names(q.released()));
        if(q.spent()>0 && !q.after().shortfall().isEmpty())line.append("\n按建议采购后还缺 ").append(names(q.after().shortfall()));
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
            if(o!=null)visits.trade(p,m,v,role(v),o,StockQuote.after(o.base(),raw.getBaseCostA().getMaxStackSize(),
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
