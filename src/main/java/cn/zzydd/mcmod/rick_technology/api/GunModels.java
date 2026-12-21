package cn.zzydd.mcmod.rick_technology.api;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.EnumSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 【外观扩展 1/2 · 公共端】在模组构造期间登记稳定 ID，客户端再用 GunClientModels.register
 * 绑定图形。专服不要引用客户端类。第三方使用自己的命名空间，同一 ID 不允许重复登记。
 * <p>只给已有的瑞克枪或黄枪换外形。新物品仍由其所属模组通过 Forge 登记；
 * 型号既不是物品类型，也不参与发射、通行、计费、门额或实物枪身份。
 * 新增型号无需改此类的解析逻辑。接入示例见 README「注册枪模」。</p>
 */
public final class GunModels {
    public static final ResourceLocation CLASSIC = new ResourceLocation("rick_technology", "classic");
    public static final ResourceLocation GARAGE = new ResourceLocation("rick_technology", "garage");
    public static final ResourceLocation YELLOW = new ResourceLocation("rick_technology", "yellow");
    public static final String MODEL_TAG = "rick_technology:gun_model";
    private static final String TAG=MODEL_TAG;
    /** 蓝枪使用独立的 OBJ，仅用这个标识请求陈列，不参与绿枪注册和计数。 */
    public static final ResourceLocation BLUE=new ResourceLocation("rick_technology","blue");
    private record Entry(ResourceLocation id, Set<PortalGunTier> tiers) {}
    // 绘制热路径按原始字符串查规范 ID，避免每帧给每个物品槽解析、分配 ResourceLocation。
    private static final ConcurrentHashMap<String, Entry> MODELS = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation,BiPredicate<ServerPlayer,ItemStack>> OFFERS = new ConcurrentHashMap<>();
    private static final Comparator<ResourceLocation> ORDER=Comparator.<ResourceLocation>comparingInt(
            id->id.equals(CLASSIC)?0:id.equals(GARAGE)?1:2).thenComparing(ResourceLocation::toString);
    private static volatile List<ResourceLocation> publicModels=List.of();

    static {
        register(CLASSIC, PortalGunTier.RICK);
        register(GARAGE, PortalGunTier.RICK);
        register(YELLOW, PortalGunTier.EVIL_MORTY);
        offerInCabinet(CLASSIC,(p,gun)->true,true);
        offerInCabinet(GARAGE,(p,gun)->true,true);
    }

    private GunModels() {}

    /** 需要共用模型时显式列出适用类型。蓝枪未使用此渲染器。 */
    public static void register(ResourceLocation id, PortalGunTier first, PortalGunTier... also) {
        requireId(id);
        var tiers = EnumSet.of(first, also);
        if (tiers.contains(PortalGunTier.PROTOTYPE))
            throw new IllegalArgumentException("Invalid gun model registration " + id + " " + tiers);
        if(id.equals(BLUE))throw new IllegalArgumentException("Reserved cabinet model "+id);
        if (MODELS.putIfAbsent(id.toString(),new Entry(id,Set.copyOf(tiers))) != null)
            throw new IllegalArgumentException("Duplicate gun model " + id);
    }

    /** 稳定外观标识只允许普通的 namespace:path。拒绝 inventory 变体及有歧义的目录段。 */
    public static void requireId(ResourceLocation id) {
        if (id==null || id.getClass()!=ResourceLocation.class || id.toString().length()>256
                || id.getNamespace().isBlank() || id.getNamespace().equals(".") || id.getNamespace().equals(".."))
            throw new IllegalArgumentException("Invalid gun model ID " + id);
        for (String segment : id.getPath().split("/",-1))
            if (segment.isEmpty() || segment.equals(".") || segment.equals(".."))
                throw new IllegalArgumentException("Invalid gun model path " + id);
    }

    /**
     * 可选展示授权。附属的私有型号默认不进入柜子。提供者只读玩家/实物枪，在服务端开柜与
     * 确认选择时各自复核。不得修改枪、开菜单或触发区块加载。获取限制仍由提供者负责。
     */
    public static void offerInCabinet(ResourceLocation id, BiPredicate<ServerPlayer,ItemStack> allowed) {
        offerInCabinet(id,allowed,false);
    }

    /**
     * publicDisplay=true 表示允许玩家把所持实物摆在公开场景，并增加单柜容量。与持枪换模资格相互独立，
     * 不可对隐藏型号开启。旧重载默认只支持换模，绝不把玩家专属列表发给其他观察者。
     */
    public static synchronized void offerInCabinet(ResourceLocation id,BiPredicate<ServerPlayer,ItemStack> allowed,
                                                   boolean publicDisplay) {
        requireId(id);
        if (!supports(id,PortalGunTier.RICK))
            throw new IllegalArgumentException("Register a green gun model before offering it: " + id);
        if (OFFERS.putIfAbsent(id,Objects.requireNonNull(allowed))!=null)
            throw new IllegalArgumentException("Duplicate cabinet entry " + id);
        if (publicDisplay) {
            var updated=new java.util.ArrayList<>(publicModels);
            updated.add(id);
            updated.sort(ORDER);
            publicModels=List.copyOf(updated);
        }
    }

    public static List<ResourceLocation> publicDisplayModels() {return publicModels;}

    public static boolean publicDisplay(ResourceLocation id) {
        return id!=null && java.util.Collections.binarySearch(publicModels,id,ORDER)>=0;
    }

    /** 不用并行加载次序当作柜格编号。两款内置在前，附属按资源名排序。 */
    public static List<ResourceLocation> cabinetModels(ServerPlayer player,ItemStack stack) {
        return OFFERS.keySet().stream().filter(id->canSelect(player,stack,id))
                .sorted(ORDER).toList();
    }

    public static boolean canSelect(ServerPlayer player,ItemStack stack,ResourceLocation id) {
        if (!eligible(player,stack) || id==null || !(stack.getItem() instanceof PortalGunItem gun)
                || gun.tier()!=PortalGunTier.RICK) return false;
        var predicate=OFFERS.get(id);
        if (predicate==null) return false;
        try { return predicate.test(player,stack); }
        catch (RuntimeException failure) {
            Diagnostics.error("CABINET_MODEL_AUTHORIZATION_FAILED model={}",id,failure);
            return false;
        }
    }

    private static boolean eligible(ServerPlayer player,ItemStack stack) {
        return player!=null && player.server.isSameThread() && player.isAlive() && !player.isSpectator()
                && stack!=null && !stack.isEmpty() && stack.getCount()==1;
    }

    public static boolean supports(ResourceLocation id, PortalGunTier tier) {
        if (id==null) return false;
        var entry = MODELS.get(id.toString());
        return entry != null && entry.tiers().contains(tier);
    }

    /** 【外观扩展】战利品、交易、实体掉落均可直接创建，不要求合成配方。发放方负责获取方式。 */
    public static ItemStack shell(ResourceLocation id) {
        if(!supports(id,PortalGunTier.RICK))throw new IllegalArgumentException("Not a green model: "+id);
        var item=new ItemStack(cn.zzydd.mcmod.rick_technology.registry.ModItems.GUN_SHELL.get());
        writeModel(item,id,CLASSIC);
        return item;
    }

    private static void writeModel(ItemStack item,ResourceLocation id,ResourceLocation base) {
        if(id.equals(base))item.removeTagKey(TAG);
        else item.getOrCreateTag().putString(TAG,id.toString());
    }

    public static boolean resolved(ItemStack stack) {
        return !hasSelection(stack) || storedId(stack).equals(id(stack).toString());
    }

    /** 按当前真正要装上外壳的枪复核资格。未授权进入柜子的型号不会被拆出。 */
    public static boolean canExchange(ServerPlayer player,ItemStack held,ItemStack other){
        if(!eligible(player,held)||player.connection==null||!eligible(player,other)||other==held
                ||!(held.getItem() instanceof PortalGunItem gun)||gun.tier()!=PortalGunTier.RICK
                ||!(other.getItem() instanceof cn.zzydd.mcmod.rick_technology.item.GunShellItem
                   ||other.getItem() instanceof PortalGunItem second && second.tier()==PortalGunTier.RICK)
                ||!resolved(held)||!resolved(other))return false;
        // 已到期的限定款可以卸下。退回的是空壳时没有第二把枪要安装它。
        return OFFERS.containsKey(id(held)) && canSelect(player,held,id(other))
                && (!(other.getItem() instanceof PortalGunItem) || canSelect(player,other,id(held)));
    }

    /** 只在柜子会话仍持有两件原物时执行。调用者在所有第三方查询后再做一次会话校验。 */
    public static boolean exchange(ServerPlayer player,InteractionHand hand,ItemStack held,ItemStack other,
                                   java.util.function.BooleanSupplier current){
        if(!canExchange(player,held,other)||!current.getAsBoolean()||player.getItemInHand(hand)!=held)return false;
        var incoming=id(other);
        var outgoing=id(held);
        if(incoming.equals(outgoing))return false;
        writeModel(other,outgoing,CLASSIC);
        writeModel(held,incoming,CLASSIC);
        player.getInventory().setChanged();
        GunFluidView.refreshAppearance(player,held);
        Diagnostics.debug("GUN_MODEL_EXCHANGED owner={} old={} new={}",player.getUUID(),outgoing,incoming);
        return true;
    }

    /** 读操作不建 NBT，不改旧档。资源提供者暂时卸载时仍保留原 ID。 */
    public static ResourceLocation id(ItemStack stack) {
        if(stack.getItem() instanceof cn.zzydd.mcmod.rick_technology.item.GunShellItem){
            var entry=MODELS.get(storedId(stack));
            return entry!=null && entry.tiers().contains(PortalGunTier.RICK)?entry.id():CLASSIC;
        }
        if (!(stack.getItem() instanceof PortalGunItem gun) || gun.tier() == PortalGunTier.PROTOTYPE)
            throw new IllegalArgumentException("Expected a green or yellow portal gun");
        var tag = stack.getTag();
        if (tag != null && tag.contains(TAG, Tag.TAG_STRING)) {
            String name = tag.getString(TAG);
            var entry = name.length() <= 256 ? MODELS.get(name) : null;
            if (entry != null && entry.tiers().contains(gun.tier())) return entry.id();
        }
        return defaultId(gun.tier());
    }

    private static ResourceLocation defaultId(PortalGunTier tier) {
        return tier == PortalGunTier.RICK ? CLASSIC : YELLOW;
    }

    /**
     * 【本体/附属共用的换模入口】调用方先在服务端验证自己的会话、解锁资格和持枪权限，
     * 再传入打开界面时绑定的原栈与明确的目标 ID。返回 true 代表确实更换过。
     * 禁止替换原栈：冷准备、补液和活动计费会话持有该对象。
     */
    public static boolean apply(ServerPlayer player, InteractionHand hand, ItemStack original, ResourceLocation target) {
        if (!eligible(player,original) || hand==null || player.getItemInHand(hand)!=original
                || !(original.getItem() instanceof PortalGunItem gun)
                || !supports(target, gun.tier())) return false;
        var previous = id(original);
        boolean reset = target.equals(defaultId(gun.tier()));
        if (target.equals(previous) && !(reset && hasSelection(original))) return false;
        writeModel(original,target,defaultId(gun.tier()));
        player.getInventory().setChanged();
        GunFluidView.refreshAppearance(player, original);
        Diagnostics.debug("GUN_MODEL_CHANGED owner={} hand={} previous={} target={}",
                player.getUUID(), hand, previous, target);
        return true;
    }

    /** 客户端陈列使用无 UUID、无升级的样品，不读取真实物品的账户或计费。不可放入玩家库存。 */
    public static ItemStack displaySample(ResourceLocation id) {
        if(BLUE.equals(id))return new ItemStack(cn.zzydd.mcmod.rick_technology.registry.ModItems.PROTOTYPE_PORTAL_GUN.get());
        if(YELLOW.equals(id))return new ItemStack(cn.zzydd.mcmod.rick_technology.registry.ModItems.EVIL_MORTY_PORTAL_GUN.get());
        if (!supports(id,PortalGunTier.RICK)) return ItemStack.EMPTY;
        var sample=new ItemStack(cn.zzydd.mcmod.rick_technology.registry.ModItems.RICK_PORTAL_GUN.get());
        if (!id.equals(CLASSIC)) sample.getOrCreateTag().putString(TAG,id.toString());
        sample.getOrCreateTag().putInt(cn.zzydd.mcmod.rick_technology.util.NbtKeys.GUN_PORTAL_FLUID,
                PortalGunTier.RICK.defaultFuelCapacity());
        return sample;
    }

    /** 读取存档原值，区分默认外观和暂时缺少提供者的型号。 */
    public static String storedId(ItemStack stack) {
        var tag=stack.getTag();
        return tag==null ? "" : tag.getString(TAG);
    }

    /** 区分没有记录的经典款和仍保留了缺失型号的枪。 */
    public static boolean hasSelection(ItemStack stack) {
        var tag = stack.getTag();
        return tag != null && tag.contains(TAG);
    }
}
