package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.FieldKits.Mode;

/** Worn supplies only. A pressure reading is not a countdown to drowning. */
final class FieldSupplies {
    record Gauge(int tanks,long stored,long capacity,int uncertain){
        static final Gauge EMPTY=new Gauge(0,0,0,0);
        Gauge unknown(){return new Gauge(tanks,stored,capacity,uncertain+1);}
        Gauge add(float air,int max){
            if(!Float.isFinite(air) || air<0 || max<=0)return unknown();
            return new Gauge(tanks+1,stored+Math.min(max,(long)air),capacity+max,uncertain);
        }
        String text(){
            var amount=tanks==0?"未读到已装备的气罐":tanks+" 罐 · 储气 "+stored+"/"+capacity;
            return amount+(uncertain>0?" · 部分气源未计":"");
        }
    }
    record Supplies(WorkshopCare.Total bill,int shortage){
        static Supplies quote(Maintenance.Rule rule,int max,int damage,int prior,int stock){
            var bill=WorkshopCare.restore(rule,max,damage,prior);
            return bill==null?null:new Supplies(bill,Math.max(0,bill.units()-Math.max(stock,0)));
        }
    }

    static void show(ServerPlayer p,FieldKits field){
        var head=p.getItemBySlot(EquipmentSlot.HEAD);
        if(head.isEmpty())return;
        var id=SilentParts.key(head);
        if(field.modes().contains(Mode.DIVE) && Mode.DIVE.heads.contains(id) && ModList.get().isLoaded("create")){
            var gauge=Pressure.read(p,null);
            p.sendSystemMessage(Component.literal(gauge.text()+" · 只计装备中的储气，海洋意志等另算，不折算呼吸时间。")
                    .withStyle(ChatFormatting.AQUA));
        }
        if(field.modes().stream().noneMatch(m->m.heads.contains(id)) || !FieldWear.usable(head))return;
        var copy=head.copy();
        if(!copy.isDamageableItem())return;
        int max=copy.getMaxDamage(),damage=copy.getDamageValue();
        if(max<=0 || damage<0 || damage>=max)return;
        var message=Component.literal("头具耐久 "+(max-damage)+"/"+max);
        if(damage>0 && !Exchange.loaded.roster()){
            var rule=ServiceAnvil.match(p,copy);
            if(rule!=null){
                var part=Exchange.stack(new Catalog.Bundle(rule.material(),1));
                var paid=ServiceAnvil.care(copy,0);
                if(paid!=null && !part.isEmpty() && !copy.getItem().isValidRepairItem(copy,part)){
                    var quote=Supplies.quote(rule,max,damage,paid.prior(),TradeDesk.count(p,part));
                    if(quote!=null){
                        message.append(" · 修满需 ").append(part.getHoverName()).append(" ×"+quote.bill.units())
                            .append(quote.shortage==0?"（背包够用）":"（还缺 "+quote.shortage+"）")
                            .append(" · ").append(ServiceAnvil.visits(p,quote.bill));
                    }else message.append(" · 目前无法核算修满费用");
                }
            }else if(SilentParts.accepts(id) && SilentParts.active()){
                message.append(" · 寂静装备请手持后用 /mozu service 核对材料与品质");
            }
        }
        p.sendSystemMessage(message.withStyle((long)(max-damage)*5<=max?ChatFormatting.GOLD:ChatFormatting.GRAY));
    }

    // Create's getAir calls getOrCreateTag. Never pass an equipped stack to it, even when empty.
    static Gauge preview(ServerPlayer p,LoadoutFrame<ItemStack> frame){
        return ModList.get().isLoaded("create") && ModList.get().isLoaded("curios")?Pressure.read(p,frame):Gauge.EMPTY;
    }
    static Departure.Breathing breathing(ServerPlayer p,boolean spareHelmet,boolean oceanStone){
        if(ModList.get().isLoaded("create")){
            try{
                var head=p.getItemBySlot(EquipmentSlot.HEAD);
                boolean helmet=Mode.DIVE.heads.contains(SilentParts.key(head)) && RepairWatch.safe(head)
                        && FieldWear.usable(head.copy());
                return new Departure.Breathing(true,helmet,spareHelmet,Pressure.read(p,null),Pressure.packed(p),oceanStone);
            }catch(RuntimeException|LinkageError unavailable){ /* Do not imply there's air. */ }
        }
        return new Departure.Breathing(false,false,spareHelmet,Gauge.EMPTY,Gauge.EMPTY,oceanStone);
    }
    private static final class Pressure {
        private final Set<ItemStack> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        private Gauge total=Gauge.EMPTY;
        private void inspect(ItemStack stack){
            if(stack.isEmpty() || !seen.add(stack)
                    || !com.simibubi.create.AllTags.AllItemTags.PRESSURIZED_AIR_SOURCES.matches(stack))return;
            if(stack.getCount()!=1 || stack.hasTag() && stack.getTag().sizeInBytes()>GearCheck.MAX_BYTES){
                total=total.unknown();return;
            }
            try {
                var copy=stack.copy();
                int max=com.simibubi.create.content.equipment.armor.BacktankUtil.maxAir(copy);
                float air=com.simibubi.create.content.equipment.armor.BacktankUtil.getAir(copy);
                total=total.add(air,max);
            }catch(RuntimeException broken){total=total.unknown();}
        }
        static Gauge packed(ServerPlayer p){
            var gauge=new Pressure();
            for(var slots:List.of(p.getInventory().items,p.getInventory().offhand))
                for(var stack:slots)gauge.inspect(stack);
            return gauge.total;
        }
        static Gauge read(ServerPlayer p,LoadoutFrame<ItemStack> frame){
            var gauge=new Pressure();
            if(frame==null)for(var stack:p.getArmorSlots())gauge.inspect(stack);
            else for(var slot:RepairWatch.SLOTS)if(slot.isArmor())gauge.inspect(frame.at(slot));
            if(ModList.get().isLoaded("curios"))top.theillusivec4.curios.api.CuriosApi.getCuriosInventory(p).ifPresent(inv->{
                int budget=128;
                for(var entry:inv.getCurios().values()){
                    var stacks=entry.getStacks();
                    for(int i=0;i<stacks.getSlots();i++){
                        if(budget--==0){gauge.total=gauge.total.unknown();return;}
                        gauge.inspect(stacks.getStackInSlot(i));
                    }
                }
            });
            return gauge.total;
        }
    }
}
