package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.portal.PortalPairService;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.util.ITeleporter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Forge 1.20.1. A LOWEST listener could still run before another mod at LOWEST. Recheck
 * only the in-flight personal link after all travel listeners and before player removal. */
@Mixin(value = ServerPlayer.class, remap = false)
abstract class PersonalTravelMixin {
    @Inject(method = "changeDimension(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraftforge/common/util/ITeleporter;)Lnet/minecraft/world/entity/Entity;",
            // First write to ServerPlayer.isChangingDimension. A rejected ForgeHooks
            // travel event has already returned null, and no removal event has run yet.
            at = @At(value = "FIELD", target = "Lnet/minecraft/server/level/ServerPlayer;f_8927_:Z",
                    opcode = org.objectweb.asm.Opcodes.PUTFIELD, ordinal = 0, remap = false),
            cancellable = true, require = 1, remap = false)
    private void rick$finalAdmission(ServerLevel destination, ITeleporter teleporter,
                                      CallbackInfoReturnable<Entity> result) {
        if (!PortalPairService.permitsTransition((ServerPlayer)(Object)this, destination, teleporter))
            result.setReturnValue(null);
    }
}

