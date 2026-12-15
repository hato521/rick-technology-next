package cn.zzydd.mcmod.rick_technology.world;

import cn.zzydd.mcmod.rick_technology.Diagnostics;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

/** Central keys for the data-driven ore features. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class ModWorldGen {
    public static final ResourceKey<ConfiguredFeature<?, ?>> AETHER_ORE = configured("aether_ore");
    public static final ResourceKey<ConfiguredFeature<?, ?>> SUB_AETHER_ORE = configured("sub_aether_ore");
    public static final ResourceKey<ConfiguredFeature<?, ?>> SUPER_AETHER_ORE = configured("super_aether_ore");
    public static final ResourceKey<PlacedFeature> AETHER_ORE_PLACED = placed("aether_ore");
    public static final ResourceKey<PlacedFeature> SUB_AETHER_ORE_PLACED = placed("sub_aether_ore");
    public static final ResourceKey<PlacedFeature> SUPER_AETHER_ORE_PLACED = placed("super_aether_ore");

    private static ResourceKey<ConfiguredFeature<?, ?>> configured(String name) {
        return ResourceKey.create(Registries.CONFIGURED_FEATURE, RickPortalTechnology.id(name));
    }

    private static ResourceKey<PlacedFeature> placed(String name) {
        return ResourceKey.create(Registries.PLACED_FEATURE, RickPortalTechnology.id(name));
    }

    @SubscribeEvent
    public static void verifyWorldgenRegistration(ServerAboutToStartEvent event) {
        var registries = event.getServer().registryAccess();
        var placedFeatures = registries.registryOrThrow(Registries.PLACED_FEATURE);
        var biomeModifiers = registries.registryOrThrow(ForgeRegistries.Keys.BIOME_MODIFIERS);
        boolean featuresLoaded = placedFeatures.containsKey(AETHER_ORE_PLACED.location())
                && placedFeatures.containsKey(SUB_AETHER_ORE_PLACED.location())
                && placedFeatures.containsKey(SUPER_AETHER_ORE_PLACED.location());
        boolean modifierLoaded = biomeModifiers.containsKey(RickPortalTechnology.id("aether_ores"));
        var aetherFeature = placedFeatures.get(AETHER_ORE_PLACED.location());
        long injectedBiomeCount = registries.registryOrThrow(Registries.BIOME).stream()
                .filter(biome -> aetherFeature != null
                        && biome.getGenerationSettings().features().size() > GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()
                        && biome.getGenerationSettings().features()
                        .get(GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()).stream()
                        .anyMatch(holder -> holder.value() == aetherFeature))
                .count();
        var configured = registries.registryOrThrow(Registries.CONFIGURED_FEATURE);
        boolean configuredLoaded = configured.containsKey(AETHER_ORE.location())
                && configured.containsKey(SUB_AETHER_ORE.location())
                && configured.containsKey(SUPER_AETHER_ORE.location());
        boolean blockRegistered = registries.registryOrThrow(Registries.BLOCK)
                .containsKey(RickPortalTechnology.id("super_aether_ore"));
        Diagnostics.info(
                "Aether worldgen registry check: placed features loaded={}, biome modifier loaded={}, injected biomes={}, configured loaded={}, super_aether block registered={}",
                featuresLoaded, modifierLoaded, injectedBiomeCount, configuredLoaded, blockRegistered);
    }

    private ModWorldGen() {
    }
}
