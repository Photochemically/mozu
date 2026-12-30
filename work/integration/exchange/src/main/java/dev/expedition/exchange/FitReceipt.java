package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** One explicit, short-lived comparison per player. No retained stacks or claims of provenance. */
public final class FitReceipt {
    private FitReceipt(){}
    static final int WINDOW=12000;
    record Sample(UUID id,GearCheck.Sample gear,SilentParts.View view,ListTag construction) {
        static Sample read(ItemStack item,SilentParts.View view){
            if(view==null || !Float.isFinite(view.work()) || !Float.isFinite(view.repair())
                || !RepairWatch.safe(item) || item.getTag()==null)throw new IllegalArgumentException("Invalid gear");
            var tag=item.getTag();
            var copy=item.copy();
            var gear=GearCheck.Sample.read(SilentParts.key(copy),copy.getEnchantmentValue(),copy.getMaxDamage(),tag);
            if(gear==null || gear.damage()<0 || gear.damage()>=gear.durability())throw new IllegalArgumentException("Invalid durability");
            var parts=tag.getCompound("SGear_Data").getCompound("Construction").getList("Parts",Tag.TAG_COMPOUND);
            return new Sample(identity(tag),gear,view,parts.copy());
        }
        boolean accepts(Sample current){
            return gear.item().equals(current.gear.item()) && (id==null || id.equals(current.id));
        }
        boolean equivalent(Sample current){
            return accepts(current) && gear.equals(current.gear) && view.equals(current.view) && construction.equals(current.construction);
        }
    }
    // GearData.getUUID creates a random id if none exists. Only compare an existing id.
    static UUID identity(CompoundTag root){
        if(!root.contains("SGear_UUID"))return null;
        if(!root.hasUUID("SGear_UUID"))throw new IllegalArgumentException("Invalid gear id");
        return root.getUUID("SGear_UUID");
    }
    record Ingredient(String item,Weaves.Part part){}
    record Order(Sample base,List<Ingredient> inputs){
        Order {inputs=List.copyOf(inputs);}
        boolean matches(Sample actual,List<Ingredient> incoming){
            return actual!=null && base.equivalent(actual) && inputs.equals(incoming);
        }
        // Never bind a mark to an id minted only on the disposable copy.
        Sample prediction(Sample output){
            if(!base.accepts(output))throw new IllegalArgumentException("Gear identity changed");
            return new Sample(base.id,output.gear,output.view,output.construction);
        }
        boolean matches(net.minecraft.world.Container grid){
            if(!(grid instanceof net.minecraft.world.inventory.CraftingContainer) || grid.getContainerSize()>9)return false;
            Sample actual=null;
            var incoming=new ArrayList<Ingredient>();
            for(int slot=0;slot<grid.getContainerSize();slot++){
                var raw=grid.getItem(slot);
                if(raw.isEmpty())continue;
                if(SilentParts.key(raw).equals(base.gear.item())){
                    if(actual!=null)return false;
                    var view=SilentParts.inspect(raw,true);
                    if(view==null)return false;
                    actual=Sample.read(raw,view);
                }else{
                    var part=SilentParts.loose(raw);
                    if(part==null || incoming.size()>=inputs.size())return false;
                    incoming.add(new Ingredient(SilentParts.key(raw),part));
                }
            }
            return matches(actual,incoming);
        }
    }
    record Mark(long time,EquipmentSlot target,Sample expected,LoadoutDesk.Estimate fitted,boolean mix,Order order){}
    static final class Book {
        private final Map<UUID,Mark> notes=new HashMap<>();
        void put(UUID player,Mark note){notes.put(player,note);}
        Mark get(UUID player,long tick){
            var note=notes.get(player);
            if(note!=null && tick>=note.time && tick-note.time<WINDOW)return note;
            remove(player);
            return null;
        }
        void remove(UUID player){notes.remove(player);}
        void clear(){notes.clear();}
    }
    private static final Book book=new Book();
    static void forget(UUID player){book.remove(player);}
    static void clear(){book.clear();}
    static Mark lookup(ServerPlayer p){return book.get(p.getUUID(),p.serverLevel().getGameTime());}
    static void save(LoadoutScan scan,EquipmentSlot where,Sample base,Sample expected,PartFitPlan plan,
                     LoadoutDesk.Estimate fitted,boolean mix){
        var p=scan.player;
        var inputs=plan.inputs().stream().map(i->new Ingredient(SilentParts.key(scan.before.source(i.index())),i.part())).toList();
        var order=new Order(base,inputs);
        book.put(p.getUUID(),new Mark(p.serverLevel().getGameTime(),where,order.prediction(expected),fitted,mix,order));
    }
    private static void leave(PlayerEvent e){if(e.getEntity() instanceof ServerPlayer p)forget(p.getUUID());}
    @SubscribeEvent public static void travel(PlayerEvent.PlayerChangedDimensionEvent e){leave(e);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){leave(e);}

    // The event precedes payment. A matching output still does not prove it was equipped.
    @SubscribeEvent public static void crafted(PlayerEvent.ItemCraftedEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        var note=lookup(p);
        if(note==null)return;
        try{
            var result=e.getCrafting();
            if(!result.isEmpty() && !SilentParts.key(result).equals(note.expected.gear.item()))return;
            if(!note.order.matches(e.getInventory()))return;
            var view=SilentParts.inspect(result,true);
            String status="工作台输出待核对。";
            if(view!=null){
                var output=Sample.read(result,view);
                if(note.expected.accepts(output))status=note.expected.equivalent(output)?
                    "工作台输出与试装相符。":"工作台输出与试装有差异。";
            }
            p.sendSystemMessage(Component.literal(status+"取件后拿在主手，防具也可直接穿上。")
                .append(Exchange.action("核对成品", "gear fit check")));
        }catch(RuntimeException malformed){
            // A third-party recipe or invalid data must never interrupt an actual workbench take.
        }
    }
    static void diff(ServerPlayer p,Sample was,Sample now,boolean details){
        p.sendSystemMessage(Component.literal(PartGuide.stats(was.view)+" → "+PartGuide.stats(now.view)));
        if(details || !was.gear.equals(now.gear))p.sendSystemMessage(Component.literal(was.gear.diff(now.gear)));
    }
    static int check(ServerPlayer p){
        var note=lookup(p);
        if(note==null)return Exchange.fail(p,"没有有效试装记录。请先在试装结果中点记下方案。");
        var scan=new LoadoutScan(p);
        boolean equipped=true;
        for(var where:note.target.isArmor()?List.of(note.target,EquipmentSlot.MAINHAND):List.of(note.target)){
            var item=scan.before.at(where);
            var view=SilentParts.inspect(item,true);
            if(view!=null){
                var actual=Sample.read(item,view);
                if(note.expected.accepts(actual) && (note.expected.id!=null || note.expected.construction.equals(actual.construction))){
                    boolean same=note.expected.equivalent(actual);
                    p.sendSystemMessage(Component.literal(RepairWatch.place(where)+" · "+(same?"成品核对项相符":"成品与试装有差异")+
                        (note.expected.id==null?"（无原件编号，仅比数据）":"")).withStyle(same?ChatFormatting.AQUA:ChatFormatting.GOLD));
                    if(!note.expected.construction.equals(actual.construction))p.sendSystemMessage(Component.literal("部件构成或顺序变化。"));
                    p.sendSystemMessage(Component.literal("预计 · "+PartGuide.label(note.expected.view.layout())+
                        " → 当前 · "+PartGuide.label(view.layout())));
                    diff(p,note.expected,actual,true);
                    if(equipped){
                        var live=scan.inspect(scan.before);
                        var changes=LoadoutReview.diff(note.fitted.effects(),live,scan.rules,note.fitted.guard(),scan.guard);
                        p.sendSystemMessage(Component.literal(changes.isEmpty()?"当前整套核对效果与试装一致。":
                            "试装 → 当前整套（含环境、储气及其他装备变化）"));
                        for(var change:changes)p.sendSystemMessage(Component.literal(change.text()));
                        if(Exchange.loaded.roster())LoadoutCost.actual(scan,note.mix,note.fitted.service());
                    }else p.sendSystemMessage(Component.literal("防具还在主手，穿上后再核对整套。"));
                    p.sendSystemMessage(Exchange.action("再查","gear fit check").append(Exchange.action("清除试装","gear fit clear")));
                    return 1;
                }
            }
            equipped=false;
        }
        return Exchange.fail(p,"未找到对应成品。请拿在主手或穿戴到目标位，无原件编号时部件数据也须一致。");
    }
}
