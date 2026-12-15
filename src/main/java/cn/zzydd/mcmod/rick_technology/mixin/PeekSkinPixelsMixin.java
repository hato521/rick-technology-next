package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.client.render.PortalHeadContact;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.HttpTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=HttpTexture.class,remap=false)
abstract class PeekSkinPixelsMixin {
    @Inject(method="m_118020_",at=@At("HEAD"))
    private void rickTechnology$rememberHatPixels(NativeImage pixels,CallbackInfo callback) {
        PortalHeadContact.skinUploaded((HttpTexture)(Object)this,pixels);
    }
}
