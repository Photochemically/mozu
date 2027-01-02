package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.AdvancementEvent.AdvancementProgressEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.WorkReceipt.*;
import static dev.expedition.exchange.Exchange.action;

/** One bounded, private comparison after confirming a bookmark. No machine, player or menu retained. */
public final class WorkFollow {
    private WorkFollow(){}
    private static final Map<UUID,Watch> ACTIVE=new HashMap<>();
    private static final class Watch {
        final SupplyJob job;
        final Window window;
        final Baseline baseline;
        final int planned,funded;
        int revision;
        boolean take,progress,dirty;
        Watch(ServerPlayer p,SupplyJob job,Window window,WorkOrder order){
            this.job=job;
            this.window=window;
            var first=order.best();
            Target target=Target.from(first);
            planned=first.planned();funded=first.batches();
            baseline=new Baseline(target,read(p,target),order.pending());
            revision=p.getInventory().getTimesChanged();
        }
    }
    static void reset(){ACTIVE.clear();}
    static void clear(ServerPlayer p){ACTIVE.remove(p.getUUID());}
    static int pause(ServerPlayer p){
        clear(p);
        p.sendSystemMessage(Component.literal("已暂停工坊核对，保留材料目标。").append(action("继续","trip next")));
        return 1;
    }
    static boolean tracking(ServerPlayer p,SupplyJob job){
        var w=ACTIVE.get(p.getUUID());
        return w!=null && w.job.equals(job);
    }
    static Component summary(ServerPlayer p){
        var watch=ACTIVE.get(p.getUUID());
        if(watch==null)return null;
        return Component.literal("正在核对 · "+watch.job.title()+" → ").append(MidDesk.name(watch.baseline.target().item()))
                .append(action("重查","trip next")).append(action("暂停","trip next pause"));
    }
    // Looking at a different bill is never consent to replace an existing goal.
    static void refresh(ServerPlayer p,SupplyJob job,WorkOrder order){
        var w=ACTIVE.get(p.getUUID());
        if(w==null || !job.equals(w.job))return;
        if(order.best()==null){clear(p);return;}
        if(w.baseline.target().equals(Target.from(order.best())) && w.baseline.pending().equals(order.pending())
                && w.planned==order.best().planned()&&w.funded==order.best().batches())return;
        clear(p);
        if(w.window.valid(now(p)))ACTIVE.put(p.getUUID(),new Watch(p,job,w.window,order));
    }
    static void begin(ServerPlayer p,SupplyJob job,WorkOrder order){
        boolean resumed=tracking(p,job);
        clear(p);
        if(order.best()==null || !JourneyLog.eligible(p))return;
        try{
            var watch=new Watch(p,job,Window.start(now(p)),order);
            ACTIVE.put(p.getUUID(),watch);
            if(!resumed)p.sendSystemMessage(Component.literal("收好物品后自动核对 · 最多 10 分钟或 8 次")
                    .append(action("暂停","trip next pause")));
        }catch(RuntimeException|LinkageError invalid){
            clear(p);
            p.sendSystemMessage(Component.literal("这次仅显示工序，可手动重查。"));
        }
    }
    private static long now(ServerPlayer p){return p.server.overworld().getGameTime();}
    private static boolean standard(ItemStack stack){
        return WorkshopPrices.plain(stack) && stack.getCount()<=Math.min(64,stack.getMaxStackSize());
    }
    // Count ordinary stacks across the player's own slots. Equipping or swapping hands is not a gain.
    private static Stock read(ServerPlayer p,Target target){
        var bag=p.getInventory();
        var feed=new HashMap<String,Integer>();
        var product=ForgeGuide.sample(target.item());
        if(product.isEmpty())throw new IllegalArgumentException("Missing product");
        int count=0;
        for(int slot=0;slot<bag.getContainerSize();slot++){
            var s=bag.getItem(slot);
            if(!standard(s))continue;
            if(ItemStack.isSameItemSameTags(product,s)){count+=s.getCount();continue;}
            String key=CareerOrders.id(s);
            if(!target.inputs().containsKey(key)){
                String match=null;
                for(var tag:target.inputs().keySet())if(tag.startsWith("#")
                        && s.is(TagKey.create(Registries.ITEM,ResourceLocation.parse(tag.substring(1))))){
                    if(match!=null){match=null;break;}
                    match=tag;
                }
                if(match==null)continue;
                key=match;
            }
            feed.merge(key,s.getCount(),Integer::sum);
        }
        return new Stock(count,feed);
    }
    private static void taken(PlayerEvent e,ItemStack out,Signal kind){
        if(ACTIVE.isEmpty() || !(e.getEntity() instanceof ServerPlayer p))return;
        var watch=ACTIVE.get(p.getUUID());
        if(watch==null)return;
        try{
            if(standard(out) && watch.baseline.target().accepts(kind,CareerOrders.id(out))){
                watch.take=true;
                watch.dirty=true;
            }
        }catch(RuntimeException|LinkageError incompatible){clear(p);}
    }
    @SubscribeEvent public static void crafted(PlayerEvent.ItemCraftedEvent e){taken(e,e.getCrafting(),Signal.CRAFT);}
    @SubscribeEvent public static void smelted(PlayerEvent.ItemSmeltedEvent e){taken(e,e.getSmelting(),Signal.SMELT);}
    @SubscribeEvent public static void progress(AdvancementProgressEvent e){
        if(ACTIVE.isEmpty() || !(e.getEntity() instanceof ServerPlayer p))return;
        var watch=ACTIVE.get(p.getUUID());
        if(watch==null || !watch.job.research())return;
        String id=e.getAdvancement().getId().toString();
        if(e.getProgressType()==AdvancementProgressEvent.ProgressType.REVOKE){
            if(id.startsWith(FieldPath.BASE))clear(p);
        }else if(watch.baseline.relevant(id,e.getCriterionName()))watch.progress=true;
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){forget(e);}
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e){forget(e);}
    @SubscribeEvent public static void clone(PlayerEvent.Clone e){forget(e);}
    private static void forget(PlayerEvent e){if(e.getEntity() instanceof ServerPlayer p)clear(p);}

    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent e){
        if(ACTIVE.isEmpty() || e.phase!=TickEvent.Phase.END || !(e.player instanceof ServerPlayer p))return;
        var w=ACTIVE.get(p.getUUID());
        if(w==null)return;
        try{
            if(!JourneyLog.eligible(p) || !w.window.valid(now(p))){clear(p);return;}
            int turn=Math.floorMod(p.tickCount+p.getId(),40);
            if(turn%10!=0)return;
            int revision=p.getInventory().getTimesChanged();
            // Periodic fallback for inventory writers which skip setChanged. Never poll the workshop.
            if(!due(turn,JourneyDesk.clearHands(p),revision!=w.revision || w.dirty || w.progress))return;
            w.revision=revision;
            w.dirty=false;
            var current=read(p,w.baseline.target());
            boolean take=w.take;
            w.take=false;
            if(!w.progress && !w.baseline.addedStock(current))return;
            w.progress=false;
            if(!w.job.equals(SupplyJob.read(Exchange.ledger(p),p.getUUID()))){clear(p);return;}
            advance(p,w,current,take);
        }catch(RuntimeException|LinkageError changed){
            clear(p);
            p.sendSystemMessage(Component.literal("工坊核对已暂停，请重查配方和材料目标。").append(action("查看","trip source")));
        }
    }

    // Called only after a relevant inventory increase or a targeted advancement notification.
    private static void advance(ServerPlayer p,Watch w,Stock current,boolean take){
        var order=new WorkOrder(WorkScan.inspect(p));
        var quote=SourceProbe.read(p,w.job,order);
        var check=w.baseline.compare(current,order.pending(),take);
        if(!check.changed())return;
        clear(p);
        var row=Component.empty().withStyle(ChatFormatting.AQUA);
        var target=w.baseline.target();
        if(check.gained()>0){
            row.append("随身净增 ").append(MidDesk.name(target.item())).append(" ×"+check.gained());
            if(w.planned>0){
                var delivery=Delivery.of(target,w.planned,w.funded,check,current);
                if(delivery.matched()>0)row.append((target.signal()==Signal.CRAFT?" · 合成":" · 熔炼")+"取件与 "+delivery.matched()+" 批用料相符");
                else if(take)row.append(" · 未核齐原计划用料");
                if(delivery.outstanding()>0)row.append(" · 原计划还差 "+delivery.outstanding()+" 件");
                if(delivery.excess()>0)row.append(" · 超出原计划 "+delivery.excess()+" 件");
                if(!delivery.remaining().isEmpty()){
                    var tip=Component.literal("本步原计划 "+delivery.wanted()+" 件。随身普通原料现有 ")
                            .append(MidDesk.bill(delivery.remaining())).append("。含预留，净增也可能来自转存或交易。");
                    row.append(MidDesk.hover(Component.literal("（余料）"),tip));
                }
            }
        }else if(check.supplied())row.append("所缺用料有补入");
        if(!check.registered().isEmpty()){
            if(!row.getSiblings().isEmpty())row.append(" · ");
            var labels=new StringJoiner("、");
            new TreeSet<>(check.registered()).forEach(k->labels.add(label(k)));
            row.append("研习已登记 "+labels);
        }
        var window=w.window.next();
        boolean fixed=check.gained()>0 && target.stopAfterGain(w.job);
        if(window.valid(now(p)) && continueAfter(w.job,target,check,order.best())){
            ACTIVE.put(p.getUUID(),new Watch(p,w.job,window,order));
            row.append(action("暂停","trip next pause"));
        }else if(fixed){
            row.append(" · 固定清单已停，避免重复制作");
            if(target.item().equals(ForgeProjects.EYE) && w.job.extra().equals("both"))
                row.append(action("接着查书架",SupplyJob.forge(w.job.scope(),"sight").command()+" next"));
            else row.append(action("补缺","forge fill source next"));
        }
        else if(order.best()!=null)row.append(action("继续","trip next"));
        boolean complete=WorkDesk.finished(w.job,order);
        if(complete || !check.registered().isEmpty())row.append(Exchange.researchReceipt(p,complete));
        if(w.job.research()&&(complete||!check.registered().isEmpty()
                ||check.gained()>0&&StudyUse.FINISHED.contains(target.item())))row.append(StudyUseDesk.link());
        if(SpendFollow.active(p))row.append(SpendView.link(p));
        if(!fixed && !complete)row.append(" · ").append(WorkDesk.brief(p,w.job,order,quote));
        p.sendSystemMessage(row);
    }
}
