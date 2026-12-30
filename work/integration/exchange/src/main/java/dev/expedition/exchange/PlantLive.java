package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.*;
import blusunrize.immersiveengineering.api.energy.GeneratorFuel;
import blusunrize.immersiveengineering.api.multiblocks.MultiblockHandler;
import blusunrize.immersiveengineering.common.config.IEServerConfig;
import blusunrize.immersiveengineering.common.wires.IEWireTypes.IEWireType;
import blusunrize.immersiveengineering.api.fluid.IFluidPipe;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.registries.ForgeRegistries;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.ForgeGuide.sample;
import static dev.expedition.exchange.PlantCost.*;

/** Deferred until an IE command is requested. Never load a construction site or inspect a tank. */
final class PlantLive {
    private PlantLive(){}
    static boolean verify(Level level,PlantPlan.Site site){
        var id=ResourceLocation.parse(IE+"multiblocks/"+site.key());
        var mb=MultiblockHandler.getByUniqueName(id);
        if(mb==null || !id.equals(mb.getUniqueName()))return false;
        var size=mb.getSize(level);
        var rows=mb.getStructure(level);
        if(rows.size()>site.x()*site.y()*site.z())return false;
        var seen=new HashSet<BlockPos>();
        var counts=new HashMap<String,Integer>();
        for(var row:rows){
            var pos=row.pos();
            if(pos.getX()<0 || pos.getX()>=site.x() || pos.getY()<0 || pos.getY()>=site.y()
                    || pos.getZ()<0 || pos.getZ()>=site.z() || !seen.add(pos.immutable()))return false;
            var block=row.state().getBlock();
            if(row.state().isAir())continue;
            var key=BuiltInRegistries.BLOCK.getKey(block).toString();
            if(!site.blocks().containsKey(key) || sample(key).isEmpty())return false;
            counts.merge(key,1,Integer::sum);
        }
        return site.matches(size.getX(),size.getY(),size.getZ(),counts);
    }
    private static void require(boolean ok){
        if(!ok)throw new IllegalArgumentException("unsupported production route");
    }
    private static boolean exact(ItemStack stack,String id){
        return !stack.isEmpty() && stack.getCount()==1 && ItemStack.isSameItemSameTags(stack,sample(id));
    }
    private static Step step(MultiblockRecipe r){return new Step(r.getTotalProcessEnergy(),r.getTotalProcessTime());}
    private static Crop feed(MultiblockRecipe r,Class<?> kind,IngredientWithSize input,ItemStack feed,
                             FluidStack out,String type,ItemStack extra){
        require(r.getClass()==kind && input.getCount()==1 && input.test(feed) && !out.isEmpty() && !out.hasTag()
            && ResourceLocation.parse(IE+type).equals(ForgeRegistries.FLUIDS.getKey(out.getFluid())));
        if(feed.is(net.minecraft.world.item.Items.HONEY_BOTTLE))require(exact(extra,V+"glass_bottle"));
        else require(extra.isEmpty());
        return new Crop(out.getAmount(),step(r));
    }
    private static void supply(ServerPlayer p,Map<String,Integer> demand){
        var bag=FactoryDesk.contents(p.getInventory().items,null);
        var missing=new TreeMap<String,Integer>();
        demand.forEach((id,n)->{int gap=n-bag.getOrDefault(id,0);if(gap>0)missing.put(id,gap);});
        var line=Component.literal("整批原料").append(FactoryDesk.items(demand));
        p.sendSystemMessage(missing.isEmpty()?line.append(" · 背包齐备"):line.append(" · 还缺").append(FactoryDesk.items(missing)));
    }
    private record Ingredients(String grain,String fruit,PowerCycle.Line line){}
    private static Ingredients ingredients(ServerPlayer p,String oil,String crop){
        var level=p.level();
        String grain=oil.equals("hemp")?IE+"seed":V+oil+"_seeds";
        String fruit=V+crop;
        var a=sample(grain);
        var b=sample(fruit);
        var cat=sample(IE+"dust_saltpeter");
        require(!a.isEmpty() && !b.isEmpty() && !cat.isEmpty());
        var s=Objects.requireNonNull(SqueezerRecipe.findRecipe(level,a.copy()));
        var f=Objects.requireNonNull(FermenterRecipe.findRecipe(level,b.copy()));
        var first=feed(s,SqueezerRecipe.class,s.input,a,s.fluidOutput,"plantoil",s.itemOutput.get());
        var second=feed(f,FermenterRecipe.class,f.input,b,f.fluidOutput,"ethanol",f.itemOutput.get());
        var oilDose=new FluidStack(s.fluidOutput,8);
        var ethanol=new FluidStack(f.fluidOutput,8);
        var r=Objects.requireNonNull(RefineryRecipe.findRecipe(level,oilDose,ethanol,cat.copy()));
        require(r.getClass()==RefineryRecipe.class && !r.catalyst.isEmpty() && r.catalyst.test(cat)
            && r.input0.getAmount()==8 && r.input1.getAmount()==8 && r.input0.test(oilDose) && r.input1.test(ethanol)
            && r.output.getAmount()==16 && !r.output.hasTag()
            && ResourceLocation.parse(IE+"biodiesel").equals(ForgeRegistries.FLUIDS.getKey(r.output.getFluid())));
        var gen=Objects.requireNonNull(GeneratorFuel.getRecipeFor(level,r.output.getFluid(),null));
        require(gen.getClass()==GeneratorFuel.class && gen.matches(r.output.getFluid()));
        int power=IEServerConfig.MACHINES.dieselGen_output.get();
        return new Ingredients(grain,fruit,new PowerCycle.Line(first,second,step(r),gen.getBurnTime(),power));
    }
    static void diesel(ServerPlayer p,int buckets,String oil,String crop){
        var inputs=ingredients(p,oil,crop);
        String grain=inputs.grain(),fruit=inputs.fruit();
        var line=inputs.line();
        int power=line.power();
        var cost=fuel(buckets,line.oil(),line.alcohol(),line.refining(),line.burnTime(),power);
        supply(p,Map.of(grain,cost.oil().items(),fruit,cost.alcohol().items()));
        p.sendSystemMessage(Component.literal("催化槽另放硝石粉 ×1（不逐批扣）"+
            (crop.equals("honey_bottle")?"，另收玻璃瓶 ×"+cost.alcohol().items():"")));
        p.sendSystemMessage(Component.literal("精炼 "+cost.cycles()+" 批，植物油和乙醇各用 "+8*cost.cycles()
            +" mB，各余 "+cost.oil().extra()+" / "+cost.alcohol().extra()+" mB。产柴油 "+cost.made()+" mB。"));
        p.sendSystemMessage(Component.literal("榨油 "+cost.oil().energy()+" ＋ 发酵 "+cost.alcohol().energy()
            +" ＋ 精炼 "+cost.refining()+" ＝ "+cost.cost()+" FE，启动需外供电。"));
        p.sendSystemMessage(Component.literal("限用 "+buckets+" 桶，每 10 刻扣 "+cost.dose()+" mB，余 "+cost.left()
            +" mB。满载 "+power+" FE/刻 × "+cost.ticks()+" 刻，理论 "+cost.gross()+" FE，净额 "+cost.balance()+" FE。"));
        if(buckets>1){
            var one=fuel(1,line.oil(),line.alcohol(),line.refining(),line.burnTime(),power);
            int seeds=buckets*one.oil().items()-cost.oil().items();
            int fruitSaved=buckets*one.alcohol().items()-cost.alcohol().items();
            p.sendSystemMessage(Component.literal("三罐余料连续回用，比每桶清空少用种子 "+seeds+"、发酵原料 "+fruitSaved+
                "、精炼 "+(buckets*one.cycles()-cost.cycles())+" 批，省 "+(buckets*one.cost()-cost.cost())+" FE。"));
        }
        p.sendSystemMessage(Component.literal("如提走整桶，按实际剩余毫桶数可用 /mozu plants refill 桶数 植物油 乙醇 柴油")
            .append(Exchange.action("续做一桶","plants refill 1 "+cost.oil().extra()+" "+cost.alcohol().extra()+" "+(cost.made()-1000*buckets)+" "+oil+" "+crop)));
        p.sendSystemMessage(Component.literal("满载理论值。若正好抽空，已付的后九刻需续油后兑现。未计输送与弃电。")
            .append(Exchange.action("试算连续供电","plants loop 60 512 16000 "+oil+" "+crop)));
    }
    static void refill(ServerPlayer p,int count,int oil,int alcohol,int diesel,String seed,String sugar){
        var inputs=ingredients(p,seed,sugar);
        var r=PlantCost.refill(inputs.line,count,oil,alcohol,diesel);
        p.sendSystemMessage(Component.literal("提取 "+count+" 桶 · 用现有三罐库存补做 "+r.cycles()+" 批，共 "+r.fee()
            +" FE。余植物油、乙醇、柴油 "+r.oil().extra()+" / "+r.sugar().extra()+" / "+r.extra()+" mB。"));
        Map<String,Integer> demand=new TreeMap<>();
        if(r.oil().items()>0)demand.put(inputs.grain,r.oil().items());
        if(r.sugar().items()>0)demand.put(inputs.fruit,r.sugar().items());
        if(!demand.isEmpty())supply(p,demand);
        else p.sendSystemMessage(Component.literal("无需追加两种原料。"));
        if(r.cycles()>0)p.sendSystemMessage(Component.literal("精炼槽保留硝石粉 ×1，需及时分批出油。"
            +(sugar.equals("honey_bottle")?"另收空瓶 ×"+r.sugar().items()+"。":"")));
        p.sendSystemMessage(Component.literal("按未占用的余液估算，不含在制品。")
            .append(Exchange.action("按本次余量再订一批","plants refill "+count+" "+r.oil().extra()+" "+r.sugar().extra()+" "+r.extra()+" "+seed+" "+sugar)));
    }
    static void loop(ServerPlayer p,int seconds,int load,int seed,String oil,String crop){
        var inputs=ingredients(p,oil,crop);
        var line=inputs.line();
        int ticks=seconds*20;
        var direct=new PowerCycle(line,false,seed,PowerCycle.EMPTY);
        var buffered=new PowerCycle(line,true,seed,PowerCycle.EMPTY);
        var paused=new PowerCycle(line,true,seed,PowerCycle.EMPTY);
        var protectedLine=new PowerCycle(line,true,seed,PowerCycle.EMPTY,true);
        protectedLine.run(ticks,load,false);
        direct.run(ticks,load,false);
        buffered.run(ticks,load,false);
        int breakTime=ticks/5;
        paused.run(2*breakTime,load,false);
        paused.run(breakTime,load,true);
        paused.run(2*breakTime,load,false);
        p.sendSystemMessage(Component.literal("单槽试算 "+seconds+" 秒 · 启动 "+seed+" FE，首份油需 "+line.startCost()
            +" FE。之后优先自用，外接 "+load+" FE/刻，储能上限 "+PowerCycle.ACCUMULATOR+" FE。"));
        p.sendSystemMessage(Component.literal(String.format(Locale.ROOT,
            "稳态制油上限 %.2f mB/刻，满载需 %.2f mB/刻，理想净供上限 %d FE/刻。另备硝石粉，假定自动进出料、无输电损失。",
            line.ceiling(),line.dose()/10.0,line.exportLimit())));
        if(buffered.firstSupply==0){
            p.sendSystemMessage(Component.literal("窗口内未起机。"+(seed<line.startCost()?"增加启动储电。":"延长计量时间。")
                +"已用 "+buffered.work+" FE，余植物油、乙醇、柴油 "+residue(buffered)+"。"));
            return;
        }
        row(p,"直供",direct);
        row(p,"蓄电",buffered);
        row(p,"蓄电中停 "+breakTime+" 刻",paused);
        if(buffered.shortage>0 || buffered.unmet>0){
            row(p,"蓄电保产",protectedLine);
            p.sendSystemMessage(Component.literal("保产组优先留 "+protectedLine.reserve+
                " FE 续油，外载只取超出部分。需自行配置限流，不会改动电网。"));
        }
        p.sendSystemMessage(Component.literal("蓄电组第 "+buffered.firstSupply+" 刻首次发电，工序耗 "+buffered.work+" FE，余电 "+
            buffered.stored+" FE。余植物油、乙醇、柴油 "+residue(buffered)+"，另有已付 "+Math.max(0,buffered.clock-1)+" 刻。"));
        p.sendSystemMessage(Component.literal("同一时段中途全停，少产 "+16*(buffered.batches-paused.batches)+" mB，少供 "+
            (buffered.delivered-paused.delivered)+" FE。余料与进度留存，启机前和停机时不接外载。"));
        supply(p,Map.of(inputs.grain,buffered.feedItems(true),inputs.fruit,buffered.feedItems(false)));
        if(crop.equals("honey_bottle"))p.sendSystemMessage(Component.literal("蓄电组已返玻璃瓶 ×"+buffered.sugarBatches+"，在制品不提前返瓶。"));
        p.sendSystemMessage(Component.literal("按蓄电组备料，含在制品。单槽按配方时长估算，未计排队与加速。")
            .append(Exchange.action("测实际机组","plants watch")));
    }
    private static String residue(PowerCycle r){return r.oil+" / "+r.alcohol+" / "+r.diesel+" mB";}
    private static void row(ServerPlayer p,String label,PowerCycle r){
        p.sendSystemMessage(Component.literal(label+" · 产油 "+16*r.batches+"，耗油 "+r.burned+" mB，外供 "+r.delivered+
            "，缺口 "+r.unmet+"，弃电 "+r.spill+" FE，工序缺电 "+r.shortage+" 刻。"));
    }
    private static GridPath wire(int length,IEWireType type){
        var config=IEServerConfig.WIRES.energyWireConfigs.get(type);
        return new GridPath(length,config.maxLength.get(),config.transferRate.get(),config.connectorRate.get(),config.lossRatio.get());
    }
    static void trunk(ServerPlayer p,int a,int b,int x,int y,int distance){
        p.sendSystemMessage(Component.literal("双源共线 · 60 秒，电源 "+a+" / "+b+" FE/刻，负载 "+x+" / "+y+
            " FE/刻。两端支线均为 4、12 格，中间干线 "+distance+" 格。"));
        for(var type:List.of(IEWireType.COPPER,IEWireType.ELECTRUM,IEWireType.STEEL)){
            var line=wire(distance,type);
            String label=type==IEWireType.COPPER?"低压":type==IEWireType.ELECTRUM?"中压":"高压";
            for(boolean reverse:new boolean[]{false,true}){
                var r=TrunkPlan.run(line,a,b,x,y,reverse);
                String row=label+(reverse?" 乙先":" 甲先");
                if(r.overloaded()){
                    p.sendSystemMessage(Component.literal(row+" · 第 "+r.ticks()+" 刻干线过载，停止推算。"));
                    continue;
                }
                p.sendSystemMessage(Component.literal(row+" · 两源接纳 "+r.paidA()+" / "+r.paidB()+
                    "，负载缺 "+r.missedA()+" / "+r.missedB()+"，留存 "+r.buffered()+"，传输取整差 "+r.loss()+
                    " FE。干线峰值 "+Math.round(r.peak())+" / "+line.wire()+" FE/刻。"));
                if(type==IEWireType.ELECTRUM)p.sendSystemMessage(Component.literal("中压两源同供 "+r.parallel()+
                    " 刻，共用干线 "+r.contested()+" 刻。待发未扣 "+r.heldA()+" / "+r.heldB()+
                    " 刻。供电未接纳 "+r.refused()+" FE。"));
            }
        }
        p.sendSystemMessage(Component.literal("仅调换两源的处理顺序，接头从空起步。实际用接头选点，线段流量勿累加。"));
    }

    static void grid(ServerPlayer p,int supply,int a,int b,int distanceA,int distanceB,int pause){
        p.sendSystemMessage(Component.literal("双支路试算 · 60 秒，源端 "+supply+" FE/刻，甲 "+distanceA+
            " 格需 "+a+"，乙 "+distanceB+" 格需 "+b+"。第 15 秒起乙停取 "+pause+" 秒。"));
        for(var material:List.of(IEWireType.COPPER,IEWireType.ELECTRUM,IEWireType.STEEL)){
            var near=wire(distanceA,material);
            var far=wire(distanceB,material);
            var load=BranchPlan.run(near,far,supply,a,b,pause*20);
            String label=material==IEWireType.COPPER?"低压":material==IEWireType.ELECTRUM?"中压":"高压";
            String recovery=pause==0 || b==0?"":load.recovery()<0?"，恢复后未达乙需求":"，重启后 "+load.recovery()+" 刻乙首次足额";
            p.sendSystemMessage(Component.literal(label+" · 甲取 "+load.first()+"，缺 "+load.missedA()+
                "。乙取 "+load.second()+"，缺 "+load.missedB()+" FE。供不应求 "+load.shortTicks()+" 刻"+recovery+"。"));
            p.sendSystemMessage(Component.literal("源端接纳 "+load.supplied()+"，未接纳 "+load.refused()+"，传输取整差 "+
                load.loss()+"，缓冲留存 "+load.stored()+" FE（含自收 "+load.returned()+"）。"));
        }
        try{
            var line=ingredients(p,"hemp","sugar_cane").line();
            var near=wire(distanceA,IEWireType.ELECTRUM);
            var factory=new FlowPlan(line,2,IFluidPipe.getTransferableAmount(false),near,0);
            var r=BranchPlan.run(near,wire(distanceB,IEWireType.ELECTRUM),supply,a,b,pause*20,factory);
            p.sendSystemMessage(Component.literal("换为中压自供电 · 麻籽和甘蔗各两槽，含冷启动。工序耗 "+
                factory.draw+"，保产后供网 "+r.supplied()+"，甲乙共取 "+r.delivered()+"，共缺 "+
                (r.missedA()+r.missedB())+" FE，耗油 "+factory.burned+" mB。"));
            p.sendSystemMessage(Component.literal("距设定供电上限还差 "+r.unavailable()+
                "，有余电但接头未接纳 "+r.refused()+"，接头留存 "+r.stored()+"，传输取整差 "+r.loss()+" FE。"));
        }catch(IllegalArgumentException|NullPointerException changed){
            p.sendSystemMessage(Component.literal("自供电配方或管道参数不匹配，仅显示恒定电源试算。"));
        }
        p.sendSystemMessage(Component.literal("空接头起步，先取后送。每条支路独立，停取仍可存电。不含共线过载或多源争用。")
            .append(Exchange.action("选接头实测","plants watch")));
    }
    static void flow(ServerPlayer p,int lanes,int load,int length,int closed,String oil,String crop){
        var inputs=ingredients(p,oil,crop);
        var line=inputs.line();
        int normal=IFluidPipe.getTransferableAmount(false),fast=IFluidPipe.getTransferableAmount(true);
        var lv=wire(length,IEWireType.COPPER);
        var mv=wire(length,IEWireType.ELECTRUM);
        var hv=wire(length,IEWireType.STEEL);
        var single=FlowPlan.window(line,1,normal,mv,load,0);
        var open=FlowPlan.window(line,lanes,normal,mv,load,0);
        var sample=FlowPlan.window(line,lanes,normal,mv,load,closed);
        var pressure=FlowPlan.window(line,lanes,fast,mv,load,closed);
        p.sendSystemMessage(Component.literal("三分钟试算 · 压榨和发酵各 "+lanes+" 槽，单路精炼。启动 "+open.initial+" FE，留 "+
            line.startCost()+" FE 保产。起机后外载 "+load+" FE/刻，线路总长 "+length+" 格。"));
        if(open.first!=0 && open.initial>FlowPlan.INITIAL)
            p.sendSystemMessage(Component.literal("这组原料的首份燃料需要额外备电 "+(open.initial-FlowPlan.INITIAL)+" FE，已计入启动电量。"));
        if(open.first==0){
            p.sendSystemMessage(Component.literal("未起机。首份燃料需 "+line.startCost()+" FE，试算储电上限 "+FlowPlan.BATTERY+" FE，请核对配方和时长。"));
            return;
        }
        p.sendSystemMessage(Component.literal("中压常通，单槽产 "+single.batches*16+"，选定槽数产 "+open.batches*16+
            " mB。第 30 秒后关闭柴油出口 "+closed+" 秒，常压产 "+sample.batches*16+"，加压产 "+pressure.batches*16+" mB。"));
        p.sendSystemMessage(Component.literal("中压常压管 · 压榨、发酵峰值 "+sample.oil.peak+"、"+sample.alcohol.peak+
            " 槽。柴油滞留 "+sample.blocked+" 刻，满罐阻断精炼 "+sample.waiting+" 刻，工序缺电 "+sample.unpowered+" 刻。"));
        p.sendSystemMessage(Component.literal("工序用 "+sample.draw+" FE，耗油 "+sample.burned+" mB。余植物油、乙醇、柴油各 "+
            (sample.oil.in+sample.oil.out)+" / "+(sample.alcohol.in+sample.alcohol.out)+" / "+(sample.diesel+sample.fuel)+" mB。"));
        transport(p,"低压",FlowPlan.window(line,lanes,normal,lv,load,closed));
        transport(p,"中压",sample);
        transport(p,"高压",FlowPlan.window(line,lanes,normal,hv,load,closed));
        int seeds=sample.oil.items+sample.oil.pending(),sugar=sample.alcohol.items+sample.alcohol.pending();
        if(seeds>0 && sugar>0)supply(p,Map.of(inputs.grain,seeds,inputs.fruit,sugar));
        if(crop.equals("honey_bottle"))
            p.sendSystemMessage(Component.literal("中压常压管已返玻璃瓶 ×"+sample.alcohol.items+"，请及时取走，另备催化槽硝石粉。"));
        p.sendSystemMessage(Component.literal("按中压常压管备料，含在制品。各管独立，单线单接头对，厂内无损。未计泵费、排队和加速。")
            .append(Exchange.action("测设备或接头","plants watch")));
    }
    private static void transport(ServerPlayer p,String label,FlowPlan r){
        p.sendSystemMessage(Component.literal(label+"至少 "+r.path.segments()+" 段，限 "+r.path.capacity()+" FE/刻 · 送达 "+
            r.delivered+"，线损 "+r.lost+"，缺口 "+r.unmet+" FE。线路限供 "+r.limited+" 刻。"));
    }
    static void steel(ServerPlayer p,int plates){
        var level=p.level();
        var oven=Objects.requireNonNull(CokeOvenRecipe.findRecipe(level,sample(V+"coal")));
        var furnace=Objects.requireNonNull(BlastFurnaceRecipe.findRecipe(level,sample(V+"iron_ingot"),null));
        require(oven.getClass()==CokeOvenRecipe.class && oven.input.getCount()==1 && exact(oven.output.get(),IE+"coal_coke")
            && furnace.getClass()==BlastFurnaceRecipe.class && furnace.input.getCount()==1
            && exact(furnace.output.get(),IE+"ingot_steel") && exact(furnace.slag.get(),IE+"slag"));
        int burn=BlastFurnaceFuel.getBlastFuelTime(level,sample(IE+"coal_coke"));
        var press=Objects.requireNonNull(new FactoryRecipes(level).press(IE+"ingot_steel",1,plate("steel"),1,"plate"));
        var cost=PlantCost.steel(plates,oven.time,oven.creosoteOutput,burn,furnace.time,new Step(press.energy(),press.ticks()));
        supply(p,Map.of(V+"coal",cost.coal(),V+"iron_ingot",plates));
        p.sendSystemMessage(Component.literal("焦炉产焦煤 ×"+cost.coal()+"、杂酚油 "+cost.oil().oil()
            +" mB，空罐至少排出 "+cost.oil().minimumDrain()+" mB。高炉产钢和矿渣各 "+plates+"，余热 "+cost.excess()+" 刻。"));
        p.sendSystemMessage(Component.literal("焦炉 "+cost.cooking()+"、冶炼 "+cost.heat()+"、冲压 "+cost.pressing()
            +" 配方刻。钢板 ×"+plates+"，冲压耗电 "+cost.press()+" FE，板模另备。冷炉连续供料，无预热、无空烧。"));
        compact(p,oven,cost,burn);
        p.sendSystemMessage(Exchange.action("同量电弧炉","plants run arc "+plates));
    }
    private static void compact(ServerPlayer p,CokeOvenRecipe oven,Steel single,int burn){
        var level=p.level();
        var craft=level.getRecipeManager().byKey(ResourceLocation.parse(V+"coal_block")).orElse(null);
        var coal=sample(V+"coal");
        if(craft==null || craft.getClass()!=net.minecraft.world.item.crafting.ShapedRecipe.class
            || craft.getIngredients().size()!=9 || !craft.getIngredients().stream().allMatch(i->i.test(coal))
            || !exact(craft.getResultItem(level.registryAccess()),V+"coal_block"))return;
        var block=CokeOvenRecipe.findRecipe(level,sample(V+"coal_block"));
        if(block==null || block.getClass()!=CokeOvenRecipe.class || block.input.getCount()!=1
                || !exact(block.output.get(),IE+"coke"))return;
        int blockBurn=BlastFurnaceFuel.getBlastFuelTime(level,sample(IE+"coke"));
        if(blockBurn<=0 || single.coal()>16384)return;
        var mix=compressed(single,burn,blockBurn,oven.time,block.time,oven.creosoteOutput,block.creosoteOutput);
        if(mix.blocks()==0)return;
        p.sendSystemMessage(Component.literal("另选压块 · 煤块 ×"+mix.blocks()+" ＋ 散煤 ×"+mix.singles()
            +"，折煤 "+mix.coal()+"（省 "+(single.coal()-mix.coal())+"）。出炉按原形供燃，余热 "+mix.excess()+" 刻。"));
        p.sendSystemMessage(Component.literal("焦炉 "+mix.cooking()+" 配方刻，杂酚油 "+mix.oil().oil()
            +" mB，空罐至少排出 "+mix.oil().minimumDrain()+" mB。铁、矿渣与冲压同上。"));
    }
    static void arc(ServerPlayer p,int plates){
        var level=p.level();
        var oven=Objects.requireNonNull(CokeOvenRecipe.findRecipe(level,sample(V+"coal")));
        require(oven.getClass()==CokeOvenRecipe.class && oven.input.getCount()==1 && oven.time>0
            && exact(oven.output.get(),IE+"coal_coke"));
        var crusher=Objects.requireNonNull(CrusherRecipe.findRecipe(level,oven.output.get().copy()));
        require(crusher.getClass()==CrusherRecipe.class && crusher.secondaryOutputs.isEmpty()
            && exact(crusher.output.get(),IE+"dust_coke"));
        var aux=net.minecraft.core.NonNullList.withSize(4,ItemStack.EMPTY);
        aux.set(0,crusher.output.get().copy());
        var furnace=Objects.requireNonNull(ArcFurnaceRecipe.findRecipe(level,sample(V+"iron_ingot"),aux));
        require(furnace.getClass()==ArcFurnaceRecipe.class && furnace.input.getCount()==1
            && furnace.additives.length==1 && furnace.additives[0].getCount()==1
            && Arrays.equals(new int[]{1,0,0,0},furnace.getConsumedAdditives(aux,true))
            && furnace.getMultipleProcessTicks()==0 && furnace.secondaryOutputs.isEmpty()
            && furnace.getBaseOutputs().size()==1 && exact(furnace.getBaseOutputs().get(0),IE+"ingot_steel")
            && exact(furnace.slag.get(),IE+"slag"));
        var press=Objects.requireNonNull(new FactoryRecipes(level).press(IE+"ingot_steel",1,plate("steel"),1,"plate"));
        var cost=electric(plates,step(crusher),step(furnace),new Step(press.energy(),press.ticks()),
            IEServerConfig.MACHINES.arcfurnace_electrodeDamage.get());
        var oil=LineCost.oven(LineCost.TANK,0,0,plates,oven.creosoteOutput);
        supply(p,Map.of(V+"coal",plates,V+"iron_ingot",plates));
        p.sendSystemMessage(Component.literal("焦炉 "+(long)oven.time*plates+" 配方刻，杂酚油 "+oil.oil()
            +" mB，空罐至少排出 "+oil.minimumDrain()+" mB。焦煤磨粉入炉，钢板、矿渣各 "+plates+"。"));
        p.sendSystemMessage(Component.literal("粉碎、炼钢、压板合计 "+cost.power()+" FE。电弧炉单路 "+cost.serial()
            +" 刻，需 "+cost.sets()+" 组电极。理想并行 "+cost.best()+" 刻，至少 "+cost.minimum()+" 组。"));
        p.sendSystemMessage(Component.literal("每组三根满耐久，含首组。另备板模。连续足额供电并及时排料，未计输送与损耗。")
            .append(Exchange.action("同量高炉","plants run steel "+plates)));
    }
    static void excavate(ServerPlayer p,int minutes){
        int rate=IEServerConfig.MACHINES.excavator_consumption.get();
        int output=IEServerConfig.MACHINES.dieselGen_output.get();
        var cost=mine(minutes,rate,output);
        p.sendSystemMessage(Component.literal("斗轮有效运转 "+minutes+" 分钟（按 20 刻/秒） · "+rate+" FE/刻，共 "+cost.energy()+" FE。"));
        p.sendSystemMessage(Component.literal("单台柴油机满载可供 "+cost.concurrent()+" 台。只接一台挖掘机时供需差 "
            +cost.balance()+" FE/刻。未计输电和辅助设备，不承诺矿脉产量。"));
    }
}
