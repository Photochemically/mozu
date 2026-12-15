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
    static final BicResources LOOKOUT=new BicResources(BicPilot.LOOKOUT,
            "69bd5f46eaa56de8fcad01102a19c9907f355ff2926fe467684f07d855c1da43",
            "aab67fb9cbb92bb1fc914d264eed6c31452d560490c609da4c12cf54d49b8b95",
            "d23eab02b628691af3b78443919edfd52b1b5437dfa1f5b67cbc4873559c0a8c",
            Map.of("basic_chest","caadcc1e005ee7d5bc4a8b817593f175126cbd2da526750b994dc27d103bcdf6",
                    "chest_level_1","475fb51bfa05f1cfbdc1e449dbe50b0cbb95be05aee5e4f8856bb59888183466"));

    static BicResources forPilot(BicPilot pilot) {
        return switch(pilot) {
            case CARAVAN -> CARAVAN;
            case LOOKOUT -> LOOKOUT;
        };
    }

    void validate(MinecraftServer server) {
        try {
            String structure=ResourceLocation.parse(pilot.target).getPath()+".json";
            read(server,"born_in_chaos_v1:worldgen/structure/"+structure,structureSha);
            read(server,"born_in_chaos_v1:worldgen/template_pool/"+structure,poolSha);
            for(var entry:loot.entrySet())
                read(server,"minecraft:loot_tables/chests/"+entry.getKey()+".json",entry.getValue());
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
        if(palette.isEmpty())throw new IllegalArgumentException("Expected one pinned BiC palette");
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
        if(id.isBlank() || !registered.test(id))throw new IllegalArgumentException("Missing BiC fixture dependency "+id);
    }

    private static byte[] read(MinecraftServer server,String path,String sha) throws IOException {
        var resource=server.getResourceManager().getResourceOrThrow(ResourceLocation.parse(path));
        try(var in=resource.open()) {
            byte[] bytes=in.readNBytes(1024*1024);
            if(in.read()!=-1 || !matches(bytes,sha))throw new IllegalArgumentException("Changed BiC resource "+path);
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
