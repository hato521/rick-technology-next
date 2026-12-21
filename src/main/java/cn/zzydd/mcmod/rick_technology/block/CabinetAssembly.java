package cn.zzydd.mcmod.rick_technology.block;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import static cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock.*;

/** 只在摆放、拆分和已拼柜子重新载入时重算。没有查找整面墙或主动加载相邻区块的路径。 */
final class CabinetAssembly {
    private CabinetAssembly() {}

    static void join(ServerLevel level,BlockPos pos,Direction facing) {
        // 先补齐已有 L 形或两对；已连好的组必须完整包含在候选矩形内，不能拆借邻柜。
        if (trySize(level,pos,facing,2,2) || trySize(level,pos,facing,2,1)) return;
        trySize(level,pos,facing,1,2);
    }

    private static boolean trySize(ServerLevel level,BlockPos pos,Direction facing,int w,int h) {
        for (int sy=0;sy<h;sy++) for (int sx=0;sx<w;sx++) {
            BlockPos origin=CabinetPart.of(w,h,sx,sy).origin(pos,facing);
            if (!fits(level,origin,facing,w,h)) continue;
            write(level,origin,facing,w,h);
            Diagnostics.debug("CABINET_JOIN origin={} columns={} rows={} facing={}",origin,w,h,facing);
            return true;
        }
        return false;
    }

    private static boolean fits(ServerLevel level,BlockPos origin,Direction facing,int w,int h) {
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            var pos=CabinetPart.at(origin,facing,x,y);
            CabinetPart part=read(level,pos,facing);
            if (part==null || part==CabinetPart.SEPARATE || x<part.x || y<part.y
                    || x-part.x+part.columns>w || y-part.y+part.rows>h) return false;
        }
        return true;
    }

    private static CabinetPart read(ServerLevel level,BlockPos pos,Direction facing) {
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) return null;
        var state=level.getBlockState(pos);
        if (!(state.getBlock() instanceof GunCabinetBlock) || state.getValue(FACING)!=facing
                || state.getValue(HALF)!=DoubleBlockHalf.LOWER || !matches(state,level.getBlockState(pos.above()))) return null;
        return state.getValue(PART);
    }

    private static void write(ServerLevel level,BlockPos origin,Direction facing,int w,int h) {
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) {
            var pos=CabinetPart.at(origin,facing,x,y);
            var part=CabinetPart.of(w,h,x,y);
            var state=level.getBlockState(pos);
            // 只动分组和外观。不要在两半尚未同时更新的瞬间触发第二次拆分。
            int flags=Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE;
            level.setBlock(pos,state.setValue(PART,part),flags);
            level.setBlock(pos.above(),state.setValue(PART,part).setValue(HALF,DoubleBlockHalf.UPPER),flags);
            level.scheduleTick(pos,state.getBlock(),1);
        }
    }

    /** 由原组成员在方块变化完成后一次性复核。区块暂时看不到不能当作柜子已拆。 */
    static void notifyGroup(Level level,BlockPos lower,BlockState state) {
        if (!(level instanceof ServerLevel server))return;
        var part=state.getValue(PART);
        if (!part.joined())return;
        var facing=state.getValue(FACING);
        var origin=part.origin(lower,facing);
        for (int y=0;y<part.rows;y++) for (int x=0;x<part.columns;x++) {
            var pos=CabinetPart.at(origin,facing,x,y);
            if (server.hasChunkAt(pos)) server.scheduleTick(pos,state.getBlock(),1);
        }
    }

    static void repair(ServerLevel level,BlockPos pos,BlockState state) {
        CabinetPart part=state.getValue(PART);
        if (!part.joined() || state.getValue(HALF)!=DoubleBlockHalf.LOWER)return;
        var facing=state.getValue(FACING);
        var origin=part.origin(pos,facing);
        int mask=0;
        for (int y=0;y<part.rows;y++) for (int x=0;x<part.columns;x++) {
            var at=CabinetPart.at(origin,facing,x,y);
            if (!level.hasChunkAt(at)) return;
            if (read(level,at,facing)==CabinetPart.of(part.columns,part.rows,x,y))
                mask|=1<<(2*y+x);
        }
        if (Integer.bitCount(mask)==part.rows*part.columns)return;
        Diagnostics.debug("CABINET_SPLIT origin={} remaining={} facing={}",origin,mask,facing);
        // 拆掉一件后，同排仍相连的两柜保留宽展位。若只剩同列则保留上下组合。
        for(int bit=0;bit<4;bit++) {
            int present=1<<bit;
            if ((mask&present)==0) continue;
            int x=bit%2,y=bit/2;
            var start=CabinetPart.at(origin,facing,x,y);
            if(x==0 && (mask&(present<<1))!=0){
                write(level,start,facing,2,1);
                mask&=~(present<<1);
            }else if(y==0 && (mask&(present<<2))!=0 && (mask&12)!=12){
                write(level,start,facing,1,2);
                mask&=~(present<<2);
            }else write(level,start,facing,1,1);
        }
    }
}
