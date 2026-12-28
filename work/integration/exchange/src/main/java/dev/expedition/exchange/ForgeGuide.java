package dev.expedition.exchange;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;

/** On-demand bill for one new set, never an automatic selection from the player's inventory. */
final class ForgeGuide {
    static final String INGOT="enigmaticlegacy:etherium_ingot";
    record Part(String slot,String cells,String supply,String spare){
        String item(){return "enigmaticlegacy:etherium_"+slot;}
        int cost(){return (int)cells.chars().filter(c->c=='X').count();}
    }
    static final List<Part> PARTS=List.of(
        new Part("helmet","XXXXYX","create:precision_mechanism","enigmaticlegacy:ocean_stone"),
        new Part("chestplate","XYXXXXXXX","silentgear:tyrian_steel_ingot","enigmaticlegacy:golem_heart"),
        new Part("leggings","XXXXYXX X","silentgear:crimson_steel_ingot","enigmaticlegacy:blazing_core"),
        new Part("boots","X XXYX","create:sturdy_sheet","enigmaticlegacy:void_pearl"));
    enum Pick { INDUSTRY, SPARE, KEEP_ONLY, MISSING }
    static Pick suggest(int supply,int spare,boolean repair){
        if(supply>(repair?1:0))return Pick.INDUSTRY;
        if(spare>1)return Pick.SPARE;
        if(supply+spare>0)return Pick.KEEP_ONLY;
        return Pick.MISSING;
    }
    private static ItemStack sample(String id){return Exchange.stack(new Catalog.Bundle(id,1));}
    private static int count(ServerPlayer p,Ingredient ingredient,ItemStack type){
        int count=0;
        for(var stack:p.getInventory().items)
            if(!stack.isEmpty() && stack.is(type.getItem()) && ingredient.test(stack))count+=stack.getCount();
        return count;
    }
    private record Bill(Part part,ItemStack product,ItemStack supply,ItemStack spare,int ingots,int stock,int relics){}
    private static Bill check(ServerPlayer p,Part part){
        var entry=p.server.getRecipeManager().byKey(ResourceLocation.parse(part.item())).orElse(null);
        if(!(entry instanceof ShapedRecipe shaped) || shaped.getWidth()!=3)return null;
        var grid=shaped.getIngredients();
        if(grid.size()!=part.cells().length())return null;
        var product=shaped.getResultItem(p.server.registryAccess());
        var supply=sample(part.supply());
        var spare=sample(part.spare());
        var metal=sample(INGOT);
        if(product.isEmpty() || product.getCount()!=1 || !product.is(sample(part.item()).getItem())
            || metal.isEmpty() || supply.isEmpty() || spare.isEmpty())return null;
        for(int i=0;i<grid.size();i++){
            var cell=grid.get(i);
            switch(part.cells().charAt(i)){
                case 'X' -> { if(!cell.test(metal) || cell.getItems().length!=1)return null; }
                case 'Y' -> {
                    if(!cell.test(supply) || !cell.test(spare) || cell.test(metal) || cell.getItems().length!=2)return null;
                    for(var example:List.of(supply.copy(),spare.copy())){
                        example.getOrCreateTag().putString("SGear_Grade","S");
                        if(cell.test(example))return null;
                    }
                }
                default -> { if(!cell.isEmpty())return null; }
            }
        }
        var gate=grid.get(part.cells().indexOf('Y'));
        return new Bill(part,product,supply,spare,count(p,grid.get(part.cells().indexOf('X')),metal),
            count(p,gate,supply),count(p,gate,spare));
    }
    static boolean available(ServerPlayer player){
        return PARTS.stream().anyMatch(part->check(player,part)!=null);
    }
    static int show(ServerPlayer p){
        int need=0,available=Integer.MAX_VALUE,known=0,blocked=0,reserved=0;
        for(var part:PARTS){
            var bill=check(p,part);
            if(bill==null)continue; // disabled or replaced by another pack
            need+=part.cost(); known++;
            available=Math.min(available,bill.ingots());
            boolean repair=Exchange.loaded.service().targets().containsKey(part.item()) && part.slot().equals("helmet");
            var pick=suggest(bill.stock(),bill.relics(),repair);
            if(pick==Pick.MISSING)blocked++;
            if(pick==Pick.KEEP_ONLY)reserved++;
            p.sendSystemMessage(Component.empty().append(bill.product().getHoverName()).append(" · "+part.cost()+" 锭 + ")
                .append(bill.supply().getHoverName()).append(" ×"+bill.stock()+" 或 ")
                .append(bill.spare().getHoverName()).append(" ×"+bill.relics()+" · ").append(switch(pick){
                    case INDUSTRY -> "建议用工业件";
                    case SPARE -> "可用多余法石";
                    case KEEP_ONLY -> repair && bill.stock()==1?"会动用维修储备":"会用掉唯一法石";
                    case MISSING -> "缺辅料";
                }));
        }
        if(known==0)return Exchange.fail(p,"当前没有可核对的以太双选配方。");
        String scope=known==PARTS.size()?"新制整套":"仅核对到 "+known+" 件";
        p.sendSystemMessage(Component.literal(scope+" · 共需 "+need+" 锭，主背包有 "+available+"，还缺 "+Math.max(0,need-available)
            +"。缺辅料 "+blocked+" 件，需动用保留材料 "+reserved+" 件。"));
        p.sendSystemMessage(Component.literal("数量为主背包可用库存，每件辅料只用 1 个。建议留首枚法石，启用维修时留 1 个精密构件。"));
        return 1;
    }

    static Part partFor(String target){
        for(var part:PARTS)if(part.item().equals(target))return part;
        return null;
    }

    // Only offer a spare stone for a large repair. Never turn a nearly new piece into a relic sink.
    static Maintenance.Rule restoration(String target,String stone,Maintenance.Rule ordinary,int max,int damage){
        var part=partFor(target);
        if(part==null || !part.spare().equals(stone) || ordinary==null
                || !ordinary.material().equals("create:precision_mechanism") || max<10 || damage>max
                || damage<Math.min(576,((long)max*30+99)/100))return null;
        return new Maintenance.Rule(stone,50,960,8,1);
    }
    static Maintenance.Rule repair(ServerPlayer p,ItemStack gear,ItemStack material,Maintenance.Rule base){
        String id=CareerOrders.id(gear);
        var rule=restoration(id,CareerOrders.id(material),base,gear.getMaxDamage(),gear.getDamageValue());
        if(rule==null || !ItemStack.isSameItemSameTags(material,sample(rule.material()))
            || gear.getItem().isValidRepairItem(gear,material))return null;
        return check(p,partFor(id))!=null?rule:null;
    }
    static void compare(ServerPlayer p,ItemStack gear,Maintenance.Rule base,int prior){
        var part=partFor(CareerOrders.id(gear));
        if(part==null)return;
        var stone=p.getOffhandItem();
        if(stone.isEmpty() || !part.spare().equals(CareerOrders.id(stone))){
            var sample=sample(part.spare());
            if(!sample.isEmpty() && check(p,part)!=null)
                p.sendSystemMessage(Component.literal("大修可在副手放").append(sample.getHoverName()).append("比较。仅估价，建议保留首件。"));
            return;
        }
        var rule=repair(p,gear,stone,base);
        int max=gear.getMaxDamage(),damage=gear.getDamageValue();
        var quote=rule==null?null:rule.quote(max,damage,stone.getCount(),prior);
        if(quote==null){
            p.sendSystemMessage(Component.literal("法石暂不可用于大修。请检查配方、附加数据和费用。损耗需达 30% 或 576 点。"));
            return;
        }
        var alternative=WorkshopCare.restore(base,max,quote.restored(),prior);
        var message=Component.literal("消耗 ").append(stone.getHoverName()).append(" ×1 恢复 "+quote.restored()+" 点 · ")
            .append(ServiceAnvil.fee(p,quote.cost()));
        if(alternative!=null)message.append("。普通方案补足这段耐久需 "+alternative.units()+" 个精密构件。");
        p.sendSystemMessage(message);
    }
    private ForgeGuide(){}
}
