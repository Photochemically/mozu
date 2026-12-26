package dev.expedition.bridge.worldgen;

import com.google.gson.*;
import dev.expedition.bridge.content.wda.FieldOffers;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;

/** Scoped to loaded chunks around a real start, never opens a chest, saves an entity or creates an offer. */
final class FarmInspection {
    private FarmInspection(){}
    static JsonArray point(BlockPos p){
        var a=new JsonArray();a.add(p.getX());a.add(p.getY());a.add(p.getZ());return a;
    }
    static JsonObject capture(ServerLevel world,BlockPos origin,Rotation rotation){
        var f=new FarmSite(origin,rotation);
        var out=new JsonObject();
        out.add("origin",point(origin));
        out.addProperty("rotation",rotation.name());
        out.addProperty("mobGriefing",world.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING));
        out.addProperty("randomTickSpeed",world.getGameRules().getInt(GameRules.RULE_RANDOMTICKING));
        var station=f.station();
        out.add("station",point(station));
        var composter=FarmWork.loaded(world,station);
        String poi="UNLOADED";
        if(composter!=null){
            poi="BLOCK_MISSING";
            if(composter.is(Blocks.COMPOSTER)){
                out.addProperty("compost",composter.getValue(ComposterBlock.LEVEL));
                var manager=world.getPoiManager();
                var type=manager.getType(station);
                poi="POI_MISSING";
                if(type.isPresent()&&VillagerProfession.FARMER.heldJobSite().test(type.get())){
                    int free=manager.getFreeTickets(station),capacity=type.get().value().maxTickets();
                    out.addProperty("free",free);out.addProperty("capacity",capacity);
                    poi=free>=0&&free<capacity?"OCCUPIED":"UNCLAIMED";
                }
            }
        }
        out.addProperty("poi",poi);
        out.add("access",new Gson().toJsonTree(FarmAccess.inspect(world,f)));
        var head=FarmWork.loaded(world,f.home());
        var foot=FarmWork.loaded(world,f.at(13,2,8));
        out.add("home",point(f.home()));
        out.addProperty("bed",head==null||foot==null?"UNLOADED":
            head.is(Blocks.BROWN_BED)&&foot.is(Blocks.BROWN_BED)&&head.getValue(BedBlock.PART)==BedPart.HEAD
            &&foot.getValue(BedBlock.PART)==BedPart.FOOT&&head.getValue(BedBlock.FACING)==foot.getValue(BedBlock.FACING)
            &&f.at(13,2,8).relative(foot.getValue(BedBlock.FACING)).equals(f.home())?"PRESENT":"CHANGED");
        var storage=world.getChunkSource().getChunkNow(f.crate().getX()>>4,f.crate().getZ()>>4);
        out.add("chest",point(f.crate()));
        out.addProperty("crate",storage==null?"UNLOADED":storage.getBlockState(f.crate()).is(Blocks.CHEST)
                &&storage.getBlockEntities().get(f.crate()) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity
                ?"PRESENT":"CHANGED");
        var source=FarmWork.loaded(world,f.water());
        out.add("water",point(f.water()));
        out.addProperty("irrigation",source==null?"UNLOADED":source.getFluidState().is(FluidTags.WATER)?"PRESENT":"DRY");
        var damage=new JsonArray();
        int unloaded=0,soil=0,wet=0,ripe=0,young=0,empty=0,other=0,wheat=0,lit=0;
        for(int x=2;x<=6;x++)for(int z=3;z<=10;z++)if(FarmSite.tilled(x,z)){
            var bed=f.at(x,0,z);
            var base=FarmWork.loaded(world,bed);
            var top=FarmWork.loaded(world,bed.above());
            if(base==null||top==null){unloaded++;continue;}
            if(base.is(Blocks.FARMLAND)){
                soil++;
                if(base.getValue(FarmBlock.MOISTURE)>0)wet++;
            }
            else {
                var loss=new JsonObject();loss.add("at",point(bed));
                loss.addProperty("replacement",BuiltInRegistries.BLOCK.getKey(base.getBlock()).toString());
                damage.add(loss);
            }
            if(world.getMaxLocalRawBrightness(bed.above())>=9)lit++;
            if(top.is(Blocks.WHEAT))wheat++;
            if(top.getBlock() instanceof CropBlock crop){
                if(crop.isMaxAge(top))ripe++;else young++;
            }else if(top.isAir())empty++;
            else other++;
        }
        out.add("soilLoss",damage);
        out.add("farmerSpawn",point(f.at(12,2,4)));
        out.addProperty("spawnWeb",web(world,f.at(12,2,4)));
        out.addProperty("unloaded",unloaded);out.addProperty("farmland",soil);out.addProperty("wet",wet);
        out.addProperty("lit",lit);out.addProperty("ripe",ripe);out.addProperty("growing",young);
        out.addProperty("empty",empty);out.addProperty("other",other);out.addProperty("wheat",wheat);
        var farmers=new JsonArray();var spirits=new JsonArray();
        var area=new AABB(f.at(8,3,6)).inflate(32,16,32);
        for(var entity:world.getEntitiesOfClass(LivingEntity.class,area,e->e.isAlive()&&
                (e instanceof Villager&&e.getTags().contains(FarmSite.FARMER)||e.getTags().contains(FarmSite.SPIRIT_TAG)
                        &&FarmSite.SPIRIT.equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString())))){
            if(!f.equals(FarmSite.read(entity.getPersistentData())))continue;
            if(entity instanceof Villager v)farmers.add(resident(world,v,f));
            else spirits.add(entity.getUUID().toString());
        }
        var audit=TowerRouting.audit(world.getServer());
        if(audit!=null){
            var gson=new Gson();
            out.add("farmerEvents",gson.toJsonTree(audit.districts.events(f)));
            out.add("prevented",gson.toJsonTree(audit.districts.prevented(f)));
        }
        out.add("farmers",farmers);out.add("spirits",spirits);
        return out;
    }
    private static String web(ServerLevel level,BlockPos pos){
        var feet=FarmWork.loaded(level,pos);
        var head=FarmWork.loaded(level,pos.above());
        if(feet==null||head==null)return "UNLOADED";
        return feet.is(Blocks.COBWEB)||head.is(Blocks.COBWEB)?"WEB":"CLEAR";
    }
    private static String claim(GlobalPos value,ServerLevel world,BlockPos expected){
        if(value==null)return "NONE";
        return value.equals(GlobalPos.of(world.dimension(),expected))?"LOCAL":"ELSEWHERE";
    }
    private static JsonObject resident(ServerLevel world,Villager v,FarmSite f){
        var r=new JsonObject();
        var tag=v.getPersistentData();
        var mark=tag.getCompound(FarmSite.FARM);
        r.addProperty("web",web(world,v.blockPosition()));
        r.addProperty("health",v.getHealth());r.addProperty("maxHealth",v.getMaxHealth());
        r.addProperty("insidePlot",f.workingArea(v.blockPosition()));
        r.addProperty("id",v.getUUID().toString());r.add("position",point(v.blockPosition()));
        r.addProperty("profession",BuiltInRegistries.VILLAGER_PROFESSION.getKey(v.getVillagerData().getProfession()).toString());
        r.addProperty("tagged",v.getTags().contains(FarmSite.FARMER));
        if(mark.contains("firstAccess"))r.addProperty("firstAccess",mark.getString("firstAccess"));
        if(mark.contains("stationWorkAt"))r.addProperty("stationWorkAt",mark.getLong("stationWorkAt"));
        if(mark.contains("stationVisits")){
            r.addProperty("stationVisits",mark.getInt("stationVisits"));
            r.addProperty("lastStationWorkAt",mark.getLong("lastStationWorkAt"));
        }
        if(mark.getBoolean("routed"))for(String key:new String[]{"immediateReplants","bareHarvests"}){
            r.addProperty(key,mark.getInt(key));r.addProperty(key+"At",mark.getLong(key+"At"));
        }
        r.addProperty("arrival",mark.contains("arrival")?mark.getString("arrival"):"CONTROL");
        for(String key:new String[]{"routed","jobCleared","homeCleared"})r.addProperty(key,mark.getBoolean(key));
        r.addProperty("job",claim(v.getBrain().getMemory(MemoryModuleType.JOB_SITE).orElse(null),world,f.station()));
        r.addProperty("home",claim(v.getBrain().getMemory(MemoryModuleType.HOME).orElse(null),world,f.home()));
        int seeds=0;
        var inv=v.getInventory();
        for(int i=0;i<inv.getContainerSize();i++){
            var item=inv.getItem(i);
            if(item.getItem() instanceof BlockItem b&&b.getBlock() instanceof CropBlock)seeds+=item.getCount();
        }
        r.addProperty("seedItems",seeds);
        var offers=((FieldOffers)v).expedition$existingOffers();
        var items=new JsonArray();
        if(offers!=null)for(var offer:offers){
            var row=new JsonObject();
            row.addProperty("input",BuiltInRegistries.ITEM.getKey(offer.getBaseCostA().getItem()).toString());
            row.addProperty("output",BuiltInRegistries.ITEM.getKey(offer.getResult().getItem()).toString());
            row.addProperty("base",offer.getBaseCostA().getCount());
            row.addProperty("quantity",offer.getResult().getCount());
            row.addProperty("uses",offer.getUses());row.addProperty("limit",offer.getMaxUses());
            items.add(row);
        }
        r.addProperty("initialized",offers!=null);r.add("offers",items);
        r.addProperty("trades",tag.getInt(FieldOffers.TRADES));r.addProperty("lastTrade",tag.getLong(FieldOffers.LAST_TRADE));
        r.addProperty("refills",tag.getInt(FieldOffers.REFILLS));r.addProperty("lastRefill",tag.getLong(FieldOffers.LAST));
        for(String key:new String[]{"harvests","plantings"}){
            r.addProperty(key,mark.getInt(key));r.addProperty(key+"At",mark.getLong(key+"At"));
        }
        return r;
    }
}
