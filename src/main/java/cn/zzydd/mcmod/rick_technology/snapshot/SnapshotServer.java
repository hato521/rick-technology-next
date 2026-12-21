package cn.zzydd.mcmod.rick_technology.snapshot;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.RickPortalTechnology;
import cn.zzydd.mcmod.rick_technology.api.PortalLifecycle;
import cn.zzydd.mcmod.rick_technology.config.ServerConfig;
import cn.zzydd.mcmod.rick_technology.history.PortalHistoryStore;
import cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.*;
import cn.zzydd.mcmod.rick_technology.portal.PortalEntity;
import cn.zzydd.mcmod.rick_technology.waypoint.PortalWaypointStore;
import cn.zzydd.mcmod.rick_technology.waypoint.PlayerPortalTarget;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Path;
import java.util.*;

import static cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.*;

/** All authorization, destination and lifetime decisions are made on the server thread.
 * A shot can feed a replaceable favorite and a frozen history endpoint independently. */
@Mod.EventBusSubscriber(modid=RickPortalTechnology.MOD_ID)
public final class SnapshotServer {
    private static final String ORIGIN="rick_technology:photo_origin", POINT_ID="rick_technology:photo_point",
            REVISION="rick_technology:photo_revision";
    private static final Map<MinecraftServer,SnapshotServer> servers=new IdentityHashMap<>();
    private static final byte[] EMPTY=new byte[0];
    private final Map<UUID,Session> sessions=new HashMap<>();
    private final SnapshotFiles files;

    private SnapshotServer(MinecraftServer server){ files=new SnapshotFiles(server); }
    private static SnapshotServer of(MinecraftServer server){ return servers.computeIfAbsent(server,SnapshotServer::new); }
    private static SnapshotBook book(ServerPlayer p){return SnapshotBook.of(p.server,p.getUUID());}

    private static final class Session {
        final Map<UUID,Ticket> pending=new LinkedHashMap<>();
        int readTick,reads,activeReads;
    }
    private static final class Ticket {
        final int expires;
        final UUID history,revision;
        final int kind;
        boolean peek;
        UUID point;
        int offset;
        byte[] bytes;
        Ticket(int expires,UUID point,UUID revision,UUID history,int kind){
            this.expires=expires;this.point=point;this.revision=revision;this.history=history;this.kind=kind;
        }
    }
    private Session session(ServerPlayer p){ return sessions.computeIfAbsent(p.getUUID(),id->new Session()); }

    @SubscribeEvent public static void loggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer p))return;
        var index=book(p);
        var live=new HashSet<UUID>();
        for(var row:PortalHistoryStore.get(p))live.add(row.id());
        for(UUID id:List.copyOf(index.history.keySet()))if(!live.contains(id))removeHistory(p,id);
        of(p.server).trim(p,index);
    }
    @SubscribeEvent public static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer p)of(p.server).sessions.remove(p.getUUID());
    }
    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || event.getServer().getTickCount()%20!=0)return;
        var instance=servers.get(event.getServer());
        if(instance==null)return;
        int now=event.getServer().getTickCount();
        for(Session s:instance.sessions.values())s.pending.values().removeIf(t->t.expires-now<=0);
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        var instance=servers.remove(event.getServer());
        if(instance!=null)instance.files.stop();
    }

    /** A cold entrance can appear long before charging. Stage locally now, authorize
     * the upload only if commit actually records this pair. */
    public static void staged(ServerPlayer p,PortalEntity source){
        shootSource(p,source,STAGE);
    }
    private static void shootSource(ServerPlayer p,PortalEntity source,int mode) {
        if(!online(p))return;
        // Placement.source fixes a hit face to the outward block normal at creation.
        // Never raycast the wall again, including after edits or delayed mount.
        Vec3 look=Vec3.atLowerCornerOf(source.normal().getNormal());
        send(p,new Shot(source.pairId(),mode,source.level().dimension().location(),source.position(),look));
    }
    @SubscribeEvent public static void finish(PortalLifecycle.Finished event){
        if(!event.opened && online(event.request.player)){
            var p=event.request.player;
            send(p,new Shot(event.request.id,CANCEL,p.level().dimension().location(),Vec3.ZERO,Vec3.ZERO));
        }
    }
    public static void entrance(PortalLifecycle.Requested request, PortalEntity source) {
        var p=request.player;
        var data=source.getPersistentData();
        data.putBoolean(ORIGIN,true);
        UUID point=request.waypoint;
        if(point!=null && PlayerPortalTarget.matches(p,point,request.selected)){
            data.putUUID(POINT_ID,point);
            data.putUUID(REVISION,book(p).revision(point));
        }
    }
    public static void committed(ServerPlayer p,PortalEntity source,boolean staged){
        if(!online(p))return;
        var index=book(p);
        UUID id=source.pairId();
        index.history.put(id,new SnapshotBook.History());
        index.setDirty();
        if(of(p.server).issue(p,id,null,null,id,SOURCE))shootSource(p,source,staged?ACCEPT:CAPTURE);
    }

    @SubscribeEvent public static void closed(PortalLifecycle.Closed event) {
        for(var face:event.close.endpoints){
            if(!face.getPersistentData().getBoolean(ORIGIN))continue;
            var server=face.getServer();
            if(server==null)return;
            var index=SnapshotBook.of(server,face.ownerId());
            var row=index.history.get(face.pairId());
            if(row!=null){
                row.flags|=CLOSED;
                index.setDirty();
                var p=server.getPlayerList().getPlayer(face.ownerId());
                if(p!=null)invalidate(p,face.pairId(),DESTINATION);
            }
            break;
        }
    }

    /** Can only cancel work. The first visible frame and the normal endpoint checks remain
     * necessary to issue a ticket. A mutable waypoint can still need a fresh photo. */
    public static void preparePeek(ServerPlayer player, PortalEntity source, UUID session) {
        if (!online(player)) return;
        var data = source.getPersistentData();
        if (source.ownerId().equals(player.getUUID()) && data.getBoolean(ORIGIN)
                && (data.hasUUID(POINT_ID) || canRecord(book(player).history.get(source.pairId()), true))) return;
        send(player, new Shot(session, CANCEL, player.level().dimension().location(), Vec3.ZERO, Vec3.ZERO));
        Diagnostics.debug("SNAPSHOT_PEEK_SKIPPED session={} pair={}", session, source.pairId());
    }

    public static void peeked(cn.zzydd.mcmod.rick_technology.portal.PortalPeek.Session view) {
        endpoint(view.player(),view.source(),view.target(),view.eye(),view.exitNormal(),view.id());
    }
    public static void arrived(List<ServerPlayer> riders, PortalEntity source, PortalEntity target,
                               Vec3 exit,Vec3 outward){
        for(var p:riders)endpoint(p,source,target,exit,outward,null);
    }

    private static void endpoint(ServerPlayer p,PortalEntity source,PortalEntity target,
                                 Vec3 exit,Vec3 outward,UUID peekSession) {
        var data=source.getPersistentData();
        if(!data.getBoolean(ORIGIN) || !source.ownerId().equals(p.getUUID()) || !online(p))return;
        boolean peek=peekSession!=null;
        var service=of(p.server);
        var index=book(p);
        UUID history=source.pairId();
        var row=index.history.get(history);
        if(!peek && row!=null && (row.flags&ARRIVED)==0){
            row.flags|=ARRIVED;index.setDirty();
            invalidate(p,history,DESTINATION);
        }
        // Peeking may fill a blank endpoint without counting as traversal. The first
        // physical arrival wins even if both requests are encoded concurrently.
        if(!canRecord(row,peek) || row.writing || service.session(p).pending.values().stream()
                .anyMatch(t->t.kind==DESTINATION && (!t.peek || peek) && source.pairId().equals(t.history)))
            history=null;
        UUID point=data.hasUUID(POINT_ID)?data.getUUID(POINT_ID):null;
        if(point!=null && (!data.hasUUID(REVISION)|| !index.revision(point).equals(data.getUUID(REVISION))
                || !exists(p,point)))point=null;
        if(point==null && history==null)return;
        UUID token=peek?peekSession:UUID.randomUUID();
        if(service.issue(p,token,point,point==null?null:index.revision(point),history,DESTINATION)){
            service.session(p).pending.get(token).peek=peek;
            Vec3 look=target.normal().getAxis()==Direction.Axis.Y?new Vec3(0,1,0):outward;
            send(p,new Shot(token,peek?ACCEPT:CAPTURE,target.level().dimension().location(),exit,look,
                    peek?null:source.pairId()));
            Diagnostics.debug("SNAPSHOT_ENDPOINT player={} pair={} peek={} point={}",p.getUUID(),source.pairId(),peek,point);
        }
    }
    private static boolean canRecord(SnapshotBook.History row,boolean peek) {
        if(row==null || (row.flags&EVICTED)!=0)return false;
        return peek ? (row.flags&ARRIVED)==0 && row.destination==0
                : row.destination==0 || (row.flags&PEEK)!=0;
    }
    private static boolean exists(ServerPlayer player,UUID id){
        return PortalWaypointStore.get(player).stream().anyMatch(p->p.id().equals(id));
    }
    private boolean issue(ServerPlayer p,UUID token,UUID point,UUID revision,UUID history,int kind){
        var pending=session(p).pending;
        if(pending.containsKey(token)||pending.size()>=12)return false;
        // A newer arrival supersedes only the mutable half of an in-flight dual capture.
        if(point!=null)for(var old:pending.values())if(point.equals(old.point))old.point=null;
        pending.put(token,new Ticket(p.server.getTickCount()+300,point,revision,history,kind));
        return true;
    }

    private static boolean hasPhoto(ServerPlayer p, UUID history, boolean destination) {
        var row = book(p).history.get(history);
        return row != null && (row.flags & EVICTED) == 0
                && (destination ? row.destination > 0 || row.writing : row.source > 0);
    }
    public static boolean canInherit(ServerPlayer p, UUID history, boolean destination) {
        return !hasPhoto(p,history,destination) || of(p.server).files.hasCapacity();
    }
    /** 只在 HistoryBookmark 已核对本人历史、地址、方向并取得实际创建的 UUID 后调用。
     * 复制图片本身，不复制历史的抵达、探头标记，也不把收藏计入历史预算。 */
    public static void inherit(ServerPlayer p, UUID history, boolean destination, UUID point) {
        if (!hasPhoto(p,history,destination)) return;
        var files = of(p.server).files;
        UUID owner = p.getUUID();
        var index = book(p);
        // 扩展会同步收到收藏变更，若它在回调里已移除或改址，原修订的文件不能复活。
        if (!point.equals(index.revision(point)) || !exists(p,point)) return;
        int kind = destination ? DESTINATION : SOURCE;
        boolean queued = files.copy(files.file(owner,history,kind), files.file(owner,point,POINT), ok -> {
            if (ok && online(p) && point.equals(index.revision(point)) && exists(p,point))
                invalidate(p,point,POINT);
            Diagnostics.debug("SNAPSHOT_INHERIT owner={} pair={} kind={} point={} copied={}",
                    owner,history,kind,point,ok);
        });
        if (!queued) Diagnostics.warn("SNAPSHOT_INHERIT_BUSY owner={} point={}",owner,point);
    }

    public static void local(ServerPlayer player,UUID point,UUID token) {
        if(token==null)return;
        if(of(player.server).issue(player,token,point,book(player).revision(point),null,POINT))
            send(player,new Shot(token,ACCEPT,player.level().dimension().location(),Vec3.ZERO,Vec3.ZERO));
    }
    public static void resetPoint(ServerPlayer p,UUID id,boolean deleted){
        var index=book(p);
        var service=of(p.server);
        UUID old=index.revision(id);
        if(deleted)index.revisions.remove(id);
        else index.revisions.put(id,UUID.randomUUID());
        index.setDirty();
        service.files.delete(service.files.file(p.getUUID(),old,POINT));
        for(var t:service.session(p).pending.values())if(id.equals(t.point))t.point=null;
        invalidate(p,id,POINT);
    }
    public static void removeHistory(ServerPlayer p,UUID id) {
        var index=book(p);
        var h=index.history.remove(id);
        if(h==null)return;
        index.bytes-=h.size();
        index.setDirty();
        of(p.server).erase(p,id);
    }
    public static void clearHistory(ServerPlayer p){
        var index=book(p);
        var service=of(p.server);
        if(index.history.isEmpty())return;
        // One cleanup job and one invalidation even for a 10,000-entry history.
        service.files.clearHistory(p.getUUID(),List.copyOf(index.history.keySet()));
        index.history.clear();
        index.bytes=0;
        index.setDirty();
        if(online(p))send(p,new Photo(p.getUUID(),SOURCE,RESET_HISTORY,EMPTY));
    }
    private void erase(ServerPlayer p,UUID id) {
        for(int kind=SOURCE;kind<=DESTINATION;kind++){
            files.delete(files.file(p.getUUID(),id,kind));
            invalidate(p,id,kind);
        }
    }
    private void trim(ServerPlayer p,SnapshotBook index) {
        long budget=ServerConfig.historySnapshotBudget();
        if(index.bytes<=budget)return;
        for(var item:index.history.entrySet()){
            var row=item.getValue();
            if(row.size()==0)continue;
            index.bytes-=row.size();
            row.source=row.destination=0;
            row.flags|=EVICTED;
            index.setDirty();
            erase(p,item.getKey());
            if(index.bytes<=budget)break;
        }
    }
    private static void invalidate(ServerPlayer p,UUID id,int kind) {
        if(online(p))send(p,new Photo(id,kind,INVALIDATE,EMPTY));
    }
    private static boolean online(ServerPlayer p) {
        return p.connection!=null && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }

    /** 仅由本人编辑页请求一次，沿用照片队列和每位玩家的读取限额。回调在服务端线程复核菜单及原点。 */
    public static boolean noteThumbnail(ServerPlayer p,UUID point,java.util.function.BiConsumer<UUID,byte[]> reply) {
        var service = of(p.server);
        var session = service.session(p);
        if (!online(p) || !allowRead(p,session) || !exists(p,point)) return false;
        var revision = book(p).revision(point);
        session.activeReads++;
        if (service.files.thumbnail(service.files.file(p.getUUID(),revision,POINT),bytes -> {
            session.activeReads--;
            if (online(p)) reply.accept(revision,bytes);
        })) return true;
        session.activeReads--;
        return false;
    }

    public static boolean sameRevision(ServerPlayer p,UUID point,UUID revision) {
        return book(p).revision(point).equals(revision);
    }

    private static boolean allowRead(ServerPlayer p,Session session) {
        int now=p.server.getTickCount();
        if(now-session.readTick>=20){session.readTick=now;session.reads=0;}
        return ++session.reads<=24 && session.activeReads<6;
    }

    public static void query(ServerPlayer p,Query q){
        if(p==null || q.kind()<POINT || q.kind()>DESTINATION || !online(p))return;
        var service=of(p.server);
        var session=service.session(p);
        if(!allowRead(p,session))return;
        var index=book(p);
        service.trim(p,index);
        boolean point=q.kind()==POINT;
        var h=index.history.get(q.id());
        int flags=point||h==null?0:h.flags;
        if(point?!exists(p,q.id()):h==null || (q.kind()==SOURCE?h.source:h.destination)==0){
            send(p,new Photo(q.id(),q.kind(),flags,EMPTY));
            return;
        }
        UUID key=point?index.revision(q.id()):q.id();
        session.activeReads++;
        if(!service.files.read(service.files.file(p.getUUID(),key,q.kind()),bytes->{
            session.activeReads--;
            if(online(p) && (point?key.equals(index.revision(q.id())) && exists(p,q.id())
                    : index.history.get(q.id())==h && (h.flags&EVICTED)==0))
                send(p,new Photo(q.id(),q.kind(),point?0:h.flags,bytes));
        }))session.activeReads--;
    }

    public static void upload(ServerPlayer p,Upload m){
        if(p==null || !online(p))return;
        var service=of(p.server);
        var pending=service.session(p).pending;
        var t=pending.get(m.token());
        if(t==null)return;
        if(t.expires-p.server.getTickCount()<=0 || m.total()<1 || m.total()>MAX_BYTES || m.offset()!=t.offset
                || (t.bytes!=null && t.bytes.length!=m.total()) || m.part().length!=Math.min(PART,m.total()-t.offset)){
            pending.remove(m.token());return;
        }
        if(t.bytes==null)t.bytes=new byte[m.total()];
        System.arraycopy(m.part(),0,t.bytes,t.offset,m.part().length);
        t.offset+=m.part().length;
        if(t.offset!=t.bytes.length)return;
        pending.remove(m.token());
        service.persist(p,t);
    }
    private void persist(ServerPlayer p,Ticket t) {
        var index=book(p);
        var row=t.history==null?null:index.history.get(t.history);
        Path point=null,history=null;
        if(t.point!=null && t.revision.equals(index.revision(t.point)) && exists(p,t.point))
            point=files.file(p.getUUID(),t.revision,POINT);
        if(row!=null && (row.flags&EVICTED)==0 && (t.kind==SOURCE?row.source==0:canRecord(row,t.peek))){
            history=files.file(p.getUUID(),t.history,t.kind);
            if(t.kind==DESTINATION && !t.peek)row.writing=true;
        }
        var paths=new ArrayList<Path>(2);
        if(point!=null)paths.add(point);
        if(history!=null)paths.add(history);
        if(paths.isEmpty())return;
        final Path favorite=point;
        final int size=t.bytes.length;
        boolean queued=files.write(t.bytes,paths,(path,ok)->{
            if(path.equals(favorite)){
                if(ok && index.revision(t.point).equals(t.revision))invalidate(p,t.point,POINT);
            }else if(index.history.get(t.history)==row && (row.flags&EVICTED)==0){
                if(t.kind==DESTINATION && !t.peek)row.writing=false;
                if(!ok)return;
                if(t.kind==SOURCE)row.source=size;
                else {
                    index.bytes-=row.destination;
                    row.destination=size;
                    row.flags=t.peek?row.flags|PEEK:row.flags&~PEEK;
                }
                index.bytes+=size;
                index.setDirty();
                invalidate(p,t.history,t.kind);
                trim(p,index);
            }
            if(ok)Diagnostics.debug("SNAPSHOT_STORED owner={} kind={} bytes={} id={}",p.getUUID(),
                    path.equals(favorite)?POINT:t.kind,size,path.equals(favorite)?t.point:t.history);
        });
        if(!queued && history!=null && t.kind==DESTINATION && !t.peek)row.writing=false;
    }
}
