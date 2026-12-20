package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.GemFill;
import dev.expedition.bridge.content.wda.ExteriorFill;
import net.minecraft.world.level.storage.loot.LootContext;
import org.spongepowered.asm.mixin.*;

@Mixin(LootContext.class)
public abstract class GemScopeMixin implements GemFill.Scope,ExteriorFill.Scope {
    @Unique private ExteriorFill expedition$outside;
    @Override public ExteriorFill expedition$exterior(){return expedition$outside;}
    @Override public void expedition$exterior(ExteriorFill value){expedition$outside=value;}
    @Unique private GemFill expedition$gem;
    @Override public GemFill expedition$gemFill(){return expedition$gem;}
    @Override public void expedition$gemFill(GemFill value){expedition$gem=value;}
}
