package cn.zzydd.mcmod.rick_technology.snapshot;

import javax.imageio.ImageIO;
import javax.imageio.IIOImage;
import javax.imageio.ImageWriteParam;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static cn.zzydd.mcmod.rick_technology.network.SnapshotPackets.MAX_BYTES;

/** Accept only the fixed-size camera output. Check dimensions before decoding and
 * avoid ImageIO's temporary file cache on both ends of the connection. */
public final class SnapshotImage {
    public static final int NOTE_W=128, NOTE_H=72, NOTE_BYTES=4096;

    public static BufferedImage decode(byte[] bytes) throws IOException {
        return decode(bytes,512,288,MAX_BYTES);
    }
    public static BufferedImage decodeNote(byte[] bytes) throws IOException {
        return decode(bytes,NOTE_W,NOTE_H,NOTE_BYTES);
    }
    private static BufferedImage decode(byte[] bytes,int width,int height,int limit) throws IOException {
        if(bytes.length<4 || bytes.length>limit || bytes[0]!=-1 || bytes[1]!=(byte)0xd8
                || bytes[bytes.length-2]!=-1 || bytes[bytes.length-1]!=(byte)0xd9)return null;
        var reader=ImageIO.getImageReadersByFormatName("JPEG").next();
        try(var stream=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            reader.setInput(stream,true,true);
            if(reader.getWidth(0)!=width || reader.getHeight(0)!=height)return null;
            return reader.read(0);
        } finally { reader.dispose(); }
    }
    /** 在原文件队列进行 4×4 均值缩图。只把新编码的小图写入实物，原图、元数据和文件路径不外传。 */
    static byte[] thumbnail(byte[] jpeg) throws IOException {
        var original = decode(jpeg);
        if (original == null) return new byte[0];
        int[] pixels = original.getRGB(0,0,512,288,null,0,512);
        var small = new BufferedImage(NOTE_W,NOTE_H,BufferedImage.TYPE_INT_RGB);
        downsample(pixels,small,1);
        for (float quality : new float[]{.86f,.65f,.4f,.25f}) {
            byte[] bytes = encode(small,quality);
            if (bytes.length <= NOTE_BYTES) return bytes;
        }
        // 高对比噪点即使降低 JPEG 质量也可能超限。只对这些原图放大采样格，
        // 最后一级正好与 JPEG 的 8×8 块对齐，纸条仍可沿用同一套尺寸和解码上限。
        for (int tile=2;tile<=8;tile*=2) {
            downsample(pixels,small,tile);
            byte[] bytes = encode(small,.55f);
            if (bytes.length <= NOTE_BYTES) return bytes;
        }
        return new byte[0];
    }

    private static void downsample(int[] pixels,BufferedImage small,int tile) {
        int side=4*tile, area=side*side;
        for (int y=0;y<NOTE_H;y+=tile) for (int x=0;x<NOTE_W;x+=tile) {
            int r=area/2,g=area/2,b=area/2;
            for (int j=0;j<side;j++) for (int i=0;i<side;i++) {
                int rgb=pixels[(4*y+j)*512+4*x+i];
                r += rgb>>>16 & 255;
                g += rgb>>>8 & 255;
                b += rgb & 255;
            }
            int color=((r/area)<<16) | ((g/area)<<8) | b/area;
            for (int j=0;j<tile;j++) for (int i=0;i<tile;i++) small.setRGB(x+i,y+j,color);
        }
    }

    private static byte[] encode(BufferedImage small,float quality) throws IOException {
        var writer = ImageIO.getImageWritersByFormatName("JPEG").next();
        var out = new ByteArrayOutputStream(NOTE_BYTES);
        try (var stream = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(stream);
            var param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null,new IIOImage(small,null,null),param);
        } finally { writer.dispose(); }
        return out.toByteArray();
    }
    private SnapshotImage(){}
}
