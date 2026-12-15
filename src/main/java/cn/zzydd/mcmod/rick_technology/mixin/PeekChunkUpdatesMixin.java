package cn.zzydd.mcmod.rick_technology.mixin;

import cn.zzydd.mcmod.rick_technology.portal.peek.PortalPeekView;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(value = ChunkHolder.class, remap = false)
abstract class PeekChunkUpdatesMixin {
    @Shadow @Final private ChunkPos f_140009_;
    @Shadow @Final private LevelHeightAccessor f_142983_;

    @Redirect(method = {"m_140056_", "m_140036_"}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ChunkHolder;m_140085_()Lnet/minecraft/world/level/chunk/LevelChunk;"),
            require = 2)
    private LevelChunk rick$includeWatchedFullChunk(ChunkHolder holder) {
        LevelChunk ticking = holder.getTickingChunk();
        return ticking != null || !(f_142983_ instanceof ServerLevel level)
                ? ticking : PortalPeekView.viewChunkForChange(level, f_140009_, holder);
    }

    @Redirect(method = "m_140054_", at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"))
    private boolean rick$needsUpdatePacket(List<ServerPlayer> players) {
        return players.isEmpty() && (!(f_142983_ instanceof Level world) || !PortalPeekView.tracksChunk(world, f_140009_));
    }

    @Inject(method = "m_288202_", at = @At("HEAD"))
    private void rick$copyPacket(List<ServerPlayer> players, Packet<?> packet, CallbackInfo callback) {
        if (f_142983_ instanceof Level world) PortalPeekView.forwardChunk(world, f_140009_, packet);
    }
}
