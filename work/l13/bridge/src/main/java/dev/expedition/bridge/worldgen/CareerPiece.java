package dev.expedition.bridge.worldgen;

import dev.expedition.bridge.domain.FieldTemplates;

/** A resource key captured from a single template, including LegacySinglePoolElement instances. */
public interface CareerPiece {
    boolean expedition$isCareer();
    static boolean matches(String namespace,String path) {
        if(!"immersiveengineering".equals(namespace)||!path.startsWith("village/houses/"))return false;
        var site=FieldTemplates.ALL.get(path.substring("village/houses/".length()));
        return site!=null && site.house() && site.path().equals(path);
    }
}
