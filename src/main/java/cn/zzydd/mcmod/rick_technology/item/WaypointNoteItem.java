package cn.zzydd.mcmod.rick_technology.item;

import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypoint;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** A fixed address with an optional frozen miniature, independent of the original waypoint and file. */
public final class WaypointNoteItem extends Item {
    private static final String KEY = "rick_technology:waypoint_note";
    private static final java.util.regex.Pattern LABEL = java.util.regex.Pattern.compile("[a-z0-9_.-]*");

    public WaypointNoteItem() { super(new Properties().stacksTo(1)); }

    public static byte[] photo(ItemStack stack) {
        var data = stack.getTagElement(KEY);
        if (data == null || !data.contains("Photo",Tag.TAG_BYTE_ARRAY)) return new byte[0];
        var bytes = data.getByteArray("Photo");
        return bytes.length <= cn.zzydd.mcmod.rick_technology.snapshot.SnapshotImage.NOTE_BYTES
                ? bytes : new byte[0];
    }

    public record Note(String name, PortalGunData.Target target, int color, String author,
                       String region, String labelKey) {
        public ItemStack stack(String message) {
            return stack(message,new byte[0]);
        }
        public ItemStack stack(String message,byte[] photo) {
            ItemStack stack = new ItemStack(ModItems.WAYPOINT_NOTE.get());
            var data = stack.getOrCreateTagElement(KEY);
            data.putString("Dimension",target.dimension().toString());
            data.putInt("X",target.x());
            data.putInt("Y",target.y());
            data.putInt("Z",target.z());
            data.putBoolean("Horizontal",target.horizontal());
            data.putInt("Color",color);
            data.putString("Author",author);
            data.putString("Region",region);
            data.putString("Label",labelKey);
            data.putString("Name",message);
            if (photo.length > 0 && photo.length <= cn.zzydd.mcmod.rick_technology.snapshot.SnapshotImage.NOTE_BYTES)
                data.putByteArray("Photo",photo.clone());
            // 原版展示框只在物品有自定义名称时显示悬浮标签。直接使用同一条纯文本留言。
            stack.setHoverName(Component.literal(message));
            return stack;
        }

        public Component dimensionName() {
            var id = target.dimension();
            String key = labelKey.isEmpty() ? id.toLanguageKey("dimension.rick_technology") : labelKey;
            var label = Component.translatableWithFallback(key,id.toString());
            return region.isEmpty() ? label : Component.literal(region + " · ").append(label);
        }

        public String coords() { return "X " + target.x() + "    Y " + target.y() + "    Z " + target.z(); }
        public Component direction() { return text(target.horizontal() ? "horizontal" : "vertical"); }
    }

    public static Component text(String key, Object... args) {
        return Component.translatable("gui.rick_technology.note." + key,args);
    }

    public static boolean validName(String value) {
        return !value.isBlank() && value.length() <= PortalWaypoint.MAX_NAME_LENGTH
                && value.codePoints().noneMatch(ch -> Character.isISOControl(ch) || ch == 167
                    || (ch >= 0xd800 && ch <= 0xdfff) || ch == 0x2028 || ch == 0x2029);
    }

    public static int color(ItemStack stack) {
        var data = stack.getTagElement(KEY);
        return data == null ? 10 : data.getInt("Color");
    }

    public static Note read(ItemStack stack) {
        if (!stack.is(ModItems.WAYPOINT_NOTE.get())) return null;
        var data = stack.getTagElement(KEY);
        if (data == null || !data.contains("X",Tag.TAG_INT) || !data.contains("Y",Tag.TAG_INT)
                || !data.contains("Z",Tag.TAG_INT) || !data.contains("Horizontal",Tag.TAG_BYTE)
                || !data.contains("Color",Tag.TAG_INT)) return null;
        var id = ResourceLocation.tryParse(data.getString("Dimension"));
        int x = data.getInt("X"), y = data.getInt("Y"), z = data.getInt("Z"), dye = color(stack);
        String author = data.getString("Author"), region = data.getString("Region"), label = data.getString("Label");
        // 铁砧改名时同步使用玩家看见的纯文本。清除铁砧名称则保留落笔时的原文。
        String name = stack.hasCustomHoverName() ? stack.getHoverName().getString().trim() : data.getString("Name");
        if (id == null || id.getPath().isEmpty() || !Level.isInSpawnableBounds(new BlockPos(x,y,z))
                || dye < 0 || dye >= PortalWaypoint.COLOR_COUNT || !validName(name)
                || !validName(author) || region.length() > 64 || label.length() > 256
                || !LABEL.matcher(label).matches()) return null;
        return new Note(name,new PortalGunData.Target(x,y,z,id,data.getBoolean("Horizontal")),dye,author,region,label);
    }

    @Override public void appendHoverText(ItemStack stack, Level level, List<Component> lines, TooltipFlag flag) {
        var note = read(stack);
        if (note == null) { lines.add(text("invalid")); return; }
        lines.add(getDescription().copy().withStyle(ChatFormatting.AQUA));
        lines.add(note.dimensionName().copy().append(" · ").append(note.direction()));
        lines.add(Component.literal(note.coords()).withStyle(ChatFormatting.GRAY));
        lines.add(text("from",note.author()).copy().withStyle(ChatFormatting.DARK_AQUA));
        lines.add(text("hint").copy().withStyle(ChatFormatting.GRAY));
    }
}
