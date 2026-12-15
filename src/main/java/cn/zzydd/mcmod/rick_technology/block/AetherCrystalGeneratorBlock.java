package cn.zzydd.mcmod.rick_technology.block;

import cn.zzydd.mcmod.rick_technology.block.entity.AetherCrystalGeneratorBlockEntity;
import cn.zzydd.mcmod.rick_technology.registry.ModBlockEntities;
import cn.zzydd.mcmod.rick_technology.util.EnergyFormat;
import cn.zzydd.mcmod.rick_technology.util.NbtKeys;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import javax.annotation.Nullable;

import java.util.List;

public final class AetherCrystalGeneratorBlock extends Block implements EntityBlock {
    public AetherCrystalGeneratorBlock(Properties properties) {
        super(properties);
    }

    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AetherCrystalGeneratorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != ModBlockEntities.AETHER_CRYSTAL_GENERATOR.get()) return null;
        return (tickerLevel, pos, tickerState, blockEntity) -> AetherCrystalGeneratorBlockEntity.serverTick(
                tickerLevel, pos, tickerState, (AetherCrystalGeneratorBlockEntity) blockEntity);
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hitResult) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof AetherCrystalGeneratorBlockEntity generator) {
            generator.recordUser(serverPlayer);
            serverPlayer.openMenu(generator);
            cn.zzydd.mcmod.rick_technology.network.ModNetworking.channel().send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> serverPlayer),
                    new cn.zzydd.mcmod.rick_technology.network.MenuOpenDataPayload(
                            hand.ordinal(), pos, 0, 0, 0));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = super.getDrops(state, params);
        BlockEntity blockEntity = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        if (blockEntity instanceof AetherCrystalGeneratorBlockEntity generator
                && (generator.getEnergyStored() > 0 || generator.burnTimeRemaining() > 0)) {
            for (ItemStack drop : drops) {
                if (drop.is(asItem())) {
                    drop.getOrCreateTag().putInt(NbtKeys.GENERATOR_ENERGY, generator.getEnergyStored());
                    drop.getOrCreateTag().putInt(NbtKeys.GENERATOR_FUEL_ENERGY, generator.burnTimeRemaining());
                }
            }
        }
        return drops;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide
                && level.getBlockEntity(pos) instanceof AetherCrystalGeneratorBlockEntity generator) {
            generator.restoreStoredState(
                    stack.getOrCreateTag().getInt(NbtKeys.GENERATOR_ENERGY),
                    stack.getOrCreateTag().getInt(NbtKeys.GENERATOR_FUEL_ENERGY));
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable net.minecraft.world.level.BlockGetter level,
                                List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        super.appendHoverText(stack, level, tooltipComponents, tooltipFlag);
        int storedEnergy = stack.getOrCreateTag().getInt(NbtKeys.GENERATOR_ENERGY);
        int fuelEnergy = stack.getOrCreateTag().getInt(NbtKeys.GENERATOR_FUEL_ENERGY);
        if (storedEnergy <= 0 && fuelEnergy <= 0) {
            return;
        }

        // Forge 1.20.1: section-sign colours must live inside the translatable arguments.
        tooltipComponents.add(Component.translatable(
                "tooltip.rick_technology.generator_energy",
                "§a" + EnergyFormat.compact(storedEnergy),
                "§a" + EnergyFormat.compact(AetherCrystalGeneratorBlockEntity.capacity())));
        tooltipComponents.add(Component.translatable(
                "tooltip.rick_technology.generator_fuel",
                "§b" + EnergyFormat.compact(fuelEnergy),
                "§b" + EnergyFormat.compact(AetherCrystalGeneratorBlockEntity.maxFuelEnergy())));
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (level instanceof ServerLevel && !state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof AetherCrystalGeneratorBlockEntity generator) {
            Containers.dropContents(level, pos, generator.asContainer());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
