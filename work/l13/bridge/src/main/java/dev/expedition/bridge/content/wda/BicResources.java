package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BicPilot;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.function.Predicate;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.structure.pools.*;
import java.io.*;
import java.security.*;
import java.util.HexFormat;
import java.util.Map;

/** Only these exact upstream jigsaws may use inline processors. Normal WDA validation stays strict. */
record BicResources(BicPilot pilot,String templateSha,String structureSha,String poolSha,Map<String,String> loot) {
    static final BicResources CARAVAN=new BicResources(BicPilot.CARAVAN,
            "615e6e3bf70263beb440ac405727b5dc7aa58a2af9307885421f548677e7eb71",
            "aae671e25d88311630b261dbc151946b9cd09c26a1ab8f7ff47b3e8a181eec27",
            "f1e09d79c491550973a36a03053e4574da2e850d75755ac9417b8109d3411896",
            Map.of("shater","37c752d921273b29d0946c4f8cec795c7c4a90ecf72129af50b66b50705a42e0"));
    static final BicResources FIREWELL=new BicResources(BicPilot.FIREWELL,
            "a568ceb58ceb66c8254a88f690cb7570ad0ff8ca63833cf1828049f4c89d5fe2",
            "6ecf4bff1a10da3d4f15feecc5e92c0c18af3208f4614e43d5c25528bf2b1008",
            "d60c675fceeb39badea71a2ab057361d5324d7f5b0a626ae84044f1385908c15",
            Map.of("firewell_d","99f7e4a601e346a354234ef164c29396cf37a1ca4eb6573a41cdf26e7a4a4582"));
    static final Map<String,String> HEADS=Map.of(
            "pumpkinhead","4692be97c58614b044e5036f6d8af31c596288f851e94501f66934b3aec6fbd7",
            "lord_pumpkinhead_head","2de83bc86295c8baab5a1710981febdf939805955875a0d153d2d0d7bc20eff2");
    static final BicResources PUMPKIN=new BicResources(BicPilot.PUMPKIN,
            "7d7eb33361e372cbc1873e0befeb6c97ac5ab6b5246ef824001c5de83c494e4b",
            "c480ccb97d426ad838ed505d17d9cd757b07b51bbea1b28c26f0f9e6d4d1a847",
            "ad9cdba1634f9c57046b35957d57d1ac23bac3782cc71c1c4e9f5510606849a9",
            Map.of());
    static final BicResources HOUNDS=new BicResources(BicPilot.HOUNDS,
            "d50d482f47859147a0df8ec71ec07e35c5815c965d544bad1d292073c4d8f762",
            "218240fa1842debfd6215bf7d1ad22e142c586b2fd3b7775a94160c3051a19d5",
            "673f01536ab51eff0638af30b5f4700761a1504e7ac2a99d3da748927e6d2d74",
            Map.of());
    static final BicResources LOOKOUT=new BicResources(BicPilot.LOOKOUT,
            "69bd5f46eaa56de8fcad01102a19c9907f355ff2926fe467684f07d855c1da43",
            "aab67fb9cbb92bb1fc914d264eed6c31452d560490c609da4c12cf54d49b8b95",
            "d23eab02b628691af3b78443919edfd52b1b5437dfa1f5b67cbc4873559c0a8c",
            Map.of("basic_chest","caadcc1e005ee7d5bc4a8b817593f175126cbd2da526750b994dc27d103bcdf6",
                    "chest_level_1","475fb51bfa05f1cfbdc1e449dbe50b0cbb95be05aee5e4f8856bb59888183466"));

    static final BicResources DARK_TOWER=new BicResources(BicPilot.DARK_TOWER,
            "720c53dd543a9ba50b278afd0b830a50a1eae4a0cf9a94938b71a6f4be56fcc2",
            "be352ca22590b287a642907f15f0e52af555cfa2395c7f0dc5977577735c98f9",
            "49d5f6e53430d52a16f12b55ef99f1b7d9e1cc303d7e034fe2434d4e13bb2aa4",
            Map.of("basic_chest","caadcc1e005ee7d5bc4a8b817593f175126cbd2da526750b994dc27d103bcdf6",
                    "chest_level_1","475fb51bfa05f1cfbdc1e449dbe50b0cbb95be05aee5e4f8856bb59888183466",
                    "chest_level_2","8b60d43f2f2ce8b93bcb1fb82f0942e49da712be7d47bb78e614fcad539e801a",
                    "chest_level_3","0fe1d8c07e5e3550d42de3bd277a339be0fef4d1b8bd3a7c54f5d567ab2816c0"));
    static final String STAGE_LOOT="born_in_chaos_v1:loot_tables/entities/supreme_bonescaller_stage_2.json";
    static final String STAGE_SHA="7e6a526262450cd005e6a89ceb32e4d0ddf82ef91d0d56b0a73f8b02d5378c26";

    static BicResources forPilot(BicPilot pilot) {
        return switch(pilot) {
            case CARAVAN -> CARAVAN;
            case HOUNDS -> HOUNDS;
            case FIREWELL -> FIREWELL;
            case PUMPKIN -> PUMPKIN;
            case LOOKOUT -> LOOKOUT;
            case DARK_TOWER -> DARK_TOWER;
        };
    }

    void validate(MinecraftServer server) {
        try {
            String structure=ResourceLocation.parse(pilot.target).getPath()+".json";
            read(server,"born_in_chaos_v1:worldgen/structure/"+structure,structureSha);
            read(server,"born_in_chaos_v1:worldgen/template_pool/"+structure,poolSha);
            for(var entry:loot.entrySet())
                read(server,"minecraft:loot_tables/chests/"+entry.getKey()+".json",entry.getValue());
            if(pilot==BicPilot.PUMPKIN) {
                if(!BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("born_in_chaos_v1:transmuting_elixir")))
                    throw new IllegalArgumentException("Missing altar elixir");
                for(var follower:dev.expedition.bridge.domain.PumpkinMinions.Kind.values())
                    if(!BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(follower.type)))
                        throw new IllegalArgumentException("Missing altar follower "+follower.type);
                for(var head:HEADS.entrySet())
                    read(server,"born_in_chaos_v1:loot_tables/entities/"+head.getKey()+".json",head.getValue());
                for(var branch:dev.expedition.bridge.domain.PumpkinTrigger.Branch.values()) {
                    if(!BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(branch.root)))
                        throw new IllegalArgumentException("Missing pumpkin root "+branch.root);
                    for(var role:dev.expedition.bridge.domain.PumpkinChain.Role.values())
                        if(!BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(role.type(branch))))
                            throw new IllegalArgumentException("Missing pumpkin successor "+role.type(branch));
                }
            }
            if(pilot==BicPilot.DARK_TOWER) {
                read(server,STAGE_LOOT,STAGE_SHA);
                DarkTowerLayout.checkFamily(id->BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(id)));
            }
            String name=ResourceLocation.parse(pilot.template).getPath();
            byte[] bytes=read(server,"born_in_chaos_v1:structures/"+name+".nbt",templateSha);
            // A saved structure can shadow a pack resource. Compare both after the same vanilla load.
            var manager=server.getStructureManager();
            var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            checkRegistrations(nbt,id->BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(id)),
                    id->BuiltInRegistries.ENTITY_TYPE.containsKey(ResourceLocation.parse(id)));
            var expected=manager.readStructure(nbt);
            var actual=manager.get(ResourceLocation.parse(pilot.template)).orElseThrow();
            if(!expected.save(new CompoundTag()).equals(actual.save(new CompoundTag())))
                throw new IllegalArgumentException("Active BiC template differs from the audited BiC resource");
        } catch(IOException e) {
            throw new IllegalArgumentException("Cannot read pinned BiC resources",e);
        }
    }

    // A missing mod block can decode as air in BOTH templates. Check raw names before decoding/reserving.
    static void checkRegistrations(CompoundTag template, Predicate<String> block, Predicate<String> entity) {
        var palette=template.getList("palette",Tag.TAG_COMPOUND);
        if(palette.isEmpty())throw new IllegalArgumentException("Expected one pinned palette");
        for(Tag entry:palette)requireRegistered(block,((CompoundTag)entry).getString("Name"));
        for(Tag entry:template.getList("entities",Tag.TAG_COMPOUND))
            requireRegistered(entity,((CompoundTag)entry).getCompound("nbt").getString("id"));
        for(Tag entry:template.getList("blocks",Tag.TAG_COMPOUND)) {
            var b=(CompoundTag)entry;
            if(!b.contains("nbt"))continue;
            var tag=b.getCompound("nbt");
            if(!"minecraft:mob_spawner".equals(tag.getString("id")))continue;
            requireRegistered(entity,tag.getCompound("SpawnData").getCompound("entity").getString("id"));
            for(Tag candidate:tag.getList("SpawnPotentials",Tag.TAG_COMPOUND))
                requireRegistered(entity,((CompoundTag)candidate).getCompound("data").getCompound("entity").getString("id"));
        }
    }

    private static void requireRegistered(Predicate<String> registered,String id) {
        if(id.isBlank() || !registered.test(id))throw new IllegalArgumentException("Missing fixture dependency "+id);
    }

    static byte[] read(MinecraftServer server,String path,String sha) throws IOException {
        var resource=server.getResourceManager().getResourceOrThrow(ResourceLocation.parse(path));
        try(var in=resource.open()) {
            byte[] bytes=in.readNBytes(1024*1024);
            if(in.read()!=-1 || !matches(bytes,sha))throw new IllegalArgumentException("Changed pinned structure resource "+path);
            return bytes;
        }
    }

    static boolean matches(byte[] bytes,String expected) {
        try {
            return expected.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch(NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    void validateElement(RegistryAccess registries, StructurePoolElement element) {
        if(element.getClass()!=SinglePoolElement.class || element.getProjection()!=StructureTemplatePool.Projection.RIGID)
            throw new IllegalArgumentException("Expected the original rigid BiC element");
        var encoded=StructurePoolElement.CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE,registries),element)
                .getOrThrow(false,message->{throw new IllegalArgumentException(message);});
        if(!(encoded instanceof CompoundTag tag) || !originalElement(tag))
            throw new IllegalArgumentException("Unexpected BiC template or inline processors");
    }

    boolean originalElement(CompoundTag element) {
        if(!pilot.template.equals(element.getString("location")))return false;
        // Processor list codecs can represent a direct holder as a list or as {processors: [...]}.
        Tag raw=element.get("processors");
        if(raw instanceof CompoundTag container)raw=container.get("processors");
        if(!(raw instanceof ListTag list) || list.size()!=1)return false;
        var ignore=list.getCompound(0);
        var blocks=ignore.getList("blocks",Tag.TAG_COMPOUND);
        return "minecraft:block_ignore".equals(ignore.getString("processor_type")) && blocks.size()==1
                && "minecraft:structure_block".equals(blocks.getCompound(0).getString("Name"));
    }
}
