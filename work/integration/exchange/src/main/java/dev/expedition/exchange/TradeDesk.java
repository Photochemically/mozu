package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.Exchange.*;

/** Read-only. No remote transactions, inventory writes, stock reservation or player cache. */
final class TradeDesk {
    private TradeDesk() {}

    record Row(String job,int level,Bundle first,Bundle second,Bundle result,int limit,Tempering.Mark mark) {
        Row(String job,int level,Bundle first,Bundle second,Bundle result,int limit){
            this(job,level,first,second,result,limit,null);
        }
        boolean buying(){ return CURRENCY.equals(result.item()); }
        boolean relates(String id){
            return !CURRENCY.equals(id) && (first.item().equals(id)||second.item().equals(id)||result.item().equals(id));
        }
        Plan plan(ToIntFunction<Bundle> count) {
            return calculate(this,count.applyAsInt(first),count.applyAsInt(second),limit);
        }
    }
    record Plan(Row row,int left,int right,int batches) {
        int deficit(){return left+right;}
        int emeralds(){return batches*(row.buying()?row.result.count():-row.first.count());}
    }
    static Plan calculate(Row row,int haveA,int haveB,int stock) {
        int a=row.first.count(),b=row.second.count();
        if(a<=0 || b<=0 || haveA<0 || haveB<0 || row.first.item().equals(row.second.item()))
            throw new IllegalArgumentException("Invalid bill");
        return new Plan(row,Math.max(0,a-haveA),Math.max(0,b-haveB),
                Math.max(0,Math.min(stock,Math.min(haveA/a,haveB/b))));
    }
    static List<Row> rows(Catalog catalog,String job) {
        var rows=new ArrayList<Row>();
        boolean common=false;
        for(var d:catalog.demand()) {
            if(job!=null && !job.equals(d.job())) continue;
            boolean shared=job==null && d.level()==1;
            if(shared && common) continue;
            common|=shared;
            rows.add(new Row(shared?"all":d.job(),d.level(),d.support(),d.goods(),new Bundle(CURRENCY,d.emeralds()),d.uses()));
        }
        for(var o:catalog.orders()) if(job==null || job.equals(o.job()))
            rows.add(new Row(o.job(),o.level(),new Bundle(CURRENCY,o.emeralds()),o.input(),o.result(),o.uses(),o.mark()));
        return List.copyOf(rows);
    }
    static List<Plan> select(List<Row> rows,String focus,ToIntFunction<Bundle> count) {
        return rows.stream().filter(r->focus==null || r.relates(focus)).map(row->row.plan(count))
            .sorted(Comparator.comparingInt(Plan::deficit).thenComparingInt(p->p.row.level)
                .thenComparing(p->!p.row.buying()).thenComparing(p->p.row.job)).toList();
    }

    static int count(ServerPlayer player,ItemStack wanted) {
        if(wanted.isEmpty()) return 0;
        int total=0;
        // Same identity test and 36 slots as MerchantMenu.moveFromInventoryToPaymentSlot.
        for(var stack:player.getInventory().items)
            if(!stack.isEmpty() && ItemStack.isSameItemSameTags(wanted,stack)) total+=stack.getCount();
        return total;
    }
    private static MutableComponent line(Plan p,boolean includeJob) {
        Row row=p.row;
        var line=Component.empty();
        if(includeJob) line.append(profession(row.job)).append(" ");
        line.append(row.level+"级 ").append(offerLabel(row.first)).append(" + ")
            .append(offerLabel(row.second)).append(" → ").append(offerLabel(row.result));
        if(row.mark()!=null)line.append(" · ").append(ArmorBench.label(row.mark()));
        if(p.batches>0){
            var totals=Component.literal("按当前备料和满库存估算 · "+p.batches+" 单")
                .append("\n需 ").append(total(row.first,p.batches)).append(" + ").append(total(row.second,p.batches))
                .append("\n得 ").append(total(row.result,p.batches));
            line.append(Component.literal("  够 "+p.batches+" 单"+(p.batches>1?"，绿宝石 "+(p.emeralds()>0?"+":"")+p.emeralds():""))
                .withStyle(s->s.withColor(ChatFormatting.GREEN).withHoverEvent(
                    new net.minecraft.network.chat.HoverEvent(net.minecraft.network.chat.HoverEvent.Action.SHOW_TEXT,totals))));
        }
        else {
            var missing=Component.literal("  缺 ");
            if(p.left>0) missing.append(offerLabel(row.first.withCount(p.left)));
            if(p.right>0) {
                if(p.left>0)missing.append("、");
                missing.append(offerLabel(row.second.withCount(p.right)));
            }
            line.append(missing.withStyle(ChatFormatting.YELLOW));
        }
        return line;
    }

    static Component total(Bundle bundle,int times){
        return Component.empty().append(stack(bundle).getItem().getDescription()).append(bundle.grade().suffix()+" ×"+times*bundle.count());
    }
    static int show(ServerPlayer player,String tab) {
        var catalog=catalog();
        if(catalog.professions().isEmpty())return fail(player,"当前未启用职业房交易。");
        var links=Component.literal("职业房 ").append(action("背包","orders bag")).append(action("主手","orders hand"));
        if(catalog.orders().stream().anyMatch(o->o.mark()!=null) || catalog.demand().stream().anyMatch(d->d.goods().grade()!=Weaves.Quality.NONE))links.append(action("大师","orders master"));
        if(FarmOrders.enabled(catalog))links.append(action("农产","orders farm"));
        for(String job:catalog.professions())links.append(action(profession(job).getString(),"orders "+job));
        player.sendSystemMessage(links);
        boolean bag=tab==null || tab.equals("bag"),hand="hand".equals(tab);
        boolean master="master".equals(tab);
        boolean farm="farm".equals(tab) && FarmOrders.enabled(catalog);
        if(!bag && !hand && !master && !farm && !catalog.professions().contains(tab))return fail(player,"没有找到这个职业的交易。");
        var held=player.getMainHandItem();
        if(hand && (held.isEmpty()||CareerOrders.id(held).equals(CURRENCY)))
            return fail(player,"主手拿一种材料或成品再查。绿宝石请用背包查询。");
        var rows=rows(catalog,bag||hand||master||farm?null:tab).stream()
            .filter(r->!farm || FarmOrders.farm(r))
            .filter(r->!master || r.mark()!=null || r.second.grade()!=Weaves.Quality.NONE)
            .filter(r->!stack(r.first).isEmpty() && !stack(r.second).isEmpty() && !ArmorBench.product(r.result,r.mark).isEmpty()).toList();
        if(hand){
            player.sendSystemMessage(action("也查粉碎和电弧回收","yield"));
            String focus=CareerOrders.id(held);
            var relevant=new ArrayList<Row>();
            boolean suggested=false;
            for(var row:rows){
                if(row.relates(focus))relevant.add(row);
                else if(MasterBooks.BOOK.equals(row.result.item()) && ArmorBench.bookCandidate(held,row.mark)){
                    relevant.add(row);
                    suggested=true;
                }
            }
            rows=relevant;
            if(suggested)player.sendSystemMessage(Component.literal("已列出主手可考虑的专长书。适配和费用以铁砧为准。"));
        }
        if(farm){
            if(rows.size()!=FarmOrders.SERVICES.size()+FarmOrders.BASKETS.size())return fail(player,"农产报价缺少物品，暂不分配。");
            var pantry=PastureDesk.pantry(player);
            var plan=FarmOrders.plan(rows,b->pantry.applyAsInt(b.item()));
            player.sendSystemMessage(Component.literal("二级农产 · 先留 8 份小麦种子、2 块面包、4 个烤马铃薯和 4 份甜浆果。").withStyle(ChatFormatting.GOLD));
            player.sendSystemMessage(Component.literal("假定各见一位满库存师傅，按原价轮流分配。缺口含留存，不动背包。"));
            var kitchen=KitchenPrep.allocate(plan,pantry,r->r.active(player.level()));
            for(var p:plan)player.sendSystemMessage(line(p,true).append(KitchenPrep.detail(kitchen.get(p.row()))));
            if(!kitchen.isEmpty())player.sendSystemMessage(Component.literal("悬停看做法。备餐另留 4 个生薯、1 颗可可豆和 1 株海带，不计入现货。"));
            if(player.isHolding(Items.SHEARS))
                player.sendSystemMessage(RoomPlan.report(player,pantry,RoomPlan.pledged(plan,kitchen.keySet())));
            int earned=plan.stream().mapToInt(p->Math.max(0,p.emeralds())).sum();
            int spent=plan.stream().mapToInt(p->Math.max(0,-p.emeralds())).sum();
            player.sendSystemMessage(Component.literal("预计收 "+earned+"、用 "+spent+" 颗绿宝石。卖完可再查，实际以窗口为准。"));
            return 1;
        }
        var plans=select(rows,null,b->count(player,stack(b)));
        if(plans.isEmpty())return fail(player,master?"当前没有可用的大师委托。":"这件物品没有职业房报价。可在 JEI 查看用途。");
        var header=master?Component.literal("大师 · 材料按指定品质分收，附魔书另上铁砧"):bag?Component.literal("按背包备料"):hand?Component.literal("主手相关"):profession(tab);
        player.sendSystemMessage(header.append(" · 各单独算，按原价与满库存估算。实际看窗口。").withStyle(ChatFormatting.GOLD));
        if(bag) {
            int ready=(int)plans.stream().filter(p->p.batches>0).count();
            player.sendSystemMessage(Component.literal(ready==0?"先看三笔缺料数量较少的交易。":
                "备齐 "+ready+" 种"+(ready>5?"，先列五种，点职业看全部。":"。")));
            plans=plans.subList(0,Math.min(plans.size(),ready==0?3:Math.min(5,ready)));
        }
        var reserve=plans.stream().anyMatch(plan->plan.row.relates(MidGoods.FABRIC_ID) || plan.row.relates(MidGoods.THREAD))
                ?MidReserve.read(player):MidReserve.NONE;
        for(var p:plans){
            var text=line(p,bag||hand||master);
            text.append(reserve.note(player,p));
            if(!p.row.buying() && p.row.mark()==null)text.append(OrderBench.preview(player,p.row.result()));
            text.append(FactoryDesk.link(p.row));
            player.sendSystemMessage(text);
        }
        if(plans.stream().anyMatch(item->item.row.result.item().equals(PrecisionRecipes.ARM)
                || item.row.result.item().equals(WheelOrder.SMALL)))
            player.sendSystemMessage(action("齿轮自产与代工","precision").append(action("动力臂备料","precision arm")));
        return 1;
    }

    static boolean managed(Catalog catalog,MerchantOffer offer,String profession,int level) {
        String a=CareerOrders.id(offer.getBaseCostA()),b=CareerOrders.id(offer.getCostB()),out=CareerOrders.id(offer.getResult());
        return catalog.orders().stream().anyMatch(o->o.mark()==null && o.matches(profession,level) && o.present(a,b,out))
            || ArmorBench.masterMark(catalog,offer,profession,level)!=null
            || catalog.demand().stream().anyMatch(d->d.matches(profession,level) && GradedMarket.present(d,offer));
    }
    static int availableTrades(int needA,int needB,int haveA,int haveB,int max,int used) {
        if(needA<=0 || needB<=0 || haveA<0 || haveB<0 || max<=0 || used<0 || used>=max)return 0;
        return Math.min(max-used,Math.min(haveA/needA,haveB/needB));
    }
    static int singleTrades(int need,int have,int max,int used) {
        if(need<=0 || have<0 || max<=0 || used<0 || used>=max)return 0;
        return Math.min(max-used,have/need);
    }
    static void opened(ServerPlayer player,Villager villager,Catalog catalog,String profession,boolean limited) {
        if(catalog!=Exchange.catalog() || player.isRemoved() || villager.getTradingPlayer()!=player
                || player.level()!=villager.level() || !villager.isAlive()
                || !(player.containerMenu instanceof MerchantMenu menu) || menu.getOffers()!=villager.getOffers()) return;
        int ready=0,sold=0,rows=0;
        boolean reserveConflict=false;
        var reserve=MidReserve.outfitter(profession)?MidReserve.read(player):MidReserve.NONE;
        long best=0;
        String wheels="";
        int level=villager.getVillagerData().getLevel();
        WorkshopQuote.opened(player,menu,profession,level);
        for(var offer:menu.getOffers()){
            boolean single=offer.getCostB().isEmpty();
            if(single ? !WorkshopPrices.describe(offer,profession,level).tracked()
                      : !managed(catalog,offer,profession,level))continue;
            rows++;
            if(WorkshopPrices.wheelOffer(offer,profession,level)){
                int remaining=offer.isOutOfStock()?0:offer.getMaxUses()-offer.getUses();
                if(remaining>0)wheels=" · 齿轮每单 "+offer.getCostA().getCount()+" 绿宝石＋"
                    +offer.getCostB().getCount()+" 合金，余 "+remaining+" 单";
            }
            if(offer.isOutOfStock()){sold++; continue;}
            var a=offer.getCostA();
            var b=offer.getCostB();
            if(a.isEmpty() || (!single && a.is(b.getItem())))continue;
            int batches=single ? singleTrades(a.getCount(),count(player,a),offer.getMaxUses(),offer.getUses())
                : availableTrades(a.getCount(),b.getCount(),count(player,a),count(player,b),
                    offer.getMaxUses(),offer.getUses());
            if(batches>0) {
                ready++;
                if(!reserve.equals(MidReserve.NONE)){
                    for(var cost:List.of(a,b)){
                        String key=CareerOrders.id(cost);
                        if((MidGoods.FABRIC_ID.equals(key) || MidGoods.THREAD.equals(key)) &&
                                reserve.left(key,count(player,cost),cost.getCount(),batches)<batches)reserveConflict=true;
                    }
                }
                // Alternatives can consume the same inventory. Report just the best single buyback.
                var out=offer.getResult();
                if(CURRENCY.equals(CareerOrders.id(out)))best=Math.max(best,(long)batches*out.getCount());
            }
        }
        if(rows>0)player.displayClientMessage(Component.literal("工坊 · 按当前价备齐 "+ready+" 种"
            +(best>0?" · 单种交货最多换 "+best+" 颗绿宝石":"")
            +(sold==0?"":" · "+sold+" 种待补货"+station(villager))
            +(reserveConflict?" · 注意留织物或纤维":"")+wheels+(limited?" · 部分折扣已到下限":"")),true);
    }

    private static String station(Villager villager) {
        var site=villager.getBrain().getMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.JOB_SITE);
        if(site.isEmpty())return "，未认领工作站";
        return site.get().dimension().equals(villager.level().dimension())?"，需回站工作":"，工作站不在本维度";
    }
}
