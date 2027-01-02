package dev.expedition.exchange;

import java.util.*;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static net.minecraft.commands.Commands.literal;
import static dev.expedition.exchange.Exchange.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.RefillPlan.*;
import static dev.expedition.exchange.TravelRecord.Focus;
import static dev.expedition.exchange.JourneyBook.Stock;

/** Refill the actual opener only. No link to a team, remote block lookup or capability transfer. */
public final class SupplyRefill {
    private SupplyRefill(){}
    private static final RefillRequests requests=new RefillRequests();
    private static final String BARREL="远征补给";
    private static final int SOURCE=27;
    static void reset(){requests.reset();DepotTransfer.reset();AtlasDesk.pending.reset();}
    private static long now(){return System.nanoTime()/1_000_000L;}
    static boolean pending(ServerPlayer p){return requests.pending(p.getUUID(),now());}
    static void disarm(ServerPlayer p){requests.clear(p.getUUID());DepotTransfer.forget(p);AtlasDesk.pending.forget(p.getUUID());}
    private static void remove(PlayerEvent e){if(e.getEntity() instanceof ServerPlayer p)disarm(p);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){remove(e);}
    @SubscribeEvent public static void respawn(PlayerEvent.PlayerRespawnEvent e){remove(e);}
    @SubscribeEvent public static void travel(PlayerEvent.PlayerChangedDimensionEvent e){remove(e);}
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void death(LivingDeathEvent e){
        if(e.getEntity() instanceof ServerPlayer p)disarm(p);
    }
    static LiteralArgumentBuilder<CommandSourceStack> route(Mode mode,boolean extended){
        var root=literal("refill").executes(c->arm(c.getSource().getPlayerOrException(),mode,extended));
        for(var f:Focus.values())if(f.available(mode,true,true,true))
            root.then(literal(f.key()).executes(c->goal(c.getSource().getPlayerOrException(),mode,extended,f,false))
                .then(literal("full").executes(c->goal(c.getSource().getPlayerOrException(),mode,extended,f,true))));
        return root;
    }
    static int cancel(ServerPlayer p){
        disarm(p);
        p.sendSystemMessage(Component.literal("已关闭本次开箱补货。"));
        return 1;
    }
    private static int arm(ServerPlayer p,Mode mode,boolean extended){
        if(!JourneyLog.eligible(p) || p.getAbilities().instabuild || !JourneyDesk.clearHands(p))
            return fail(p,"请在生存或冒险模式下关闭菜单、收好物品再开启补货");
        DepotTransfer.cancel(p);
        int seconds=loaded.refillSeconds();
        requests.arm(p.getUUID(),mode,extended,now(),seconds);
        p.sendSystemMessage(Component.literal(DepartureDesk.title(mode)+(extended?"长途":"短途")
            +" · "+seconds+" 秒内亲手打开本人的末影箱或命名「"+BARREL+"」的木桶，开箱时按穿戴和随身缺口补一次。")
            .append(action("取消补货","trip unarm")));
        return 1;
    }
    static Stock demand(ServerPlayer p,Mode mode,boolean extended,Focus focus,boolean full,DepartureBag bag,JourneySlip slip){
        if(!PackingDesk.enabled() || !TripCrew.enabled() || !TravelDesk.accepts(mode,focus))
            throw new IllegalArgumentException("Unavailable goal");
        var plan=PackingPlan.inspect(p,mode,extended,focus);
        var supply=HaulBag.supplies(p,plan,bag);
        if(slip==null)return supply.gaps(full);
        var route=slip.resolve(ledger(p),p.getUUID());
        Catalog.require(route.focus()==focus && route.trip().extended()==extended,"Different journey");
        return JourneyBalance.plan(route.trip(),bag,supply).quick();
    }
    static int quoted(ServerPlayer p,String code){
        disarm(p);
        if(!JourneyLog.eligible(p))return fail(p,"当前不能开启补货");
        try{
            var slip=JourneySlip.parse(code);
            var route=slip.resolve(ledger(p),p.getUUID());
            return goal(p,route.trip().mode(),route.trip().extended(),route.focus(),false,slip);
        }catch(RuntimeException invalid){
            return fail(p,"此行程已变化，请重新查看途中余量或上次收获。");
        }
    }
    static int receive(ServerPlayer p,UUID delivery,JourneySlip slip){
        if(!TransitDesk.enabled() || !slip.closed())return fail(p,"请重新核对返程记录。");
        var route=slip.resolve(ledger(p),p.getUUID());
        ReturnOrder.requireCurrent(ledger(p),p.getUUID(),delivery);
        return goal(p,route.trip().mode(),route.trip().extended(),route.focus(),false,slip,delivery);
    }
    private static Stock reserved(ServerPlayer p,JourneySlip slip,UUID delivery,Stock quick){
        if(!TransitDesk.enabled()){
            Catalog.require(delivery==null,"Delivery disabled");
            return quick;
        }
        return ReturnOrder.limit(ledger(p),p.getUUID(),slip,delivery,quick);
    }
    private static int goal(ServerPlayer p,Mode mode,boolean extended,Focus focus,boolean full){
        return goal(p,mode,extended,focus,full,null);
    }
    private static int goal(ServerPlayer p,Mode mode,boolean extended,Focus focus,boolean full,JourneySlip slip){
        return goal(p,mode,extended,focus,full,slip,null);
    }
    private static int goal(ServerPlayer p,Mode mode,boolean extended,Focus focus,boolean full,JourneySlip slip,UUID delivery){
        disarm(p);
        if(!JourneyLog.eligible(p) || p.getAbilities().instabuild || !JourneyDesk.clearHands(p))
            return fail(p,"请在生存或冒险模式下关闭菜单、收好物品再开启补货");
        try{
            var id=p.getUUID();
            var trip=ResupplyIntent.active(ledger(p),id,mode,extended,focus);
            var need=demand(p,mode,extended,focus,full,DepartureBag.personal(p,mode),slip);
            if(slip!=null){
                need=reserved(p,slip,delivery,need);
                need=slip.limit(need);
                if(need.empty()){
                    p.sendSystemMessage(Component.literal("这张清单已无可快补的缺口。").append(action("重查",slip.closed()?"trip log":"trip status")));
                    return 1;
                }
            }
            if(need.empty()){
                p.sendSystemMessage(Component.literal(full?"成品已齐，无需补货。":"现货和随身可制量已够，无需从箱内补货。")
                    .append(action("查生产",TripCrew.key(mode,extended)+" line "+focus.key())));
                return 1;
            }
            int seconds=loaded.refillSeconds();
            var intent=new ResupplyIntent(id,trip,mode,extended,focus,full,need,slip,delivery);
            requests.arm(id,mode,extended,now(),seconds,intent);
            if(delivery!=null){
                p.sendSystemMessage(Component.literal(seconds+" 秒内亲自打开「"+BARREL+"」木桶，按实收销单，最多 "+ResupplyPlan.list(need)+"。")
                    .append(action("暂停收货","trip unarm")));
                return 1;
            }
            p.sendSystemMessage(Component.literal(DepartureDesk.title(mode)+(extended?"长途":"短途")+" · "+focus.title+
                (full?" · 直接补成品":" · 扣除可制量")+"，最多取 "+ResupplyPlan.list(need)+"。")
                .append(action("取消补货","trip unarm")));
            p.sendSystemMessage(Component.literal(seconds+" 秒内亲手打开自己的末影箱或「"+BARREL+"」木桶。按开箱时缺口只补一次，供液待定的行粮仍按缺少计算。"));
            return 1;
        }catch(RuntimeException | LinkageError invalid){
            LogUtils.getLogger().debug("Cannot verify personal resupply",invalid);
            return fail(p,"请核对当前行程重点、记录和背包。未开启补货。");
        }
    }
    private static void report(ServerPlayer p,RefillRequests.Request request,RefillPlan plan,Stock over){
        var intent=request.intent();
        var text=Component.literal(plan.moved.empty()?"本次未取物品":"已补入 "+ResupplyPlan.list(plan.moved));
        if(!plan.unavailable.empty())text.append(" · 箱内合用成品不足 "+ResupplyPlan.list(plan.unavailable));
        if(!plan.noSpace.empty())text.append(" · 无可用背包位 "+ResupplyPlan.list(plan.noSpace));
        if(!over.empty())text.append(" · 超出原定数量未取 "+ResupplyPlan.list(over));
        var key=TripCrew.key(request.mode(),request.extended());
        if(TripCrew.enabled())text.append(action("关箱查生产",key+" line"+(intent==null?"":" "+intent.focus().key())));
        p.sendSystemMessage(text.append(action(intent==null?"核对":"关箱查行装",intent==null?key:key+" check "+intent.focus().key())));
    }
    private static String dimension(ServerPlayer p){return p.level().dimension().location().toString();}
    private static boolean named(BarrelBlockEntity barrel){
        var name=barrel.getCustomName();
        return barrel.getClass()==BarrelBlockEntity.class && name!=null && BARREL.equals(name.getString());
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void contact(PlayerInteractEvent.RightClickBlock e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !pending(p))return;
        requests.click(p.getUUID(),now(),null);
        if(e.getHand()!=InteractionHand.MAIN_HAND || e.getUseBlock()==Event.Result.DENY
            || !JourneyLog.eligible(p) || p.getAbilities().instabuild || !JourneyDesk.clearHands(p))return;
        var pos=e.getPos();
        if(!pos.closerToCenterThan(p.position(),6) || !p.level().hasChunkAt(pos))return;
        var be=p.level().getBlockEntity(pos);
        if(be instanceof BarrelBlockEntity barrel){
            if(!named(barrel) || barrel.saveWithoutMetadata().contains("LootTable"))return;
        }else if(be==null || be.getClass()!=EnderChestBlockEntity.class)return;
        requests.click(p.getUUID(),now(),new RefillRequests.Click(dimension(p),pos.asLong(),p.server.getTickCount()));
    }
    private static boolean valid(ServerPlayer p,ChestMenu menu,BlockPos pos){
        return valid(p,menu,pos,null);
    }
    // A named delivery can never fall through to a personal ender chest.
    static boolean valid(ServerPlayer p,ChestMenu menu,BlockPos pos,String delivery){
        if(p.containerMenu!=menu || menu.getClass()!=ChestMenu.class || !menu.getCarried().isEmpty()
            || menu.slots.size()!=SOURCE+36 || !p.level().hasChunkAt(pos)
            || !pos.closerToCenterThan(p.position(),6) || !menu.stillValid(p))return false;
        var be=p.level().getBlockEntity(pos);
        var inv=menu.getContainer();
        if(be==null || be.isRemoved() || inv.getContainerSize()!=SOURCE)return false;
        if(be instanceof BarrelBlockEntity barrel){
            if(inv!=barrel || barrel.getClass()!=BarrelBlockEntity.class || !barrel.canOpen(p)
                    || barrel.saveWithoutMetadata().contains("LootTable"))return false;
            if(delivery==null){
                if(!named(barrel))return false;
            }else if(!barrel.hasCustomName() || !delivery.equals(barrel.getCustomName().getString()))return false;
        }else if(delivery!=null || be.getClass()!=EnderChestBlockEntity.class || inv!=p.getEnderChestInventory()
            || inv.getClass()!=PlayerEnderChestContainer.class
            || !p.getEnderChestInventory().isActiveChest((EnderChestBlockEntity)be))return false;
        for(int i=0;i<menu.slots.size();i++){
            var slot=menu.getSlot(i);
            int expected=i<SOURCE?i:(i-SOURCE+9)%36;
            if(slot.getClass()!=Slot.class || !slot.isActive() || slot.getContainerSlot()!=expected
                || slot.container!=(i<SOURCE?inv:p.getInventory()))return false;
        }
        return true;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void open(PlayerContainerEvent.Open e){
        if(!(e.getEntity() instanceof ServerPlayer p) || !pending(p))return;
        var click=requests.opened(p.getUUID(),now(),dimension(p),p.server.getTickCount());
        if(click==null || !(e.getContainer() instanceof ChestMenu menu) || !JourneyLog.eligible(p)
            || p.getAbilities().instabuild)return;
        var pos=BlockPos.of(click.position());
        var request=requests.claim(p.getUUID(),now());
        if(request==null)return;
        try{
            if(!valid(p,menu,pos)){fail(p,"容器或菜单已变化，未补货");return;}
            var mode=request.mode();
            var bag=new DepartureBag(p,mode==Mode.DIVE);
            if(bag.skipped!=0){fail(p,"背包存在未能核实的物品，已停用本次补货");return;}
            var intent=request.intent();
            Stock current;
            if(intent==null)current=bag.target(mode,request.extended()).missing(JourneyLog.stock(bag,mode));
            else{
                intent.check(ledger(p),p.getUUID());
                if(intent.delivery()!=null && !valid(p,menu,pos,BARREL)){
                    fail(p,"收货仅限「远征补给」木桶。未取货，余单保留。");return;
                }
                current=demand(p,mode,request.extended(),intent.focus(),intent.full(),bag,intent.slip());
                current=reserved(p,intent.slip(),intent.delivery(),current);
            }
            var need=intent==null?current:intent.limit(current);
            if(need.empty()){
                if(intent!=null && intent.slip()!=null){
                    p.sendSystemMessage(Component.literal("没有仍需快补的原定物资，未取货。")
                        .append(action("关箱重查",intent.slip().closed()?"trip log":"trip status")));
                    return;
                }
                p.sendSystemMessage(Component.literal(current.empty()?"按当前方案已无需从箱内补货。":"缺口种类已变化，请关箱重新确认。"));
                return;
            }
            var access=new Access(p,menu,mode);
            var cells=new ArrayList<Cell>();
            for(int i=0;i<menu.slots.size();i++)cells.add(access.read(i));
            var plan=RefillPlan.build(cells,SOURCE,need,mode==Mode.DIVE);
            if(plan.moved.empty()){
                if(intent!=null && intent.delivery()!=null)
                    p.sendSystemMessage(Component.literal(plan.noSpace.empty()?"还没有合用的到货，请先拆包，余单保留。":"背包已满，余单保留。")
                        .append(action("关箱查余单","trip log")));
                else report(p,request,plan,current.missing(need));
                return;
            }
            if(!valid(p,menu,pos)){fail(p,"容器已变化，未补货");return;}
            var data=ledger(p);
            if(intent!=null)intent.check(data,p.getUUID());
            JourneyBook live;
            try{live=JourneyBook.get(data,p.getUUID(),false);}
            catch(RuntimeException invalid){fail(p,"行程记录异常，已取消本次补货");return;}
            // Prepare the personal accounting change first; publish it only after both sides match.
            var receipt=live==null?null:live.refill(plan.withdrawals()).write();
            var delivery=intent==null || intent.delivery()==null?null:
                ReturnOrder.Change.prepare(data,p.getUUID(),intent.delivery(),plan.moved);
            var result=plan.apply(access);
            boolean settled=delivery!=null && delivery.publish(data,result);
            if(result==Outcome.APPLIED && receipt!=null)data.put(JourneyBook.LIVE,receipt);
            menu.broadcastChanges();
            if(result==Outcome.APPLIED){
                if(delivery!=null){
                    String next=!settled?"余单已变，请核对实收数量":delivery.next()==null?"这批已收齐":
                        "余单 "+ResupplyPlan.list(delivery.next().left());
                    if(!plan.noSpace.empty())next+=" · 先腾背包空位";
                    p.sendSystemMessage(Component.literal("已收 "+ResupplyPlan.list(plan.moved)+" · "+next)
                        .append(action("关箱查返程","trip log")));
                }else report(p,request,plan,current.missing(need));
            }else if(result==Outcome.REVIEW){
                LogUtils.getLogger().error("Expedition supply transfer needs manual inventory review");
                fail(p,"补货中断，无法确认回滚。请先核对容器和背包。");
            }else fail(p,"库存已变动或未接受交接，本次补货已取消");
        }catch(IllegalArgumentException changed){
            fail(p,"行程或物资记录已变化，已结束本次补货，请关箱核对。");
        }catch(RuntimeException | LinkageError incompatible){
            LogUtils.getLogger().warn("Expedition supply check interrupted",incompatible);
            fail(p,"补货检查中断，请核对容器和背包。");
        }
    }

    private static final class Access implements Slots {
        final ServerPlayer player;
        final ChestMenu menu;
        final Mode mode;
        final Map<String,ItemStack> samples=new HashMap<>();
        Access(ServerPlayer p,ChestMenu menu,Mode mode){this.player=p;this.menu=menu;this.mode=mode;}
        Kind kind(ItemStack s,String id){
            if(id.startsWith("minecraft:")){
                if(DepartureLights.WET.contains(id.substring(10)))return Kind.WET;
                if(DepartureLights.DRY.contains(id.substring(10)))return Kind.DRY;
            }
            if(loaded.rations()){
                var r=FieldRation.valueOf(mode.name());
                if(id.equals(r.item) && CampMeal.matches(r,s.copy(),player))return Kind.MEAL;
            }
            if(loaded.finds() && id.equals(FieldFind.valueOf(mode.name()).item) && s.getMaxStackSize()==16)
                return Kind.POWDER;
            return null;
        }
        @Override public Cell read(int i){
            if(player.containerMenu!=menu)throw new IllegalStateException("Menu changed");
            var slot=menu.getSlot(i);
            if(i>=SOURCE && slot.getContainerSlot()==player.getInventory().selected && !slot.hasItem())return Cell.BLOCKED;
            var stack=slot.getItem();
            if(stack.isEmpty())return Cell.EMPTY;
            if(stack.getTag()!=null || stack.getCount()>64 || stack.getCount()>stack.getMaxStackSize()
                || (i<SOURCE && !slot.mayPickup(player)))return Cell.BLOCKED;
            var id=SilentParts.key(stack);
            var kind=kind(stack,id);
            if(kind==null || stack.save(new CompoundTag()).contains("ForgeCaps"))return Cell.BLOCKED;
            var sample=samples.computeIfAbsent(id,k->stack.copyWithCount(1));
            if(!ItemStack.isSameItemSameTags(sample,stack))return Cell.BLOCKED;
            return new Cell(id,kind,stack.getCount(),stack.getMaxStackSize());
        }
        @Override public void write(int i,Cell next){
            var slot=menu.getSlot(i);
            var result=next.equals(Cell.EMPTY)?ItemStack.EMPTY:samples.get(next.id()).copyWithCount(next.count());
            if(player.containerMenu!=menu || !slot.mayPickup(player)
                || !result.isEmpty() && (!slot.mayPlace(result) || slot.getMaxStackSize(result)<result.getCount()))
                throw new IllegalStateException("Slot unavailable");
            slot.set(result);
        }
    }
}
