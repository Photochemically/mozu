package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import java.io.*;

/** Refuse the optional migration before hiding any natural sources if either mod has changed. */
public final class FieldResources {
    private FieldResources(){}
    public static void validate(ResourceManager manager) {
        for(String job:FieldEdition.JOBS)if(!BuiltInRegistries.VILLAGER_PROFESSION.containsKey(
                ResourceLocation.parse("immersiveengineering:"+job)))
            throw new IllegalArgumentException("Missing career "+job);
        for(var site:FieldTemplates.ALL.values()){
            var key=ResourceLocation.parse(site.resource());
            try(var in=manager.getResourceOrThrow(key).open()){
                byte[] bytes=in.readNBytes(1<<20);
                if(in.read()!=-1 || !BicResources.matches(bytes,site.hash()))
                    throw new IllegalArgumentException("Unreviewed field template "+key);
            }catch(IOException problem){throw new UncheckedIOException("Missing field template "+key,problem);}
        }
    }
}
