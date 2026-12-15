package cn.zzydd.mcmod.rick_technology.api;

import net.minecraft.world.item.ItemStack;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/** Ordinary reservoir notifications are synchronous and run after the new balance is visible. */
public final class PortalFluidAccounts {
    private static final CopyOnWriteArrayList<BiConsumer<ItemStack, Integer>> OBSERVERS = new CopyOnWriteArrayList<>();

    public static void onChanged(BiConsumer<ItemStack, Integer> observer) {
        OBSERVERS.add(Objects.requireNonNull(observer));
    }

    public static void changed(ItemStack gun, int amount) {
        for (var observer : OBSERVERS) observer.accept(gun, amount);
    }

    private PortalFluidAccounts() {}
}
