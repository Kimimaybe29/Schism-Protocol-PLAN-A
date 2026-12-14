package dev.schism.plana;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Local QA reads loaded collision geometry; it never changes the server or moves an entity directly. */
final class PathGuide {
    record Way(float yaw, boolean jump) {}
    private record Ground(double top, boolean step) {}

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
        for (int i = 0; i < 32; i++) {
            double angle = preferred + ((i + 1) / 2) * 11.25 * ((i & 1) == 0 ? 1 : -1);
            double rad = Math.toRadians(angle), x = -Math.sin(rad), z = Math.cos(rad);
            double clearance = 0;
            boolean jump = false;
            double height = at.y;
            for (double distance : new double[] {0.6, 1.1, 1.8, 2.6}) {
                var step = ground(actor, at.add(x * distance, 0, z * distance), height);
                if (step == null) break;
                height = step.top;
                clearance = distance;
                jump |= step.step;
            }
            if (clearance < 0.6) continue;
            var next = at.add(3 * x, 0, 3 * z);
            double tooFar = Math.max(0, next.subtract(partner).horizontalDistance() - 36);
            double score = 10 * clearance - 0.2 * Math.abs(angle - preferred) - 3 * tooFar - (jump ? 1 : 0);
            if (score > value) {
                value = score;
                best = new Way((float) (angle + (backwards ? 180 : 0)), jump);
            }
        }
        return best;
    }

    private static Ground ground(Minecraft game, Vec3 point, double previousHeight) {
        var level = game.level;
        var player = game.player;
        BlockPos feet = BlockPos.containing(point.x, previousHeight + 0.99, point.z);
        if (!level.hasChunkAt(feet)) return null;
        double top = Double.NEGATIVE_INFINITY;
        for (int depth = 0; depth <= 4; depth++) {
            var tile = feet.below(depth);
            var state = level.getBlockState(tile);
            if (dangerous(state)) return null;
            // A generator can produce leaves, slabs, stairs or snow. Top faces need not be full-cube.
            for (var shape : state.getCollisionShape(level, tile).toAabbs()) {
                double a = point.x - tile.getX(), b = point.z - tile.getZ();
                double h = tile.getY() + shape.maxY;
                if (a >= shape.minX && a <= shape.maxX && b >= shape.minZ && b <= shape.maxZ
                        && h >= previousHeight - 2.20 && h <= previousHeight + 1.005)
                    top = Math.max(top, h);
            }
            if (Double.isFinite(top)) break;
        }
        if (!Double.isFinite(top)) return null;
        var projectedFeet = BlockPos.containing(point.x, top + 0.01, point.z);
        if (dangerous(level.getBlockState(projectedFeet)) || dangerous(level.getBlockState(projectedFeet.above()))) return null;
        double ty = top - player.getY() + 0.001;
        var box = player.getBoundingBox().move(point.x - player.getX(), ty, point.z - player.getZ());
        if (!level.noCollision(player, box)) return null;
        return new Ground(top, top - previousHeight > 0.56);
    }

    static String neighborhood(Minecraft game) {
        var bp = BlockPos.containing(game.player.getX(), game.player.getY() - 0.02, game.player.getZ());
        var sb = new StringBuilder();
        for (var p : new BlockPos[] {bp, bp.north(), bp.south(), bp.east(), bp.west(), bp.above()})
            sb.append(p.toShortString()).append('=')
                .append(BuiltInRegistries.BLOCK.getKey(game.level.getBlockState(p).getBlock())).append(' ');
        return sb.toString();
    }

    private static boolean dangerous(BlockState s) {
        return !s.getFluidState().isEmpty() || s.is(Blocks.POWDER_SNOW)
            || s.is(Blocks.LAVA) || s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.CACTUS)
            || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.CAMPFIRE) || s.is(Blocks.SOUL_CAMPFIRE)
            || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.POINTED_DRIPSTONE) || s.is(Blocks.FARMLAND)
            || s.is(Blocks.TURTLE_EGG) || s.is(Blocks.SNIFFER_EGG);
    }
}
