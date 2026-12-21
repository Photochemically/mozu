package dev.expedition.bridge.content.wda;

import java.lang.reflect.Method;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.items.IItemHandler;
import static dev.expedition.bridge.content.wda.LiquidJournal.*;

/** Read the optional mod's public state only around actual recipe and canning
 * calls. A tick can do both, even with no net increase in stored oil. */
public final class OvenWitness {
    private static final class Api {
        private static final String BASE="blusunrize.immersiveengineering.";
        private static final String ENV=BASE+"api.multiblocks.blocks.env.";
        static final Method state,level,raw,tank,inventory;
        static {
            try{
                var ctx=Class.forName(ENV+"IMultiblockContext");
                state=ctx.getMethod("getState");level=ctx.getMethod("getLevel");
                raw=Class.forName(ENV+"IMultiblockLevel").getMethod("getRawLevel");
                var oven=Class.forName(BASE+"common.blocks.multiblocks.logic.CokeOvenLogic$State");
                tank=oven.getMethod("getTank");inventory=oven.getMethod("getInventory");
            }catch(ReflectiveOperationException ex){throw new ExceptionInInitializerError(ex);}
        }
    }
    private final ServerLevel world;
    private final Object state;
    private final IItemHandler slots;
    private final FluidTank tank;
    private final FluidStack original;
    private final Route route;
    private final ItemStack input;
    private final int in,before,oldCount;
    private OvenWitness(ServerLevel world,Object state,IItemHandler slots,FluidTank tank,Route route,int in){
        this.world=world;this.state=state;this.slots=slots;this.tank=tank;this.route=route;this.in=in;
        original=tank.getFluid();before=original.getAmount();
        input=slots.getStackInSlot(in).copy();oldCount=slots.getStackInSlot(in+1).getCount();
    }
    public static OvenWitness before(Object ctx,boolean can){
        try{
            if(NaturalBuildings.freight()==null)return null;
            Object state=Api.state.invoke(ctx);
            var tank=(FluidTank)Api.tank.invoke(state);
            if(can&&tank.getFluidAmount()<1000)return null;
            var slots=(IItemHandler)Api.inventory.invoke(state);
            int in=can?2:0;
            ItemStack s=slots.getStackInSlot(in);
            if(s.isEmpty()||s.hasTag())return null;
            Route route;
            if(can){
                if(!"minecraft:bucket".equals(LiquidLinks.item(s)))return null;
                route=Route.OIL;
            }else route=switch(LiquidLinks.item(s)){
                case "minecraft:coal" -> Route.COAL;
                case "minecraft:coal_block" -> Route.BLOCK;
                default -> s.is(ItemTags.LOGS)?Route.LOG:null;
            };
            if(route==null||!(Api.raw.invoke(Api.level.invoke(ctx)) instanceof ServerLevel level)
                    ||NaturalBuildings.tracking(level)==null)return null;
            var result=slots.getStackInSlot(in+1);
            if(!result.isEmpty()&&!(can?route.input:route.output).equals(LiquidLinks.item(result)))return null;
            if(!tank.isEmpty()&&!LiquidLinks.is(tank.getFluid(),route.liquid))return null;
            return new OvenWitness(level,state,slots,tank,route,in);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){return null;}
    }
    public void finish(Object ctx){
        try{
            var d=NaturalBuildings.tracking(world);
            if(d==null||Api.state.invoke(ctx)!=state||Api.inventory.invoke(state)!=slots||Api.tank.invoke(state)!=tank)return;
            var left=slots.getStackInSlot(in);var out=slots.getStackInSlot(in+1);
            boolean can=in==2;
            if(left.getCount()!=input.getCount()-1||!left.isEmpty()&&!ItemStack.isSameItemSameTags(left,input)
                    ||out.getCount()!=oldCount+1||!(can?route.input:route.output).equals(LiquidLinks.item(out)))return;
            var now=tank.getFluid();
            if(!now.isEmpty()&&!LiquidLinks.is(now,route.liquid)||now.getAmount()-before!=(can?-route.mb:route.mb))return;
            d.freight.liquids.oven(d,world.dimension().location().toString(),tank,route,can?Step.CAN:Step.COKE,original,before,now);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
    }
}
