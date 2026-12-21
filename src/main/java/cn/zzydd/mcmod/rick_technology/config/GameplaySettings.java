package cn.zzydd.mcmod.rick_technology.config;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/** One schema for the local Forge file and for a connection-scoped read-only server snapshot. */
final class GameplaySettings {
    final ForgeConfigSpec spec;
    final ForgeConfigSpec.BooleanValue debug;

    // [portal]
    final ForgeConfigSpec.IntValue MAX_PORTAL_OPEN_SECONDS;
    final ForgeConfigSpec.IntValue PORTAL_OPEN_TICKS;
    final ForgeConfigSpec.IntValue PORTAL_CLOSE_TICKS;

    // [portalGun]
    final ForgeConfigSpec.IntValue FLUID_TRANSFER_USES;
    final ForgeConfigSpec.EnumValue<PortalClosingDamageMode> PORTAL_CLOSING_DAMAGE_MODE;
    final ForgeConfigSpec.IntValue PORTAL_OPEN_DISTANCE;
    final ForgeConfigSpec.IntValue MAX_PORTAL_OPEN_DISTANCE;
    final ForgeConfigSpec.IntValue MAX_WAYPOINTS_PER_PLAYER;
    final ForgeConfigSpec.IntValue MAX_PORTAL_HISTORY_PER_PLAYER;
    final ForgeConfigSpec.IntValue HISTORY_SNAPSHOT_MIB;
    final ForgeConfigSpec.ConfigValue<List<? extends String>> PORTAL_DIMENSION_BLACKLIST;

    // 每个本地或连接快照各持有一套 Forge 句柄，重载后仍由 Forge 提供当前值。
    final Gun blue, green, gold;
    final ForgeConfigSpec.BooleanValue BLUE_OVERLOAD_BREAKS_BLOCKS;
    final ForgeConfigSpec.BooleanValue GREEN_ALLOW_CROSS_DIMENSION;
    final ForgeConfigSpec.BooleanValue GOLD_ALLOW_CROSS_DIMENSION;
    final ForgeConfigSpec.BooleanValue GOLD_ALLOW_BYPASSES_WORLD_BORDER;

    // [portalGun.gold.btc]（需安装 BTC 附属模组才生效）
    final ForgeConfigSpec.BooleanValue BTC_ALLOW_CROSS_SAVES;
    final ForgeConfigSpec.IntValue BTC_EMERGENCY_RETURN_DAMAGE;
    final ForgeConfigSpec.DoubleValue BTC_EMERGENCY_RETURN_EXTRA_FE;
    final ForgeConfigSpec.DoubleValue BTC_EMERGENCY_RETURN_EXTRA_PORTAL_FLUID;
    final ForgeConfigSpec.IntValue BTC_EMERGENCY_RETURN_COOLDOWN;

    final Emitter subAether, superAether;

    // [generator.aether_crystal]
    final ForgeConfigSpec.ConfigValue<Number> GENERATOR_INTERNAL_FE;
    final ForgeConfigSpec.IntValue GENERATOR_AETHER_CRYSTAL_MINUTES;
    final ForgeConfigSpec.IntValue GENERATOR_SUB_AETHER_CRYSTAL_MINUTES;
    final ForgeConfigSpec.IntValue GENERATOR_SUPER_AETHER_CRYSTAL_MINUTES;
    final ForgeConfigSpec.ConfigValue<Number> GENERATOR_GENERATE_RATE;
    final ForgeConfigSpec.ConfigValue<Number> GENERATOR_OUTPUT_RATE;

    GameplaySettings() {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        debug = builder.comment("本机详细日志与性能采样（本体及接入的附属）。false 仅记 ERROR、FATAL，true 另记 WARN、INFO、DEBUG。手动录制期间临时开启。").define("debug", false);

        builder.push("portal");
        MAX_PORTAL_OPEN_SECONDS = builder
                .comment("传送门保持开启的最长时间(秒)", "默认值：30", "允许值：1 ~ 3600")
                .defineInRange("maxPortalOpenSeconds", 30, 1, 3600);
        PORTAL_OPEN_TICKS = builder
                .comment("传送门开启时长(tick)", "默认值：14", "允许值：1 ~ 200")
                .defineInRange("portalOpenTicks", 14, 1, 200);
        PORTAL_CLOSE_TICKS = builder
                .comment("传送门关闭时长(tick)", "默认值：9", "允许值：1 ~ 200")
                .defineInRange("portalCloseTicks", 9, 1, 200);
        builder.pop();

        builder.push("portalGun");
        FLUID_TRANSFER_USES = builder.comment("常规单次装瓶或灌枪的传送液次数").defineInRange("fluidTransferUses", 3, 1, 10_000);
        PORTAL_CLOSING_DAMAGE_MODE = builder
                .comment("传送门关闭时的伤害模式", "OFF 禁用伤害，NORMAL 杀死玩家以及生物，MAX 进一步杀死创造玩家",
                        "默认值：NORMAL", "允许值：OFF, NORMAL, MAX")
                .defineEnum("closingDamageMode", PortalClosingDamageMode.NORMAL);
        PORTAL_OPEN_DISTANCE = builder
                .comment("传送门默认开启距离", "默认值：5", "允许值：1 ~ 128")
                .defineInRange("portalOpenDistance", 5, 1, 128);
        MAX_PORTAL_OPEN_DISTANCE = builder
                .comment("传送门最大开启距离", "默认值：32", "允许值：1 ~ 128")
                .defineInRange("maxPortalOpenDistance", 32, 1, 128);
        MAX_WAYPOINTS_PER_PLAYER = builder
                .comment("每位玩家允许保存的坐标点数量", "默认值：100", "允许值：1 ~ 1000")
                .defineInRange("maxWaypointsPerPlayer", 100, 1, 1000);
        MAX_PORTAL_HISTORY_PER_PLAYER = builder
                .comment("每位玩家允许保存的传送历史数量", "默认值：100", "允许值：1 ~ 10000")
                .defineInRange("maxPortalHistoryPerPlayer", 100, 1, 10000);
        HISTORY_SNAPSHOT_MIB = builder
                .comment("每位玩家的历史快照容量（MiB）。按开门顺序回收最早的两端照片，保留文字与收藏。",
                        "默认值：64", "允许值：1 ~ 4096")
                .defineInRange("historySnapshotMiB", 64, 1, 4096);
        PORTAL_DIMENSION_BLACKLIST = builder
                .comment("传送维度黑名单", "禁止传送的维度ID列表，如 minecraft:the_end")
                .defineListAllowEmpty("portalDimensionBlacklist", () -> List.<String>of(),
                        value -> value instanceof String id && ResourceLocation.tryParse(id) != null);

        builder.push("blue");
        blue = new Gun(builder, PortalGunTier.PROTOTYPE, 100_000, 10, 10_000);
        BLUE_OVERLOAD_BREAKS_BLOCKS = builder
                .comment("过载爆炸破坏方块", "默认值：true", "允许值：true/false")
                .define("overloadBreaksBlocks", true);
        builder.pop();

        builder.push("green");
        green = new Gun(builder, PortalGunTier.RICK, 1_000_000, 100, 5_000);
        GREEN_ALLOW_CROSS_DIMENSION = builder
                .comment("允许跨维度传送", "默认值：true", "允许值：true/false")
                .define("allowCrossDimension", true);
        builder.pop();

        builder.push("gold");
        gold = new Gun(builder, PortalGunTier.EVIL_MORTY, 2_400_000, 150, 8_000);
        GOLD_ALLOW_CROSS_DIMENSION = builder
                .comment("允许跨维度传送", "默认值：true", "允许值：true/false")
                .define("allowCrossDimension", true);
        GOLD_ALLOW_BYPASSES_WORLD_BORDER = builder
                .comment("允许突破世界边界", "默认值：true", "允许值：true/false")
                .define("allowBypassesWorldBorder", true);

        builder.push("btc");
        BTC_ALLOW_CROSS_SAVES = builder
                .comment("这些配置需安装BTC附属模组才能生效", "允许跨存档传送", "默认值：true", "允许值：true/false")
                .define("allowCrossSaves", true);
        BTC_EMERGENCY_RETURN_DAMAGE = builder
                .comment("紧急返回伤害", "默认值：10", "允许值：≥0")
                .defineInRange("emergencyReturnDamage", 10, 0, Integer.MAX_VALUE);
        BTC_EMERGENCY_RETURN_EXTRA_FE = builder
                .comment("紧急返回FE消耗(倍)", "默认值：50.0", "允许值：≥1.0")
                .defineInRange("emergencyReturnExtraFE", 50.0, 1.0, Double.MAX_VALUE);
        BTC_EMERGENCY_RETURN_EXTRA_PORTAL_FLUID = builder
                .comment("紧急返回传送液消耗(倍)", "默认值：10.0", "允许值：≥1.0")
                .defineInRange("emergencyReturnExtraPortalFluid", 10.0, 1.0, Double.MAX_VALUE);
        BTC_EMERGENCY_RETURN_COOLDOWN = builder
                .comment("紧急返回冷却时间(秒)", "默认值：300", "允许值：1 ~ 3600")
                .defineInRange("emergencyReturnCooldown", 300, 1, 3600);
        builder.pop();
        builder.pop();
        builder.pop();

        builder.push("emitter");
        subAether = new Emitter(builder, "Sub-Aether", 2_000_000, 1_000, 5_000, 32);
        superAether = new Emitter(builder, "Super-Aether", 100_000_000, 5_000, 10_000, 64);
        builder.pop();

        builder.push("generator");
        builder.push("aether_crystal");
        GENERATOR_INTERNAL_FE = capacity(builder, 5_000_000);
        GENERATOR_AETHER_CRYSTAL_MINUTES = builder
                .comment("以太晶体发电时长(分钟)", "默认值：10", "允许值：1 ~ 1200")
                .defineInRange("aetherCrystalEnergy", 10, 1, 1200);
        GENERATOR_SUB_AETHER_CRYSTAL_MINUTES = builder
                .comment("亚以太晶体发电时长(分钟)", "默认值：40", "允许值：1 ~ 1200")
                .defineInRange("subAetherCrystalEnergy", 40, 1, 1200);
        GENERATOR_SUPER_AETHER_CRYSTAL_MINUTES = builder
                .comment("超以太晶体发电时长(分钟)", "默认值：120", "允许值：1 ~ 1200")
                .defineInRange("superAetherCrystalEnergy", 120, 1, 1200);
        GENERATOR_GENERATE_RATE = positiveFE(builder, "generateRate", "发电速率(FE/tick)", 500);
        GENERATOR_OUTPUT_RATE = positiveFE(builder, "outputRate", "输出速率(FE/tick)", 500);
        builder.pop();
        builder.pop();

        spec = builder.build();
    }

    private static ForgeConfigSpec.ConfigValue<Number> capacity(ForgeConfigSpec.Builder builder, int fe) {
        return positiveFE(builder, "internalFE", "FE容量", fe);
    }

    // Forge 的范围校正会把越界数值夹到上下限。枪和设备的 FE 按项回退，旧版合法值始终由服主决定。
    private static ForgeConfigSpec.ConfigValue<Number> positiveFE(
            ForgeConfigSpec.Builder builder, String key, String description, int fallback) {
        return builder.comment(description, "默认值：" + fallback, "允许值：1 ~ 2147483647（整数）")
                .define(key, (Number) fallback, value -> value instanceof Integer n && n > 0
                        || value instanceof Long l && l > 0 && l <= Integer.MAX_VALUE);
    }

    static final class Gun {
        final ForgeConfigSpec.ConfigValue<Number> openPairs;
        final ForgeConfigSpec.ConfigValue<Number> energy, perPortalFE;
        final ForgeConfigSpec.IntValue fluid, maxDistance, randomDistance;

        Gun(ForgeConfigSpec.Builder builder, PortalGunTier tier, int fe, int uses, int cost) {
            openPairs = openPortalPairs(builder);
            energy = capacity(builder, fe);
            int limit = tier == PortalGunTier.PROTOTYPE ? 100 : 10_000;
            fluid = builder.comment("传送液容量(次)", "默认值：" + uses, "允许值：1 ~ " + limit)
                    .defineInRange("internalPortalFluid", uses, 1, limit);
            perPortalFE = positiveFE(builder, "perPortalFE", "每次传送FE消耗", cost);
            // 蓝枪的范围决定过载。绿黄枪的 0 都表示不限距离，但只有黄枪能越过边界。
            if (tier == PortalGunTier.PROTOTYPE) {
                maxDistance = builder.comment("传送范围(过载范围)", "默认值：2000", "允许值：10 ~ 10000")
                        .defineInRange("maxPortalDistance", 2_000, 10, 10_000);
            } else {
                String unlimited = tier == PortalGunTier.RICK ? "设置为0则代表没有限制，即世界边界之内" : "设置为0则代表没有限制";
                maxDistance = builder.comment("传送范围", unlimited, "默认值：0", "允许值：≥0")
                        .defineInRange("maxPortalDistance", 0, 0, Integer.MAX_VALUE);
            }
            randomDistance = builder.comment("随机坐标范围", "设置为0则代表在允许范围内随机传送", "默认值：0", "允许值：≥0")
                    .defineInRange("maxRandomPortalDistance", 0, 0, Integer.MAX_VALUE);
        }
    }

    static final class Emitter {
        final ForgeConfigSpec.IntValue maxRadius;
        final ForgeConfigSpec.ConfigValue<Number> energy, standardFE;
        final ForgeConfigSpec.EnumValue<EmitterCalculationMode> mode;

        Emitter(ForgeConfigSpec.Builder builder, String group, int fe, int radius, int limit, int cost) {
            builder.push(group);
            energy = capacity(builder, fe);
            maxRadius = builder.comment("最大发射半径", "默认值：" + radius, "允许值：8 ~ " + limit)
                    .defineInRange("maxRadius", radius, 8, limit);
            standardFE = positiveFE(builder, "standardPerTickFE", "半径16格时的基准耗电量(FE/tick)", cost);
            mode = builder.comment("能耗计算方式", "倍数计算模式(Multiple)，若基准距离N能耗是X，则2N距离能耗为2X，以此类推",
                            "平方计算模式(Exponent)，若基准半径能耗为X，则2倍半径能耗为4X，以此类推", "默认值：Exponent", "允许值：Multiple, Exponent")
                    .defineEnum("calculationMode", EmitterCalculationMode.EXPONENT);
            builder.pop();
        }
    }

    private static ForgeConfigSpec.ConfigValue<Number> openPortalPairs(ForgeConfigSpec.Builder builder) {
        // TOML decimals must reach the shared truncation rule before interval validation.
        return builder.comment("每位玩家同时开启的该色普通传送门对数上限",
                        "默认值：3", "允许值：1 ~ 100，小数向零截断，0 按 1")
                .define("maxOpenPortalPairsPerPlayer", (Number) 3,
                        value -> value instanceof Number number && Double.isFinite(number.doubleValue()));
    }
}
