package cn.zzydd.mcmod.rick_technology.item;

import cn.zzydd.mcmod.rick_technology.api.GunModels;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import java.util.List;

/** 只代表一副可交换的绿枪外壳。没有枪的能量能力、身份、开火或升级入口。 */
public final class GunShellItem extends Item {
    public GunShellItem(){super(new Item.Properties().stacksTo(1));}

    @Override public Component getName(ItemStack stack) {
        var id=GunModels.id(stack);
        var label=GunModels.resolved(stack)
                ?Component.translatableWithFallback(id.toLanguageKey("gun_model"),id.getPath())
                :Component.translatable("gui.rick_technology.cabinet_missing");
        return Component.translatable(getDescriptionId(),label);
    }

    @Override public void appendHoverText(ItemStack stack,Level level,List<Component> lines,TooltipFlag flag){
        lines.add(Component.translatable("item.rick_technology.gun_shell.hint")
                .withStyle(net.minecraft.ChatFormatting.GRAY));
        if(!GunModels.resolved(stack))lines.add(Component.literal(GunModels.storedId(stack))
                .withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
    }

    @Override public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> consumer){
        consumer.accept(cn.zzydd.mcmod.rick_technology.client.gun.GunItemRenderer.extension());
    }
}
