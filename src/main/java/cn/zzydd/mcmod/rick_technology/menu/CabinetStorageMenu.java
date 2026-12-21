package cn.zzydd.mcmod.rick_technology.menu;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.block.entity.*;
import cn.zzydd.mcmod.rick_technology.registry.ModMenus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkHooks;
import java.util.List;

/** 原生槽只在收纳菜单中出现。换壳/陈列不持有光标上的物品，不把照片当作可领取物。 */
public final class CabinetStorageMenu extends AbstractContainerMenu {
    public static final int PAGE=18,PREV=0,NEXT=1,EXCHANGE=2,ARRANGE=3;
    public static final int X=124,Y=54,STEP=19;
    private final GunCabinetEntity cabinet;
    private final CabinetGroup group;
    private final ServerPlayer owner;
    public final int total,page,count,capacity;
    private final DataSlot used=DataSlot.standalone();
    private final SimpleContainer[] inventories;
    private final int readOnlyMask;
    private boolean closed;

    static void open(ServerPlayer player,GunCabinetEntity cabinet,CabinetGroup group,int page){
        if(!group.accessible(player,cabinet))return;
        var cells=group.cells();
        int total=cells.size();
        if(page<0 || page>(total-1)/PAGE)return;
        int cap=group.members().length*GunCabinetEntity.capacity();
        int overflow=0;
        for(int i=0;i<Math.min(PAGE,total-page*PAGE);i++)
            if(cells.get(page*PAGE+i).readOnly())overflow|=1<<i;
        int mask=overflow;
        NetworkHooks.openScreen(player,new SimpleMenuProvider(
                (id,inv,p)->new CabinetStorageMenu(id,inv,cabinet,group,cells,total,page,cap,mask),
                Component.translatable("block.rick_technology.gun_cabinet")),buf->{
            buf.writeVarInt(total);buf.writeVarInt(page);buf.writeVarInt(cap);buf.writeVarInt(mask);
        });
        Diagnostics.debug("CABINET_STORAGE player={} pos={} page={} size={}",player.getUUID(),cabinet.getBlockPos(),page,total);
    }
    public CabinetStorageMenu(int id,Inventory inv,FriendlyByteBuf buf){
        this(id,inv,null,null,null,buf.readVarInt(),buf.readVarInt(),buf.readVarInt(),buf.readVarInt());
    }
    private CabinetStorageMenu(int id,Inventory inv,GunCabinetEntity cabinet,CabinetGroup group,List<CabinetGroup.Cell> cells,
                               int total,int page,int capacity,int readOnlyMask){
        super(ModMenus.CABINET_STORAGE.get(),id);
        if(total<1 || page<0 || page>(total-1)/PAGE || capacity<1 || capacity>total)
            throw new IllegalArgumentException("Invalid cabinet storage page");
        this.cabinet=cabinet;this.group=group;this.total=total;this.page=page;this.capacity=capacity;
        this.readOnlyMask=readOnlyMask;
        // 管理员整块重读 NBT 可能替换库存对象，旧菜单不可继续操作已脱离的容器。
        inventories=group==null?null:java.util.Arrays.stream(group.members()).map(GunCabinetEntity::items).toArray(SimpleContainer[]::new);
        this.owner=inv.player instanceof ServerPlayer server?server:null;
        count=Math.min(PAGE,total-page*PAGE);
        var client=cells==null?new SimpleContainer(count):null;
        for(int i=0;i<count;i++){
            var cell=cells==null?null:cells.get(page*PAGE+i);
            boolean locked=readOnly(i);
            Container storage=cell==null?client:cell.inventory();
            int local=cell==null?i:cell.slot();
            int n=Math.min(9,count-i/9*9);
            int x=X+(9-n)*STEP/2+(i%9)*STEP;
            int y=Y+(count<=9?10:i/9*STEP);
            addSlot(new Slot(storage,local,x,y){
                @Override public boolean mayPlace(ItemStack stack){
                    if(locked || !CabinetView.accepts(stack) || stack.getCount()!=1)return false;
                    if(cell==null)return total==capacity || hasItem() || used.get()<capacity;
                    return !cell.readOnly() && (hasItem() || CabinetGroup.canGrow(cell.owner()));
                }
                @Override public int getMaxStackSize(){return 1;}
            });
        }
        for(int i=0;i<36;i++){
            int row=i/9,idx=row==3?i-27:i+9;
            addSlot(new Slot(inv,idx,X+(i%9)*STEP,row==3?178:111+row*STEP));
        }
        recount();
        addDataSlot(used);
    }
    private long[] seen;
    private void recount(){
        if(group==null)return;
        boolean changed=seen==null;
        if(changed)seen=new long[group.members().length];
        for(int i=0;i<seen.length;i++){
            var member=group.members()[i];
            changed|=seen[i]!=member.revision();
            seen[i]=member.revision();
        }
        if(!changed)return;
        int n=0;
        for(var member:group.members()){
            var items=member.items();
            for(int i=0;i<items.getContainerSize();i++)if(!items.getItem(i).isEmpty())n++;
        }
        used.set(n);
    }
    @Override public void broadcastChanges(){recount();super.broadcastChanges();}
    public boolean readOnly(int index){return (readOnlyMask & (1<<index))!=0;}
    public int occupied(){return used.get();}
    public int pageCount(){return 1+(total-1)/PAGE;}
    @Override public boolean stillValid(Player player){
        if(player.level().isClientSide)return true;
        if(closed || owner!=player || group==null || !group.accessible(owner,cabinet))return false;
        for(int i=0;i<inventories.length;i++)if(inventories[i]!=group.members()[i].items())return false;
        return true;
    }
    @Override public void clicked(int slot,int button,ClickType action,Player player){
        if(stillValid(player) && player.containerMenu==this)super.clicked(slot,button,action,player);
    }
    @Override public ItemStack quickMoveStack(Player player,int slot){
        if(slot<0 || slot>=slots.size() || !stillValid(player) || player.containerMenu!=this)return ItemStack.EMPTY;
        var source=slots.get(slot);
        var item=source.getItem();
        if(item.isEmpty() || !source.mayPickup(player))return ItemStack.EMPTY;
        var before=item.copy();
        if(slot<count){
            if(!moveItemStackTo(item,count,slots.size(),true))return ItemStack.EMPTY;
        }else{
            if(!CabinetView.accepts(item)||item.getCount()!=1)return ItemStack.EMPTY;
            if(!moveItemStackTo(item,0,count,false)){
                // 当前页满时可投到其他页。原版后续的服务端槽位同步负责校正客户端预测。
                if(group==null || total==count)return ItemStack.EMPTY;
                var next=group.firstFree();
                if(next==null || !next.inventory().canPlaceItem(next.slot(),item))return ItemStack.EMPTY;
                next.inventory().setItem(next.slot(),item.split(1));
            }
        }
        if(item.isEmpty())source.set(ItemStack.EMPTY);
        else source.setChanged();
        source.onTake(player,item);
        return before;
    }
    @Override public boolean clickMenuButton(Player player,int button){
        if(owner!=player || player.containerMenu!=this || !stillValid(player) || !getCarried().isEmpty())return false;
        if(button==PREV||button==NEXT){
            int next=page+(button==PREV?-1:1);
            if(next<0 || next>=pageCount())return false;
            closed=true;
            open(owner,cabinet,group,next);
            return true;
        }
        if(button==ARRANGE && !owner.mayBuild())return false;
        if(button!=ARRANGE && (button!=EXCHANGE || CabinetSession.greenHand(owner)==null))return false;
        closed=true;
        GunCabinetMenu.openCatalog(owner,cabinet,group,button==ARRANGE);
        return true;
    }
}
