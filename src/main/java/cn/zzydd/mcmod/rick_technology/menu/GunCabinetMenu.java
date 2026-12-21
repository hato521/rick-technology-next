package cn.zzydd.mcmod.rick_technology.menu;

import cn.zzydd.mcmod.rick_technology.Diagnostics;
import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetGroup;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetView;
import cn.zzydd.mcmod.rick_technology.block.entity.GunCabinetEntity;
import cn.zzydd.mcmod.rick_technology.item.GunShellItem;
import cn.zzydd.mcmod.rick_technology.registry.ModMenus;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkHooks;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** 换壳和陈列只发有界卡片。0..95 留给展位，96..107 翻页，108 打开独立原版容器。 */
public final class GunCabinetMenu extends AbstractContainerMenu {
    public static final int PAGE_SIZE=15,MAX_SLOTS=6,STRIDE=PAGE_SIZE+1;
    public static final int PREVIOUS=MAX_SLOTS*STRIDE,NEXT=PREVIOUS+1,STORAGE=108;
    private final CabinetSession session;
    private final int total,index,selected;
    private final List<CabinetView> models;
    private final CabinetView[] displayed;
    private final int[] displayIndices,cellNumbers;
    private boolean consumed;

    static int pages(int total){return 1+(total-1)/PAGE_SIZE;}
    public static void open(ServerPlayer player,GunCabinetEntity cabinet){
        var group=CabinetGroup.find(player.serverLevel(),cabinet.getBlockPos(),cabinet.getBlockState());
        if(group==null || !group.accessible(player,cabinet)){
            player.displayClientMessage(Component.translatable("message.rick_technology.cabinet_busy"),true);
            return;
        }
        if(player.isSecondaryUseActive()){
            if(player.mayBuild())openCatalog(player,cabinet,group,true);
            else player.displayClientMessage(Component.translatable("message.rick_technology.cabinet_busy"),true);
            return;
        }
        var hand=player.getMainHandItem().isEmpty()?InteractionHand.OFF_HAND:InteractionHand.MAIN_HAND;
        var held=player.getItemInHand(hand);
        if(held.getItem() instanceof GunShellItem){
            var cell=group.firstFree();
            if(cell==null || !cell.inventory().canPlaceItem(cell.slot(),held)){
                player.displayClientMessage(Component.translatable("message.rick_technology.cabinet_full"),true);
                CabinetStorageMenu.open(player,cabinet,group,0);
                return;
            }
            // 创造也转移原件。先清手再交柜，客户端不生成或预扣任何东西。
            player.setItemInHand(hand,ItemStack.EMPTY);
            cell.inventory().setItem(cell.slot(),held);
            player.displayClientMessage(Component.translatable("message.rick_technology.cabinet_stored",held.getHoverName()),true);
            Diagnostics.debug("CABINET_DEPOSIT player={} pos={} slot={}",player.getUUID(),cell.owner().getBlockPos(),cell.slot());
            return;
        }
        if(CabinetSession.greenHand(player)!=null)openCatalog(player,cabinet,group,false);
        else CabinetStorageMenu.open(player,cabinet,group,0);
    }

    static void openCatalog(ServerPlayer player,GunCabinetEntity cabinet,CabinetGroup group,boolean edit){
        var state=CabinetSession.capture(player,cabinet,group,edit);
        if(state==null)return;
        show(state,0,0);
        Diagnostics.debug("CABINET_CATALOG player={} pos={} edit={} models={}",player.getUUID(),
                cabinet.getBlockPos(),edit,state.choices().size());
    }
    private static void show(CabinetSession state,int page,int slot){
        if(!state.valid())return;
        var options=state.choices();
        var cards=options.stream().skip((long)page*PAGE_SIZE).limit(PAGE_SIZE).map(CabinetSession.Choice::view).toList();
        int[] numbers=options.stream().skip((long)page*PAGE_SIZE).limit(PAGE_SIZE).mapToInt(CabinetSession.Choice::number).toArray();
        var visible=new CabinetView[state.editing()?state.group().part().slots():1];
        int[] places=new int[visible.length];
        java.util.Arrays.fill(places,-1);
        if(!state.editing())visible[0]=CabinetView.of(state.original(),false);
        else {
            var layout=state.group().arrangement();
            for(int i=0;i<visible.length;i++)if(layout[i]!=null){
                visible[i]=CabinetView.of(layout[i].item(),true);
                for(int j=0;j<options.size();j++)if(layout[i].equals(options.get(j).cell())){places[i]=j;break;}
            }
        }
        var title=Component.translatable(state.editing()?"gui.rick_technology.cabinet_arrange":"gui.rick_technology.cabinet_exchange");
        NetworkHooks.openScreen(state.player(),new SimpleMenuProvider(
                (id,inv,p)->new GunCabinetMenu(id,state,cards,options.size(),page,slot,visible,places,numbers),title),buf->{
            buf.writeVarInt(options.size()).writeVarInt(page);
            buf.writeByte(slot);buf.writeByte(visible.length);
            for(int i=0;i<visible.length;i++){
                buf.writeNullable(visible[i],(out,view)->view.send(out));
                buf.writeVarInt(places[i]+1);
            }
            for(int i=0;i<cards.size();i++){cards.get(i).send(buf);buf.writeVarInt(numbers[i]);}
        });
    }

    public GunCabinetMenu(int id,Inventory inventory,FriendlyByteBuf buf){
        super(ModMenus.GUN_CABINET.get(),id);
        session=null;
        total=buf.readVarInt();index=buf.readVarInt();selected=buf.readUnsignedByte();
        int count=buf.readUnsignedByte();
        if(total<0 || index<0 || index>=pages(total) || count<1 || count>MAX_SLOTS || selected>=count)
            throw new IllegalArgumentException("Invalid cabinet page");
        displayed=new CabinetView[count];
        displayIndices=new int[count];
        for(int i=0;i<count;i++){
            displayed[i]=buf.readNullable(CabinetView::receive);
            displayIndices[i]=buf.readVarInt()-1;
        }
        int n=Math.min(PAGE_SIZE,total-index*PAGE_SIZE);
        var entries=new ArrayList<CabinetView>(n);
        cellNumbers=new int[n];
        for(int i=0;i<n;i++){entries.add(CabinetView.receive(buf));cellNumbers[i]=buf.readVarInt();}
        models=List.copyOf(entries);
    }
    private GunCabinetMenu(int id,CabinetSession state,List<CabinetView> choices,int total,int index,int selected,
                           CabinetView[] visible,int[] places,int[] numbers){
        super(ModMenus.GUN_CABINET.get(),id);
        session=state;models=choices;this.total=total;this.index=index;this.selected=selected;
        displayed=visible;displayIndices=places;cellNumbers=numbers;
    }
    public List<CabinetView> models(){return models;}
    public int total(){return total;}
    public int cellNumber(int index){return cellNumbers[index];}
    public int pageIndex(){return index;}
    public int pageCount(){return pages(total);}
    public boolean editing(){return displayed.length>1;}
    public int positions(){return displayed.length;}
    public int selected(){return selected;}
    @Nullable public CabinetView displayed(int slot){return displayed[slot];}
    public boolean current(int slot,int number,CabinetView view){
        return editing()?displayIndices[slot]==number-1:displayed[0]!=null && view.model().equals(displayed[0].model());
    }
    @Override public ItemStack quickMoveStack(Player player,int slot){return ItemStack.EMPTY;}
    @Override public boolean stillValid(Player player){
        return player.level().isClientSide || !consumed && session!=null && player==session.player() && session.valid();
    }
    @Override public boolean clickMenuButton(Player player,int button){
        if(button<0 || session==null || player.containerMenu!=this || !stillValid(player) || !getCarried().isEmpty())return false;
        var server=session.player();
        if(button==STORAGE){
            consumed=true;
            CabinetStorageMenu.open(server,session.cabinet(),session.group(),0);
            return true;
        }
        if(button>=PREVIOUS){
            int slot=(button-PREVIOUS)/2;
            int next=index+((button-PREVIOUS)%2==0?-1:1);
            if(slot>=positions() || next<0 || next>=pageCount())return false;
            consumed=true;
            show(session,next,slot);
            return true;
        }
        int slot=button/STRIDE,choice=button%STRIDE;
        boolean clear=choice==PAGE_SIZE;
        if(slot>=positions() || (clear?!editing():choice>=models.size()))return false;
        var entry=clear?null:session.choices().get(index*PAGE_SIZE+choice);
        if(entry!=null && !session.matches(entry))return false;
        consumed=true;
        if(editing()){
            var group=session.group();
            group.pin(slot,clear?null:entry.cell());
            group.publish();
            Diagnostics.debug("CABINET_DISPLAY owner={} slot={} choice={}",server.getUUID(),slot,choice);
            var refreshed=CabinetSession.capture(server,session.cabinet(),group,true);
            if(refreshed==null){server.closeContainer();return false;}
            show(refreshed,Math.min(index,pages(refreshed.choices().size())-1),slot);
            return true;
        }
        boolean same=displayed[0]!=null && displayed[0].model().equals(entry.view().model());
        boolean changed=!same && GunModels.exchange(server,session.hand(),session.original(),entry.item(),
                ()->server.containerMenu==this && session.matches(entry));
        if(changed)entry.cell().inventory().setChanged();
        if(server.containerMenu==this)server.closeContainer();
        if(changed)server.displayClientMessage(Component.translatable("message.rick_technology.gun_model_changed",
                Component.translatableWithFallback(entry.view().model().toLanguageKey("gun_model"),entry.view().model().getPath())),true);
        else if(!same)server.displayClientMessage(Component.translatable("message.rick_technology.cabinet_denied"),true);
        return changed||same;
    }
}
