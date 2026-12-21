package cn.zzydd.mcmod.rick_technology.block;

import cn.zzydd.mcmod.rick_technology.block.entity.GunCabinetEntity;
import cn.zzydd.mcmod.rick_technology.block.entity.CabinetGroup;
import cn.zzydd.mcmod.rick_technology.menu.GunCabinetMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import javax.annotation.Nullable;

/** 一件柜子占上下两格。两格都能开柜，只有下半格持有会话锚点和掉落表。 */
@Mod.EventBusSubscriber(modid="rick_technology")
public final class GunCabinetBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final EnumProperty<CabinetPart> PART=EnumProperty.create("part",CabinetPart.class);
    public static final EnumProperty<DoubleBlockHalf> HALF=BlockStateProperties.DOUBLE_BLOCK_HALF;
    private static final VoxelShape NORTH=box(0,0,6,16,16,16), SOUTH=box(0,0,0,16,16,10),
            EAST=box(0,0,0,10,16,16), WEST=box(6,0,0,16,16,16);

    public GunCabinetBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING,Direction.NORTH).setValue(HALF,DoubleBlockHalf.LOWER)
                .setValue(PART,CabinetPart.SINGLE));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(FACING,HALF,PART);
    }
    @Override public VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context) {
        return switch(state.getValue(FACING)){case SOUTH->SOUTH; case EAST->EAST; case WEST->WEST; default->NORTH;};
    }
    @Override public BlockState rotate(BlockState state,Rotation rotation) {
        return state.setValue(FACING,rotation.rotate(state.getValue(FACING)));
    }
    @Override public BlockState mirror(BlockState state,Mirror mirror) {
        return mirror==Mirror.NONE?state:state.rotate(mirror.getRotation(state.getValue(FACING)))
                .setValue(PART,state.getValue(PART).mirrored());
    }

    /** 点侧面上半格也对齐柜底，点底面则向下接完整两格。先验证实际落位，不能覆盖旁边的方块。 */
    public static final class CabinetItem extends DoubleHighBlockItem {
        public CabinetItem(GunCabinetBlock cabinet,Item.Properties properties){super(cabinet,properties);}
        @Override @Nullable public BlockPlaceContext updatePlacementContext(BlockPlaceContext context) {
            if (context.replacingClickedOnBlock()) return context;
            var face=context.getClickedFace();
            var pos=context.getClickedPos();
            var hit=context.getLevel().getBlockState(pos.relative(face.getOpposite()));
            if (!hit.is(getBlock())) return context;
            if (face==Direction.DOWN || face.getAxis().isHorizontal() && hit.getValue(HALF)==DoubleBlockHalf.UPPER) {
                var lower=pos.below();
                var level=context.getLevel();
                if(level.isOutsideBuildHeight(lower) || !level.getWorldBorder().isWithinBounds(lower)
                        || !level.getBlockState(lower).canBeReplaced(context)
                        || context.getPlayer()!=null && !level.mayInteract(context.getPlayer(),lower))return null;
                return BlockPlaceContext.at(context,lower,face);
            }
            return context;
        }
    }

    @Nullable @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        var pos=context.getClickedPos();
        var level=context.getLevel();
        if (pos.getY()>=level.getMaxBuildHeight()-1 || !level.getBlockState(pos.above()).canBeReplaced(context))
            return null;
        var face=context.getClickedFace();
        var against=pos.relative(face.getOpposite(),face==Direction.DOWN?2:1);
        var neighbor=level.getBlockState(against);
        boolean separate=context.isSecondaryUseActive();
        Direction facing=context.getHorizontalDirection().getOpposite();
        if (!separate && neighbor.is(this) && (face.getAxis().isVertical()
                || face.getAxis()!=neighbor.getValue(FACING).getAxis())) facing=neighbor.getValue(FACING);
        var state=defaultBlockState().setValue(FACING,facing).setValue(PART,separate?CabinetPart.SEPARATE:CabinetPart.SINGLE);
        return level.isUnobstructed(state,pos.above(),CollisionContext.empty()) ? state : null;
    }
    @Override public boolean canSurvive(BlockState state,LevelReader level,BlockPos pos) {
        if (state.getValue(HALF)==DoubleBlockHalf.UPPER)
            return matches(state,level.getBlockState(pos.below()));
        // 上下半格必须相互匹配，但完整柜子不依赖地面、下柜或侧柜支撑。
        return true;
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity by,ItemStack stack) {
        level.setBlock(pos.above(),state.setValue(HALF,DoubleBlockHalf.UPPER),Block.UPDATE_ALL);
        if(level instanceof ServerLevel server && state.getValue(PART)==CabinetPart.SINGLE)
            CabinetAssembly.join(server,pos,state.getValue(FACING));
    }
    public static boolean matches(BlockState part,BlockState neighbor) {
        return neighbor.is(part.getBlock()) && part.getValue(FACING)==neighbor.getValue(FACING)
                && part.getValue(HALF)!=neighbor.getValue(HALF);
    }
    @Override public BlockState updateShape(BlockState state,Direction side,BlockState neighbor,LevelAccessor level,
                                            BlockPos pos,BlockPos other) {
        boolean bottom=state.getValue(HALF)==DoubleBlockHalf.LOWER;
        if (side==(bottom?Direction.UP:Direction.DOWN) && !matches(state,neighbor)){
            // /clone move 先把无方块实体的上半格替换成屏障，再清空下半格。
            // 延后一刻检查这次临时占位，避免按普通拆柜先掉出已随克隆搬走的实物。
            if(bottom && neighbor.is(Blocks.BARRIER)){
                level.scheduleTick(pos,this,1);
                return state;
            }
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state,side,neighbor,level,pos,other);
    }
    @Override public void playerWillDestroy(Level level,BlockPos pos,BlockState state,Player player) {
        if (!level.isClientSide && player.isCreative() && state.getValue(HALF)==DoubleBlockHalf.UPPER
                && matches(state,level.getBlockState(pos.below())))
            level.setBlock(pos.below(),Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL|Block.UPDATE_SUPPRESS_DROPS);
        super.playerWillDestroy(level,pos,state,player);
    }
    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state) {
        return state.getValue(HALF)==DoubleBlockHalf.LOWER ? new GunCabinetEntity(pos,state) : null;
    }

    @Override public void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving) {
        if (!next.is(this) && state.getValue(HALF)==DoubleBlockHalf.LOWER && level instanceof ServerLevel server){
            if(server.getBlockEntity(pos) instanceof GunCabinetEntity cabinet)
                CabinetGroup.evacuate(server,pos,state,cabinet);
            CabinetAssembly.notifyGroup(level,pos,state);
        }
        super.onRemove(state,level,pos,next,moving);
    }
    @Override public void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
        if(state.getValue(HALF)!=DoubleBlockHalf.LOWER)return;
        if(!matches(state,level.getBlockState(pos.above()))){
            level.destroyBlock(pos,true);
            return;
        }
        CabinetAssembly.repair(level,pos,state);
        var actual=level.getBlockState(pos);
        if(actual.is(this))CabinetGroup.update(level,pos,actual);
    }
    public static void recheck(Level level,BlockPos lower,BlockState state) {
        CabinetAssembly.notifyGroup(level,lower,state);
    }

    /** 潜行手持传送枪或外壳时原版会跳过方块交互，定点让陈列设置优先，尊重其他模组的拒绝。 */
    @SubscribeEvent public static void displayUse(PlayerInteractEvent.RightClickBlock event) {
        var player=event.getEntity();
        if(!player.isSecondaryUseActive() || event.getUseBlock()!=Event.Result.DEFAULT
                || !event.getLevel().hasChunkAt(event.getPos())
                || !(event.getLevel().getBlockState(event.getPos()).getBlock() instanceof GunCabinetBlock))return;
        if(event.getItemStack().isEmpty() || cn.zzydd.mcmod.rick_technology.block.entity.CabinetView.accepts(event.getItemStack()))
            event.setUseBlock(Event.Result.ALLOW);
    }

    @Override public InteractionResult use(BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,
                                          BlockHitResult hit) {
        if (player.getItemInHand(hand).is(asItem())
                || hand==InteractionHand.MAIN_HAND && player.getMainHandItem().isEmpty()
                && player.getOffhandItem().is(asItem()))return InteractionResult.PASS;
        var root=state.getValue(HALF)==DoubleBlockHalf.LOWER ? pos : pos.below();
        if (!level.isClientSide && player instanceof ServerPlayer server && !server.isSpectator()
                && level.getBlockEntity(root) instanceof GunCabinetEntity cabinet && cabinet.inReach(server))
            GunCabinetMenu.open(server,cabinet);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
