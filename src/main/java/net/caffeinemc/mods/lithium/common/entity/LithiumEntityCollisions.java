package net.caffeinemc.mods.lithium.common.entity;

import com.google.common.collect.AbstractIterator;
import net.caffeinemc.mods.lithium.common.entity.movement.ChunkAwareBlockCollisionSweeper;
import net.caffeinemc.mods.lithium.common.util.Pos;
import net.caffeinemc.mods.lithium.common.world.WorldHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class LithiumEntityCollisions {
    public static final double EPSILON = 1.0E-7D;

    public static List<VoxelShape> getBlockCollisions(Level world, Entity entity, AABB box) {
        return new ChunkAwareBlockCollisionSweeper(world, entity, box).collectAll();
    }

    /***
     * @return True if the box (possibly that of an entity's) collided with any blocks
     */
    public static boolean doesBoxCollideWithBlocks(Level world, @Nullable Entity entity, AABB box) {
        final ChunkAwareBlockCollisionSweeper sweeper = new ChunkAwareBlockCollisionSweeper(world, entity, box);

        final VoxelShape shape = sweeper.computeNext();

        return shape != null && !shape.isEmpty();
    }

    /**
     * @return True if the box (possibly that of an entity's) collided with any other hard entities
     */
    public static boolean doesBoxCollideWithHardEntities(EntityGetter view, @Nullable Entity entity, AABB box) {
        if (isBoxEmpty(box)) {
            return false;
        }

        return getEntityWorldBorderCollisionIterable(view, entity, box.inflate(EPSILON), false).iterator().hasNext();
    }

    /**
     * Collects entity and world border collision boxes.
     */
    public static void appendEntityCollisions(List<VoxelShape> entityCollisions, Level world, Entity entity, AABB box) {
        if (isBoxEmpty(box)) {
            return;
        }
        AABB expandedBox = box.inflate(EPSILON);

        for(Entity otherEntity : WorldHelper.getEntitiesForCollision(world, expandedBox, entity)) {
            if (entity == null) {
                if (!otherEntity.canBeCollidedWith()) {
                    continue;
                }
            } else if (!entity.canCollideWith(otherEntity)) {
                continue;
            }

            entityCollisions.add(Shapes.create(otherEntity.getBoundingBox()));
        }
    }

    public static void appendWorldBorderCollision(ArrayList<VoxelShape> worldBorderCollisions, Entity entity, AABB box) {
        WorldBorder worldBorder = entity.level().getWorldBorder();
        //TODO this might be different regarding 1e-7 margins
        if (!isWithinWorldBorder(worldBorder, box) && isWithinWorldBorder(worldBorder, entity.getBoundingBox())) {
            worldBorderCollisions.add(worldBorder.getCollisionShape());
        }
    }

    public static Iterable<VoxelShape> getEntityWorldBorderCollisionIterable(EntityGetter view, @Nullable Entity entity, AABB box, boolean includeWorldBorder) {
        assert !includeWorldBorder || entity != null;
        return new Iterable<>() {
            private List<Entity> entityList;
            private int nextFilterIndex;

            @NotNull
            @Override
            public Iterator<VoxelShape> iterator() {
                return new AbstractIterator<>() {
                    int index = 0;
                    boolean consumedWorldBorder = false;

                    @Override
                    protected VoxelShape computeNext() {
                        //Initialize list that is shared between multiple iterators as late as possible
                        if (entityList == null) {
                            entityList = WorldHelper.getEntitiesForCollision(view, box, entity);
                            nextFilterIndex = 0;
                        }
                        List<Entity> list = entityList;
                        Entity otherEntity;
                        do {
                            if (this.index >= list.size()) {
                                //get the world border at the end
                                if (includeWorldBorder && !this.consumedWorldBorder) {
                                    this.consumedWorldBorder = true;
                                    WorldBorder worldBorder = entity.level().getWorldBorder();
                                    if (!isWithinWorldBorder(worldBorder, box) && isWithinWorldBorder(worldBorder, entity.getBoundingBox())) {
                                        return worldBorder.getCollisionShape();
                                    }
                                }
                                return this.endOfData();
                            }

                            otherEntity = list.get(this.index);
                            if (this.index >= nextFilterIndex) {
                                if (entity == null) {
                                    if (!otherEntity.canBeCollidedWith()) {
                                        otherEntity = null;
                                    }
                                } else if (!entity.canCollideWith(otherEntity)) {
                                    otherEntity = null;
                                }
                                nextFilterIndex++;
                            }
                            this.index++;
                        } while (otherEntity == null);

                        return Shapes.create(otherEntity.getBoundingBox());
                    }
                };
            }
        };
    }

    public static boolean isWithinWorldBorder(WorldBorder border, AABB box) {
        double wboxMinX = Math.floor(border.getMinX());
        double wboxMinZ = Math.floor(border.getMinZ());

        double wboxMaxX = Math.ceil(border.getMaxX());
        double wboxMaxZ = Math.ceil(border.getMaxZ());

        return box.minX >= wboxMinX && box.minX <= wboxMaxX && box.minZ >= wboxMinZ && box.minZ <= wboxMaxZ &&
                box.maxX >= wboxMinX && box.maxX <= wboxMaxX && box.maxZ >= wboxMinZ && box.maxZ <= wboxMaxZ;
    }


    private static boolean isBoxEmpty(AABB box) {
        return box.getSize() <= EPSILON;
    }

    public static boolean doesBoxCollideWithWorldBorder(CollisionGetter collisionView, Entity entity, AABB box) {
        if (isWithinWorldBorder(collisionView.getWorldBorder(), box)) {
            return false;
        } else {
            VoxelShape worldBorderShape = getWorldBorderCollision(collisionView, entity, box);
            return worldBorderShape != null && Shapes.joinIsNotEmpty(worldBorderShape, Shapes.create(box), BooleanOp.AND);
        }
    }

    public static VoxelShape getWorldBorderCollision(CollisionGetter collisionView, @Nullable Entity entity, AABB box) {
        WorldBorder worldBorder = collisionView.getWorldBorder();
        return worldBorder.isInsideCloseToBorder(entity, box) ? worldBorder.getCollisionShape() : null;
    }

    public static @Nullable VoxelShape getSupportingCollisionForEntity(Level world, @Nullable Entity entity, AABB entityBoundingBox) {
        if (entity instanceof SupportingBlockCollisionShapeProvider supportingBlockCollisionShapeProvider) {
            VoxelShape voxelShape = supportingBlockCollisionShapeProvider.lithium$getCollisionShapeBelow();
            if (voxelShape != null) {
                return voxelShape;
            }
        }
        return getCollisionShapeBelowEntityFallback(world, entity, entityBoundingBox);
    }

    @Nullable
    private static VoxelShape getCollisionShapeBelowEntityFallback(Level world, Entity entity, AABB entityBoundingBox) {
        int x = Mth.floor(entityBoundingBox.minX + (entityBoundingBox.maxX - entityBoundingBox.minX) / 2);
        int y = Mth.floor(entityBoundingBox.minY);
        int z = Mth.floor(entityBoundingBox.minZ + (entityBoundingBox.maxZ - entityBoundingBox.minZ) / 2);
        if (world.isOutsideBuildHeight(y)) {
            return null;
        }
        ChunkAccess chunk = world.getChunk(Pos.ChunkCoord.fromBlockCoord(x), Pos.ChunkCoord.fromBlockCoord(z), ChunkStatus.FULL, false);
        if (chunk != null) {
            LevelChunkSection cachedChunkSection = chunk.getSections()[Pos.SectionYIndex.fromBlockCoord(world, y)];
            return cachedChunkSection.getBlockState(x & 15, y & 15, z & 15).
                    getCollisionShape(world, new BlockPos(x, y, z), entity == null ? CollisionContext.empty() : CollisionContext.of(entity)).
                    move(x, y, z);
        }
        return null;
    }

    public static boolean addLastBlockCollisionIfRequired(boolean addLastBlockCollision, ChunkAwareBlockCollisionSweeper blockCollisionSweeper, List<VoxelShape> list) {
        if (addLastBlockCollision) {
            VoxelShape lastCollision = blockCollisionSweeper.getLastCollision();
            if (lastCollision != null) {
                list.add(lastCollision);
            }
        }
        return false;
    }

    public static AABB getSmallerBoxForSingleAxisMovement(Vec3 movement, AABB entityBoundingBox, double velY, double velX, double velZ) {
        double minX = entityBoundingBox.minX;
        double minY = entityBoundingBox.minY;
        double minZ = entityBoundingBox.minZ;
        double maxX = entityBoundingBox.maxX;
        double maxY = entityBoundingBox.maxY;
        double maxZ = entityBoundingBox.maxZ;

        if (velY > 0) {
            minY = maxY;
            maxY += velY;
        } else if (velY < 0) {
            maxY = minY;
            minY += velY;
        } else if (velX > 0) {
            minX = maxX;
            maxX += velX;
        } else if (velX < 0) {
            maxX = minX;
            minX += velX;
        } else if (velZ > 0) {
            minZ = maxZ;
            maxZ += velZ;
        } else if (velZ < 0) {
            maxZ = minZ;
            minZ += velZ;
        } else {
            //Movement is 0 or NaN, fall back to what vanilla usually does in this case
            return entityBoundingBox.expandTowards(movement);
        }

        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public static boolean addEntityCollisionsIfRequired(boolean getEntityCollisions, @Nullable Entity entity, Level world, List<VoxelShape> entityCollisions, AABB movementSpace) {
        if (getEntityCollisions) {
            appendEntityCollisions(entityCollisions, world, entity, movementSpace);
        }
        return false;
    }
    public static boolean addWorldBorderCollisionIfRequired(boolean getWorldBorderCollision, @Nullable Entity entity, ArrayList<VoxelShape> worldBorderCollisions, AABB movementSpace) {
        if (getWorldBorderCollision && entity != null) {
            appendWorldBorderCollision(worldBorderCollisions, entity, movementSpace);
        }
        return false;
    }

    public interface SupportingBlockCollisionShapeProvider {

        @Nullable VoxelShape lithium$getCollisionShapeBelow();
    }
}
