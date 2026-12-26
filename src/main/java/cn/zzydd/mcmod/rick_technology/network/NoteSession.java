package cn.zzydd.mcmod.rick_technology.network;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.PortalTargetCommitted;
import cn.zzydd.mcmod.rick_technology.api.RickTechnologyApi;
import cn.zzydd.mcmod.rick_technology.api.WaypointNoteAccess;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem;
import cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem.Note;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.menu.PortalGunMenu;
import cn.zzydd.mcmod.rick_technology.snapshot.SnapshotServer;
import cn.zzydd.mcmod.rick_technology.network.NotePackets.*;
import cn.zzydd.mcmod.rick_technology.waypoint.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;

import java.util.UUID;

import static cn.zzydd.mcmod.rick_technology.item.WaypointNoteItem.text;

/** One outstanding paper preview per gun menu. Direct imprints share the checks and delivery only. */
public final class NoteSession {
    private record View(UUID ticket, Note note, PortalWaypoint original, ItemFrame frame, UUID revision, byte[] photo) {}
    private View active;
    private UUID opening;

    public static void read(ServerPlayer player, ItemFrame frame) {
        if (!(player.containerMenu instanceof PortalGunMenu menu) || menu.hand() != InteractionHand.MAIN_HAND
                || !menu.stillValid(player) || player.isSpectator()) return;
        ItemStack source = frame == null ? player.getOffhandItem() : frame.getItem();
        Note note = WaypointNoteItem.read(source);
        if (note == null) { player.displayClientMessage(text("invalid"),true); return; }
        var access = check(player,menu.hand(),note.target().dimension(),WaypointNoteAccess.Action.READ);
        Component missing = access.missing() ? access.refusal() : null;
        var choice = NoteNames.choose(PortalWaypointStore.get(player),note.name(),note.target(),note.color());
        var view = new View(UUID.randomUUID(),note,null,frame,null,WaypointNoteItem.photo(source));
        menu.notes.active = missing == null ? view : null;
        SnapshotPackets.send(player,new Preview(menu.containerId,view.ticket,WaypointMutationPayload.NEW_ID,
                note.stack(note.name(),view.photo),choice.name(),choice.existing(),missing));
        Diagnostics.debug("NOTE_READ player={} frame={} missing={} bytes={}",player.getUUID(),frame!=null,
                missing!=null,view.photo.length);
    }

    /** 维度提供方完成删除时通知。已开的纸条和再次打开时使用同一套失效判定。 */
    public static void recheck(ServerPlayer player) {
        if (!(player.containerMenu instanceof PortalGunMenu menu)) return;
        View view = menu.notes.active;
        if (view == null) return;
        var access = check(player,menu.hand(),view.note.target().dimension(),WaypointNoteAccess.Action.READ);
        if (!access.missing()) return;
        menu.notes.active = null;
        SnapshotPackets.send(player,new Reply(menu.containerId,view.ticket,false,access.refusal(),"",true));
    }

    static void preview(ServerPlayer player,Draft draft) {
        if (player == null || !(player.containerMenu instanceof PortalGunMenu menu)
                || menu.containerId != draft.menu()) return;
        menu.notes.begin(player,menu,draft);
    }

    private void begin(ServerPlayer player, PortalGunMenu menu, Draft draft) {
        active = null;
        opening = draft.key();
        var fields = draft.fields();
        var point = find(player,fields.id());
        if (!menu.stillValid(player) || player.isSpectator() || point == null
                || fields.hand()!=menu.hand() || fields.action()!=WaypointMutationPayload.Action.UPDATE
                || fields.capture()!=null || draft.key().equals(WaypointMutationPayload.NEW_ID)) {
            reject(player,draft,text("changed")); return;
        }
        var target = new PortalGunData.Target(fields.x(),fields.y(),fields.z(),fields.dimension(),fields.horizontal());
        // 可修改坐标，但新选的维度必须在本服当前维度表中。只有原地址容许休眠维度。
        if (!WaypointNoteItem.validName(fields.name().trim()) || fields.color()<0 || fields.color()>=PortalWaypoint.COLOR_COUNT
                || !Level.isInSpawnableBounds(new BlockPos(fields.x(),fields.y(),fields.z()))
                || (!point.dimension().equals(fields.dimension()) &&
                    player.server.getLevel(ResourceKey.create(Registries.DIMENSION,fields.dimension()))==null)) {
            reject(player,draft,text("invalid")); return;
        }
        var access = check(player,menu.hand(),target.dimension(),WaypointNoteAccess.Action.PRINT);
        if (access.refusal()!=null) { reject(player,draft,access.refusal()); return; }
        var note = new Note(fields.name().trim(),target,fields.color(),player.getGameProfile().getName(),
                access.region(),access.label());
        boolean unchanged = point.x()==target.x() && point.y()==target.y() && point.z()==target.z()
                && point.horizontal()==target.horizontal() && point.dimension().equals(target.dimension());
        // 只有实物来源点仍指向同一地址及终端方向时才借图。不能按同址搜索其他点的照片。
        if (!unchanged) {
            show(player,menu,draft,point,note,null,new byte[0]);
        } else if (!SnapshotServer.noteThumbnail(player,point.id(),(revision,photo) ->
                show(player,menu,draft,point,note,revision,photo))) {
            reject(player,draft,text("busy"));
        }
    }

    private void show(ServerPlayer player, PortalGunMenu menu, Draft draft, PortalWaypoint point,
                      Note note, UUID revision, byte[] photo) {
        if (!draft.key().equals(opening) || player.containerMenu != menu) return;
        if (!menu.stillValid(player) || !current(player,point,revision)) {
            reject(player,draft,text("changed")); return;
        }
        opening = null;
        active = new View(UUID.randomUUID(),note,point,null,revision,photo);
        SnapshotPackets.send(player,new Preview(menu.containerId,active.ticket,draft.key(),
                note.stack(note.name(),photo),note.name(),false,null));
        Diagnostics.debug("NOTE_PREVIEW player={} point={} bytes={}",player.getUUID(),point.id(),photo.length);
    }

    private static boolean current(ServerPlayer player,PortalWaypoint point,UUID revision) {
        return point.equals(find(player,point.id())) &&
                (revision==null || SnapshotServer.sameRevision(player,point.id(),revision));
    }

    private void reject(ServerPlayer player,Draft draft,Component reason) {
        opening = null;
        Diagnostics.debug("NOTE_PREVIEW_REJECTED player={} point={}",player.getUUID(),draft.fields().id());
        SnapshotPackets.send(player,new Reply(draft.menu(),draft.key(),false,reason,""));
    }

    static void handle(ServerPlayer player, Request request) {
        if (player == null || !(player.containerMenu instanceof PortalGunMenu menu)
                || menu.containerId != request.menu()) return;
        var result = menu.stillValid(player) && !player.isSpectator()
                ? menu.notes.apply(player,menu,request) : error(request,text("changed"));
        Diagnostics.debug("NOTE_ACTION player={} menu={} action={} result={}",player.getUUID(),request.menu(),
                request.action(),
                        result.message().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents translated
                        ? translated.getKey() : result.done() ? "ok" : "rejected");
        SnapshotPackets.send(player,result);
    }

    private Reply apply(ServerPlayer player, PortalGunMenu menu, Request request) {
        View view = active;
        if (view == null || !view.ticket.equals(request.key())) return error(request,text("changed"));
        // 先撤回票号，成功后重复包与重入都不能再扣纸或提交目标。可修正的失败允许原页重试。
        active = null;
        Reply reply = finish(player,menu,view,request);
        if (!reply.done() && !reply.missing() && active == null) active = view;
        return reply;
    }

    private Reply finish(ServerPlayer player, PortalGunMenu menu, View view, Request request) {
        Note note = view.note;
        var target = note.target();
        if (view.original != null) {
            if (request.action() != Action.PRINT || !current(player,view.original,view.revision))
                return error(request,text("changed"));
            String message = request.name().trim();
            if (message.isEmpty()) message = note.name();
            if (!WaypointNoteItem.validName(message)) return error(request,text("invalid"));
            var permission = check(player,menu.hand(),target.dimension(),WaypointNoteAccess.Action.PRINT);
            if (permission.refusal() != null) return denied(request,permission);
            Component failure = print(player,note.stack(message,view.photo),false);
            return failure == null ? success(request,text("printed")) : error(request,failure);
        }

        if (view.frame != null && !NoteFrames.reachable(player,view.frame)) return error(request,text("changed"));
        ItemStack source = view.frame == null ? player.getOffhandItem() : view.frame.getItem();
        if (!note.equals(WaypointNoteItem.read(source)) || !java.util.Arrays.equals(view.photo,WaypointNoteItem.photo(source)))
            return error(request,text("changed"));
        boolean select = request.action() == Action.SELECT;
        if (!select && request.action() != Action.SAVE) return error(request,text("invalid"));
        var access = check(player,menu.hand(),target.dimension(),select ? WaypointNoteAccess.Action.SELECT : WaypointNoteAccess.Action.SAVE);
        if (access.refusal() != null) return denied(request,access);
        if (select) {
            // 纸条没有原作者的收藏身份。只有明确选址才替换请求；本人原有枪口距离保持原值。
            boolean ok = PortalTargetCommitted.select(player,menu.hand(),target,PlayerPortalTarget.distance(player),false);
            return ok ? success(request,Component.translatable("message.rick_technology.target_saved"))
                    : error(request,Component.translatable("message.rick_technology.target_rejected"));
        }
        return save(player,menu,request,target);
    }

    private static WaypointNoteAccess check(ServerPlayer player, InteractionHand hand, ResourceLocation id,
                                             WaypointNoteAccess.Action action) {
        var check = new WaypointNoteAccess(player,hand,action,id);
        if (RickTechnologyApi.isExternalDimension(id)) {
            check.reject(text("external"));
            return check;
        }
        MinecraftForge.EVENT_BUS.post(check);
        if (action != WaypointNoteAccess.Action.READ && !check.known()
                && player.server.getLevel(ResourceKey.create(Registries.DIMENSION,id)) == null)
            check.reject(text("missing"));
        return check;
    }

    private static PortalWaypoint find(ServerPlayer player, UUID id) {
        for (var point : PortalWaypointStore.get(player)) if (point.id().equals(id)) return point;
        return null;
    }

    /**
     * 服务端主线程的实物拓印入口。调用方（如主附属的量子定位芯片）判定主手工具和地址来源。
     * 只消耗副手的一张普通纸，无照片，不依赖菜单预览。成功返回 null，失败返回原因并保留纸张。
     */
    @javax.annotation.Nullable
    public static Component printFromOffhand(ServerPlayer player, PortalGunData.Target target, String name, int color) {
        if (!player.server.isSameThread() || player.isSpectator() || !player.isAlive() || player.isRemoved()
                || player.containerMenu != player.inventoryMenu) return text("changed");
        if (!WaypointNoteItem.validName(name) || color < 0 || color >= PortalWaypoint.COLOR_COUNT
                || !Level.isInSpawnableBounds(new BlockPos(target.x(),target.y(),target.z()))) return text("invalid");
        ItemStack tool = player.getMainHandItem();
        var access = check(player,InteractionHand.MAIN_HAND,target.dimension(),WaypointNoteAccess.Action.PRINT);
        if (access.refusal() != null) return access.refusal();
        if (player.getMainHandItem() != tool || player.containerMenu != player.inventoryMenu
                || player.isRemoved() || !player.isAlive() || player.isSpectator()) return text("changed");
        var note = new Note(name,target,color,player.getGameProfile().getName(),access.region(),access.label());
        ItemStack paper = note.stack(name);
        if (WaypointNoteItem.read(paper) == null) return text("invalid");
        return print(player,paper,true);
    }

    @javax.annotation.Nullable
    private static Component print(ServerPlayer player, ItemStack note, boolean offhandOnly) {
        var inv = player.getInventory();
        int source = -1;
        // 菜单印制仍优先找单张。实物拓印只认副手，不替换背包里其他纸张。
        for (int i = offhandOnly ? inv.items.size() : 0; i <= inv.items.size(); i++) {
            int slot = i == inv.items.size() ? Inventory.SLOT_OFFHAND : i;
            ItemStack stack = inv.getItem(slot);
            if (!stack.is(Items.PAPER) || stack.hasTag()) continue;
            if (stack.getCount() == 1) { source = slot; break; }
            if (source < 0) source = slot;
        }
        if (source < 0) return text("no_paper");
        ItemStack paper = inv.getItem(source);
        int destination = source;
        if (paper.getCount() > 1) {
            int free = inv.getFreeSlot();
            if (free < 0) return text("no_space");
            paper.shrink(1);
            // 直接拓印后副手必须变成纸条，长按或迟到的使用包就不能再扣一张。
            if (offhandOnly) inv.setItem(free,paper);
            else destination = free;
        }
        inv.setItem(destination,note);
        inv.setChanged();
        player.inventoryMenu.broadcastChanges();
        return null;
    }

    private static Reply save(ServerPlayer player, PortalGunMenu menu, Request request, PortalGunData.Target target) {
        String name = request.name().trim();
        int color = request.color();
        if (!WaypointNoteItem.validName(name) || color < 0 || color >= PortalWaypoint.COLOR_COUNT)
            return error(request,text("invalid"));
        var points = PortalWaypointStore.get(player);
        var choice = NoteNames.choose(points,name,target,color);
        if (choice.existing()) return success(request,text("already",choice.name()));
        if (points.size() >= ServerConfig.maxWaypointsPerPlayer()) return error(request,text("full"));
        if (!choice.name().equals(name))
            return new Reply(request.menu(),request.key(),false,text("renamed"),choice.name());
        // 复用本体创建及附属的休眠保存入口，不单独修改存档或复制其他人的历史来源。
        ModNetworking.mutateWaypoint(new WaypointMutationPayload(WaypointMutationPayload.Action.CREATE,
                menu.hand(),WaypointMutationPayload.NEW_ID,name,target.x(),target.y(),target.z(),
                target.dimension(),target.horizontal(),color),player);
        return PortalWaypointStore.get(player).size() == points.size() + 1
                ? success(request,text("saved",name)) : error(request,text("failed"));
    }

    private static Reply denied(Request request,WaypointNoteAccess check) {
        return new Reply(request.menu(),request.key(),false,check.refusal(),"",check.missing());
    }
    private static Reply success(Request request, Component message) {
        return new Reply(request.menu(),request.key(),true,message,"");
    }
    private static Reply error(Request request, Component message) {
        return new Reply(request.menu(),request.key(),false,message,"");
    }
}
