package cn.zzydd.mcmod.rick_technology.menu;

import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetGroup;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetGroup.Cell;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetView;
import cn.zzydd.mcmod.rick_technology.block.entity.GunCabinetEntity;
import cn.zzydd.mcmod.rick_technology.registry.ModItems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** 目录不向菜单暴露可拿取的槽。物品变更、拆柜或重新拼接使所有旧按钮失效，FE 变化不打断玩家。 */
record CabinetSession(ServerPlayer player,GunCabinetEntity cabinet,CabinetGroup group,long[] revisions,
                      boolean editing,InteractionHand hand,int selected,ItemStack original,String stored,
                      List<Choice> choices) {
    record Choice(Cell cell,ItemStack item,CabinetView view,int number){}
    static boolean green(ItemStack item){return item.is(ModItems.RICK_PORTAL_GUN.get()) && item.getCount()==1;}
    @Nullable static InteractionHand greenHand(ServerPlayer player){
        return green(player.getMainHandItem())?InteractionHand.MAIN_HAND:
                green(player.getOffhandItem())?InteractionHand.OFF_HAND:null;
    }
    static CabinetSession capture(ServerPlayer player,GunCabinetEntity cabinet,CabinetGroup group,boolean editing){
        var hand=greenHand(player);
        if(!editing && hand==null)return null;
        var original=hand==null?ItemStack.EMPTY:player.getItemInHand(hand);
        var revisions=new long[group.members().length];
        for(int i=0;i<revisions.length;i++)revisions[i]=group.members()[i].revision();
        var choices=new ArrayList<Choice>();
        var session=new CabinetSession(player,cabinet,group,revisions,editing,hand,player.getInventory().selected,
                original,GunModels.storedId(original),choices);
        int number=0;
        for(var cell:group.cells()){
            number++;
            var item=cell.item();
            var view=CabinetView.of(item,editing);
            // 超出当前公开款容量的旧格只允许取出。交换外壳同样会向原格写回实物。
            if(view!=null && (editing || !cell.readOnly() && GunModels.canExchange(player,original,item)))
                choices.add(new Choice(cell,item,view,number));
        }
        return session.valid()?session:null;
    }

    boolean valid(){
        if((editing && !player.mayBuild()) || !group.accessible(player,cabinet))return false;
        for(int i=0;i<revisions.length;i++)if(group.members()[i].revision()!=revisions[i])return false;
        return editing || player.getItemInHand(hand)==original && green(original)
                && (hand==InteractionHand.OFF_HAND || player.getInventory().selected==selected)
                && GunModels.storedId(original).equals(stored);
    }
    boolean matches(Choice choice){
        return valid() && (editing || !choice.cell.readOnly()) && choice.cell.item()==choice.item
                && choice.view.equals(CabinetView.of(choice.item,editing));
    }
}
