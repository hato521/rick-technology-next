package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock;
import cn.zzydd.mcmod.rick_technology.registry.ModBlockEntities;
import cn.zzydd.mcmod.rick_technology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Objects;

import static cn.zzydd.mcmod.rick_technology.block.GunCabinetBlock.*;

/** 仅下半格持有本件实物。拼柜共享视图，永远不把库存归并到易被打掉的主柜。 */
public final class GunCabinetEntity extends BlockEntity implements net.minecraft.world.Clearable {
    public static final String STORAGE="CabinetItems";
    private SimpleContainer contents;
    private final Pin[] pins=new Pin[2];
    private final CabinetView[] display=new CabinetView[2];
    private long revision;
    private boolean draining;
    final CabinetPower power=new CabinetPower();

    public GunCabinetEntity(BlockPos pos,BlockState state) {
        super(ModBlockEntities.GUN_CABINET.get(),pos,state);
        contents=create(capacity());
    }
    private SimpleContainer create(int size) {
        var inventory=new SimpleContainer(size){
            @Override public int getMaxStackSize(){return 1;}
            @Override public boolean canPlaceItem(int slot,ItemStack stack){
                return slot<capacity() && CabinetView.accepts(stack) && stack.getCount()==1;
            }
        };
        inventory.addListener(ignore->contentsChanged());
        return inventory;
    }
    public static int capacity(){return GunModels.publicDisplayModels().size();}
    public SimpleContainer items(){return contents;}
    // /clone move 在替换源方块前，先保存 NBT 再调用原版 Clearable。不得另外向同组或世界退一份。
    @Override public void clearContent(){contents.clearContent();}
    public long revision(){return revision;}
    public boolean draining(){return draining;}
    public boolean beginRemoval(){
        if(draining)return false;
        draining=true;
        revision++;
        return true;
    }
    private void contentsChanged(){
        if(draining || loading)return;
        revision++;
        power.inventoryChanged(this);
        setChanged();
        if(level instanceof ServerLevel server && !isRemoved())
            server.scheduleTick(worldPosition,getBlockState().getBlock(),1);
    }

    @Override public AABB getRenderBoundingBox() {
        var box=new AABB(worldPosition).expandTowards(0,1,0);
        var state=getBlockState();
        if(state.getValue(PART).columns==2 && state.getValue(PART).x==0)
            box=box.minmax(new AABB(worldPosition.relative(state.getValue(FACING).getCounterClockWise())).expandTowards(0,1,0));
        return box;
    }
    @Override public void onLoad(){
        super.onLoad();
        // 未发布的镜像区块只恢复本地数据。等正常方块计划刻再取已加载的同组成员。
        if(level instanceof ServerLevel server)server.scheduleTick(worldPosition,getBlockState().getBlock(),1);
    }

    /** 以本柜为参照记录来源柜的相对行列，重组后同一款仍可回到原展位。旧存档仅有样品 ID。 */
    public record Pin(ResourceLocation model,int column,int row,int index,boolean shell) {}
    @Nullable public Pin pin(int local){return pins[local];}
    public void pin(int local,@Nullable Pin preference){
        if(Objects.equals(pins[local],preference))return;
        pins[local]=preference;
        revision++;
        setChanged();
    }
    @Nullable public CabinetView display(int local){return display[local];}
    public void publish(@Nullable CabinetView top,@Nullable CabinetView bottom) {
        if(Objects.equals(display[0],top)&&Objects.equals(display[1],bottom))return;
        display[0]=top;display[1]=bottom;
        if(level instanceof ServerLevel server && !isRemoved())
            server.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),Block.UPDATE_CLIENTS);
    }

    @Override protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        for(int i=0;i<2;i++)if(pins[i]!=null){
            var pin=pins[i];
            tag.putString("Sample"+i,pin.model.toString());
            if(pin.index>=0){
                tag.putIntArray("From"+i,new int[]{pin.column,pin.row,pin.index});
                tag.putBoolean("Shell"+i,pin.shell);
            }
        }
        var items=new ListTag();
        for(int slot=0;slot<contents.getContainerSize();slot++){
            var stack=contents.getItem(slot);
            if(stack.isEmpty())continue;
            var entry=stack.save(new CompoundTag());
            entry.putInt("Slot",slot);
            items.add(entry);
        }
        if(!items.isEmpty())tag.put(STORAGE,items);
    }

    private boolean loading;
    @Override public void load(CompoundTag tag) {
        super.load(tag);
        if(tag.getBoolean("PublicCabinet")){
            for(int i=0;i<2;i++)display[i]=tag.contains("Show"+i)?CabinetView.read(tag.getCompound("Show"+i)):null;
            return;
        }
        for(int i=0;i<2;i++){
            String text=tag.getString("Sample"+i);
            var model=text.length()<=256 && text.contains(":")?ResourceLocation.tryParse(text):null;
            int[] ref=tag.getIntArray("From"+i);
            pins[i]=model==null?null:ref.length==3?new Pin(model,ref[0],ref[1],ref[2],tag.getBoolean("Shell"+i))
                    :new Pin(model,0,0,-1,false);
        }
        // 型号提供者减少时保留超额物品。只按实际物品数量扩展，绝不按外部 Slot 数字分配内存。
        var list=tag.getList(STORAGE,Tag.TAG_COMPOUND);
        int size=Math.max(capacity(),list.size());
        if(contents.getContainerSize()!=size)contents=create(size);
        loading=true;
        try {
            contents.clearContent();
            var pending=new ArrayList<ItemStack>();
            for(var raw:list){
                var entry=(CompoundTag)raw;
                var stack=ItemStack.of(entry);
                if(stack.isEmpty())continue;
                int slot=entry.getInt("Slot");
                if(slot>=0 && slot<size && contents.getItem(slot).isEmpty())contents.setItem(slot,stack);
                else pending.add(stack);
            }
            int i=0;
            for(var stack:pending){
                while(!contents.getItem(i).isEmpty())i++;
                contents.setItem(i++,stack);
            }
        } finally {loading=false;}
        revision++;
        power.inventoryChanged(this);
        // /data 修改的是已经存在的方块实体。离线读档或镜像重建仍交给 onLoad。
        if(level instanceof ServerLevel server && !isRemoved())
            server.scheduleTick(worldPosition,getBlockState().getBlock(),1);
        if(size>capacity())Diagnostics.debug("CABINET_OVERFLOW pos={} saved={} capacity={}",worldPosition,size,capacity());
    }
    @Override public CompoundTag getUpdateTag(){
        var tag=new CompoundTag();
        tag.putBoolean("PublicCabinet",true);
        for(int i=0;i<2;i++)if(display[i]!=null){
            var show=new CompoundTag();
            display[i].write(show);
            tag.put("Show"+i,show);
        }
        return tag;
    }
    @Override public ClientboundBlockEntityDataPacket getUpdatePacket(){return ClientboundBlockEntityDataPacket.create(this);}

    public boolean inReach(Player player) {
        if (level==null || player.level()!=level || !player.isAlive() || player.isSpectator() || isRemoved() || draining
                || player.distanceToSqr(worldPosition.getX()+.5,worldPosition.getY()+1,worldPosition.getZ()+.5)>64
                || !level.hasChunkAt(worldPosition) || level.getBlockEntity(worldPosition)!=this) return false;
        var lower=level.getBlockState(worldPosition);
        return lower.is(ModBlocks.GUN_CABINET.get()) && lower.getValue(HALF)==DoubleBlockHalf.LOWER
                && GunCabinetBlock.matches(lower,level.getBlockState(worldPosition.above()));
    }
}
