package cn.zzydd.mcmod.rick_technology.api;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraftforge.eventbus.api.Event;

/**
 * 服务端游戏线程。活跃维度默认可解析，独立外档在发事件前排除。
 * 维度提供者可用目录确认休眠地址，并提供公开区域名与本地化维度键。
 * 菜单印制预览和落笔各查一次。直接拓印仅落笔时查，PRINT 的主手也可以是拓印工具。
 * 读纸不授权，收藏与选址各自重新检查，拒绝优先。
 */
public final class WaypointNoteAccess extends Event {
    public enum Action { READ, PRINT, SAVE, SELECT }
    public final ServerPlayer player;
    public final InteractionHand hand;
    public final Action action;
    public final ResourceLocation dimension;
    private boolean known;
    private String region = "", label = "";
    private Component refusal;
    private boolean missing;

    public WaypointNoteAccess(ServerPlayer player, InteractionHand hand, Action action, ResourceLocation dimension) {
        this.player = player;
        this.hand = hand;
        this.action = action;
        this.dimension = dimension;
    }

    public void describe(String region, String translationKey) {
        known = true;
        this.region = region;
        label = translationKey;
    }

    public void reject(Component reason) { if (refusal == null) refusal = reason; }
    /** 仅地址所属的实例消失时使用。暂时封锁、休眠和玩家资格不足均不能抹掉显示。 */
    public void missing(Component reason) { missing = true; refusal = reason; }
    public boolean missing() { return missing; }
    public Component refusal() { return refusal; }
    public boolean known() { return known; }
    public String region() { return region; }
    public String label() { return label; }
}
