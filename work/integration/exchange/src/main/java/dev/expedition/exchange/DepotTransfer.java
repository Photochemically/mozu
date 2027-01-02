package dev.expedition.exchange;

import java.util.*;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.DepotRules.*;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.RefillPlan.*;
import static dev.expedition.exchange.DepotPlan.SLOTS;

/** Explicit send, then personally open the same vanilla barrel. No remote inventory or capability writes. */
public final class DepotTransfer {
    private DepotTransfer(){}
    private static final DepotTickets tickets=new DepotTickets();
    static void reset(){tickets.reset();TaskDesk.reset();}
    static void forget(ServerPlayer p){cancel(p);TaskDesk.forget(p);}
    static void cancel(ServerPlayer p){tickets.clear(p.getUUID());}
    private static long now(){return System.nanoTime()/1_000_000L;}
    static boolean pending(ServerPlayer p){return tickets.pending(p.getUUID(),now());}
    private static String dimension(ServerPlayer p){return p.level().dimension().location().toString();}
    private static boolean allowed(ServerPlayer p){
        var data=ledger(p);
        return DepotDesk.eligible(p) && JourneyLog.eligible(p) && data!=null &&
            !data.contains(JourneyBook.LIVE) && !SupplyRefill.pending(p);
    }
    private static DepotTickets.Target target(ServerPlayer p,BlockPos pos){
        var level=p.level();
        if(!pos.closerToCenterThan(p.position(),6) || !level.hasChunkAt(pos)
            || !(level.getBlockEntity(pos) instanceof BarrelBlockEntity b) || b.getClass()!=BarrelBlockEntity.class
            || b.isRemoved() || !b.hasCustomName() || b.saveWithoutMetadata().contains("LootTable"))return null;
        return new DepotTickets.Target(dimension(p),pos.asLong(),b.getCustomName().getString(),b);
    }
    private static DepotTickets.Target aim(ServerPlayer p){
        var at=p.blockPosition();
        if(!p.level().hasChunksAt(at.offset(-6,0,-6),at.offset(6,0,6)))return null;
        var hit=p.pick(5,1,false);
        return hit instanceof BlockHitResult block && hit.getType()==HitResult.Type.BLOCK?target(p,block.getBlockPos()):null;
    }
    private static boolean canInspect(ServerPlayer p){
        return DepotDesk.eligible(p) && !SupplyRefill.pending(p);
    }
    static int inspect(ServerPlayer p,StationTrip selected){return inspect(p,selected,null);}
    static int inspect(ServerPlayer p,StationTrip selected,DepotTask task){
        return inspect(p,selected,task,null);
    }
    static int inspect(ServerPlayer p,StationTrip selected,DepotTask task,BatchPlan batch){
        cancel(p);
        if(!canInspect(p) || !JourneyDesk.clearHands(p))
            return fail(p,"请先取消补货并关好菜单，在生存或冒险模式下盘点。");
        var barrel=aim(p);
        if(barrel==null || Arrays.stream(Lane.values()).noneMatch(l->l.accepts(barrel.name())))
            return fail(p,"请对准「基地分拣」或四个站点之一的命名木桶。");
        int seconds=loaded.depot().seconds();
        if(selected.mode()!=null && !StationPlan.Job.TRIP.covers(barrel.name()))
            return fail(p,"指定行程时请看向「基地分拣」或「远征补给」。");
        if(task!=null){
            if(!StationSurvey.available(task))return fail(p,"该任务所需模块尚未启用。");
            if(!task.purpose().job.covers(barrel.name()))return fail(p,"请对准「基地分拣」或「"+task.purpose().job.address+"」。");
            p.sendSystemMessage(Component.literal("生产目标 · "+task.title()));
        }
        if(batch!=null){
            if(!BatchDesk.available(batch))return fail(p,"合并清单中有未启用的任务。");
            if(!batch.accepts(barrel.name()))return fail(p,"多站任务请对准「基地分拣」，单站也可用对应桶。");
        }
        TransitDesk.offers.forget(p.getUUID());
        tickets.inspect(p.getUUID(),barrel,now(),seconds,selected,task,batch);
        p.sendSystemMessage(Component.literal("只读盘点「"+barrel.name()+"」 · "+seconds+" 秒内打开此桶，关箱后看聊天记录。")
            .append(action("取消","depot cancel")));
        return 1;
    }
    private static boolean readyForMaterials(ServerPlayer p){
        return allowed(p) && !p.isUsingItem() && !ledger(p).contains(TravelRecord.ACTIVE);
    }
    static int materials(ServerPlayer p,SupplyJob job,Map<String,Integer> limit,boolean take){
        cancel(p);
        if(!readyForMaterials(p) || !JourneyDesk.clearHands(p))
            return fail(p,"请先收队、取消远征补货，在生存或冒险模式下关闭菜单。");
        if(limit.isEmpty())return fail(p,"没有可从工坊直接补的材料。标签料、货币和特殊物品请手动核对。");
        var barrel=aim(p);
        if(barrel==null || !DepotTickets.MATERIAL_BARREL.equals(barrel.name()))
            return fail(p,"请对准专门命名为「工坊备料」的普通木桶。");
        int seconds=loaded.depot().seconds();
        tickets.materials(p.getUUID(),barrel,now(),seconds,job,limit,take);
        p.sendSystemMessage(Component.literal(job.title()+(take?" · 本次最多取 "+loaded.depot().capacity()+" 件，分项上限 ":" · 只盘点 "))
                .append(MidDesk.bill(limit)));
        p.sendSystemMessage(Component.literal(seconds+" 秒内亲手开原桶，先合堆，再按桶内次序。标签料与货币自行核对。")
                .append(action("取消","depot cancel")));
        return 1;
    }
    private static void receive(ServerPlayer p,ChestMenu menu,BlockPos pos,DepotTickets.Material request){
        if(!readyForMaterials(p)){fail(p,"行程或库存状态有变，未从工坊取料。");return;}
        var quote=SourceProbe.read(p,request.job());
        var permitted=SourceBill.limit(request.limit(),quote.eligible());
        if(permitted.isEmpty()){
            p.sendSystemMessage(Component.literal("原申请已无匹配缺口，未取料。").append(SourceDesk.link(request.job())));
            return;
        }
        var access=new Access(p,menu,new Goods(permitted.keySet().stream().map(id->new Good(id,1)).toList()),true);
        var cells=new ArrayList<Cell>();
        for(int i=0;i<menu.slots.size();i++)cells.add(access.read(i));
        var plan=MaterialRun.plan(permitted,cells,loaded.depot().capacity());
        if(!request.take() || plan.edits().isEmpty()){
            SourceDesk.report(p,request,plan,request.take());
            return;
        }
        if(!readyForMaterials(p) || now()>=request.expires() || !request.target().owns(menu.getContainer())
                || !SupplyRefill.valid(p,menu,pos,DepotTickets.MATERIAL_BARREL)){
            fail(p,"木桶或行程有变，未取料。");return;
        }
        var result=plan.apply(access);
        menu.broadcastChanges();
        if(result==Outcome.APPLIED)SourceDesk.report(p,request,plan,true);
        else if(result==Outcome.REVIEW){
            LogUtils.getLogger().error("Workshop material transfer interrupted, review both inventories");
            fail(p,"工坊取料中断，无法确认回滚，请先核对木桶和背包。");
        }else fail(p,"库存或槽位有变，已停止工坊取料。");
    }

    static int arm(ServerPlayer p,Lane lane,List<DepotPlan.Lot> lots){
        cancel(p);
        if(!allowed(p) || !JourneyDesk.clearHands(p))
            return fail(p,"发货需要开启行程与出发清单。先收队、取消补货并关好菜单，在生存或冒险模式操作。");
        if(lots.stream().noneMatch(l->l.send()>0))return fail(p,"主背包没有可发的余量。");
        var barrel=aim(p);
        if(barrel==null || !lane.accepts(barrel.name()))
            return fail(p,"请看向命名为「"+HUB+"」或「"+lane.address+"」的原版木桶。");
        int seconds=loaded.depot().seconds();
        tickets.arm(p.getUUID(),lane,barrel,lots,now(),seconds);
        p.sendSystemMessage(Component.literal("待交到「"+barrel.name()+"」 · "+seconds+" 秒内右键打开此桶才交货，换桶取消。")
            .append(action("取消","depot cancel")));
        return 1;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public static void contact(PlayerInteractEvent.RightClickBlock e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !pending(p))return;
        try{
            boolean ok=!e.isCanceled() && e.getHand()==InteractionHand.MAIN_HAND && e.getUseBlock()!=Event.Result.DENY
                && canInspect(p) && JourneyDesk.clearHands(p);
            tickets.click(p.getUUID(),ok?target(p,e.getPos()):null,now(),p.server.getTickCount());
            if(!pending(p))fail(p,"未点选原定木桶，已取消申请。");
        }catch(RuntimeException|LinkageError failure){cancel(p);fail(p,"无法确认木桶，申请取消。");}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void open(PlayerContainerEvent.Open e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !pending(p))return;
        var request=tickets.claim(p.getUUID(),dimension(p),now(),p.server.getTickCount());
        if(request==null){fail(p,"未从目标桶打开，申请已取消。");return;}
        try{
            var target=request.target();
            var pos=BlockPos.of(target.position());
            if(!(e.getContainer() instanceof ChestMenu menu) || !canInspect(p)
                || !target.owns(menu.getContainer()) || !SupplyRefill.valid(p,menu,pos,target.name())){
                fail(p,"容器、行程或菜单有变，未交接物品。");return;
            }
            if(request instanceof DepotTickets.Material material){
                receive(p,menu,pos,material);
                return;
            }
            if(request instanceof DepotTickets.Inspection inspection){
                var reader=new Access(p,menu,DepotInventory.all(loaded));
                var cells=new ArrayList<Cell>();
                for(int i=0;i<SLOTS*2;i++)cells.add(reader.read(i));
                var audit=DepotInventory.inspect(loaded,target.name(),loaded.depot().capacity(),cells);
                if(inspection.batch()!=null){
                    BatchDesk.show(p,menu,target,inspection.batch(),audit,cells,now());
                    return;
                }
                if(inspection.task()!=null){
                    TaskDesk.show(p,menu,target,inspection.task(),audit,cells,now());
                    return;
                }
                DepotDesk.report(p,target.name(),audit);
                StationDesk.show(p,menu,target.name(),inspection.trip(),audit,cells);
                return;
            }
            if(!(request instanceof DepotTickets.Ticket t) || !allowed(p)){
                fail(p,"行程或补货状态已改变，未发货。");return;
            }
            var access=new Access(p,menu,t.lane().stock(loaded));
            var snapshot=new ArrayList<Cell>();
            for(int i=0;i<SLOTS*2;i++)snapshot.add(access.read(i));
            var plan=DepotPlan.deliver(t.lots(),snapshot);
            if(!allowed(p) || !target.owns(menu.getContainer()) || !SupplyRefill.valid(p,menu,pos,target.name())){
                fail(p,"发货前复核失败，库存未动。");return;
            }
            var result=plan.apply(access);
            menu.broadcastChanges();
            if(result==Outcome.APPLIED){
                var text=Component.literal("已放入「"+target.name()+"」 "+plan.delivered()+" 件");
                if(plan.changed()>0)text.append(" · 余量减少 "+plan.changed());
                if(plan.blocked()>0)text.append(" · 桶内放不下 "+plan.blocked());
                p.sendSystemMessage(text.append("。只核对入桶，后续运输请查收件端。"));
            }else if(result==Outcome.REVIEW){
                LogUtils.getLogger().error("Base dispatch interrupted, inventory review required");
                fail(p,"交接中断，无法确认回滚。请核对木桶和背包。");
            }else fail(p,"库存变化或槽位拒收，已停止发货。");
        }catch(RuntimeException|LinkageError failure){
            LogUtils.getLogger().warn("Base dispatch check interrupted",failure);
            fail(p,"检查中断，请核对木桶和背包。");
        }
    }

    static final class Goods {
        private final Set<String> ids=new HashSet<>();
        private final Map<String,ItemStack> samples=new HashMap<>();
        Goods(List<Good> goods){for(var g:goods)ids.add(g.id());}
        Cell classify(ItemStack stack){
            if(stack.isEmpty())return Cell.EMPTY;
            String id=SilentParts.key(stack);
            return ids.contains(id)?plain(stack,id):Cell.BLOCKED;
        }
        Cell plain(ItemStack stack,String id){
            if(stack.getTag()!=null || stack.getCount()>stack.getMaxStackSize() ||
                stack.getMaxStackSize()>64 || stack.save(new CompoundTag()).contains("ForgeCaps"))return Cell.BLOCKED;
            var sample=samples.computeIfAbsent(id,ForgeGuide::sample);
            if(sample.isEmpty() || !ItemStack.isSameItemSameTags(sample,stack))return Cell.BLOCKED;
            return new Cell(id,Kind.GOODS,stack.getCount(),stack.getMaxStackSize());
        }
    }
    // Dispatch deliberately excludes the hotbar. Incoming workshop materials may fill all 36 player slots.
    static boolean accessible(int slot,boolean receiving){
        return slot>=0 && slot<(receiving?MaterialRun.MENU_SIZE:2*SLOTS);
    }
    private record Access(ServerPlayer player,ChestMenu menu,Goods goods,boolean receiving) implements Slots {
        Access(ServerPlayer p,ChestMenu menu,List<Good> goods){this(p,menu,new Goods(goods),false);}
        public Cell read(int slot){
            if(!accessible(slot,receiving) || player.containerMenu!=menu)throw new IllegalStateException();
            var s=menu.getSlot(slot);
            return s.mayPickup(player)?goods.classify(s.getItem()):Cell.BLOCKED;
        }
        public void write(int slot,Cell cell){
            if(!accessible(slot,receiving) || player.containerMenu!=menu)throw new IllegalStateException();
            var s=menu.getSlot(slot);
            var stack=cell.equals(Cell.EMPTY)?ItemStack.EMPTY:goods.samples.get(cell.id()).copyWithCount(cell.count());
            if(!s.mayPickup(player) || !stack.isEmpty() && (!s.mayPlace(stack)||s.getMaxStackSize(stack)<stack.getCount()))
                throw new IllegalStateException("Slot changed");
            s.set(stack);
        }
    }
}
