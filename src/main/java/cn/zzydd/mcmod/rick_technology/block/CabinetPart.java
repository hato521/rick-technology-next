package cn.zzydd.mcmod.rick_technology.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;

/**
 * 按面对柜子的视角，以左上柜的下半格为原点。列间距一格，行间距两格。
 * 只有六个展示位，纵横两向最多各两件。上下半格写入相同的 part，半格标识由 HALF 单独维护。
 */
public enum CabinetPart implements StringRepresentable {
    SINGLE("single",1,1,0,0),
    SEPARATE("separate",1,1,0,0),
    LEFT("left",2,1,0,0), RIGHT("right",2,1,1,0),
    TOP("top",1,2,0,0), BOTTOM("bottom",1,2,0,1),
    TOP_LEFT("top_left",2,2,0,0), TOP_RIGHT("top_right",2,2,1,0),
    BOTTOM_LEFT("bottom_left",2,2,0,1), BOTTOM_RIGHT("bottom_right",2,2,1,1);

    private final String name;
    public final int columns, rows, x, y;
    CabinetPart(String name,int columns,int rows,int x,int y) {
        this.name=name;
        this.columns=columns;
        this.rows=rows;
        this.x=x;
        this.y=y;
    }
    @Override public String getSerializedName() {return name;}

    public boolean joined() {return columns+rows>2;}
    public int slotsPerRow() {return columns+1;}
    public int slots() {return rows*slotsPerRow();}
    // 一排宽柜：上层整宽位归左柜，第二、三位分别使用左、右柜下层。右柜上层的设置暂隐。
    public int memberIndex(int slot) {
        return (slot/slotsPerRow())*columns+(slot%slotsPerRow()==2?1:0);
    }
    public int localIndex(int slot) {return slot%slotsPerRow()==0?0:1;}
    public BlockPos origin(BlockPos lower,Direction facing) {
        return lower.relative(facing.getClockWise(),x).above(y*2);
    }
    public static BlockPos at(BlockPos origin,Direction facing,int column,int row) {
        return origin.relative(facing.getCounterClockWise(),column).below(2*row);
    }
    public static CabinetPart of(int columns,int rows,int x,int y) {
        if (columns==1) return rows==1 ? SINGLE : y==0 ? TOP : BOTTOM;
        if (rows==1) return x==0 ? LEFT : RIGHT;
        return y==0 ? (x==0 ? TOP_LEFT : TOP_RIGHT) : (x==0 ? BOTTOM_LEFT : BOTTOM_RIGHT);
    }
    public CabinetPart mirrored() {return columns==1 ? this : of(columns,rows,1-x,y);}
}
