package cn.zzydd.mcmod.rick_technology.mixin;

import java.util.Map;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ItemCooldowns.class)
public interface PortalCooldownEntries {
    @Accessor(value="f_41515_", remap=false)
    Map<Item, ?> rickTechnology$cooldownEntries();
}
