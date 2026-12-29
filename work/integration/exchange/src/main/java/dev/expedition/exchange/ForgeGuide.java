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
    static ItemStack sample(String id){return Exchange.stack(new Catalog.Bundle(id,1));}
    static boolean matches(ServerPlayer p,Part part){
        var entry=p.server.getRecipeManager().byKey(ResourceLocation.parse(part.item())).orElse(null);
        if(!(entry instanceof ShapedRecipe shaped) || shaped.getWidth()!=3 ||
                shaped.getHeight()*3!=part.cells().length())return false;
        var grid=shaped.getIngredients();
        if(grid.size()!=part.cells().length())return false;
        var product=shaped.getResultItem(p.server.registryAccess());
        var supply=sample(part.supply());
        var spare=sample(part.spare());
        var metal=sample(INGOT);
        if(product.isEmpty() || product.getCount()!=1 || !product.is(sample(part.item()).getItem())
            || metal.isEmpty() || supply.isEmpty() || spare.isEmpty())return false;
        for(int i=0;i<grid.size();i++){
            var cell=grid.get(i);
            switch(part.cells().charAt(i)){
                case 'X' -> { if(!cell.test(metal) || cell.getItems().length!=1)return false; }
                case 'Y' -> {
                    if(!cell.test(supply) || !cell.test(spare) || cell.test(metal) || cell.getItems().length!=2)return false;
                    for(var example:List.of(supply.copy(),spare.copy())){
                        example.getOrCreateTag().putString("SGear_Grade","S");
                        if(cell.test(example))return false;
                    }
                }
                default -> { if(!cell.isEmpty())return false; }
            }
        }
        return true;
    }
    static boolean available(ServerPlayer player){
        return PARTS.stream().anyMatch(part->matches(player,part));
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
        return matches(p,partFor(id))?rule:null;
    }
    static void compare(ServerPlayer p,ItemStack gear,Maintenance.Rule base,int prior){
        var part=partFor(CareerOrders.id(gear));
        if(part==null)return;
        var stone=p.getOffhandItem();
        if(stone.isEmpty() || !part.spare().equals(CareerOrders.id(stone))){
            var sample=sample(part.spare());
            if(!sample.isEmpty() && matches(p,part))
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
        var full=WorkshopCare.restore(base,max,damage,prior);
        var rest=WorkshopCare.restore(base,max,damage-quote.restored(),prior);
        var message=Component.literal("消耗 ").append(stone.getHoverName()).append(" ×1 恢复 "+quote.restored()+" 点 · ")
            .append(ServiceAnvil.fee(p,quote.cost()));
        if(full!=null){
            int needed=rest==null?0:rest.units();
            message.append("。大修后"+(needed==0?"已修满":"再用 "+needed+" 个精密构件修满")
                +"，共省 "+(full.units()-needed)+" 个精密构件。");
        }
        p.sendSystemMessage(message);
        if(rest!=null)p.sendSystemMessage(Component.literal("后续常规维修 · ").append(ServiceAnvil.visits(p,rest)));
        if(stone.getCount()==1 && TradeDesk.count(p,stone)==0)
            p.sendSystemMessage(Component.literal("主背包没有另一枚同类普通法石。若要保留首枚，请用常规维修。"));
    }
    private ForgeGuide(){}
}
