package dev.expedition.exchange;

import java.util.*;
import java.util.function.BiPredicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.resources.ResourceLocation;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.DepotTask.Purpose;

/** One first piece per task. A mixed bill states exactly what to collect before crafting. */
record WorkshopBatch(Set<String> carried,Set<MidRecipe> recipes,BiPredicate<String,String> accepts) {
    static final WorkshopBatch NONE=new WorkshopBatch(Set.of(),Set.of(),String::equals);
    WorkshopBatch {
        carried=Set.copyOf(carried);
        recipes=Set.copyOf(recipes);
    }
    static List<MidRecipe> methods(Purpose kind){
        return switch(kind){
            case CLOTH -> List.of(MidRecipe.CLOTH);
            case CASING -> List.of(MidRecipe.LOG,MidRecipe.WOOD);
            case TUBE -> List.of(MidRecipe.TUBE);
            case DRAWING -> List.of(MidRecipe.PRINT_KIT);
            default -> List.of();
        };
    }
    static boolean drawing(ItemStack stack){
        var tag=stack.getTag();
        return !stack.isEmpty()&&stack.getCount()<=Math.min(64,stack.getMaxStackSize())
            &&PRINT.equals(SilentParts.key(stack))&&RepairWatch.safe(stack)&&tag!=null&&tag.size()==1
            &&"components".equals(tag.getString("blueprint"))&&!stack.save(new CompoundTag()).contains("ForgeCaps");
    }
    static WorkshopBatch read(ServerPlayer p,List<DepotTask> tasks){
        var requested=EnumSet.noneOf(MidRecipe.class);
        for(var task:tasks)requested.addAll(methods(task.purpose()));
        if(requested.isEmpty())return NONE;
        var products=new HashSet<String>();
        var checks=new HashMap<String,Ingredient>();
        var valid=EnumSet.noneOf(MidRecipe.class);
        for(var m:requested){
            products.add(m.product);
            if(!MidProbe.valid(p,m))continue;
            var raw=p.server.getRecipeManager().byKey(ResourceLocation.parse(m.id)).orElse(null);
            if(raw==null||raw.getIngredients().size()!=m.cells.size())continue;
            for(int i=0;i<m.cells.size();i++)if(m.cells.get(i).startsWith("#"))
                checks.put(m.cells.get(i),raw.getIngredients().get(i));
            valid.add(m);
        }
        var held=new HashSet<String>();
        var index=new DepotTransfer.Goods(List.of());
        for(var bag:List.of(p.getInventory().items,p.getInventory().offhand))for(var stack:bag){
            if(stack.isEmpty())continue;
            String id=SilentParts.key(stack);
            if(!products.contains(id)||!RepairWatch.safe(stack))continue;
            if(PRINT.equals(id)?drawing(stack):index.plain(stack,id).kind()==RefillPlan.Kind.GOODS)held.add(id);
        }
        var samples=new HashMap<String,ItemStack>();
        return new WorkshopBatch(held,valid,(key,id)->{
            if(!key.startsWith("#"))return key.equals(id);
            var cell=checks.get(key);
            if(cell==null||PRINT.equals(id))return false;
            var s=samples.computeIfAbsent(id,ForgeGuide::sample);
            return !s.isEmpty()&&!s.hasCraftingRemainingItem()&&cell.test(s);
        });
    }
    void apply(StationPlan plan,Purpose kind){
        apply(plan,kind,null);
    }
    void apply(StationPlan plan,Purpose kind,StationSupply supply){
        var methods=methods(kind);
        String product=methods.get(0).product;
        var row=plan.row(StationPlan.Job.SHOP);
        row.title=kind.title;
        row.firstPiece=product;
        if(supply!=null)row.safety=supply.protectedItems();
        row.targets.put(product,1);
        if(carried.contains(product)){
            row.personal.put(product,1);
            row.notes.add("第一件已在身上，不占桶内材料。需要登记时拿到主背包。");
            return;
        }
        if(plan.draw(row,product,1)==0){
            row.notes.add("成品取到主背包后再核对，无需另制。");
            return;
        }
        // Prefer interchangeable fibers before exact meal wrapping. A planned product
        // never goes back into the pool, even if a later order uses that same ID.
        var bag=supply==null?Map.<String,Integer>of():supply.less(plan.usedEarlier);
        var union=new LinkedHashSet<>(new TreeSet<>(bag.keySet()));
        union.addAll(plan.remaining().keySet());
        var ids=new ArrayList<>(union);
        if(ids.remove(FieldRation.WRAP))ids.add(FieldRation.WRAP);
        BenchPlan.Bill<String> best=null;
        for(var method:methods)if(recipes.contains(method)){
            var slots=method.cells.stream().filter(k->!k.isEmpty()).toList();
            var bill=BenchPlan.combined(slots,ids,id->plan.left(id)+bag.getOrDefault(id,0),accepts);
            if(best==null||bill.missing().size()<best.missing().size())best=bill;
        }
        if(best==null){
            row.gap(product,1);
            row.notes.add("未核到原配方，先找成品。");
            return;
        }
        for(int i=0;i<ids.size();i++){
            String id=ids.get(i);
            int n=best.used().get(i);
            int held=Math.min(n,bag.getOrDefault(id,0));
            if(held>0)row.inBag.put(id,held);
            plan.hold(row,id,n-held);
        }
        if(best.ready()){
            row.make(switch(kind){
                case CLOTH -> "工作台织布";
                case CASING -> "对去皮木料使用黄铜锭";
                case DRAWING -> "工作台制组件蓝图";
                default -> "手制电子管";
            },product,1,0);
        }else{
            row.gap(product,1);
            row.replaces.put(product,1);
            for(String key:best.deficits()){
                // An exact known example keeps the manual hand-in compatible with the depot allowlist.
                var missing=key.equals(HEMP)&&accepts.test(key,FieldRation.WRAP)?FieldRation.WRAP:key;
                row.alternative.merge(missing,1,Integer::sum);
            }
        }
        if(kind==Purpose.DRAWING)row.notes.add("先查工程师装配台内有没有制作组件蓝图。");
        if(kind==Purpose.CLOTH)row.notes.add("麻纤维也能包行粮。合单时先选最急的一项。");
        if(!row.inBag.isEmpty() && !row.held.isEmpty())row.notes.add("取出桶内列出的用料，与背包留料合在一起再做。");
    }
}
