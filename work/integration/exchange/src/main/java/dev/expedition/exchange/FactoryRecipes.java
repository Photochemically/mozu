package dev.expedition.exchange;

import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;
import static dev.expedition.exchange.FactoryPlan.*;
import static dev.expedition.exchange.ForgeGuide.sample;

/** A single query's live recipe checks. Never retain ingredients, tag contents or machine rates on reload. */
final class FactoryRecipes implements Routes {
    private final Level level;
    private final Map<String,Optional<Rule>> rules=new HashMap<>();
    FactoryRecipes(Level level){this.level=level;}
    private Recipe<?> get(String id){
        return level.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null);
    }
    private static boolean result(ItemStack output,String id,int count){
        return !output.isEmpty() && output.getCount()==count && ItemStack.isSameItemSameTags(output,sample(id));
    }
    private static boolean tag(Ingredient in,String name){
        var json=in.toJson();
        return json.isJsonObject() && json.getAsJsonObject().size()==1 && json.getAsJsonObject().has("tag")
            && json.getAsJsonObject().get("tag").getAsString().equals(name) && in.getItems().length>0;
    }
    private static boolean matches(Ingredient in,String key){
        if(key.startsWith("#"))return tag(in,key.substring(1));
        var sample=sample(key);
        return !sample.isEmpty() && in.getItems().length==1 && in.test(sample) && !sample.hasCraftingRemainingItem();
    }
    private static boolean tagged(String tag,String id){
        var stack=sample(id);
        return !stack.isEmpty() && stack.is(TagKey.create(Registries.ITEM,ResourceLocation.parse(tag)));
    }
    @Override public boolean accepts(String key,String id){
        if(key.equals(TIMBER))return tagged("forge:stripped_logs",id) || tagged("forge:stripped_wood",id);
        return key.startsWith("#")?tagged(key.substring(1),id):key.equals(id);
    }
    private static <T> T optional(String mod,Supplier<T> read){
        if(!ModList.get().isLoaded(mod))return null;
        try{return read.get();}
        catch(LinkageError|RuntimeException incompatible){return null;}
    }
    private Rule cached(String key,Supplier<Rule> lookup){
        return rules.computeIfAbsent(key,k->{
            try{return Optional.ofNullable(lookup.get());}
            catch(LinkageError|RuntimeException unsupported){return Optional.empty();}
        }).orElse(null);
    }
    @Override public Rule standard(String id){
        return cached(id,()->normal(id));
    }
    @Override public Rule alternate(String id,String feed){
        return cached(id+"/"+feed,()->{
            var device=MachinePlan.ALL.get(id);
            if(device!=null){
                if(device.mechanical()){
                    if(feed.equals(MachinePlan.TABLE))return machine(device);
                    if(feed.equals(MachinePlan.CRAFTER))return optional("create",()->Kinetic.parts(this,device));
                    if(feed.equals(MachinePlan.GRAIN))return part(device,true);
                }
                if(id.equals(MachinePlan.BELT) && feed.equals(WirePlan.FABRIC))return optional("create",()->Kinetic.belts(this));
                return null;
            }
            if(id.equals(WirePlan.BASIC) && feed.equals(TUBE))return grid(WirePlan.mechanical());
            var metal=WirePlan.metal(id);
            if(metal!=null){
                if(feed.equals(plate(metal)))return optional("create",()->Kinetic.saw(level,metal));
                if(feed.equals(WirePlan.CUTTER))return grid(WirePlan.cut(id));
                if(!scrap(metal).contains(feed))return null;
                var die=press(feed,9,id,2,"wire");
                return die==null?null:new Rule(2,List.of(new Input(feed,9)),List.of(die));
            }
            if(feed.equals(IRON_BITS)){
                if(id.equals(TUBE))return blueprint("expedition:bill_electron_tubes",TUBE,3,
                    new Input(IRON_BITS,27),new Input(POLISHED,3));
                if(id.equals(WHISK))return blueprint("expedition:bill_whisk",WHISK,1,
                    new Input(IRON_BITS,45),new Input(ALLOY,2));
            }
            var method=press(feed,9,id,1,"plate");
            return method==null?null:new Rule(1,List.of(new Input(feed,9)),List.of(method));
        });
    }
    private Rule normal(String id){
        if(PlantPlan.PARTS.containsKey(id))return machine(PlantPlan.PARTS.get(id));
        var device=MachinePlan.ALL.get(id);
        if(device!=null){
            if(device.mechanical()){
                var blueprint=part(device,false);
                if(blueprint!=null)return blueprint;
            }
            return machine(device);
        }
        if(CASINGS.contains(id))return optional("create",()->Kinetic.wrap(this,id));
        if(id.equals(TUBE))return bench("materials/electron_tube",id,1,2,new Input(POLISHED,1),new Input(plate("iron"),1));
        if(id.equals(WHISK))return bench("kinetics/whisk",id,3,3,new Input(ALLOY,2),new Input(plate("iron"),5));
        if(id.equals(ROSE))return bench("materials/rose_quartz",id,0,0,
            new Input("#forge:gems/quartz",1),new Input("#forge:dusts/redstone",8));
        if(id.equals(POLISHED))return optional("create",()->Kinetic.polish(this));
        if(id.equals(BRASS))return optional("create",()->Kinetic.mix(this));
        if(id.equals(WirePlan.BASIC)){
            var standard=blueprint(IE+"blueprint/component_electronic",id,1,
                new Input(WirePlan.SLAB,1),new Input("#forge:gems/quartz",1),new Input(WirePlan.RED,1),
                new Input(WirePlan.wire("electrum"),1));
            return standard!=null?standard:grid(WirePlan.mechanical());
        }
        if(WirePlan.ASSEMBLIES.contains(id))return grid(WirePlan.assembly(id));
        if(id.equals(ADV))return blueprint(IE+"blueprint/component_electronic_adv",id,1,
            new Input("#forge:plates/plastic",1),new Input(VACUUM,2),new Input(WirePlan.wire("aluminum"),1));
        if(id.equals(VACUUM))return blueprint(IE+"blueprint/electron_tube",id,3,new Input(GLASS,1),
            new Input(plate("nickel"),1),new Input(WIRE,1),new Input("#forge:dusts/redstone",1));
        String wire=WirePlan.metal(id);
        if(wire!=null){
            var die=press(ingot(wire),1,id,2,"wire");
            if(die!=null)return new Rule(2,List.of(new Input(ingot(wire),1)),List.of(die));
            var saw=optional("create",()->Kinetic.saw(level,wire));
            return saw!=null?saw:grid(WirePlan.cut(id));
        }
        for(String m:METALS)if(id.equals(plate(m)) || id.equals(sheet(m)) || id.equals(IE+"plate_"+m))
            return rolled(m,id);
        return null;
    }
    private Rule part(MachinePlan.Machine m,boolean grain){
        String metal=m.id().equals(MachinePlan.IRON)?"iron":"steel";
        return blueprint((grain?"expedition:bill_":IE+"blueprint/")+m.key(),m.id(),1,
            grain?new Input(scrap(metal).get(0),18):new Input(plate(metal),2),new Input("#forge:ingots/copper",1));
    }
    private boolean equipmentCell(Ingredient in,String id){
        if(id.equals("@acid") || id.equals("@water"))
            return Boolean.TRUE.equals(optional("immersiveengineering",()->Engineer.bucket(in,MachinePlan.bind(id))));
        if(id.startsWith("#")){
            var bound=MachinePlan.bind(id);
            return matches(in,id) && (id.equals(bound) || in.test(sample(bound)));
        }
        var json=in.toJson();
        return json.isJsonObject() && json.getAsJsonObject().size()==1 && json.getAsJsonObject().has("item")
            && id.equals(json.getAsJsonObject().get("item").getAsString()) && matches(in,id);
    }
    private Rule machine(MachinePlan.Machine m){
        var r=get(m.recipe());
        if(r==null || !result(r.getResultItem(level.registryAccess()),m.id(),m.output()))return null;
        if(m.id().equals(IE+"radiator") || m.id().equals(IE+"rs_engineering")){
            if(!Boolean.TRUE.equals(optional("immersiveengineering",()->Engineer.turn(r))))return null;
        }else if(m.width()==0){
            if(r.getClass()!=ShapelessRecipe.class)return null;
        }else if(!(r instanceof ShapedRecipe s) || r.getClass()!=ShapedRecipe.class
            || s.getWidth()!=m.width() || s.getHeight()!=m.height())return null;
        var left=new ArrayList<>(r.getIngredients().stream().filter(x->!x.isEmpty()).toList());
        for(var part:m.inputs().entrySet())for(int i=0;i<part.getValue();i++){
            var found=left.stream().filter(cell->equipmentCell(cell,part.getKey())).findFirst().orElse(null);
            if(found==null)return null;
            if(m.id().equals(IE+"wooden_barrel") && part.getKey().equals(WirePlan.SLAB)
                    && !found.test(sample(IE+"slab_treated_wood_horizontal")))return null;
            left.remove(found);
        }
        return left.isEmpty()?m.bench():null;
    }
    boolean canStrip(MachinePlan.Machine m,ItemStack old){
        if(m.part()==null || !plainDevice(old,m.id()) || standard(m.id())==null)return false;
        var r=get(m.recovery());
        if(r==null || r.getClass()!=ShapelessRecipe.class || r.getIngredients().size()!=2
                || !result(r.getResultItem(level.registryAccess()),m.part(),m.returned()))return false;
        var target=r.getIngredients().get(0);
        var tool=r.getIngredients().get(1);
        var hammer=sample(MachinePlan.HAMMER);
        return target.getClass()==net.minecraftforge.common.crafting.StrictNBTIngredient.class
            && target.test(old) && target.test(sample(m.id())) && !old.hasCraftingRemainingItem()
            && tool.getClass()==Ingredient.class && tool.getItems().length==1 && !hammer.isEmpty()
            && tool.test(hammer) && hammer.hasCraftingRemainingItem() && hammer.isDamageableItem();
    }
    static boolean plainDevice(ItemStack item,String expected){
        return !item.isEmpty() && !item.hasTag() && item.getCount()<=item.getMaxStackSize()
            && ItemStack.isSameItemSameTags(item,sample(expected));
    }
    String strip(String id){
        var g=WirePlan.cut(id);
        return WirePlan.stripped(id)!=null && grid(g)!=null?g.product():null;
    }
    private static boolean cell(Ingredient actual,String key){
        if(key.isEmpty())return actual.isEmpty();
        if(key.startsWith("#"))return matches(actual,key);
        var sample=sample(key);
        if(key.equals(WirePlan.CUTTER)){
            var json=actual.toJson();
            return json.isJsonObject() && json.getAsJsonObject().size()==1 && json.getAsJsonObject().has("item")
                && key.equals(json.getAsJsonObject().get("item").getAsString()) && !sample.isEmpty()
                && actual.test(sample) && sample.isDamageableItem() && sample.hasCraftingRemainingItem();
        }
        var name=WirePlan.asTag(key);
        return name==null?matches(actual,key):tag(actual,name) && actual.test(sample);
    }
    private Rule grid(WirePlan.Grid g){
        var r=get(g.recipe());
        if(r==null || !result(r.getResultItem(level.registryAccess()),g.product(),g.count()))return null;
        boolean compatible=switch(g.kind()){
            case TURN -> Boolean.TRUE.equals(optional("immersiveengineering",()->Engineer.turn(r)));
            case CRAFTER -> Boolean.TRUE.equals(optional("create",()->Kinetic.mechanical(r)));
            case BENCH -> r.getClass()==ShapedRecipe.class && r instanceof ShapedRecipe shape
                && shape.getWidth()==3 && shape.getHeight()==3;
            case CUT -> r.getClass()==ShapelessRecipe.class;
        };
        if(!compatible)return null;
        var cells=r.getIngredients();
        if(cells.size()!=g.cells().size())return null;
        boolean reverse=g.kind()==WirePlan.Kind.CUT && cell(cells.get(0),WirePlan.CUTTER);
        for(int i=0;i<cells.size();i++)if(!cell(cells.get(i),g.cells().get(reverse?1-i:i)))return null;
        return g.rule();
    }
    private Rule bench(String path,String id,int width,int height,Input... feeds){
        var r=get(C+"crafting/"+path);
        if(r==null || !result(r.getResultItem(level.registryAccess()),id,1))return null;
        if(width==0){
            if(r.getClass()!=ShapelessRecipe.class)return null;
        }else if(!(r instanceof ShapedRecipe s) || s.getClass()!=ShapedRecipe.class
                || s.getWidth()!=width || s.getHeight()!=height)return null;
        var cells=new ArrayList<>(r.getIngredients().stream().filter(i->!i.isEmpty()).toList());
        for(var feed:feeds)for(int i=0;i<feed.amount();i++){
            var cell=cells.stream().filter(x->matches(x,feed.item())).findFirst().orElse(null);
            if(cell==null)return null;
            cells.remove(cell);
        }
        return cells.isEmpty()?new Rule(1,List.of(feeds),List.of(new Method("工作台"))):null;
    }
    private Rule blueprint(String path,String id,int count,Input... inputs){
        return optional("immersiveengineering",()->Engineer.blueprint(get(path),id,count,inputs));
    }
    Method press(String input,int n,String out,int count,String mold){
        return optional("immersiveengineering",()->Engineer.press(this,input,n,out,count,mold));
    }
    private Rule rolled(String metal,String id){
        String feed=ingot(metal), target=sheet(metal);
        var ways=new ArrayList<Method>();
        String path="pressing/"+(target.startsWith(IE)?"compat/immersiveengineering/plate_"+metal:metal+"_ingot");
        if(accepts(id,target) && Boolean.TRUE.equals(optional("create",
                ()->KineticRoute.duration(level,path,sample(feed),target,1,false)>=0)))ways.add(new Method("动力辊压"));
        var die=press(feed,1,id,1,"plate");
        if(die!=null)ways.add(die);
        String hand=IE+"plate_"+metal;
        var raw=get(IE+"crafting/plate_"+metal+"_hammering");
        if(raw!=null && raw.getClass()==ShapelessRecipe.class && accepts(id,hand)
                && result(raw.getResultItem(level.registryAccess()),hand,1)){
            var cells=raw.getIngredients();
            if(cells.size()==2 && ((cells.get(0).test(sample(feed)) && cells.get(1).test(sample(IE+"hammer")))
                || (cells.get(1).test(sample(feed)) && cells.get(0).test(sample(IE+"hammer")))))
                ways.add(new Method("工程师锤"));
        }
        return ways.isEmpty()?null:new Rule(1,List.of(new Input(feed,1)),ways);
    }

    private static final class Engineer {
        static boolean bucket(Ingredient in,String id){
            if(!(in instanceof blusunrize.immersiveengineering.common.crafting.fluidaware.IngredientFluidStack fluid)
                    || fluid.getFluidTagInput().getAmount()!=1000)return false;
            var bucket=sample(id);
            return !bucket.isEmpty() && fluid.test(bucket.copy());
        }
        static boolean turn(Recipe<?> raw){
            return raw instanceof blusunrize.immersiveengineering.common.crafting.fluidaware.TurnAndCopyRecipe r
                && raw.getClass()==blusunrize.immersiveengineering.common.crafting.fluidaware.TurnAndCopyRecipe.class
                && r.getRecipeWidth()==3 && r.getRecipeHeight()==3 && r.isQuarterTurn() && !r.isEightTurn()
                && (r.getCopyTargets()==null || r.getCopyTargets().length==0) && !r.hasCopyPredicate();
        }
        static Rule blueprint(Recipe<?> raw,String id,int count,Input[] inputs){
            if(!(raw instanceof blusunrize.immersiveengineering.api.crafting.BlueprintCraftingRecipe b)
                || raw.getClass()!=blusunrize.immersiveengineering.api.crafting.BlueprintCraftingRecipe.class
                || !"components".equals(b.blueprintCategory) || !result(b.output.get(),id,count)
                || b.inputs.length!=inputs.length)return null;
            for(int i=0;i<inputs.length;i++){
                var item=inputs[i].item();
                String requiredTag=WirePlan.asTag(item);
                var base=b.inputs[i].getBaseIngredient();
                if(b.inputs[i].getCount()!=inputs[i].amount() || (requiredTag!=null?
                    !tag(base,requiredTag) || !base.test(sample(item)):!matches(base,item)))return null;
            }
            return new Rule(count,List.of(inputs),List.of(new Method("制作组件蓝图")));
        }
        static Method press(FactoryRecipes f,String input,int n,String out,int count,String mold){
            var die=sample(IE+"mold_"+mold);
            var feed=sample(input).copyWithCount(n);
            if(die.isEmpty() || feed.isEmpty())return null;
            var r=blusunrize.immersiveengineering.api.crafting.MetalPressRecipe.findRecipe(die,feed,f.level);
            if(r==null || r.getClass()!=blusunrize.immersiveengineering.api.crafting.MetalPressRecipe.class
                    || r.mold!=die.getItem() || r.input.getCount()!=n || !r.input.test(feed))return null;
            var output=r.output.get();
            if(!WorkshopPrices.plain(output) || output.getCount()!=count || !f.accepts(out,CareerOrders.id(output))
                    || r.getTotalProcessTime()<=0)return null;
            return new Method(mold.equals("plate")?"板模冲压":"线模冲压",r.getTotalProcessEnergy(),r.getTotalProcessTime());
        }
    }

    private static final class Kinetic {
        private static boolean fixed(com.simibubi.create.content.processing.recipe.ProcessingRecipe<?> r,String id,int n){
            if(!r.getFluidIngredients().isEmpty() || !r.getFluidResults().isEmpty() || r.getRollableResults().size()!=1)return false;
            var out=r.getRollableResults().get(0);
            return out.getChance()==1 && result(out.getStack(),id,n);
        }
        static Rule parts(FactoryRecipes f,MachinePlan.Machine device){
            String metal=device.id().equals(MachinePlan.IRON)?"iron":"steel";
            var r=f.get("expedition:mechanical_"+metal);
            if(!(r instanceof com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe s)
                || s.getClass()!=com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe.class
                || s.getWidth()!=3 || s.getHeight()!=2 || s.getIngredients().size()!=6
                || !result(s.getResultItem(f.level.registryAccess()),device.id(),1))return null;
            String sheet=plate(metal), copper="#forge:ingots/copper";
            var cells=s.getIngredients();
            if(!cells.get(0).isEmpty() || !cells.get(2).isEmpty() || !f.equipmentCell(cells.get(4),copper))return null;
            for(int i:new int[]{1,3,5})if(!f.equipmentCell(cells.get(i),sheet))return null;
            return new Rule(1,List.of(new Input(sheet,3),new Input(copper,1)),List.of(new Method("动力合成器")));
        }
        static Rule belts(FactoryRecipes f){
            var r=f.get("expedition:mechanical_conveyor");
            if(!(r instanceof com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe s)
                || r.getClass()!=com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe.class
                || s.getWidth()!=3 || s.getHeight()!=2 || r.getIngredients().size()!=6
                || !result(r.getResultItem(f.level.registryAccess()),MachinePlan.BELT,8))return null;
            String iron="#forge:ingots/iron", cloth=WirePlan.FABRIC;
            var keys=List.of(cloth,cloth,cloth,iron,WirePlan.RED,iron);
            for(int i=0;i<6;i++)if(!f.equipmentCell(r.getIngredients().get(i),keys.get(i)))return null;
            return new Rule(8,List.of(new Input(cloth,3),new Input(iron,2),new Input(WirePlan.RED,1)),
                List.of(new Method("动力合成器")));
        }
        static boolean mechanical(Recipe<?> raw){
            return raw instanceof com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe r
                && raw.getClass()==com.simibubi.create.content.kinetics.crafter.MechanicalCraftingRecipe.class
                && r.getWidth()==2 && r.getHeight()==2;
        }
        static Rule saw(Level level,String metal){
            String wire=WirePlan.wire(metal);
            var raw=level.getRecipeManager().byKey(ResourceLocation.parse(C+"cutting/compat/immersiveengineering/wire_"+metal)).orElse(null);
            if(!(raw instanceof com.simibubi.create.content.kinetics.saw.CuttingRecipe r)
                || r.getClass()!=com.simibubi.create.content.kinetics.saw.CuttingRecipe.class || !fixed(r,wire,2)
                || r.getIngredients().size()!=1 || !matches(r.getIngredients().get(0),plate(metal)))return null;
            return new Rule(2,List.of(new Input(plate(metal),1)),List.of(new Method("动力锯选线材")));
        }
        static Rule polish(FactoryRecipes f){
            var raw=f.get(C+"sandpaper_polishing/rose_quartz");
            if(!(raw instanceof com.simibubi.create.content.equipment.sandPaper.SandPaperPolishingRecipe r)
                    || r.getClass()!=com.simibubi.create.content.equipment.sandPaper.SandPaperPolishingRecipe.class
                    || !fixed(r,POLISHED,1) || r.getIngredients().size()!=1 || !matches(r.getIngredients().get(0),ROSE))return null;
            return new Rule(1,List.of(new Input(ROSE,1)),List.of(new Method("砂纸打磨")));
        }
        static Rule mix(FactoryRecipes f){
            var raw=f.get(C+"mixing/brass_ingot");
            if(!(raw instanceof com.simibubi.create.content.kinetics.mixer.MixingRecipe r)
                || r.getClass()!=com.simibubi.create.content.kinetics.mixer.MixingRecipe.class
                || !r.getRequiredHeat().name().equals("HEATED") || !fixed(r,BRASS,2))return null;
            var cells=r.getIngredients();
            var cu=sample(ingot("copper"));
            var zn=sample(ingot("zinc"));
            if(cells.size()!=2 || cu.isEmpty() || zn.isEmpty() || !((cells.get(0).test(cu) && cells.get(1).test(zn))
                || (cells.get(1).test(cu) && cells.get(0).test(zn))))return null;
            return new Rule(2,List.of(new Input(ingot("copper"),1),new Input(ingot("zinc"),1)),List.of(new Method("加热搅拌")));
        }
        static Rule wrap(FactoryRecipes f,String casing){
            String feed=casing.equals(C+"andesite_casing")?ALLOY:casing.equals(C+"brass_casing")?BRASS:ingot("copper");
            var allowed=new LinkedHashSet<String>();
            for(String suffix:List.of("log","wood")){
                var raw=f.get(C+"item_application/"+casing.substring(C.length())+"_from_"+suffix);
                String timberTag="forge:stripped_"+(suffix.equals("log")?"logs":"wood");
                if(raw instanceof com.simibubi.create.content.kinetics.deployer.ManualApplicationRecipe r
                    && raw.getClass()==com.simibubi.create.content.kinetics.deployer.ManualApplicationRecipe.class
                    && !r.shouldKeepHeldItem() && r.getIngredients().size()==2 && fixed(r,casing,1)
                    && tag(r.getProcessedItem(),timberTag) && r.getRequiredHeldItem().test(sample(feed)))allowed.add(timberTag);
            }
            if(allowed.isEmpty())return null;
            String wood=allowed.size()==2?TIMBER:"#"+allowed.iterator().next();
            return new Rule(1,List.of(new Input(wood,1),new Input(feed,1)),List.of(new Method("对去皮木料使用外覆材料")));
        }
    }
}
