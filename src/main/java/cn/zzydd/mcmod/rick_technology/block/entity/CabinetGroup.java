package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.block.CabinetPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import javax.annotation.Nullable;
import java.util.*;

import static cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock.*;

/** 有界的整柜视图。玩家交互、陈列和供电需要完整组，拆除只接收来自原组的尚存成员。 */
public record CabinetGroup(CabinetPart part,Direction front,GunCabinetEntity[] members) {
    public record Cell(GunCabinetEntity owner,int slot) {
        public SimpleContainer inventory(){return owner.items();}
        public ItemStack item(){return inventory().getItem(slot);}
        public boolean readOnly(){return slot>=GunCabinetEntity.capacity();}
        public boolean free(){return !readOnly() && item().isEmpty() && canGrow(owner);}
        public boolean insert(ItemStack stack){
            if(!free() || !inventory().canPlaceItem(slot,stack))return false;
            inventory().setItem(slot,stack);
            return true;
        }
    }
    public static boolean canGrow(GunCabinetEntity cabinet){
        int capacity=GunCabinetEntity.capacity();
        var inventory=cabinet.items();
        if(inventory.getContainerSize()<=capacity)return true;
        int n=0;
        for(int i=0;i<inventory.getContainerSize();i++)
            if(!inventory.getItem(i).isEmpty() && ++n>=capacity)return false;
        return true;
    }
    @Nullable private static GunCabinetEntity at(ServerLevel level,BlockPos pos,Direction front,CabinetPart expected){
        if(!level.hasChunkAt(pos))return null;
        var lower=level.getBlockState(pos);
        if(!(lower.getBlock() instanceof cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock)
                || lower.getValue(HALF)!=DoubleBlockHalf.LOWER || lower.getValue(PART)!=expected
                || lower.getValue(FACING)!=front)return null;
        var upper=level.getBlockState(pos.above());
        if(!matches(lower,upper) || upper.getValue(PART)!=expected)return null;
        return level.getBlockEntity(pos) instanceof GunCabinetEntity member && !member.isRemoved() && !member.draining()?member:null;
    }
    @Nullable public static CabinetGroup find(ServerLevel level,BlockPos pos,BlockState state){
        var part=state.getValue(PART);
        var front=state.getValue(FACING);
        var origin=part.origin(pos,front);
        var members=new GunCabinetEntity[part.columns*part.rows];
        for(int i=0;i<members.length;i++){
            int x=i%part.columns,y=i/part.columns;
            var expected=part.joined()?CabinetPart.of(part.columns,part.rows,x,y):part;
            var member=at(level,CabinetPart.at(origin,front,x,y),front,expected);
            if(member==null)return null;
            members[i]=member;
        }
        return new CabinetGroup(part,front,members);
    }
    public boolean accessible(ServerPlayer player,GunCabinetEntity anchor) {
        if(!anchor.inReach(player) || members[part.x+part.y*part.columns]!=anchor)return false;
        var level=player.serverLevel();
        for(int i=0;i<members.length;i++){
            var member=members[i];
            var pos=member.getBlockPos();
            var expected=part.joined()?CabinetPart.of(part.columns,part.rows,i%part.columns,i/part.columns):part;
            if(member.getLevel()!=level || member!=at(level,pos,front,expected)
                    || !level.mayInteract(player,pos) || !level.mayInteract(player,pos.above()))return false;
        }
        return true;
    }
    public List<Cell> cells(){
        var cells=new ArrayList<Cell>();
        for(var member:members)for(int i=0;i<member.items().getContainerSize();i++)cells.add(new Cell(member,i));
        return cells;
    }
    @Nullable public Cell firstFree(){
        for(var member:members)if(canGrow(member)){
            var items=member.items();
            for(int slot=0;slot<GunCabinetEntity.capacity();slot++)if(items.getItem(slot).isEmpty())return new Cell(member,slot);
        }
        return null;
    }

    public void pin(int index,@Nullable Cell cell){
        var owner=members[part.memberIndex(index)];
        int local=part.localIndex(index);
        if(cell==null){owner.pin(local,null);return;}
        var view=CabinetView.of(cell.item(),true);
        if(view==null)return;
        var target=cell.owner().getBlockState().getValue(PART);
        var home=owner.getBlockState().getValue(PART);
        // 同一件实物改放到新展位时，撤销旧的精确指定，避免靠前的展位总是抢回它。
        for(int i=0;i<part.slots();i++)if(i!=index){
            var old=members[part.memberIndex(i)];
            var pin=old.pin(part.localIndex(i));
            if(pin==null || pin.index()!=cell.slot())continue;
            var source=old.getBlockState().getValue(PART);
            if(pin.column()==target.x-source.x && pin.row()==target.y-source.y)
                old.pin(part.localIndex(i),null);
        }
        owner.pin(local,new GunCabinetEntity.Pin(view.model(),target.x-home.x,target.y-home.y,cell.slot(),view.shell()));
    }
    /** 精确展品先占位，再找同款，最后自动排满。每个物理格最多展示一次，支持两件外观相同的实物。 */
    public Cell[] arrangement(){
        var display=new Cell[part.slots()];
        var free=new LinkedHashMap<Cell,CabinetView>();
        for(var cell:cells()){
            var view=CabinetView.of(cell.item(),true);
            if(view!=null)free.put(cell,view);
        }
        for(int pass=0;pass<3&&!free.isEmpty();pass++)for(int i=0;i<display.length;i++){
            if(display[i]!=null)continue;
            var owner=members[part.memberIndex(i)];
            var pin=owner.pin(part.localIndex(i));
            if(pass<2 && pin==null)continue;
            var it=free.entrySet().iterator();
            while(it.hasNext()){
                var entry=it.next();
                var cell=entry.getKey();
                var view=entry.getValue();
                if(pass<2 && (!pin.model().equals(view.model()) || pin.index()>=0 && pin.shell()!=view.shell()))continue;
                if(pass==0){
                    var a=owner.getBlockState().getValue(PART);
                    var b=cell.owner().getBlockState().getValue(PART);
                    if(pin.index()!=cell.slot() || pin.column()!=b.x-a.x || pin.row()!=b.y-a.y)continue;
                }
                display[i]=cell;
                it.remove();
                break;
            }
        }
        return display;
    }
    public void publish(){
        var arrangement=arrangement();
        var visible=new CabinetView[members.length][2];
        for(int i=0;i<arrangement.length;i++)if(arrangement[i]!=null)
            visible[part.memberIndex(i)][part.localIndex(i)]=CabinetView.of(arrangement[i].item(),true);
        for(int i=0;i<members.length;i++)members[i].publish(visible[i][0],visible[i][1]);
    }
    public static void update(ServerLevel level,BlockPos pos,BlockState state){
        var group=find(level,pos,state);
        if(group!=null)group.publish();
    }

    /** 下半格的 onRemove 是上下半、爆炸及连续拆除共用的唯一结算点。先取出，后交给幸存柜或世界。 */
    public static void evacuate(ServerLevel level,BlockPos pos,BlockState old,GunCabinetEntity source){
        if(!source.beginRemoval())return;
        var part=old.getValue(PART);
        var front=old.getValue(FACING);
        var origin=part.origin(pos,front);
        var free=new ArrayDeque<Cell>();
        if(part.joined())for(int y=0;y<part.rows;y++)for(int x=0;x<part.columns;x++){
            if(x==part.x && y==part.y)continue;
            var member=at(level,CabinetPart.at(origin,front,x,y),front,CabinetPart.of(part.columns,part.rows,x,y));
            if(member==null || !canGrow(member))continue;
            for(int i=0;i<GunCabinetEntity.capacity();i++)
                if(member.items().getItem(i).isEmpty())free.add(new Cell(member,i));
        }
        int moved=0,dropped=0;
        var items=source.items();
        for(int slot=0;slot<items.getContainerSize();slot++){
            var item=items.removeItemNoUpdate(slot);
            if(item.isEmpty())continue;
            boolean transferred=false;
            while(!free.isEmpty() && !transferred)transferred=free.removeFirst().insert(item);
            if(transferred)moved++;
            else {Containers.dropItemStack(level,pos.getX(),pos.getY(),pos.getZ(),item);dropped++;}
        }
        Diagnostics.debug("CABINET_REMOVED pos={} moved={} dropped={}",pos,moved,dropped);
    }
}
