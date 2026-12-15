package cn.zzydd.mcmod.rick_technology.snapshot;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.MAX_BYTES;

/** One FIFO for the main save. All path selection and permissions happen on the game
 * thread. After an edit, queued deletion always follows the previous generation's writes. */
final class SnapshotFiles {
    private final Path root;
    private final MinecraftServer server;
    private final AtomicInteger queued = new AtomicInteger();
    private final ExecutorService io = Executors.newSingleThreadExecutor(task -> {
        var t = new Thread(task,"Rick snapshot storage");
        t.setDaemon(true);
        return t;
    });

    SnapshotFiles(MinecraftServer server) {
        this.server=server;
        root=server.getWorldPath(LevelResource.ROOT).resolve("data/rick_technology/snapshots");
    }
    Path file(UUID owner,UUID id,int kind) {
        return root.resolve(owner.toString()).resolve(id+"-"+kind+".jpg");
    }
    private boolean offer(Runnable task) {
        if(queued.get()>=48)return false;
        queued.incrementAndGet();
        io.execute(()->{
            try { task.run(); } finally { queued.decrementAndGet(); }
        });
        return true;
    }
    boolean read(Path path, Consumer<byte[]> reply) {
        return offer(()->{
            byte[] bytes=new byte[0];
            try {
                if(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) && Files.size(path)<=MAX_BYTES) {
                    try(var input=Files.newInputStream(path)) { bytes=input.readNBytes(MAX_BYTES+1); }
                    if(bytes.length>MAX_BYTES)bytes=new byte[0];
                }
            } catch(IOException failure) { Diagnostics.error("SNAPSHOT_READ {}",path,failure); }
            var data=bytes;
            server.execute(()->reply.accept(data));
        });
    }
    boolean write(byte[] bytes, java.util.List<Path> paths,java.util.function.BiConsumer<Path,Boolean> saved) {
        return offer(()->{
            try {
                if(SnapshotImage.decode(bytes)==null)throw new IOException("Invalid JPEG");
            } catch(IOException | RuntimeException invalid) {
                Diagnostics.debug("SNAPSHOT_REJECT invalid JPEG size={}",bytes.length);
                server.execute(()->paths.forEach(path->saved.accept(path,false)));
                return;
            }
            for(Path path:paths){
                Path tmp=path.resolveSibling(path.getFileName()+".part");
                try {
                    Files.createDirectories(path.getParent());
                    Files.write(tmp,bytes);
                    try { Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
                    catch(AtomicMoveNotSupportedException ignored) {
                        Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);
                    }
                    server.execute(()->saved.accept(path,true));
                } catch(IOException failure) {
                    Diagnostics.error("SNAPSHOT_WRITE {}",path,failure);
                    remove(tmp);
                    server.execute(()->saved.accept(path,false));
                }
            }
        });
    }
    void delete(Path path) { io.execute(()->remove(path)); }
    void clearHistory(UUID owner,java.util.List<UUID> ids) {
        io.execute(()->{
            for(UUID id:ids){
                remove(file(owner,id,1));
                remove(file(owner,id,2));
            }
        });
    }
    private static void remove(Path file) {
        try { Files.deleteIfExists(file); }
        catch(IOException failure) { Diagnostics.error("SNAPSHOT_REMOVE {}",file,failure); }
    }
    void stop(){
        io.shutdown();
        try { if(!io.awaitTermination(5,TimeUnit.SECONDS))Diagnostics.warn("SNAPSHOT_DRAIN pending={}",queued.get()); }
        catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
    }
}
