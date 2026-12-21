package cn.zzydd.mcmod.rick_technology.menu;

import cn.zzydd.mcmod.rick_technology.block.CabinetPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import java.util.HashSet;

import static cn.zzydd.mcmod.rick_technology.menu.GunCabinetMenu.*;

/** Standalone JVM. Real placement, menus and tracking are covered by the separate desktop trial. */
public final class CabinetLayoutTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) {
        check(PAGE_SIZE==15 && MAX_SLOTS==6 && STRIDE==PAGE_SIZE+1);
        for(int size:new int[]{1,2,3,14,15,16,29,30,31,32,127,128,255,256,1024,Integer.MAX_VALUE}) {
            int end=pages(size)-1;
            check((long)end*PAGE_SIZE<size && (end+1L)*PAGE_SIZE>=size);
        }
        var actions=new HashSet<Integer>();
        for(int slot=0;slot<MAX_SLOTS;slot++) {
            for(int index=0;index<=PAGE_SIZE;index++) {
                int action=STRIDE*slot+index;
                check(action<PREVIOUS && action/STRIDE==slot && action%STRIDE==index && actions.add(action));
            }
            check(actions.add(PREVIOUS+2*slot) && actions.add(NEXT+2*slot));
        }
        check(actions.stream().allMatch(i -> i>=0 && i<=Byte.MAX_VALUE));
        System.out.println("PASS 15 models per page, six positions, "+actions.size()+" disjoint button values");

        var ids=new HashSet<String>();
        var origin=new BlockPos(15,82,-16);
        for(var part:CabinetPart.values()) {
            check(ids.add(part.getSerializedName()) && part.mirrored().mirrored()==part);
            check(part.slots()<=MAX_SLOTS && part.slots()==part.rows*(part.columns+1));
            if(part!=CabinetPart.SEPARATE)check(CabinetPart.of(part.columns,part.rows,part.x,part.y)==part);
            for(Direction front:Direction.Plane.HORIZONTAL) {
                var pos=CabinetPart.at(origin,front,part.x,part.y);
                check(part.origin(pos,front).equals(origin));
            }
            // 每行独占两个本地槽，横向组合时只隐藏右柜上层，不改写它。
            var local=new HashSet<Integer>();
            for(int slot=0;slot<part.slots();slot++) {
                int member=part.memberIndex(slot),index=part.localIndex(slot);
                check(member>=0 && member<part.columns*part.rows && (index==0 || index==1));
                check(local.add(member*2+index));
            }
            for(int i=0;i<part.rows*part.columns;i++) {
                check(local.contains(i*2+1));
                check(local.contains(i*2)==(i%part.columns==0));
            }
        }
        System.out.println("PASS "+ids.size()+" parts, four directions, invertible origins and local slot ownership");
    }
}
