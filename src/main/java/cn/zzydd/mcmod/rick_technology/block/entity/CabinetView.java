package cn.zzydd.mcmod.rick_technology.block.entity;

import cn.zzydd.mcmod.rick_technology.api.GunModels;
import cn.zzydd.mcmod.rick_technology.item.GunShellItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunData;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunItem;
import cn.zzydd.mcmod.rick_technology.item.gun.PortalGunTier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;

/** 陈列只同步型号、是否空壳与核心亮度档。绝不把真实栈、私有型号、模块或升级数据发给围观者。 */
public record CabinetView(ResourceLocation model,boolean shell,int light) {
    public static boolean accepts(ItemStack item){
        return !item.isEmpty() && (item.getItem() instanceof PortalGunItem || item.getItem() instanceof GunShellItem);
    }
    @Nullable public static CabinetView of(ItemStack item,boolean publicOnly){
        if(!accepts(item) || item.getCount()!=1)return null;
        if(item.getItem() instanceof PortalGunItem gun && gun.tier()==PortalGunTier.PROTOTYPE)
            return new CabinetView(GunModels.BLUE,false,0);
        if(!GunModels.resolved(item))return null;
        var model=GunModels.id(item);
        if(item.getItem() instanceof PortalGunItem gun && gun.tier()==PortalGunTier.EVIL_MORTY)
            model=GunModels.YELLOW;
        else if(publicOnly && !GunModels.publicDisplay(model))return null;
        if(item.getItem() instanceof GunShellItem)return new CabinetView(model,true,0);
        var tier=((PortalGunItem)item.getItem()).tier();
        int capacity=Math.max(1,tier.defaultFuelCapacity());
        int stage=cn.zzydd.mcmod.rick_technology.api.GunFluidView.tier(PortalGunData.fluid(item),capacity);
        return new CabinetView(model,false,stage);
    }

    void write(CompoundTag tag){
        tag.putString("Model",model.toString());
        tag.putBoolean("Shell",shell);
        tag.putByte("Light",(byte)light);
    }
    @Nullable static CabinetView read(CompoundTag tag){
        var id=ResourceLocation.tryParse(tag.getString("Model"));
        return id==null?null:new CabinetView(id,tag.getBoolean("Shell"),tag.getByte("Light"));
    }
    public void send(FriendlyByteBuf buf){
        buf.writeResourceLocation(model);
        buf.writeBoolean(shell);
        buf.writeByte(light);
    }
    public static CabinetView receive(FriendlyByteBuf buf){
        return new CabinetView(buf.readResourceLocation(),buf.readBoolean(),buf.readUnsignedByte());
    }
}
