package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.Ingredient;
import static dev.expedition.exchange.Weaves.Quality;
import static dev.expedition.exchange.RepairRoster.*;

/** All mod queries are against copies taken for one command. No automatic purchases or repairs. */
final class RepairShelf {
    final Map<Supply,Integer> counts=new LinkedHashMap<>();
    final Map<Supply,ItemStack> samples=new LinkedHashMap<>();
    final Map<String,GearOutcome.Tariff> tariffs=new HashMap<>();
    final List<Job> jobs=new ArrayList<>();
    final List<String> notes=new ArrayList<>();
    final Map<String,String> details=new LinkedHashMap<>();
    final List<String> intact=new ArrayList<>();
    private final boolean mix;
    private final ServerPlayer player;
    boolean silent;
    private int skipped;

    RepairShelf(ServerPlayer p,boolean mix){
        this(p,mix,null);
    }
    RepairShelf(ServerPlayer p,boolean mix,LoadoutFrame<ItemStack> frame){
        this.mix=mix;
        player=p;
        List<ItemStack> items=frame==null?p.getInventory().items:frame.bag();
        var seen=Collections.newSetFromMap(new IdentityHashMap<ItemStack,Boolean>());
        for(int i=0;i<Math.min(36,items.size());i++){
            var stack=items.get(i);
            if(stack.isEmpty() || !seen.add(stack))continue;
            try {if(RepairWatch.safe(stack))supply(stack.copy(),i);else skipped++;}
            catch(RuntimeException bad){skipped++;}
        }
        for(var slot:RepairWatch.SLOTS){
            var stack=frame==null?p.getItemBySlot(slot):frame.at(slot);
            if(stack.isEmpty())continue;
            String place=RepairWatch.place(slot);
            try {
                if(!RepairWatch.safe(stack)){notes.add(place+" 数据过大，未计");continue;}
                var item=stack.copy();
                var wear=RepairWatch.inspect(item);
                if(wear==null){
                    if(item.isDamageableItem())notes.add(place+" 耐久异常，未计");
                    continue;
                }
                if(wear.damage()==0){intact.add(place);continue;}
                var routes=new ArrayList<Route>();
                if(wear.id().startsWith("silentgear:")){
                    if(SilentParts.accepts(wear.id()) && SilentParts.active()){
                        silent=true;
                        String info=GearRepair.roster(item,this,mix,routes);
                        if(!info.isEmpty())details.put(place,info);
                    }else details.put(place,"未接入寂静维修");
                }else{
                    var base=ServiceAnvil.match(player,item);
                    if(base!=null)industrial(place,item,wear,base,routes);
                    // Standard armour and tool ingredients only. Never guess other mod repair recipes.
                    if(base==null || mix)nativeRoutes(item,wear,routes,base!=null);
                }
                jobs.add(new Job(place,wear.max(),wear.damage(),routes));
            }catch(RuntimeException bad){notes.add(place+" 无法核验，未计");}
        }
        if(skipped>0)notes.add("跳过 "+skipped+" 个异常材料或数据过大的物品");
    }
    private void supply(ItemStack stack,int slot){
        var key=eligible(stack,slot,mix);
        if(key==null)return;
        samples.putIfAbsent(key,stack);
        counts.merge(key,stack.getCount(),Integer::sum);
    }
    // One classification for forecast, later inventory reading and anvil input.
    // Slot -1 is the right slot of an anvil, never a repair kit.
    static Supply eligible(ItemStack stack,int slot,boolean mix){
        if(stack.isEmpty() || stack.getCount()>Math.min(64,stack.getMaxStackSize()))return null;
        var id=SilentParts.key(stack);
        boolean kit=KitStorage.occupied(stack);
        if(kit)return slot>=0 && mix && stack.getCount()==1?new Supply(id,Quality.NONE,slot):null;
        var grade=GradedMarket.quality(stack.getTag());
        if(grade==null || !mix && grade!=Quality.NONE || stack.isDamageableItem() || stack.hasCraftingRemainingItem())return null;
        var canonical=ForgeGuide.sample(id);
        if(canonical.isEmpty())return null;
        if(grade!=Quality.NONE)canonical.getOrCreateTag().putString(GradedMarket.KEY,grade.name());
        return ItemStack.isSameItemSameTags(canonical,stack)?new Supply(id,grade,-1):null;
    }
    private void industrial(String place,ItemStack item,RepairWatch.Wear wear,Maintenance.Rule base,List<Route> routes){
        var normal=ForgeGuide.sample(base.material());
        var fee=ServiceAnvil.care(item,0);
        if(normal.isEmpty() || fee==null || item.getItem().isValidRepairItem(item,normal))return;
        int prior=fee.prior(),max=wear.max(),damage=wear.damage();
        var standard=ordinary(base,max,damage,prior);
        if(standard==null)return;
        tariffs.put(place,new GearOutcome.Tariff(base,prior));
        routes.add(new Route(standard));
        if(!mix)return;
        var part=ForgeGuide.partFor(wear.id());
        for(var entry:counts.entrySet()){
            var key=entry.getKey();
            if(key.kit())continue;
            boolean stone=part!=null && key.id().equals(part.spare()) && key.grade()==Quality.NONE;
            if(!stone && key.grade()==Quality.NONE)continue;
            var copy=samples.get(key).copy();
            var rule=stone?ForgeGuide.repair(player,item,copy,base):
                GradedCare.match(Exchange.catalog(),base,wear.id(),key.id(),key.grade());
            if(rule==null || item.getItem().isValidRepairItem(item,copy))continue;
            int limit=stone?1:Math.min(64,entry.getValue());
            for(int n=1;n<=limit;n++){
                var route=mixed(key,rule,n,base,max,damage,prior,stone);
                if(route==null)break;
                routes.add(route);
                if(route.steps().size()==1)break;
            }
        }
    }

    private void nativeRoutes(ItemStack item,RepairWatch.Wear wear,List<Route> routes,boolean optional){
        Ingredient ingredient;
        if(item.getItem() instanceof ArmorItem armor)ingredient=armor.getMaterial().getRepairIngredient();
        else if(item.getItem() instanceof TieredItem tool)ingredient=tool.getTier().getRepairIngredient();
        else if(item.is(Items.ELYTRA))ingredient=Ingredient.of(Items.PHANTOM_MEMBRANE);
        else if(item.is(Items.SHIELD))ingredient=Ingredient.of(net.minecraft.tags.ItemTags.PLANKS);
        else return;
        var ids=new HashSet<String>();
        for(var raw:ingredient.getItems()){
            if(raw.isEmpty() || !RepairWatch.safe(raw))continue;
            var id=SilentParts.key(raw);
            if(!ids.add(id))continue;
            if(ids.size()>64){notes.add("原生维修材料过多，仅比较前 64 种");break;}
            var key=Supply.plain(id);
            var part=ForgeGuide.sample(id);
            if(part.isEmpty() || part.isDamageableItem() || part.hasCraftingRemainingItem() || part.hasTag()
                    || !ingredient.test(part) || !item.getItem().isValidRepairItem(item,part))continue;
            var step=vanilla(key,wear.max(),wear.damage(),item.getBaseRepairCost(),part.getMaxStackSize());
            if(step==null)continue;
            int stock=counts.getOrDefault(key,0);
            if(optional && stock<step.units() || !optional && !routes.isEmpty() && stock==0)continue;
            routes.add(new Route(step));
        }
    }
}
