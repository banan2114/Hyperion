package net.caffeinemc.mods.lithium.common.shapes;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.VoxelShape;

public interface VoxelShapeCaster {
    boolean intersects(AABB box, double blockX, double blockY, double blockZ);
}
