package cn.zzydd.mcmod.rick_technology.mixin;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = ClientPacketListener.class, remap = false)
public interface PeekClientConnectionAccess {
    @Accessor("f_104889_") ClientLevel rick$level();
    @Accessor("f_104889_") void rick$level(ClientLevel level);
}
