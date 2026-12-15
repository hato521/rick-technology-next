package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.api.GunDisplay.*;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle.ScreenBlock;
import cn.zzydd.mcmod.rick_technology.item.gun.*;
import cn.zzydd.mcmod.rick_technology.mixin.PortalCooldownEntries;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import cn.zzydd.mcmod.rick_technology.world.SubAetherInterference;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** One server-selected page for the holder and everyone tracking that player. No private target data. */
public record GunScreenPacket(UUID owner, int entityId, InteractionHand hand, int slot, int equipChoice, Page page) {
    private static final WeakHashMap<ServerPlayer,Object> OPENING_COOLDOWN=new WeakHashMap<>();

    public void encode(FriendlyByteBuf b) {
        b.writeUUID(owner); b.writeVarInt(entityId); b.writeEnum(hand); b.writeByte(slot); b.writeByte(equipChoice); b.writeEnum(page.art());
        b.writeUtf(page.first(),256); b.writeUtf(page.second(),256); b.writeLong(page.clock()); b.writeBoolean(page.status());
    }
    public static GunScreenPacket decode(FriendlyByteBuf b) {
        return new GunScreenPacket(b.readUUID(),b.readVarInt(),b.readEnum(InteractionHand.class),b.readByte(),b.readUnsignedByte(),
                new Page(b.readEnum(Art.class),b.readUtf(256),b.readUtf(256),b.readLong(),b.readBoolean()));
    }
    public static void handle(GunScreenPacket packet,Supplier<NetworkEvent.Context> context) {
        var ctx=context.get();
        ctx.enqueueWork(() -> cn.zzydd.mcmod.rick_technology.client.gun.GunItemRenderer.receive(packet));
        ctx.setPacketHandled(true);
    }
    private static Object cooldown(ServerPlayer p,ItemStack gun) {
        return ((PortalCooldownEntries)p.getCooldowns()).rickTechnology$cooldownEntries().get(gun.getItem());
    }
    public static void opened(ServerPlayer p,ItemStack gun) {
        if (HeldGunDisplays.green(gun)) OPENING_COOLDOWN.put(p,cooldown(p,gun));
    }
    public static void reject(ServerPlayer p,ItemStack gun,ScreenBlock reason) {
        if (REPLY.get()==null || !REPLY.get().cancelled()) HeldGunDisplays.reject(p,gun,reason);
    }
    private record Reply(boolean cancelled, net.minecraft.network.chat.Component reason) {}
    private static final ThreadLocal<Reply> REPLY = new ThreadLocal<>();

    /** During the original async callback, distinguish a cancelled request from a failed shot. */
    public static boolean replyCancelled() {
        var reply = REPLY.get();
        return reply != null && reply.cancelled();
    }

    static net.minecraft.network.chat.Component failureNotice(net.minecraft.network.chat.Component fallback) {
        var reply = REPLY.get();
        if (reply != null && reply.cancelled()) return null;
        var reason = reply == null ? null : reply.reason();
        return reason == null ? fallback : reason.copy().withStyle(net.minecraft.ChatFormatting.RED);
    }
    public static void finishReply(boolean cancelled,java.util.function.Consumer<Boolean> callback,boolean opened) {
        finishReply(cancelled,callback,opened,null);
    }
    public static void finishReply(boolean cancelled,java.util.function.Consumer<Boolean> callback,boolean opened,
                                   net.minecraft.network.chat.Component reason) {
        var previous=REPLY.get();
        REPLY.set(new Reply(cancelled,reason));
        try { callback.accept(opened); }
        finally { if (previous==null) REPLY.remove(); else REPLY.set(previous); }
    }
    static ScreenBlock blocker(ServerPlayer p,ItemStack gun) {
        var account=PortalLifecycle.account(gun);
        var reason=account.screenBlock(p,gun);
        if (!account.usesPortalPlacement(gun)) return reason;
        var target=PlayerPortalTarget.saved(p, gun);
        boolean jammed=target==null ? SubAetherInterference.strengthAt(p.serverLevel(),p.getX(),p.getY(),p.getZ()).blocks(false)
                : ModNetworking.strongestInterference(p,target).blocks(false);
        if (jammed) return ScreenBlock.JAMMED;
        if (reason==ScreenBlock.READY && p.getCooldowns().isOnCooldown(gun.getItem()) && cooldown(p,gun)!=OPENING_COOLDOWN.get(p))
            return ScreenBlock.UNAVAILABLE;
        return reason;
    }
}
