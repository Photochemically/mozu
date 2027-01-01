package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidRecipe.*;
import static dev.expedition.exchange.MidPlan.*;

/** Read only on explicit request. No inventory capabilities, block entities or chunk tickets. */
final class MidProbe {
    private MidProbe(){}
    static final int RADIUS=3,HEIGHT=2;
    private static final Map<String,TagKey<Item>> TAG_KEYS=new HashMap<>();
    static {
        TAGS.keySet().forEach(key->TAG_KEYS.put(key,TagKey.create(Registries.ITEM,ResourceLocation.parse(key.substring(1)))));
    }

    static Stock read(ServerPlayer p,boolean food){
        var items=new HashMap<String,Integer>();
        var seen=new HashSet<String>();
        int stack=0;
        for(var bag:List.of(p.getInventory().items,p.getInventory().offhand))for(var s:bag){
            if(s.isEmpty() || s.getCount()>s.getMaxStackSize())continue;
            var key=SilentParts.key(s);
            if(EQUIPMENT.contains(key))seen.add(key);
            if(PRINT.equals(key) && s.hasTag() && "components".equals(s.getTag().getString("blueprint")))seen.add(PRINT);
            // Only count unmodified supplies. A fresh damageable item may carry a zero damage tag.
            if(s.hasTag() && !ItemStack.isSameItemSameTags(s,ForgeGuide.sample(key)))continue;
            int n=s.getCount();
            if(FABRIC_ID.equals(key))stack=Math.max(stack,n);
            items.merge(key,n,Integer::sum);
            // Exact hemp is reserved for hand meals before it can join the fabric tag.
            if(key.equals(FieldRation.WRAP))continue;
            String match=null;
            for(var tag:TAG_KEYS.entrySet())if(s.is(tag.getValue())){
                if(match!=null){match=null;break;} // ambiguous custom stock is never credited twice
                match=tag.getKey();
            }
            if(match!=null)items.merge(match,n,Integer::sum);
        }
        around(p,seen);
        var methods=EnumSet.noneOf(MidRecipe.class);
        for(var method:MidRecipe.values())if(valid(p,method))methods.add(method);
        var meals=new ArrayList<Meal>();
        var edible=EnumSet.noneOf(FieldRation.class);
        if(food)for(var ration:FieldRation.values()){
            if(!RationRecipes.food(p,ration))continue;
            edible.add(ration);
            for(var route:FieldRation.Route.values())if(RationRecipes.valid(p,ration,route))meals.add(new Meal(ration,route));
        }
        return new Stock(items,stack,seen,methods,meals,edible);
    }

    private static void around(ServerPlayer p,Set<String> seen){
        var level=p.serverLevel();
        var center=p.blockPosition();
        int x0=center.getX()-RADIUS,x1=center.getX()+RADIUS,z0=center.getZ()-RADIUS,z1=center.getZ()+RADIUS;
        int low=Math.max(level.getMinBuildHeight(),center.getY()-HEIGHT);
        int high=Math.min(level.getMaxBuildHeight()-1,center.getY()+HEIGHT);
        var pos=new BlockPos.MutableBlockPos();
        for(int cx=x0>>4;cx<=x1>>4;cx++)for(int cz=z0>>4;cz<=z1>>4;cz++){
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            if(chunk==null)continue;
            for(int x=Math.max(x0,cx<<4);x<=Math.min(x1,(cx<<4)+15);x++)
                for(int z=Math.max(z0,cz<<4);z<=Math.min(z1,(cz<<4)+15);z++)
                    for(int y=low;y<=high;y++){
                        var state=chunk.getBlockState(pos.set(x,y,z));
                        if(state.isAir())continue;
                        String key=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                        if(EQUIPMENT.contains(key))seen.add(key);
                    }
        }
    }

    private static boolean valid(ServerPlayer p,MidRecipe m){
        try {
            Recipe<?> r=p.server.getRecipeManager().byKey(ResourceLocation.parse(m.id)).orElse(null);
            if(r==null)return false;
            if(m.station.equals(BLUEPRINT))return Blueprint.valid(r,m);
            if(m.station.equals(CRAFTER))return Create.crafter(r,m,p);
            if(m==PRESS || m==LOG || m==WOOD)return Create.valid(r,m);
            if(m==FABRIC || m==PEARL){
                if(!r.getClass().getName().equals("org.dimdev.dimdoors.recipe.ShapedTesselatingRecipe")
                    || !ResourceLocation.parse("dimdoors:shaped_tesselating").equals(
                        BuiltInRegistries.RECIPE_SERIALIZER.getKey(r.getSerializer())))return false;
            }else if(m==SMELT){
                if(r.getClass()!=BlastingRecipe.class)return false;
            }else if(!(r instanceof ShapedRecipe shaped) || r.getClass()!=ShapedRecipe.class
                    || shaped.getWidth()!=(m==TUBE?1:3) || shaped.getHeight()!=(m==TUBE?2:3))return false;
            return cells(r,m) && product(r.getResultItem(p.serverLevel().registryAccess()),m);
        }catch(RuntimeException|LinkageError unavailable){return false;}
    }

    private static boolean product(ItemStack s,MidRecipe m){
        return s.getCount()==1 && !s.hasTag() && m.product.equals(SilentParts.key(s));
    }
    private static boolean cells(Recipe<?> r,MidRecipe m){
        var slots=r.getIngredients();
        if(slots.size()!=m.cells.size())return false;
        for(int i=0;i<slots.size();i++)if(!matches(slots.get(i),m.cells.get(i)))return false;
        return true;
    }
    private static boolean matches(Ingredient ingredient,String id){
        if(id.isEmpty())return ingredient.isEmpty();
        if(!ingredient.isSimple() || ingredient.getItems().length==0)return false;
        var json=ingredient.toJson();
        if(!json.isJsonObject() || json.getAsJsonObject().size()!=1)return false;
        var spec=json.getAsJsonObject();
        if(id.startsWith("#")){
            if(!spec.has("tag") || !id.substring(1).equals(spec.get("tag").getAsString()))return false;
            return !HEMP.equals(id) || ingredient.test(ForgeGuide.sample(FieldRation.WRAP));
        }
        return spec.has("item") && id.equals(spec.get("item").getAsString())
                && ingredient.getItems().length==1 && ingredient.test(ForgeGuide.sample(id));
    }
    private static final class Blueprint {
        static boolean valid(Recipe<?> raw,MidRecipe m){
            if(!(raw instanceof blusunrize.immersiveengineering.api.crafting.BlueprintCraftingRecipe b)
                    || raw.getClass()!=blusunrize.immersiveengineering.api.crafting.BlueprintCraftingRecipe.class
                    || !BLUEPRINT.equals(b.blueprintCategory) || b.inputs.length!=2 || !product(b.output.get(),m))return false;
            int used=m.cells.size()-1;
            return b.inputs[0].getCount()==used && b.inputs[1].getCount()==1
                    && matches(b.inputs[0].getBaseIngredient(),m.cells.get(0))
                    && matches(b.inputs[1].getBaseIngredient(),m.cells.get(used));
        }
    }
    private static final class Create {
        static boolean crafter(Recipe<?> raw,MidRecipe m,ServerPlayer p){
            return raw instanceof com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe shaped
                    && raw.getClass()==com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe.class
                    && shaped.getWidth()==3 && shaped.getHeight()==2 && cells(raw,m)
                    && product(raw.getResultItem(p.serverLevel().registryAccess()),m);
        }
        static boolean valid(Recipe<?> raw,MidRecipe m){
            if(m==PRESS){
                if(raw.getClass()!=com.simibubi.create.content.kinetics.mixer.CompactingRecipe.class)return false;
            }else if(raw.getClass()!=com.simibubi.create.content.kinetics.deployer.ManualApplicationRecipe.class)return false;
            var recipe=(com.simibubi.create.content.processing.recipe.ProcessingRecipe<?>)raw;
            var outputs=recipe.getRollableResults();
            return cells(raw,m) && recipe.getFluidIngredients().isEmpty() && recipe.getFluidResults().isEmpty()
                    && recipe.getRequiredHeat()==com.simibubi.create.content.processing.recipe.HeatCondition.NONE
                    && outputs.size()==1 && Float.compare(outputs.get(0).getChance(),1f)==0
                    && product(outputs.get(0).getStack(),m);
        }
    }
}
