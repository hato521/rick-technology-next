package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.Diagnostics;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.StatType;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.*;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.function.Supplier;

/** 【迁移】 LEGACY_1_0_1_MIGRATION. Remove together with legacy item aliases after the agreed upgrade window. */
@Mod.EventBusSubscriber(modid = RickPortalTechnology.MOD_ID)
public final class LegacyGunMigration {
    private static final Map<String, Supplier<? extends Item>> ITEMS = Map.of(
            "prototype_portal_gun", ModItems.PROTOTYPE_PORTAL_GUN,
            "rick_portal_gun", ModItems.RICK_PORTAL_GUN,
            "evil_morty_portal_gun", ModItems.EVIL_MORTY_PORTAL_GUN);

    @SubscribeEvent
    public static void remap(MissingMappingsEvent event) {
        for (var mapping : event.getMappings(ForgeRegistries.Keys.ITEMS, RickPortalTechnology.MOD_ID)) {
            var target = ITEMS.get(mapping.getKey().getPath());
            if (target != null) {
                Item replacement = target.get();
                mapping.remap(replacement);
                Diagnostics.info("【迁移】 LEGACY_GUN_ID from={} to={}", mapping.getKey(), ForgeRegistries.ITEMS.getKey(replacement));
            }
        }
    }

    // Before the addon's normal-priority first-craft eligibility snapshot. Use absolute
    // totals from the last save so reconnecting before a save cannot credit an old stat twice.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void restoreStats(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var path = player.server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(player.getStringUUID() + ".json");
        if (!Files.isRegularFile(path)) return;
        try (var reader = Files.newBufferedReader(path)) {
            var stats = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("stats");
            if (stats == null) return;
            restore(player, stats, "crafted", Stats.ITEM_CRAFTED);
            restore(player, stats, "used", Stats.ITEM_USED);
            restore(player, stats, "broken", Stats.ITEM_BROKEN);
            restore(player, stats, "picked_up", Stats.ITEM_PICKED_UP);
            restore(player, stats, "dropped", Stats.ITEM_DROPPED);
        } catch (IOException | RuntimeException failure) {
            Diagnostics.error("【迁移】 Unable to read legacy gun statistics for {}", player.getUUID(), failure);
        }
    }

    private static void restore(ServerPlayer player, JsonObject stats, String name, StatType<Item> type) {
        var group = stats.getAsJsonObject("minecraft:" + name);
        if (group == null) return;
        ITEMS.forEach((legacy, target) -> {
            var oldValue = group.get("rick_technology:" + legacy);
            if (oldValue == null) return;
            Item item = target.get();
            var current = group.get(ForgeRegistries.ITEMS.getKey(item).toString());
            long total = Math.max(0, oldValue.getAsLong()) + (current == null ? 0 : Math.max(0, current.getAsInt()));
            var stat = type.get(item);
            int merged = (int) Math.min(Integer.MAX_VALUE, total);
            if (merged > player.getStats().getValue(stat)) {
                player.getStats().setValue(player, stat, merged);
                Diagnostics.info("【迁移】 LEGACY_GUN_STAT player={} item={} stat={} value={}", player.getUUID(), legacy, name, merged);
            }
        });
    }

    private LegacyGunMigration() {}
}
