package dev.expedition.exchange;

import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.AnvilRepairEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.GearOutcome.*;
import static dev.expedition.exchange.LoadoutFrame.Pick;
import static dev.expedition.exchange.RepairRoster.*;
import static dev.expedition.exchange.Exchange.action;

/** Only an explicit mark holds an expectation. No listener can award or restore anything. */
public final class GearReceipt {
    private GearReceipt(){}
    static final String CHECK="gear plan check";
    private static final Window<Note> book=new Window<>();
    record Note(boolean swap,boolean mix,int selected,Map<EquipmentSlot,Goal> goals,Map<Integer,Piece> displaced,
                LoadoutReview.Effects worn,LoadoutReview.Effects serviced,LimboGuard guard,
                Budget budget,Map<Supply,Integer> stock,Map<Supply,Tag> kits,
                Experience experience,boolean partial,Takes takes){}
    static boolean enabled(){return Exchange.loaded.receipts() && GearPlanMenu.enabled();}
    static void clear(){book.clear();}
    private static Note lookup(ServerPlayer p){return book.get(p.getUUID(),p.serverLevel().getGameTime());}
    private static void leave(PlayerEvent e){
        if(e.getEntity() instanceof ServerPlayer p)book.forget(p.getUUID());
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){leave(e);}
    @SubscribeEvent public static void travel(PlayerEvent.PlayerChangedDimensionEvent e){leave(e);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){leave(e);}
    @SubscribeEvent public static void stop(ServerStoppedEvent e){clear();}
    static int remove(ServerPlayer p){
        book.forget(p.getUUID());
        p.sendSystemMessage(Component.literal("已清除个人维修与整件替换记录。换件试装记录不受影响。"));
        return 1;
    }
    static void link(ServerPlayer p){
        if(enabled() && lookup(p)!=null)p.sendSystemMessage(action("核对上次结果",CHECK));
    }
    private static boolean allowed(ServerPlayer p){
        if(!enabled() || p instanceof FakePlayer || p.isSpectator()){
            Exchange.fail(p,"请启用装备三案对照与结果核对，并在非旁观模式使用。");
            return false;
        }
        if(p.containerMenu!=p.inventoryMenu || !p.inventoryMenu.getCarried().isEmpty()
                || !p.inventoryMenu.getCraftSlots().isEmpty()){
            Exchange.fail(p,"请先收好鼠标与合成格中的物品，关闭交易或加工界面再核对。");
            return false;
        }
        return true;
    }
    static Experience experience(ServerPlayer p){
        boolean points=ModList.get().isLoaded("apotheosis");
        var current=Experience.capture(points,p.getAbilities().instabuild,
            p.experienceLevel,p.experienceProgress,ServiceAnvil::points);
        if(points && !current.creative() && current.value()>=0){
            try{
                if(ServiceAnvil.points(p.experienceLevel+1)-ServiceAnvil.points(p.experienceLevel)!=p.getXpNeededForNextLevel())
                    return new Experience(true,false,-1);
            }catch(RuntimeException | LinkageError unavailable){return new Experience(true,false,-1);}
        }
        return current;
    }
    static Piece read(ItemStack stack){
        if(stack.isEmpty())return Piece.EMPTY;
        if(!RepairWatch.safe(stack))throw new IllegalArgumentException("Oversized equipment");
        var copy=stack.copy();
        var wear=RepairWatch.inspect(copy);
        if(wear==null && copy.isDamageableItem())throw new IllegalArgumentException("Invalid equipment");
        return Piece.read(SilentParts.key(copy),wear==null?0:wear.max(),wear==null?0:wear.left(),
            copy.getBaseRepairCost(),stack.getTag());
    }
    // Non-equipment in the hands (for example the material being spent) is
    // accounted for on the supply side, not treated as an unequipped tool.
    static Piece equipped(ItemStack stack,EquipmentSlot where){
        var piece=read(stack);
        return piece.max()==0 && !where.isArmor() && !piece.vacant()
            && LoadoutScan.target(stack.copy())==null?Piece.EMPTY:piece;
    }
    static int fromService(ServerPlayer p,boolean mix){
        if(!allowed(p))return 0;
        try{
            var scan=new LoadoutScan(p);
            return save(scan,scan.before,List.of(),mix,false);
        }catch(RuntimeException bad){return Exchange.fail(p,"未记下维修，请检查装备和材料数据。");}
    }
    static int fromSwap(LoadoutScan scan,List<Pick> picks,boolean mix){
        if(!allowed(scan.player))return 0;
        return save(scan,scan.before.preview(picks),picks,mix,true);
    }
    static int fromPlan(GearPlanScan plan,GearPlanMenu.Query q,boolean replace){
        var p=plan.scan.player;
        if(!allowed(p))return 0;
        var frame=plan.start;
        var moved=new ArrayList<Pick>();
        if(plan.held)moved.add(new Pick(frame.selected(),plan.target));
        if(replace){
            int index=plan.spare(q.spare());
            if(q.spare()==0 || index<0)return Exchange.fail(p,"请先明确选择一件可用备品。原记录不变。");
            var pick=new Pick(index,plan.target);
            moved.add(pick);
            frame=frame.preview(List.of(pick));
        }
        return save(plan.scan,frame,moved,plan.mix,replace);
    }
    private static int save(LoadoutScan scan,LoadoutFrame<ItemStack> frame,List<Pick> moves,boolean mix,boolean swap){
        var p=scan.player;
        var bill=LoadoutCost.Bill.read(p,frame,mix);
        var plan=bill.plan();
        var shelf=bill.shelf();
        var goals=new EnumMap<EquipmentSlot,Goal>(EquipmentSlot.class);
        for(var slot:RepairWatch.SLOTS){
            var piece=equipped(frame.at(slot),slot);
            var row=GearDecision.row(plan,RepairWatch.place(slot));
            goals.put(slot,new Goal(piece,row==null?piece.left():row.advised()));
        }
        if(!swap && goals.values().stream().noneMatch(Goal::advances))
            return Exchange.fail(p,"按当前库存没有建议立即进行的维修，原记录不变。请备齐材料或比较替代料。");
        var displaced=new LinkedHashMap<Integer,Piece>();
        for(var move:moves)displaced.put(move.index(),read(frame.source(move.index())));
        var worn=scan.inspect(frame);
        var later=GearDecision.serviced(worn,plan,LoadoutCost.lowFaraday(scan,frame,worn));
        var xp=experience(p);
        var budget=Budget.quote(plan,shelf.tariffs,xp.points()?ServiceAnvil::points:n->n);
        var stock=new LinkedHashMap<Supply,Integer>();
        var kits=new LinkedHashMap<Supply,Tag>();
        for(var supply:budget.units().keySet()){
            stock.put(supply,shelf.counts.getOrDefault(supply,0));
            if(supply.kit())kits.put(supply,shelf.samples.get(supply).getTag().get("Storage").copy());
        }
        var note=new Note(swap,mix,frame.selected(),Map.copyOf(goals),Collections.unmodifiableMap(displaced),
            worn,later,scan.guard,budget,Map.copyOf(stock),Map.copyOf(kits),xp,
            !shelf.notes.isEmpty() || plan.unresolved()!=0 || plan.missing()!=0 || plan.limited(),new Takes(goals,plan));
        var rows=new ArrayList<Component>();
        for(var move:moves){
            var slot=move.target();
            // A held-armour preview may precede the actual swap at the same slot.
            var source=scan.before.source(move.index());
            rows.add(Component.literal(move.position()+" → "+RepairWatch.place(slot)+" ").append(LoadoutDesk.item(source))
                .append("，原格留 ").append(LoadoutDesk.item(frame.source(move.index()))));
        }
        for(var row:plan.rows())if(row.job().left()!=row.advised()){
            var line=Component.literal(row.job().place()+" ").append(LoadoutDesk.item(frame.at(slot(row.job().place()))))
                .append(" → "+row.advised()+"/"+row.job().max());
            for(var draw:row.draws())if(draw.allocated()>0 && !draw.waitForFullStack())
                line.append(" · ").append(RepairDesk.name(draw.step().material())).append(" ×"+draw.allocated());
            rows.add(line);
        }
        book.put(p.getUUID(),p.serverLevel().getGameTime(),note);
        p.sendSystemMessage(Component.literal("已记下"+(swap?"整件替换":"整套维修")+" · "+(mix?"含替代":"普通料")+
            "，请手动操作。约十分钟内有效。").withStyle(ChatFormatting.AQUA));
        for(var row:rows)p.sendSystemMessage(row);
        if(note.partial)p.sendSystemMessage(Component.literal("只核对当前分到的材料与可估算部分。").withStyle(ChatFormatting.GOLD));
        p.sendSystemMessage(Component.literal("按现有料 · "+(budget.known()?LoadoutCost.price(budget.fees(),xp.points(),xp.creative()):"部分费用待核"))
            .append(action("核对结果",CHECK)).append(action("清除","gear plan clear")));
        return 1;
    }
    private static EquipmentSlot slot(String place){
        return RepairWatch.SLOTS.stream().filter(s->RepairWatch.place(s).equals(place)).findFirst().orElseThrow();
    }
    // The menu owns this short-lived reference only during quickMoveStack.
    // Never change the empty result or reconstruct an item from the proposed plan.
    public interface ShiftMenu { Shift exchange$currentShift(); }
    public static final class Shift{
        private final ItemStack source;
        private final Takes owner;
        private final QuickTake pair;
        private Shift(ItemStack stack,Note note){
            source=stack;
            owner=note.takes;
            pair=new QuickTake(read(stack));
        }
        public void finish(ServerPlayer p,AnvilMenu menu,ItemStack moved){
            var note=lookup(p);
            if(note==null || note.takes!=owner)return;
            Piece result=null;
            try{
                if(p.containerMenu==menu && source.isEmpty() && moved!=null && moved.getCount()==1)
                    result=read(moved);
            }catch(RuntimeException | LinkageError unavailable){/* leave unverified */}
            pair.finish(owner,result,note.experience.points()?ServiceAnvil::points:n->n);
        }
    }
    public static Shift beginShift(ServerPlayer p,AnvilMenu menu){
        if(p.containerMenu!=menu || menu.getClass()!=AnvilMenu.class)return null;
        var note=lookup(p);
        if(note==null || p.getAbilities().instabuild!=note.experience.creative())return null;
        try{
            var source=menu.getSlot(2).getItem();
            return source.getCount()==1?new Shift(source,note):null;
        }catch(RuntimeException | LinkageError unavailable){return null;}
    }
    // Forge posts this in onTake before the right input is decremented. Read
    // the displayed cost and result only. A missing output is not payment proof.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void take(AnvilRepairEvent event){
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        var note=lookup(p);
        if(note==null)return;
        try{
            if(!(p.containerMenu instanceof AnvilMenu menu) || event.getRight().isEmpty()
                    || p.getAbilities().instabuild!=note.experience.creative()){
                note.takes.uncertain();return;
            }
            if(!RepairWatch.safe(event.getRight())){note.takes.uncertain();return;}
            var ingredient=RepairShelf.eligible(event.getRight().copy(),-1,note.mix);
            if(event.getOutput().isEmpty()){
                var shift=menu instanceof ShiftMenu access?access.exchange$currentShift():null;
                if(shift==null || shift.owner!=note.takes || shift.source!=event.getOutput()
                        || !shift.pair.stage(read(event.getLeft()),ingredient,menu.getCost()))note.takes.uncertain();
                return;
            }
            note.takes.accept(read(event.getLeft()),ingredient,read(event.getOutput()),menu.getCost(),
                note.experience.points()?ServiceAnvil::points:n->n);
        }catch(RuntimeException | LinkageError invalid){note.takes.uncertain();}
    }
    static int check(ServerPlayer p,boolean details){
        if(!allowed(p))return 0;
        var note=lookup(p);
        if(note==null)return Exchange.fail(p,"没有有效记录。请先记下维修或整件替换，换部件用 /mozu gear fit check。");
        try{return GearReceiptView.show(new LoadoutScan(p),note,details);}
        catch(RuntimeException invalid){return Exchange.fail(p,"部分数据无法核对。请先检查装备和材料，再重新核对。");}
    }
}
