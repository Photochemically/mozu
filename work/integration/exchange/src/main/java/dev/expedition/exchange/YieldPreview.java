package dev.expedition.exchange;

import java.math.BigDecimal;
import java.math.RoundingMode;
import net.minecraft.ChatFormatting;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.RecipeWrapper;

/** Player-requested estimate, using detached stacks. Never run the machines or advance the loot RNG. */
final class YieldPreview {
    private YieldPreview() {}

    record Batch(int runs,int spare,int needed) {}
    static Batch divide(int available,int required) {
        if(available<0 || required<1 || required>64)throw new IllegalArgumentException("Invalid input count");
        return new Batch(available/required,available%required,Math.max(0,required-available));
    }
    static String decimal(double amount) {
        var rounded=BigDecimal.valueOf(amount).setScale(3,RoundingMode.HALF_UP);
        return rounded.signum()==0 && amount>0?"<0.001":rounded.stripTrailingZeros().toPlainString();
    }
    static String quantity(int amount,int runs,float chance) {
        if(amount<1 || runs<1 || !Float.isFinite(chance) || chance<=0 || chance>1)
            throw new IllegalArgumentException("Unsupported output");
        long total=(long)amount*runs;
        if(chance==1)return " ×"+total;
        // Create tests chance per output unit. No sample rolls in the preview.
        return " 每件 "+decimal(100d*chance)+"%，平均 "+decimal(total*(double)chance)+"，最多 "+total;
    }
    private static MutableComponent add(MutableComponent text,ItemStack result,String quantity) {
        return text.append("  ").append(result.getItem().getDescription()).append(quantity);
    }
    private static void show(ServerPlayer player,Component text) {
        player.sendSystemMessage(text);
    }
    static int inspect(ServerPlayer player) {
        var hand=player.getMainHandItem();
        if(hand.isEmpty())return Exchange.fail(player,"请先在主手拿一叠想加工的物品。");
        if(hand.getCount()>hand.getMaxStackSize())return Exchange.fail(player,"请先分成正常大小的物品堆。");
        var sample=hand.copy();
        if(MachineDesk.held(sample)){
            if(!FactoryRecipes.plainDevice(sample,CareerOrders.id(sample)))
                return Exchange.fail(player,"这件设备的附加数据可能记录库存、电量或附装件，暂不计回收。");
            show(player,Component.literal("粉碎与拆件互斥。").append(Exchange.action("看单件换型","service")));
        }
        if(EnhancementSafety.protectedInput(sample))
            return Exchange.fail(player,"请先检查镶嵌和修理包材料，暂不估算拆解。");
        show(player,Component.literal("主手 ×"+sample.getCount()+" · 各途径独立估算，产物按种类计。")
            .withStyle(ChatFormatting.GOLD));
        var grade=GradedMarket.quality(sample.getTag());
        if(grade!=null && grade!=Weaves.Quality.NONE) {
            var quote=GradedMarket.buyer(Exchange.catalog(),CareerOrders.id(sample),grade);
            if(quote.isPresent()) {
                var d=quote.get();
                show(player,Component.literal("五级").append(Exchange.profession(d.job())).append(" · ")
                    .append(Exchange.offerLabel(d.support())).append(" + ").append(Exchange.offerLabel(d.goods()))
                    .append(" → 绿宝石 ×"+d.emeralds()+"，每轮一单。").append(Exchange.action("查备料","orders hand")));
            } else show(player,Component.literal("本品质没有大师回收报价。"));
            show(player,Component.literal("精加工等级可能在重熔或拆解时丢失。先比较装配和维修。"));
        }
        if(sample.isEnchanted() || (sample.getTag()!=null && sample.getTag().contains("affix_data")))
            show(player,Component.literal("回收可能损失附魔或词缀，请先核对装备。").withStyle(ChatFormatting.RED));
        if(sample.isDamaged() && Exchange.loaded.service().targets().containsKey(CareerOrders.id(sample)))
            show(player,Exchange.action("想保留装备？先对比维修费用","service"));
        if(ModList.get().isLoaded("apotheosis") && sample.isDamageableItem()){
            try {
                var quote=SalvageEstimate.show(player,sample.copy());
                if(quote!=null)show(player,quote);
            }catch(RuntimeException | LinkageError unavailable){
                show(player,Component.literal("神化拆解暂不可估算，请核对拆解台。"));
            }
        }
        if(ModList.get().isLoaded("create")) {
            try {
                if(WorkshopPrices.plain(sample) && WirePlan.stripped(CareerOrders.id(sample))!=null){
                    String id=new FactoryRecipes(player.level()).strip(CareerOrders.id(sample));
                    if(id!=null){
                        var bare=ForgeGuide.sample(id).copyWithCount(sample.getCount());
                        show(player,Component.literal("剪线钳剥皮 · 基础磨损 "+sample.getCount()+" 点，取回 ")
                            .append(bare.getHoverName()).append(" ×"+sample.getCount()+"，麻布不返还。保留裸线圈或继续粉碎，二选一。"));
                        show(player,Component.literal("剥皮后再加工 · ").append(Wheel.estimate(player,bare)));
                    }
                }
                show(player,Wheel.estimate(player,sample.copy()));
            }
            catch(RuntimeException | LinkageError ex){ show(player,Component.literal("粉碎配方无法估算，请查看 JEI。")); }
        }
        if(ModList.get().isLoaded("immersiveengineering")) {
            try {
                var tool=IndustrialRoutes.tool(sample.copy());
                if(tool!=null)show(player,tool);
                var industrial=IndustrialRoutes.compare(player.level(),sample.copy(),player.getOffhandItem().copy());
                if(industrial!=null)show(player,industrial);
            }catch(RuntimeException | LinkageError ignored){
                show(player,Component.literal("工业副产暂不可估算，请核对当前配方。"));
            }
            try {
                var routes=MetalRoutes.compare(player.level(),sample.copy());
                if(routes!=null)show(player,routes);
            }catch(RuntimeException | LinkageError ignored){
                show(player,Component.literal("金属工艺暂不可比较，请核对当前配方。"));
            }
            try {
                var fluids=FluidLines.compare(player,sample.copy());
                if(fluids!=null)show(player,fluids);
            }catch(RuntimeException | LinkageError ignored){
                show(player,Component.literal("流体工艺暂不可估算，请核对当前配方。"));
            }
            boolean listed=false;
            try {
                var lines=ArcLine.compare(player,sample.copy());
                if(lines!=null){ show(player,lines); listed=true; }
            }catch(RuntimeException | LinkageError ignored){
                show(player,Component.literal("电弧供料暂不可估算，请核对当前配方。"));
            }
            try {
                var recovery=Arc.estimate(player,sample.copy(),listed);
                if(recovery!=null)show(player,recovery);
            }
            catch(RuntimeException | LinkageError ex){ show(player,Component.literal("电弧配方无法估算，请查看 JEI。")); }
        }
        return 1;
    }

    // Optional mod references stay out of the command and subscriber classes.
    // Only a player-selected, ordinary surplus lot. One detached stack, no random output.
    static Component haul(ServerPlayer player,String id,int available){
        if(available<=0 || !ModList.get().isLoaded("create"))return null;
        try{
            var sample=Exchange.stack(new Catalog.Bundle(id,1));
            if(sample.isEmpty() || sample.hasTag() || sample.isDamageableItem() || sample.getMaxStackSize()<=1)return null;
            int n=Math.min(sample.getMaxStackSize(),available);
            return Component.literal("按余料中 "+n+" 件单独试算 · ").append(Wheel.estimate(player,sample.copyWithCount(n)));
        }catch(RuntimeException | LinkageError incompatible){
            return Component.literal("此物品的粉碎工艺暂不能核实。");
        }
    }

    private static final class Wheel {
        static MutableComponent estimate(ServerPlayer player,ItemStack sample) {
            var container=new ItemStackHandler(1);
            container.setStackInSlot(0,sample);
            var wrapper=new RecipeWrapper(container);
            Object found=com.simibubi.create.AllRecipeTypes.CRUSHING.find(wrapper,player.level()).orElse(null);
            boolean milling=found==null;
            if(milling)found=com.simibubi.create.AllRecipeTypes.MILLING.find(wrapper,player.level()).orElse(null);
            if(found==null)return Component.literal("粉碎轮 · 没有匹配的粉碎或研磨配方。");
            if(found.getClass()!=(milling?com.simibubi.create.content.kinetics.millstone.MillingRecipe.class
                    :com.simibubi.create.content.kinetics.crusher.CrushingRecipe.class))
                return Component.literal("粉碎轮 · 特殊加工请看机器实际输出。");
            var recipe=(com.simibubi.create.content.kinetics.crusher.AbstractCrushingRecipe)found;
            var text=Component.literal(milling?"粉碎轮 · 采用研磨配方":"粉碎轮 · 常规产出");
            var results=recipe.getRollableResults();
            if(results.isEmpty() || results.size()>16)throw new IllegalArgumentException("Unsupported crushing results");
            var feed=new ScrapFeed();
            for(var output:results){
                var stack=output.getStack();
                if(stack.isEmpty())throw new IllegalArgumentException("Empty result");
                add(text,stack,quantity(stack.getCount(),sample.getCount(),output.getChance()));
                if(output.getChance()==1)feed.add(stack,sample.getCount());
            }
            feed.attach(player.level(),text);
            // applyRecipe adds the crafting remainder once after the per-item loop.
            if(sample.hasCraftingRemainingItem()){
                var left=sample.getCraftingRemainingItem();
                if(!left.isEmpty())add(text.append(" · 返还"),left," ×"+left.getCount());
            }
            return text;
        }
    }

    private static final class Arc {
        static MutableComponent estimate(ServerPlayer player,ItemStack sample,boolean listed) {
            var empty=NonNullList.withSize(4,ItemStack.EMPTY);
            var recipe=blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe.findRecipe(player.level(),sample,empty);
            if(recipe==null) {
                // If no recipe won, check whether a larger stack of this exact item would suffice.
                var full=sample.copy();
                full.setCount(sample.getMaxStackSize());
                var next=blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe.findRecipe(player.level(),full,empty);
                if(next instanceof blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe) {
                    int needed=divide(sample.getCount(),next.input.getCount()).needed();
                    if(needed>0)return Component.literal("电弧回收 · 还差 "+needed+" 件才够一批。");
                }
                return listed?null:Component.literal("电弧回收 · 空辅料槽下没有匹配配方。");
            }
            if(recipe.getClass()!=blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe.class)
                return listed?null:Component.literal("电弧炉 · 优先匹配其他工艺，请按机器配方判断。");
            var batch=divide(sample.getCount(),recipe.input.getCount());
            if(batch.runs()==0)throw new IllegalArgumentException("Insufficient input");
            // The pinned recycling class ignores the seed. Use its own damage and nugget rounding.
            var outputs=recipe.generateActualOutput(sample,empty,0L);
            var text=Component.literal("电弧回收 · 空辅料槽首批");
            var feed=new ScrapFeed();
            int n=0;
            for(var output:outputs)if(!output.isEmpty()){
                add(text,output,quantity(output.getCount(),1,1));
                feed.add(output,batch.runs());
                n++;
            }
            feed.attach(player.level(),text);
            var cost=LineCost.arc(sample.getCount(),recipe.input.getCount(),recipe.getTotalProcessEnergy(),recipe.getTotalProcessTime());
            int energy=cost.perTick()*recipe.getTotalProcessTime();
            if(recipe.input.getCount()==1 && sample.getCount()==1){
                try {
                    var detail=ProductionCost.estimate(player,sample,outputs,energy,recipe.getTotalProcessTime());
                    if(detail!=null)text.append(detail);
                }catch(RuntimeException | LinkageError ignored){
                    // Missing or incompatible sources do not invalidate the native output estimate.
                    text.append(" · 成本暂不可估");
                }
            }
            if(n==0)return text.append(" · 无可回收产物，建议保留。").withStyle(ChatFormatting.RED);
            text.append(" · 每批 "+recipe.input.getCount()+" 件，"+energy+" FE");
            if(batch.runs()>1 || batch.spare()>0){
                text.append(" · 同配方 "+batch.runs()+" 批共");
                for(var output:outputs)if(!output.isEmpty())
                    add(text,output,quantity(output.getCount(),batch.runs(),1));
                text.append("，共 "+((long)energy*batch.runs())+" FE，余 "+batch.spare()+" 件");
            }
            ArcLine.appendWear(text,cost);
            return text;
        }
    }
}
