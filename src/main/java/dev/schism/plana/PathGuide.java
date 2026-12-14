package dev.schism.plana;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

/** Simple local test driver: read loaded terrain; only drive ordinary movement keys. */
final class PathGuide {
    record Way(float yaw, boolean jump) {}

    static Way choose(Minecraft actor, Vec3 anchor, Vec3 partner, boolean backwards, double prior) {
        var at = actor.player.position();
        double radius = at.subtract(anchor).horizontalDistance();
        double dx = at.x - anchor.x, dz = at.z - anchor.z;
        double preferred = radius < 5 ? prior : Math.toDegrees(Math.atan2(-dz, -dx)) + (radius < 18 ? 38 : 5);
        if (radius > 23) {
            double inward = Math.toDegrees(Math.atan2(dx, -dz));
            preferred = inward + (radius > 30 ? 0 : 25);
        }
        if (at.subtract(partner).horizontalDistance() > 36)
            preferred = Math.toDegrees(Math.atan2(at.x - partner.x, partner.z - at.z));
        Way best = null;
        double value = -1e10;
        for (int i = 0; i < 24; i++) {
            double angle = preferred + ((i + 1) / 2) * 15 * ((i & 1) == 0 ? 1 : -1);
            double rad = Math.toRadians(angle), x = -Math.sin(rad), z = Math.cos(rad);
            int up = 0;
            double clear = 0;
            for (double distance : new double[] {0.8, 1.5, 2.4}) {
                int rise = ground(actor, at.add(x * distance, 0, z * distance));
                if (rise == Integer.MIN_VALUE) break;
                up = Math.max(up, rise);
                clear = distance;
            }
            if (clear < 0.8) continue;
            var next = at.add(3 * x, 0, 3 * z);
            double tooFar = Math.max(0, next.subtract(partner).horizontalDistance() - 36);
            double score = 10 * clear - 0.27 * Math.abs(angle - preferred) - 3 * tooFar - 2 * up;
            if (score > value) {
                value = score;
                best = new Way((float) (angle + (backwards ? 180 : 0)), up > 0);
            }
        }
        return best;
    }

    private static int ground(Minecraft game, Vec3 pos) {
        BlockPos feet = BlockPos.containing(pos);
        var level = game.level;
        if (!level.hasChunkAt(feet)) return Integer.MIN_VALUE;
        // A 1-block rise can be jumped. A drop exceeding 1 block is not part of this test route.
        for (int rise : new int[] {0, 1, -1}) {
            var w = feet.above(rise);
            var ground = w.below();
            var base = level.getBlockState(ground);
            var body = level.getBlockState(w);
            var head = level.getBlockState(w.above());
            if (dangerous(base) || dangerous(body) || dangerous(head)) continue;
            if (!base.isFaceSturdy(level, ground, Direction.UP)
                    || !body.getCollisionShape(level, w).isEmpty()
                    || !head.getCollisionShape(level, w.above()).isEmpty()) continue;
            return rise;
        }
        return Integer.MIN_VALUE;
    }

    private static boolean dangerous(BlockState s) {
        return !s.getFluidState().is(Fluids.EMPTY) || s.is(Blocks.POWDER_SNOW)
            || s.is(Blocks.LAVA) || s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.CACTUS)
            || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.CAMPFIRE) || s.is(Blocks.SOUL_CAMPFIRE)
            || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.POINTED_DRIPSTONE);
    }
}
