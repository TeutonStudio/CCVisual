package dev.teutonstudio.ccvisual.world.block

import dev.teutonstudio.ccvisual.registry.ModBlocks
import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.DirectionProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

class ScriptComputerPartBlock(properties: Properties) : Block(properties) {
    init {
        registerDefaultState(
            stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(OFFSET_X, 1)
                .setValue(OFFSET_Y, 0)
                .setValue(OFFSET_Z, 1),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, OFFSET_X, OFFSET_Y, OFFSET_Z)
    }

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE

    override fun getShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = cellShape(state)

    override fun getCollisionShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = cellShape(state)

    override fun getInteractionShape(state: BlockState, level: BlockGetter, pos: BlockPos): VoxelShape = cellShape(state)

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean =
        level.getBlockState(anchorPos(pos, state)).block is ScriptComputerBlock

    override fun useWithoutItem(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hitResult: BlockHitResult,
    ): InteractionResult {
        if (!level.isClientSide) {
            (level.getBlockEntity(anchorPos(pos, state)) as? ScriptComputerBlockEntity)?.ensureNodeGraphReference()
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
        if (!state.`is`(newState.block)) {
            val anchor = anchorPos(pos, state)
            if (level.getBlockState(anchor).block is ScriptComputerBlock) {
                level.destroyBlock(anchor, true)
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getCloneItemStack(
        level: LevelReader,
        pos: BlockPos,
        state: BlockState,
    ): ItemStack = ModBlocks.SCRIPT_COMPUTER.get().asItem().defaultInstance

    private fun cellShape(state: BlockState): VoxelShape = ScriptComputerBlock.shapeForCell(
        state.getValue(FACING),
        state.getValue(OFFSET_X) - 1,
        state.getValue(OFFSET_Y),
        state.getValue(OFFSET_Z) - 1,
    )

    companion object {
        val FACING: DirectionProperty = BlockStateProperties.HORIZONTAL_FACING
        val OFFSET_X: IntegerProperty = IntegerProperty.create("offset_x", 0, 2)
        val OFFSET_Y: IntegerProperty = IntegerProperty.create("offset_y", 0, 2)
        val OFFSET_Z: IntegerProperty = IntegerProperty.create("offset_z", 0, 2)

        fun anchorPos(pos: BlockPos, state: BlockState): BlockPos = pos.offset(
            1 - state.getValue(OFFSET_X),
            -state.getValue(OFFSET_Y),
            1 - state.getValue(OFFSET_Z),
        )
    }
}
