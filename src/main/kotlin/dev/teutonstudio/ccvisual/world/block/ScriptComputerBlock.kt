package dev.teutonstudio.ccvisual.world.block

import dev.teutonstudio.ccvisual.world.block.entity.ScriptComputerBlockEntity
import dev.teutonstudio.ccvisual.project.ProjectItemReference
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.DirectionProperty
import net.minecraft.world.level.pathfinder.PathComputationType
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.BooleanOp
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

class ScriptComputerBlock(properties: Properties) : Block(properties), EntityBlock {
    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity =
        ScriptComputerBlockEntity(pos, state)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        if (!hasScreenClearance(context)) return null
        return defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        rotate(state, mirror.getRotation(state.getValue(FACING)))

    override fun getShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = shapeForCell(state.getValue(FACING), 0, 0, 0)

    override fun getCollisionShape(
        state: BlockState,
        level: BlockGetter,
        pos: BlockPos,
        context: CollisionContext,
    ): VoxelShape = shapeForCell(state.getValue(FACING), 0, 0, 0)

    override fun getInteractionShape(state: BlockState, level: BlockGetter, pos: BlockPos): VoxelShape =
        shapeForCell(state.getValue(FACING), 0, 0, 0)

    override fun getOcclusionShape(state: BlockState, level: BlockGetter, pos: BlockPos): VoxelShape = BASE_SHAPE

    override fun isPathfindable(state: BlockState, pathType: PathComputationType): Boolean = false

    override fun useWithoutItem(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hitResult: BlockHitResult,
    ): InteractionResult {
        // The project request initializes/migrates server data and reports failures to the editor.
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun setPlacedBy(
        level: Level,
        pos: BlockPos,
        state: BlockState,
        placer: LivingEntity?,
        stack: ItemStack,
    ) {
        super.setPlacedBy(level, pos, state, placer, stack)
        if (level.isClientSide) return

        ProjectItemReference.read(stack)?.let { id ->
            (level.getBlockEntity(pos) as? ScriptComputerBlockEntity)?.bindProjectReference(id)
        }

        val facing = state.getValue(FACING)
        forEachPartOffset { x, y, z ->
            val partState = dev.teutonstudio.ccvisual.registry.ModBlocks.SCRIPT_COMPUTER_PART.get()
                .defaultBlockState()
                .setValue(ScriptComputerPartBlock.FACING, facing)
                .setValue(ScriptComputerPartBlock.OFFSET_X, x + 1)
                .setValue(ScriptComputerPartBlock.OFFSET_Y, y)
                .setValue(ScriptComputerPartBlock.OFFSET_Z, z + 1)
            level.setBlock(pos.offset(x, y, z), partState, UPDATE_ALL)
        }
    }

    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
        if (!state.`is`(newState.block)) {
            forEachPartOffset { x, y, z ->
                val partPos = pos.offset(x, y, z)
                val partState = level.getBlockState(partPos)
                if (partState.block is ScriptComputerPartBlock && ScriptComputerPartBlock.anchorPos(partPos, partState) == pos) {
                    level.removeBlock(partPos, false)
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston)
    }

    companion object {
        val FACING: DirectionProperty = BlockStateProperties.HORIZONTAL_FACING

        private val BASE_SHAPE: VoxelShape = box(0.0, 0.0, 0.0, 16.0, 16.0, 16.0)

        // The authored 50-degree screen cannot be represented by a vanilla block model. These stepped
        // boxes follow the valid 45-degree render rotation while retaining the authored 3x3 footprint.
        private val NORTH_SHAPE: VoxelShape = Shapes.or(
            BASE_SHAPE,
            box(6.0, 16.0, 6.0, 10.0, 27.0, 10.0),
            box(-14.85, 3.68, -16.0, -5.65, 12.89, 32.0),
            box(-9.20, 9.34, -16.0, 0.0, 18.54, 32.0),
            box(-3.54, 15.0, -16.0, 5.66, 24.20, 32.0),
            box(2.12, 20.65, -16.0, 11.32, 29.86, 32.0),
            box(7.78, 26.31, -16.0, 16.98, 35.52, 32.0),
            box(13.43, 31.97, -16.0, 22.64, 41.17, 32.0),
        ).optimize()

        private val SHAPES: Map<Direction, VoxelShape> = buildMap {
            var shape = NORTH_SHAPE
            put(Direction.NORTH, shape)
            repeat(3) {
                shape = rotateClockwise(shape)
                put(arrayOf(Direction.EAST, Direction.SOUTH, Direction.WEST)[it], shape)
            }
        }

        internal fun shapeForCell(facing: Direction, x: Int, y: Int, z: Int): VoxelShape =
            Shapes.join(
                SHAPES.getValue(facing).move(-x.toDouble(), -y.toDouble(), -z.toDouble()),
                Shapes.block(),
                BooleanOp.AND,
            ).optimize()

        private fun rotateClockwise(shape: VoxelShape): VoxelShape {
            var rotated = Shapes.empty()
            shape.forAllBoxes { minX, minY, minZ, maxX, maxY, maxZ ->
                rotated = Shapes.or(
                    rotated,
                    Shapes.box(1.0 - maxZ, minY, minX, 1.0 - minZ, maxY, maxX),
                )
            }
            return rotated.optimize()
        }

        private fun hasScreenClearance(context: BlockPlaceContext): Boolean {
            val origin = context.clickedPos
            for (y in 0..2) {
                for (x in -1..1) {
                    for (z in -1..1) {
                        if (x == 0 && y == 0 && z == 0) continue
                        if (!context.level.getBlockState(origin.offset(x, y, z)).canBeReplaced()) return false
                    }
                }
            }
            return true
        }

        private inline fun forEachPartOffset(action: (x: Int, y: Int, z: Int) -> Unit) {
            for (y in 0..2) {
                for (x in -1..1) {
                    for (z in -1..1) {
                        if (x != 0 || y != 0 || z != 0) action(x, y, z)
                    }
                }
            }
        }
    }
}
