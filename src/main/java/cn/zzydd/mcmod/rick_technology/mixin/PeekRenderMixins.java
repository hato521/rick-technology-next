package cn.zzydd.mcmod.rick_technology.mixin;

import net.minecraftforge.fml.loading.FMLLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class PeekRenderMixins implements IMixinConfigPlugin {
    private Boolean acousticHooks;
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.contains(".acoustics.")) {
            if (acousticHooks == null) acousticHooks = cn.zzydd.mcmod.rick_technology.config.SoundPhysicsCompatibility.loadAtStartup();
            return acousticHooks;
        }
        if (mixinClassName.endsWith(".SnapshotOculusMixin")) {
            var mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("oculus") != null;
        }
        if (mixinClassName.endsWith(".PeekDistantHorizonsMixin")) {
            // DH's render entry points are internal. Enable this bridge only for the tested versions.
            var mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getMods().stream().anyMatch(mod ->
                    mod.getModId().equals("distanthorizons") && java.util.Set.of("3.3.0", "3.4.0").contains(mod.getVersion().toString()));
        }
        if (!mixinClassName.endsWith(".PeekVanillaLevelRendererMixin")) return true;
        // Embeddium supplies terrain setup itself and uses the passed Camera,
        // so the vanilla patch that centers it on the remote eye is redundant.
        var mods = FMLLoader.getLoadingModList();
        // The standalone transformation harness supplies vanilla classes without launching FML discovery.
        return mods == null || (mods.getModFileById("embeddium") == null && mods.getModFileById("rubidium") == null);
    }

    @Override public void acceptTargets(Set<String> own, Set<String> other) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
