package dev.expedition.bridge;

import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.portal.ManagedEntranceTarget;
import dev.expedition.bridge.portal.PortalVisitEvents;
import dev.expedition.bridge.portal.ManagedDoorProtection;
import dev.expedition.bridge.portal.EnvironmentProtectionEvents;
import dev.expedition.bridge.portal.InstanceSpawnGuard;
import dev.expedition.bridge.portal.BossDefeatEvents;
import dev.expedition.bridge.portal.OverworldSpawnGuard;
import net.minecraftforge.common.MinecraftForge;
import dev.expedition.bridge.content.wda.WdaBuildQueue;
import dev.expedition.bridge.portal.ManagedExitTarget;
import dev.expedition.bridge.portal.TravelEvents;
import dev.expedition.bridge.portal.FirstVisitService;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.worldgen.NaturalEntryConfig;
import dev.expedition.bridge.worldgen.NaturalEntryEvents;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import dev.expedition.bridge.diagnostics.PlanningAuditCommands;
import dev.expedition.bridge.diagnostics.StateAuditCommands;
import dev.expedition.bridge.diagnostics.AcceptanceCommands;
import dev.expedition.bridge.compat.WdaAliasPacks;
import dev.expedition.bridge.portal.CreateMovementGuard;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(ExpeditionBridge.MOD_ID)
public final class ExpeditionBridge {
    public static final String MOD_ID = "expedition_bridge";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ExpeditionBridge() {
        var bus=FMLJavaModLoadingContext.get().getModEventBus();
        bus.addListener(WdaAliasPacks::register);
        bus.addListener(dev.expedition.bridge.content.wda.CityFootprint::connect);
        bus.addListener(dev.expedition.bridge.city.CityPreset::setup);
        dev.expedition.bridge.portal.ExpeditionDoors.register(bus);
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON,NaturalEntryConfig.SPEC,"expedition-bridge-common.toml");
        PocketIdentity.registerType();
        ManagedEntranceTarget.registerType();
        ManagedExitTarget.registerType();
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER,dev.expedition.bridge.city.CityConfig.SPEC,"expedition-city.toml");
        MinecraftForge.EVENT_BUS.register(new TravelEvents());
        MinecraftForge.EVENT_BUS.register(new PortalVisitEvents());
        MinecraftForge.EVENT_BUS.register(new DungeonCatalogLoader.Events());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.content.wda.TechSupplyPilot.Events());
        MinecraftForge.EVENT_BUS.register(FirstVisitService.INSTANCE);
        MinecraftForge.EVENT_BUS.register(new NaturalEntryEvents());
        MinecraftForge.EVENT_BUS.register(new PlanningAuditCommands());
        MinecraftForge.EVENT_BUS.register(new StateAuditCommands());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.city.CityCommands());
        // Forge 6.0.5 names generated listeners by the simple class name, not the enclosing class.
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.diagnostics.PocketSpawnWatch.PocketSpawnEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.diagnostics.DimensionSpawnWatch.DimensionSpawnEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.diagnostics.CageWatch.CageSpawnEvents());
        MinecraftForge.EVENT_BUS.register(new AcceptanceCommands());
        MinecraftForge.EVENT_BUS.register(new ManagedDoorProtection());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.CrimsonDoorEvents());
        MinecraftForge.EVENT_BUS.register(new EnvironmentProtectionEvents());
        MinecraftForge.EVENT_BUS.register(new InstanceSpawnGuard());
        MinecraftForge.EVENT_BUS.register(new BossDefeatEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.PumpkinSummons());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.PumpkinPhases());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.PumpkinFinaleEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.PumpkinFollowers());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.PumpkinHazardEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.ReinforcementEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.FieldWatch());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.worldgen.FarmWork());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.worldgen.FarmProtection());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.MechanicEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.portal.SpecialMobEvents());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.content.wda.Cargo());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.content.wda.NaturalBuildings());
        MinecraftForge.EVENT_BUS.register(new dev.expedition.bridge.content.wda.OpeningRewards.RewardEvents());
        dev.expedition.bridge.portal.CombatCueChannel.register();
        dev.expedition.bridge.portal.BuildCueSync.register();
        dev.expedition.bridge.portal.RiftFaceSync.register();
        MinecraftForge.EVENT_BUS.register(dev.expedition.bridge.portal.CombatCueSync.INSTANCE);
        MinecraftForge.EVENT_BUS.register(new OverworldSpawnGuard());
        MinecraftForge.EVENT_BUS.register(dev.expedition.bridge.city.CitySpawnGuard.INSTANCE);
        MinecraftForge.EVENT_BUS.register(WdaBuildQueue.INSTANCE);
        CreateMovementGuard.register();
        LOGGER.info("Expedition bridge development build; gameplay activation requires a reviewed dungeon catalog.");
    }
}
