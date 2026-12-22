package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import java.io.IOException;
import java.util.Map;

/** Check active registries and the exact pack inputs once, on the server thread. Never place a piece or roll loot. */
public final class TowerPreflight {
    private TowerPreflight(){}
    record Pins(String structure,String pool) {}
    static final Map<String,Pins> ALIASES=Map.of(
        "born_in_chaos_v1:dark_tower_forest",new Pins(
            "28ec18fc0733fda3e1b69321b3f8f4c36764191a10b11f14d9c9137c2c71fb47",
            "673e979bc3effe49d0b2fb407a7d0e579c7ec583c284953380873b5a608d68c1"),
        "born_in_chaos_v1:dark_tower_taiga",new Pins(
            "53a22f9cf6f89f2c5ead04ae26213df19d94773ccf2d1a1ec770aeaed003bb3a",
            "a8821d02a5ec4656cd03d82f888f01e729621af32668cab3c56c4729f30bc02f"),
        "born_in_chaos_v1:observation_tower_forest",new Pins(
            "dd3170199aa1c87f6e0193edc02c139fb888f14a21e3d1dedc4db51036e93f61",
            "3572a837077f14415f9a4270a9e2d34861788d9ff0691a471077b2376463016f"));

    public static void verify(MinecraftServer server,TowerRoutes route) throws IOException {
        var registries=server.registryAccess();
        var structures=registries.registryOrThrow(Registries.STRUCTURE);
        var sets=registries.registryOrThrow(Registries.STRUCTURE_SET);
        var pools=registries.registryOrThrow(Registries.TEMPLATE_POOL);
        var canonical=route.destination.target();
        var bic=BicPilot.forTarget(canonical);
        var apo=ApoTowerPilot.forTarget(canonical);
        if(bic!=null)BicResources.forPilot(bic).validate(server);
        else ApoTowerResources.pins(apo).validate(apo,server);
        for(String id:route.sources) {
            var key=ResourceLocation.parse(id);
            if(!canonical.equals(id)) {
                var pins=ALIASES.get(id);
                if(pins==null)throw new IllegalArgumentException("Unverified tower alias "+id);
                BicResources.read(server,"born_in_chaos_v1:worldgen/structure/"+key.getPath()+".json",pins.structure());
                BicResources.read(server,"born_in_chaos_v1:worldgen/template_pool/"+key.getPath()+".json",pins.pool());
            }
            var structure=structures.get(key);
            var set=sets.get(key);
            var pool=pools.get(key);
            if(!(structure instanceof JigsawStructure) || set==null || set.structures().size()!=1
                    || set.structures().get(0).structure().value()!=structure || pool==null || pool.size()!=1)
                throw new IllegalArgumentException("Missing or changed tower registry chain "+id);
            // Cancellations in a shared set could give another entry a second chance.
            for(var other:sets)if(other!=set && other.structures().stream().anyMatch(e->e.structure().value()==structure))
                throw new IllegalArgumentException("Tower also belongs to another set "+id);
            var encoded=Structure.DIRECT_CODEC.encodeStart(RegistryOps.create(NbtOps.INSTANCE,registries),structure)
                    .getOrThrow(false,message->{throw new IllegalArgumentException(message);});
            if(!(encoded instanceof CompoundTag tag) || !id.equals(tag.getString("start_pool")) || tag.getInt("size")!=1)
                throw new IllegalArgumentException("Tower jigsaw changed "+id);
            var element=pool.getRandomTemplate(RandomSource.create(0L));
            if(bic!=null)BicResources.forPilot(bic).validateElement(registries,element);
            else ApoTowerResources.validateElement(apo,registries,element);
        }
    }
}
