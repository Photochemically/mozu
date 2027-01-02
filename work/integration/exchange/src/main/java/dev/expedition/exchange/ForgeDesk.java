package dev.expedition.exchange;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.ForgeGuide.*;
import static dev.expedition.exchange.ForgePlan.*;
import static dev.expedition.exchange.Exchange.action;
import static net.minecraft.commands.Commands.literal;

/** Inventory reads are on demand. This calculator neither equips gear nor changes the anvil. */
final class ForgeDesk {
    private ForgeDesk(){}
    static LiteralArgumentBuilder<CommandSourceStack> commands(){
        var root=literal("forge").executes(c->show(c.getSource().getPlayerOrException(),"all","",""));
        root.then(literal("cancel").executes(c->WorkshopQuote.cancel(c.getSource().getPlayerOrException())));
        var scopes=new ArrayList<>(List.of("all","fill","care"));
        for(var part:PARTS)scopes.add(part.slot());
        for(String scope:scopes){
            var group=target(scope,scope,"");
            for(String extra:List.of("eye","sight","both"))
                group.then(target(extra,scope,extra));
            root.then(group);
        }
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> target(String word,String scope,String extra){
        var root=literal(word).executes(c->show(c.getSource().getPlayerOrException(),scope,extra,""));
        root.then(literal("ask").executes(c->WorkshopQuote.request(c.getSource().getPlayerOrException(),scope,extra)));
        var goal=SupplyJob.forge(scope,extra);
        root.then(SourceDesk.commands(goal));
        var study=literal("study").executes(c->show(c.getSource().getPlayerOrException(),scope,extra,"study"))
                .then(SourceDesk.commands(goal.study()));
        for(var track:MasterGoods.Track.values()){
            String id=track.command();
            study.then(literal(id).executes(c->show(c.getSource().getPlayerOrException(),scope,extra,"study "+id))
                    .then(SourceDesk.commands(goal.study(id))));
        }
        root.then(study);
        for(String view:List.of("supply","repairs","craft","stock","assembly","arm","routes"))
            root.then(literal(view).executes(c->show(c.getSource().getPlayerOrException(),scope,extra,view)));
        return root;
    }
    private static Component name(String id){return sample(id).getHoverName();}
    private record Bag(Map<String,Integer> stock,Map<String,ItemStack> types,Set<String> owned,List<ItemStack> other){}
    private static Bag read(ServerPlayer p,StudyCare priority){
        var held=new HashMap<>(priority.urgent());
        var types=new TreeMap<String,ItemStack>();
        types.put(INGOT,sample(INGOT));
        for(var part:PARTS){
            types.put(part.supply(),sample(part.supply()));
            types.put(part.spare(),sample(part.spare()));
        }
        var stock=new HashMap<String,Integer>();
        var other=new ArrayList<ItemStack>();
        var owned=new HashSet<String>();
        if(Exchange.loaded.roster() && !p.getOffhandItem().isEmpty())owned.add(CareerOrders.id(p.getOffhandItem()));
        for(var stack:p.getArmorSlots())if(!stack.isEmpty())owned.add(CareerOrders.id(stack));
        for(var original:p.getInventory().items){
            if(original.isEmpty())continue;
            String id=CareerOrders.id(original);
            owned.add(id);
            var stack=StudyCare.residual(original,id,held);
            if(stack.isEmpty())continue;
            if(types.containsKey(id)){
                if(stack.getCount()<=stack.getMaxStackSize() && ItemStack.isSameItemSameTags(stack,types.get(id)))
                    stock.merge(id,stack.getCount(),Integer::sum);
            }else if(!id.equals("apotheosis:sightshelf") || ItemStack.isSameItemSameTags(stack,sample(id)))other.add(stack);
        }
        return new Bag(Map.copyOf(stock),types,owned,other);
    }

    private record Worn(String place,Repair repair){}
    private record Care(List<Worn> items,List<String> rejected,boolean minimum){}
    private static Care care(ServerPlayer p,Set<Part> active){
        var rules=Exchange.loaded.service().targets();
        boolean minimum=PARTS.stream().anyMatch(part->rules.containsKey(part.item()) &&
            rules.get(part.item()).material().equals(MECHANISM));
        var out=new ArrayList<Worn>();
        var rejected=new ArrayList<String>();
        for(var slot:RepairWatch.SLOTS){
            if(slot==net.minecraft.world.entity.EquipmentSlot.OFFHAND && !Exchange.loaded.roster())continue;
            var stack=p.getItemBySlot(slot);
            if(stack.isEmpty())continue;
            var id=CareerOrders.id(stack);
            var service=rules.get(id);
            if(service==null || !(MECHANISM.equals(service.material()) || TYRIAN.equals(service.material())))continue;
            if(!RepairWatch.safe(stack)){rejected.add(id);continue;}
            var item=stack.copy();
            if(!item.isDamaged())continue;
            var part=partFor(id);
            var rule=ServiceAnvil.match(p,item);
            var material=sample(service.material());
            var fee=ServiceAnvil.care(item,0);
            boolean supported=rule!=null && fee!=null && !material.isEmpty()
                && !item.getItem().isValidRepairItem(item,material);
            boolean large=part!=null && active.contains(part)
                && !item.getItem().isValidRepairItem(item,sample(part.spare()));
            var estimate=supported?ForgePlan.repair(id,rule,item.getMaxDamage(),item.getDamageValue(),fee.prior(),large):null;
            if(estimate==null)rejected.add(id);
            else out.add(new Worn(RepairWatch.place(slot),estimate));
        }
        return new Care(List.copyOf(out),List.copyOf(rejected),minimum);
    }

    static int arm(ServerPlayer p){return show(p,"care","","arm");}

    static int live(ServerPlayer p,WorkshopQuote.Target target,WorkshopQuote.Offer offer){
        return show(p,target.scope(),target.extra(),"routes",offer);
    }
    private static int show(ServerPlayer p,String scope,String extra,String view){
        return show(p,scope,extra,view,null);
    }
    private record Quote(Bag bag,Set<Part> active,List<Part> expected,List<Part> jobs,ForgeProjects.Options options,
                         List<Route> routes,Care care,List<Repair> repairs,Plan safe,boolean partial,StudyCare priority){}
    private static Quote quote(ServerPlayer p,String scope,String extra,boolean arm){
        var active=new LinkedHashSet<Part>();
        for(var part:PARTS)if(matches(p,part))active.add(part);
        var care=care(p,active);
        var covered=new HashSet<String>();
        for(var worn:care.items())covered.add(worn.place());
        var priority=StudyCare.read(p,covered);
        var bag=read(p,priority);
        var expected=select(scope,bag.owned());
        var jobs=expected.stream().filter(active::contains).toList();
        if((active.isEmpty() && !arm) || (!expected.isEmpty() && jobs.isEmpty()))return null;
        boolean withEye=extra.equals("eye") || extra.equals("both");
        boolean withSight=extra.equals("sight") || extra.equals("both");
        var options=ForgeProjects.options(p,withEye,withSight,bag.other(),bag.types());
        if(options==null)return null;
        var sides=options.routes();
        var routes=sides.stream().map(ForgeProjects.Side::route).toList();
        if(arm)routes=routes.stream().map(Route::arm).toList();
        var repairs=care.items().stream().map(Worn::repair).toList();
        var safe=plan(jobs,bag.stock(),routes,repairs,care.minimum(),true);
        boolean partial=jobs.size()!=expected.size() || !care.rejected().isEmpty();
        return new Quote(bag,active,expected,jobs,options,routes,care,repairs,safe,partial,priority);
    }
    private static Map<String,Integer> committed(Bag bag,ForgeProjects.Side side,ForgeSupply.Allocation allocation){
        var spent=new HashMap<>(allocation.used());
        for(int i=0;i<bag.other().size();i++){
            int n=side.bill().used().get(i);
            if(n>0)spent.merge(CareerOrders.id(bag.other().get(i)),n,Integer::sum);
        }
        return spent;
    }
    static SourceBill source(ServerPlayer p,SupplyJob goal,WorkOrder order){
        var q=quote(p,goal.scope(),goal.extra(),false);
        if(q==null || q.partial())throw new IllegalArgumentException("Partial workshop quote");
        var side=q.options().routes().get(q.safe().route());
        var other=remaining(q.bag(),side);
        var allocation=goal.parts()?ForgeSupply.allocate(q.safe(),q.bag().stock(),step->List.of())
                :allocate(p,q.bag(),other,q.safe());
        var used=committed(q.bag(),side,allocation);
        if(order!=null){
            order.forge(q.safe(),allocation);
            ForgeProjects.next(order,q.safe(),side);
        }
        var gaps=SupplyChoice.shortages(allocation.estimate());
        var ore=SourceProbe.ore(p,q.priority().exclude(used));
        var budget=goal.research()?MasterProbe.read(p,used,order==null?WorkScan.inspect(p):order.floor,q.priority(),StudyRoute.allocate(ore,gaps).remaining()):null;
        var plan=goal.research()?MasterDesk.additional(p,goal.track(),used,SupplyChoice.planned(allocation.estimate()),order,budget):null;
        if(order!=null&&!goal.research())order.priority(q.priority());
        var cost=SourceProbe.price(p,gaps,side.bill().deficits(),plan,used,order,ore);
        if(order!=null && !goal.parts() && cost.missing().containsKey(MasterGoods.SHEET)
                && (plan==null || !plan.needs(MasterGoods.POWDER)) && MasterProbe.sheetReady(p,q.priority().exclude(used)))
            order.sheet(1);
        return cost;
    }
    private static int show(ServerPlayer p,String scope,String extra,String view,WorkshopQuote.Offer offer){
        boolean arm=view.equals("arm");
        var q=quote(p,scope,extra,arm);
        if(q==null)return Exchange.fail(p,"以太或附加目标配方无法核对，请重新查看 /mozu forge。");
        var bag=q.bag();var active=q.active();var expected=q.expected();var jobs=q.jobs();
        var options=q.options();var sides=options.routes();var routes=q.routes();
        var care=q.care();var repairs=q.repairs();
        var raw=plan(jobs,bag.stock(),routes,repairs,false,false);
        var safe=q.safe();
        boolean partial=q.partial();
        String title=switch(scope){
            case "fill" -> "补缺 · 跳过已穿或主背包已有的部位";
            case "all" -> jobs.size()==4?"新制全套":"只核对可用配方";
            case "care" -> "仅算维修和附加目标";
            default -> "单件备料";
        };
        p.sendSystemMessage(Component.literal(title+" · "+jobs.size()+" 件"+(partial?"（部分结果）":""))
            .append(action("全套","forge")).append(action("补缺","forge fill")).append(action("维修","forge care")));
        for(var job:expected)if(!active.contains(job))
            p.sendSystemMessage(Component.literal("配方不可核对，已排除 ").append(name(job.item())));
        for(String id:care.rejected())p.sendSystemMessage(Component.literal("未能核价，未预留 ").append(name(id)));
        String path="forge "+scope+(extra.isEmpty()?"":" "+extra);
        boolean study=view.equals("study")||view.startsWith("study ");
        if(!study)StudyView.care(p,q.priority().urgent(),Map.of(),q.priority().limited());
        if(view.equals("routes") || study){
            if(partial)return Exchange.fail(p,"有未能核价的装备或配方，暂不合算来源。");
            var side=sides.get(safe.route());
            if(!side.name().isEmpty())p.sendSystemMessage(ShelfGuide.details(side.name()+" · 另备",side.bill()));
            var row=safe.use().get(MECHANISM);
            if(row!=null)p.sendSystemMessage(Component.literal("精密构件 "+row.stock()+"/"+row.required()
                    +" · 新制 "+row.forging()+" · 组合 "+row.extra()+" · 维修 "+row.care()+" · 备用 "+row.buffer())
                    .append(action("各料去向",path+" stock")));
            if(safe.stones()>0)p.sendSystemMessage(Component.literal("含多余法石 "+safe.stones()+" 枚，保留每种的首枚。").append(action("维修",path+" repairs")));
            var other=remaining(bag,side);
            var allocation=allocate(p,bag,other,safe);
            if(study){
                String branch=view.equals("study")?"both":view.substring(6);
                var job=SupplyJob.forge(scope,extra).study(branch);
                return MasterDesk.study(p,job,allocation.estimate(),committed(bag,side,allocation),q.priority());
            }
            MasterSupply.compare(p,SupplyJob.forge(scope,extra),safe,allocation,other,offer);
            if(sides.size()>1){
                var alternatives=sides.stream().map(s->plan(jobs,bag.stock(),List.of(s.route()),repairs,care.minimum(),true)).toList();
                int index=SupplyChoice.conserve(alternatives,safe);
                if(index>=0){
                    var alt=alternatives.get(index);
                    p.sendSystemMessage(ShelfGuide.details("少占精密构件 · "+sides.get(index).name()+" · 总缺口 "
                            +safe.missing()+" → "+alt.missing()+"，构件少用 "+SupplyChoice.saved(alt,safe)
                            +"，法石 "+alt.stones()+" 枚。另备",sides.get(index).bill()).append(action("书架对照","shelves sightshelf_t2")));
                }
            }
            if(LimboTrial.prizePending(p))for(var reward:prizes(safe,jobs,bag.stock(),routes,repairs,care.minimum()))
                p.sendSystemMessage(Component.literal("边狱首胜待选 · ").append(name(reward.reward().item()))
                        .append(" ×"+reward.reward().count()+" · 制作与维修缺 "+safe.missing()+" → "+reward.missing()
                                +" 份，用法石 "+reward.stones()+" 枚，未入账").append(action("查看","limbo")));
            p.sendSystemMessage(WorkDesk.link(SupplyJob.forge(scope,extra)).append(action("返回本组合",path))
                    .append(SourceDesk.link(SupplyJob.forge(scope,extra))));
            return 1;
        }
        if(!view.isEmpty()){
            if(arm || view.equals("assembly")){
                if(partial)return Exchange.fail(p,"部分用料无法核价，暂不合算装配。");
                var side=sides.get(safe.route());
                if(!side.name().isEmpty())p.sendSystemMessage(ShelfGuide.details(side.name()+" · 另备",side.bill()));
                if(arm)usage(p,safe);
                var remaining=remaining(bag,side);
                int code=arm?ArmDesk.show(p,safe.mechanisms(),remaining)
                    :PrecisionDesk.display(p,safe.mechanisms(),remaining,true);
                if(!active.isEmpty())p.sendSystemMessage(action("返回本组合",path));
                return code;
            }
            if(view.equals("repairs"))detail(p,care,safe);
            else if(view.equals("stock"))usage(p,safe);
            else if(view.equals("supply"))supply(p,bag,safe,sides.get(safe.route()));
            else{
                p.sendSystemMessage(Component.literal("仅制作 · "+shortage(raw)+" · 可能动用维修储备或最后一枚法石"));
                usage(p,raw);
                var only=sides.get(raw.route());
                if(!extra.isEmpty())p.sendSystemMessage(ShelfGuide.details(only.name()+" · 其余材料",only.bill()));
            }
            p.sendSystemMessage(action("返回本组合",path));
            return 1;
        }
        if(!jobs.isEmpty() || !extra.isEmpty()){
            var result=Component.literal("只算制作 "+shortage(raw)+" · 计入维修并保留首枚法石 "+shortage(safe));
            p.sendSystemMessage(result.withStyle(safe.missing()==0 && !partial?ChatFormatting.GREEN:ChatFormatting.YELLOW));
        }
        for(var job:jobs){
            String chosen=safe.choices().get(job);
            var line=Component.empty().append(action(name(job.item()),"forge "+job.slot()+(extra.isEmpty()?"":" "+extra)))
                .append(" "+job.cost()+" 锭 ＋ ").append(name(chosen));
            if(chosen.equals(job.spare()))line.append("（用多余法石）");
            else if(bag.stock().getOrDefault(job.spare(),0)==1)line.append("（保留唯一法石）");
            if(!chosen.equals(raw.choices().get(job)))line.append(" · 只制作可用 ").append(name(raw.choices().get(job)));
            p.sendSystemMessage(line);
        }
        if(!extra.isEmpty()){
            var side=sides.get(safe.route());
            p.sendSystemMessage(ShelfGuide.details(side.name()+" · 其余材料",side.bill()));
            if(raw.route()!=safe.route())p.sendSystemMessage(Component.literal("只算制作时选 "+sides.get(raw.route()).name()));
        }
        if(scope.equals("care"))usage(p,safe);
        else{
            var shared=Component.literal("还缺");
            for(String id:new TreeSet<>(safe.use().keySet())){
                int n=safe.use().get(id).shortfall();
                if(n>0)shared.append("  ").append(name(id)).append(" ×"+n);
            }
            if(!shared.getSiblings().isEmpty())p.sendSystemMessage(shared.withStyle(ChatFormatting.YELLOW));
        }
        if(scope.equals("care"))detail(p,care,safe);
        else if(!care.items().isEmpty())
            p.sendSystemMessage(Component.literal("已计入装备 "+care.items().size()+" 件修满用量。"
                +(safe.majorMask()!=0?"本方案含法石大修。":"")).append(action("本组维修",path+" repairs")));
        if(!partial && (safe.missing()>0 || safe.stones()>0) && LimboTrial.prizePending(p)){
            var offers=prizes(safe,jobs,bag.stock(),routes,repairs,care.minimum());
            if(!offers.isEmpty()){
                p.sendSystemMessage(Component.literal("首胜待选 · 分别试算，未计入库存。当前需用法石 "+safe.stones()+" 枚。")
                    .append(action("查看奖励","limbo")));
                for(var result:offers)p.sendSystemMessage(Component.empty().append(name(result.reward().item()))
                    .append(" ×"+result.reward().count()+" → 缺 "+result.missing()+" 份，用法石 "+result.stones()+" 枚"));
            }
        }
        var links=Component.literal("一起备料");
        if(options.eye())links.append(action("超维之眼","forge "+scope+" eye"));
        if(options.sight())links.append(action("精湛视界","forge "+scope+" sight"));
        if(options.eye() && options.sight())links.append(action("两者","forge "+scope+" both"));
        if(!extra.isEmpty())links.append(action("去掉目标","forge "+scope));
        if(!links.getSiblings().isEmpty())p.sendSystemMessage(links);
        var more=Component.literal("仅主背包普通材料，不锁料。");
        if(!partial)more.append(WorkDesk.link(SupplyJob.forge(scope,extra)));
        more.append(action("分配明细",path+" stock"));
        if(!jobs.isEmpty() || !extra.isEmpty())more.append(action("只算制作",path+" craft"));
        more.append(action("加工补料",path+" supply"));
        if(!partial)more.append(action("比较来源",path+" routes"));
        if(!partial && safe.mechanisms()>0)more.append(action("装配缺件",path+" assembly"));
        if(!partial && Exchange.catalog().orders().contains(WheelOrder.LOT))more.append(action("加做动力臂",path+" arm"));
        p.sendSystemMessage(more);
        return 1;
    }

    private static void usage(ServerPlayer p,Plan safe){
        for(String id:new TreeSet<>(safe.use().keySet())){
            var use=safe.use().get(id);
            var line=Component.empty().append(name(id)).append(" 有 "+use.stock()+" · ");
            var counts=new StringJoiner(" ＋ ");
            if(use.forging()>0)counts.add("新制 "+use.forging());
            if(use.extra()>0)counts.add("组合 "+use.extra());
            if(use.care()>0)counts.add("维修 "+use.care());
            if(use.buffer()>0)counts.add("备用 1");
            line.append(counts.toString()).append(Component.literal(use.shortfall()>0?" · 缺 "+use.shortfall():" · 余 "+use.spare())
                .withStyle(use.shortfall()>0?ChatFormatting.YELLOW:ChatFormatting.GREEN));
            p.sendSystemMessage(line);
        }
    }
    private static List<ItemStack> remaining(Bag bag,ForgeProjects.Side side){
        var available=new ArrayList<ItemStack>();
        for(int i=0;i<bag.other().size();i++){
            var stack=bag.other().get(i);
            int count=stack.getCount()-side.bill().used().get(i);
            if(count>0)available.add(stack.copyWithCount(count));
        }
        return available;
    }
    private static ForgeSupply.Allocation allocate(ServerPlayer p,Bag bag,List<ItemStack> other,Plan plan){
        var stock=new HashMap<>(bag.stock());
        for(var stack:other)if(WorkshopPrices.plain(stack) && stack.getCount()<=stack.getMaxStackSize())
            stock.merge(CareerOrders.id(stack),stack.getCount(),Integer::sum);
        return ForgeSupply.allocate(plan,stock,step->ForgeMachines.options(p.level(),step));
    }
    private static void supply(ServerPlayer p,Bag bag,Plan plan,ForgeProjects.Side side){
        var prep=allocate(p,bag,remaining(bag,side),plan).estimate();
        p.sendSystemMessage(Component.literal("按预留方案补加工 · 每步所列机器任选一种，不重复计产。"));
        if(!side.name().isEmpty())p.sendSystemMessage(ShelfGuide.details(side.name()+" · 另备",side.bill()));
        for(var batch:prep.batches()){
            var line=Component.empty().append(name(batch.step().product())).append(" ×"+batch.runs()*batch.step().yield()
                +"（"+batch.runs()+" 批，余 "+batch.surplus()+"）");
            var cost=new StringJoiner(" 或 ");
            for(var machine:batch.machines())cost.add(machine.describe(batch.runs()));
            p.sendSystemMessage(line.append(" · "+cost));
        }
        var shortfall=Component.literal("还需补齐");
        for(var row:prep.raw().entrySet()){
            var item=row.getValue();
            if(item.missing()>0)shortfall.append("  ").append(name(row.getKey())).append(" ×"+item.missing());
        }
        p.sendSystemMessage(shortfall.getSiblings().isEmpty()?Component.literal(prep.batches().isEmpty()?
            "共享材料已够，无需再加工。":"共享工件与加工原料已够，仍需完成所列工序。"):shortfall);
        for(var batch:prep.batches()){
            var feeds=Component.empty().append(name(batch.step().product())).append(" 用");
            for(var feed:batch.step().feeds())feeds.append("  ").append(name(feed.id())).append(" ×"+feed.count()*batch.runs());
            p.sendSystemMessage(feeds);
        }
        p.sendSystemMessage(Component.literal("按普通原料和串行配方刻估算，未计设备、燃料、电极与停机。"));
    }

    private static String shortage(Plan plan){return plan.missing()==0?"备齐":"缺 "+plan.missing()+" 份";}
    private static void detail(ServerPlayer p,Care care,Plan plan){
        if(care.items().isEmpty())p.sendSystemMessage(Component.literal("当前装备没有可核价的相关损耗。"));
        for(int i=0;i<care.items().size();i++){
            var row=care.items().get(i);
            var r=row.repair();
            var text=Component.literal(row.place()+" · ").append(name(r.target())).append(" · ");
            if(plan.major(i)){
                text.append(name(r.stone())).append(" ×1 先修 "+r.major().restored()+" 点 · ")
                    .append(ServiceAnvil.fee(p,r.major().cost()));
                if(r.rest()!=null)text.append("，再用 ").append(name(r.material())).append(" ×"+r.rest().units());
                text.append("（省 "+r.saved()+" 份工件）");
            }else text.append(name(r.material())).append(" ×"+r.normal().units());
            p.sendSystemMessage(text);
            var bill=plan.major(i)?r.rest():r.normal();
            if(bill!=null)p.sendSystemMessage(ServiceAnvil.visits(p,bill));
        }
        p.sendSystemMessage(Component.literal("按每件最多一次法石大修估算，余下损耗按常规修满。"
            +(care.minimum()?"至少留一个精密构件。":"")));
    }
}
