package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.*;
import blusunrize.immersiveengineering.api.energy.GeneratorFuel;
import blusunrize.immersiveengineering.api.multiblocks.MultiblockHandler;
import blusunrize.immersiveengineering.common.config.IEServerConfig;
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
    static void diesel(ServerPlayer p,int buckets,String oil,String crop){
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
        var cost=fuel(buckets,first,second,step(r),gen.getBurnTime(),power);
        supply(p,Map.of(grain,cost.oil().items(),fruit,cost.alcohol().items()));
        p.sendSystemMessage(Component.literal("催化槽另放硝石粉 ×1（不逐批扣）"+
            (crop.equals("honey_bottle")?"，另收玻璃瓶 ×"+cost.alcohol().items():"")));
        p.sendSystemMessage(Component.literal("精炼 "+cost.cycles()+" 批，植物油和乙醇各用 "+8*cost.cycles()
            +" mB，各余 "+cost.oil().extra()+" / "+cost.alcohol().extra()+" mB。产柴油 "+cost.made()+" mB。"));
        p.sendSystemMessage(Component.literal("榨油 "+cost.oil().energy()+" ＋ 发酵 "+cost.alcohol().energy()
            +" ＋ 精炼 "+cost.refining()+" ＝ "+cost.cost()+" FE，启动需外供电。"));
        p.sendSystemMessage(Component.literal("限用 "+buckets+" 桶，每 10 刻扣 "+cost.dose()+" mB，余 "+cost.left()
            +" mB。满载 "+power+" FE/刻 × "+cost.ticks()+" 刻，理论 "+cost.gross()+" FE，净额 "+cost.balance()+" FE。"));
        p.sendSystemMessage(Component.literal("按空罐起步、连续供料和足额用电估算。需分批排液，未计种植、输送、启停与弃电。"));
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
