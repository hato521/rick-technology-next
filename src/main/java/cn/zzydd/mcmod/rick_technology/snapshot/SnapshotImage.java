package cn.zzydd.mcmod.rick_technology.snapshot;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

import static cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.MAX_BYTES;

/** Accept only the fixed-size camera output. Check dimensions before decoding and
 * avoid ImageIO's temporary file cache on both ends of the connection. */
public final class SnapshotImage {
    public static BufferedImage decode(byte[] bytes) throws IOException {
        if(bytes.length<4 || bytes.length>MAX_BYTES || bytes[0]!=-1 || bytes[1]!=(byte)0xd8
                || bytes[bytes.length-2]!=-1 || bytes[bytes.length-1]!=(byte)0xd9)return null;
        var reader=ImageIO.getImageReadersByFormatName("JPEG").next();
        try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(stream,true,true);
            if(reader.getWidth(0)!=512 || reader.getHeight(0)!=288)return null;
            return reader.read(0);
        } finally { reader.dispose(); }
    }
    private SnapshotImage(){}
}
