package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.network.NetworkEvent;
import java.util.function.Supplier;

/** Colors belong to the authenticated sender and are captured when a green door is created. */
public record FacePalette(int base, int surface, int highlight) {
    public static final FacePalette AUTO = new FacePalette(-1,-1,-1);
    public static final String KEY = "RickPortalFace";
    public FacePalette {
        base = checked(base); surface = checked(surface); highlight = checked(highlight);
    }
    private static int checked(int rgb) { return rgb >= 0 && rgb <= 0xffffff ? rgb : -1; }
    public int[] colors() { return new int[]{base,surface,highlight}; }
    public static FacePalette read(CompoundTag tag) {
        int[] c = tag.getIntArray(KEY);
        return c.length == 3 ? new FacePalette(c[0],c[1],c[2]) : AUTO;
    }
    public void encode(FriendlyByteBuf b) { b.writeInt(base); b.writeInt(surface); b.writeInt(highlight); }
    public static FacePalette decode(FriendlyByteBuf b) { return new FacePalette(b.readInt(),b.readInt(),b.readInt()); }
    public static void handle(FacePalette palette, Supplier<NetworkEvent.Context> context) {
        var ctx = context.get();
        ctx.enqueueWork(() -> {
            var owner = ctx.getSender();
            if (owner != null) {
                owner.getPersistentData().putIntArray(KEY,palette.colors());
                Diagnostics.debug("PORTAL_OWNER_PALETTE player={} palette={}",owner.getUUID(),palette);
            }
        });
        ctx.setPacketHandled(true);
    }
}
