package cn.zzydd.mcmod.rick_technology.registry;

import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.energy.PortalGunEnergyStorage;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Attaches the standard Forge energy capability to the three portal guns.
 * Forge 1.20.1 exposes ForgeCapabilities.ENERGY (IEnergyStorage); block
 * entities expose it by overriding getCapability directly.
 */
public final class ModCapabilities {
    private static final ResourceLocation GUN_ENERGY = RickPortalTechnology.id("gun_energy");

    public static void register() {
        MinecraftForge.EVENT_BUS.register(ModCapabilities.class);
    }

    @SubscribeEvent
    public static void attachItemCapabilities(AttachCapabilitiesEvent<ItemStack> event) {
        ItemStack stack = event.getObject();
        if (!(stack.getItem() instanceof PortalGunItem gun)) return;
        event.addCapability(GUN_ENERGY, new ICapabilityProvider() {
            private final LazyOptional<PortalGunEnergyStorage> storage =
                    LazyOptional.of(() -> new PortalGunEnergyStorage(stack, gun));

            @Override
            public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
                return ForgeCapabilities.ENERGY.orEmpty(capability, storage.cast());
            }
        });
    }

    private ModCapabilities() {
    }
}
