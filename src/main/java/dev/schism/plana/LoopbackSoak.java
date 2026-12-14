package dev.schism.plana;

import static com.mojang.blaze3d.platform.InputConstants.*;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Explicitly authorized, existing loopback server. No commands, teleport, block writes or fake state fixtures. */
final class LoopbackSoak {
    private static final long ROUND = secs(19), REQUIRED = secs(300);
    private static final UUID HOST_UUID = UUIDUtil.createOfflineProfile(Loopback.HOST).id();
    private record Draw(Minecraft owner, UUID player, int slot, float hp) {}
    private record Task(Minecraft observer, BlockPos pos, UUID actor, String material, long started) {}
    private static final class Stats {
        final Set<Long> chunks = new HashSet<>();
        Vec3 origin, previous;
        double walked, span;
        long forward, backward;
        int hud, items;
        boolean blockPacket, rose;

        void sample(Vec3 position) {
            if (origin == null) origin = position;
            chunks.add(ChunkPos.pack(BlockPos.containing(position)));
            if (previous != null) {
                double d = position.subtract(previous).horizontalDistance();
                if (d > 0.015 && d < 3.0) walked += d;
                if (position.y - previous.y > 0.2 && position.y - previous.y < 0.8) rose = true;
            }
            previous = position;
            span = Math.max(span, position.subtract(origin).horizontalDistance());
        }

        @Override public String toString() {
            return "distance=%.2f span=%.2f chunks=%d forward=%.2fs backward=%.2fs HUD=%d inventory=%d rise=%s blockPacket=%s".formatted(
                walked, span, chunks.size(), forward / 1e9, backward / 1e9, hud, items, rose, blockPacket);
        }
    }

    private static long secs(double n) { return (long)(n * 1_000_000_000L); }
    private final Stats hostStats = new Stats(), guestStats = new Stats();
    private Draw hud;
    private Task target;
    private long initializedAt, started, switchedAt, motionSince, lastDirection, lastSeen;
    private int phase, switches, ticks, guestTicks, hostTicks, cleanupTicks, hostEntity, guestEntity;
    private boolean readingGui, guiDone, attackDown, done, motion, backwards, loggedTerrain;
    private long lastGrounded;
    private double direction;
    private PathGuide.Way route;
    private Vec3 anchor;
    private String failReason;

    void drawn(Minecraft owner, Hud instance) {
        if (instance != owner.gui.hud) throw new IllegalStateException("HUD owner mismatch");
        var p = owner.player;
        hud = new Draw(owner, p.getUUID(), p.getInventory().getSelectedSlot(), p.getHealth());
    }

    void blockUpdate(Minecraft receiver, BlockPos pos, BlockState state) {
        var t = target;
        if (t == null || t.observer != receiver || !t.pos.equals(pos) || !state.isAir()
                || System.nanoTime() - t.started > secs(4)) return;
        var stats = t.actor.equals(HOST_UUID) ? hostStats : guestStats;
        if (!stats.blockPacket) {
            stats.blockPacket = true;
            PlanA.LOG.info("[PLAN A] LOOPBACK BLOCK observer received server air update pos={} activeActor={} before={}",
                pos, t.actor, t.material);
        }
        target = null;
    }

    void advance(Minecraft host, LocalPeer peer) {
        if (done) return;
        ++ticks;
        long now = System.nanoTime();
        if (initializedAt == 0) initializedAt = now;
        if (started == 0 && now - initializedAt > secs(125)) throw new IllegalStateException("loopback startup timed out; phase=" + phase);
        if (phase == 0) {
            if (!host.isGameLoadFinished() || host.gui.overlay() != null) return;
            require(Loopback.HOST.equals(host.getUser().getName()), "unexpected host profile");
            require(host.getConnection() == null && host.level == null, "will not reuse existing world");
            host.options.pauseOnLostFocus = false;
            host.options.renderDistance().set(4);
            phase = 1;
            PlanA.LOG.info("[PLAN A] LOOPBACK connecting {} as {}", Loopback.ADDRESS, Loopback.HOST);
            host.schedule(() -> ConnectScreen.startConnecting(new TitleScreen(), host,
                ServerAddress.parseString(Loopback.ADDRESS), Loopback.data(), false, null));
            return;
        }
        if (host.gui.screen() instanceof DisconnectedScreen s)
            throw new IllegalStateException("host disconnected: " + s.getNarrationMessage().getString());
        if (phase == 1) {
            if (!Loopback.host(host) || host.player == null || !host.player.connection.hasClientLoaded()
                    || host.gui.screen() != null || !host.player.onGround()) return;
            require(host.player.getUUID().equals(HOST_UUID), "server did not authenticate host as expected offline identity");
            send(host, KEY_F6, 1, 192);
            require(host.gui.screen() instanceof PlayerSelection, "Ctrl+F6 manager did not open");
            send(host, KEY_RETURN, 1, 0);
            phase = 2;
            return;
        }
        if (phase == 4) {
            require(peer == null && Loopback.host(host) && host.player.connection.getConnection().isConnected(), "host did not survive guest detach");
            if (++cleanupTicks < 20) return;
            require(host.getCameraEntity() == host.player, "host camera not restored");
            PlanA.LOG.info("[PLAN A] LOOPBACK PASS: guest disconnected; host stayed connected with own camera");
            finish(host);
            return;
        }
        require(peer != null && peer.connection.isConnected(), "guest left the loopback server");
        if (phase == 2) {
            if (!peer.ready() || !peer.game.player.onGround()) return;
            require(peer.game != host && peer.game.getClass() == host.getClass()
                    && peer.game.getWindow() == host.getWindow() && peer.game.level != host.level
                    && peer.game.packetProcessor() != host.packetProcessor(), "not distinct independent clients in the same real class");
            require(peer.tcpLoopback && Loopback.endpoint(peer.connection.getRemoteAddress())
                && peer.game.player.getUUID().equals(Loopback.GUEST.id()), "guest not authenticated as second offline identity");
            var a = peer.game.level.getEntity(host.player.getId());
            var b = peer.observer();
            if (a == null || b == null) return;
            started = switchedAt = lastSeen = now;
            hostTicks = host.player.tickCount; guestTicks = peer.ticks;
            hostEntity = host.player.getId(); guestEntity = peer.game.player.getId();
            require(hostEntity != guestEntity, "server entity IDs collide");
            anchor = host.player.position().add(peer.game.player.position()).scale(0.5);
            phase = 3;
            PlanA.LOG.info("[PLAN A] LOOPBACK start endpoint={} dimension={} {}@{} {}@{}",
                Loopback.ADDRESS, host.level.dimension(), Loopback.HOST, a.position(), Loopback.GUEST.name(), b.position());
            prepareRound(host, false, now);
        }
        require(Loopback.host(host) && peer.ready() && host.player.isAlive() && peer.game.player.isAlive(),
            "host/guest disconnected, died or changed connection");
        require(host.level.dimension() == Level.OVERWORLD && peer.game.level.dimension() == Level.OVERWORLD,
            "two players not in the same Overworld");
        require(host.player.getId() == hostEntity && peer.game.player.getId() == guestEntity,
            "respawn/entity identity changed");
        var a = peer.game.level.getEntity(hostEntity);
        var b = peer.observer();
        if (a == null || b == null) {
            if (now - lastSeen > secs(2)) throw new IllegalStateException("server stopped tracking one player on peer connection");
            release(host, now);
            return;
        }
        lastSeen = now;
        require(a.getUUID().equals(HOST_UUID) && b.getUUID().equals(Loopback.GUEST.id()), "peer entity identities changed");
        hostStats.sample(a.position());
        guestStats.sample(b.position());
        boolean guest = (switches & 1) != 0;
        require(peer.controllingGuest() == guest && host.getCameraEntity() == (guest ? b : host.player), "camera/actor lost");
        var actor = guest ? peer.game : host;
        var observer = guest ? host : peer.game;
        var stats = guest ? guestStats : hostStats;
        long offset = now - switchedAt;
        if (offset > secs(0.6) && !readingGui && !guiDone) {
            int slot = guest ? 4 : 1;
            require(hud != null && hud.owner == actor && hud.player.equals(actor.player.getUUID()) && hud.slot == slot
                && Math.abs(hud.hp - actor.player.getHealth()) < 0.01, "wrong displayed health/hotbar; hud=" + hud);
            stats.hud++;
            send(host, KEY_E, 1, 0); send(host, KEY_E, 0, 0);
            readingGui = true;
        }
        if (readingGui && offset > secs(1.1)) {
            require(host.gui.screen() instanceof InventoryScreen, "expected the real InventoryScreen");
            var inventory = (InventoryScreen) host.gui.screen();
            require(inventory.getMenu() == actor.player.inventoryMenu
                && inventory.getMenu() != observer.player.inventoryMenu, "wrong inventory owner");
            stats.items++;
            send(host, KEY_ESCAPE, 1, 0); send(host, KEY_ESCAPE, 0, 0);
            require(host.gui.screen() == null, "inventory did not close");
            readingGui = false;
            guiDone = true;
        }
        if (guiDone && offset >= secs(1.65) && offset < secs(15.10)) {
            if (actor.player.onGround()) lastGrounded = now;
            boolean recentSafeJump = route != null && !actor.player.onGround() && now - lastGrounded < secs(0.45);
            if (!recentSafeJump && (now - lastDirection >= secs(0.22) || route == null)) {
                route = PathGuide.choose(actor, anchor, observer.player.position(), backwards, direction);
                lastDirection = now;
            }
            if (route == null) {
                if (!loggedTerrain) {
                    PlanA.LOG.info("[PLAN A] LOOPBACK No safe path for {} near {} ({}); refusing blind movement",
                        actor.player.getGameProfile().name(), actor.player.position(), PathGuide.neighborhood(actor));
                    loggedTerrain = true;
                }
                releaseMotion(host, now);
            }
            else {
                if (!motion) {
                    motion = true;
                    motionSince = now;
                    PlanA.LOG.info("[PLAN A] LOOPBACK HELD START active={} key={} relativeSeconds={}",
                        actor.player.getGameProfile().name(), backwards ? "BACK" : "FORWARD", (now - started) / 1e9);
                }
                actor.player.setXRot(2f);
                actor.player.setYRot(route.yaw());
                host.options.keyUp.setDown(!backwards);
                host.options.keyDown.setDown(backwards);
                // Hold movement continuously; send ordinary contextual space presses over the real terrain.
                host.options.keyJump.setDown(route.jump() || (offset % secs(3.4) < secs(0.16) && actor.player.onGround()));
            }
        } else releaseMotion(host, now);

        if (!stats.blockPacket && offset >= secs(15.8) && offset < secs(18.1)) {
            tryNaturalBlock(host, actor, observer, stats, guest, now);
        } else releaseAttack(host);
        if (offset < ROUND) return;
        release(host, now);
        if (now - started >= REQUIRED && switches >= 14) {
            require(host.player.tickCount - hostTicks > 4000 && peer.ticks - guestTicks > 4000, "insufficient game ticks");
            require(hostStats.hud >= 7 && guestStats.hud >= 7 && hostStats.items >= 7 && guestStats.items >= 7,
                "incomplete UI verification");
            PlanA.LOG.info("[PLAN A] LOOPBACK PRESENCE OK: seconds={} switches={} hostTicks={} guestTicks={} A1={} A2={}",
                (now - started) / 1e9, switches, host.player.tickCount - hostTicks, peer.ticks - guestTicks, hostStats, guestStats);
            require(movementPassed(hostStats) && movementPassed(guestStats),
                "movement thresholds not met: " + hostStats + " / " + guestStats);
            PlanA.LOG.info("[PLAN A] LOOPBACK SOAK OK: seconds={} switches={} hostTicks={} guestTicks={} {} {} {} {} finalA={} finalB={}",
                (now - started) / 1e9, switches, host.player.tickCount - hostTicks, peer.ticks - guestTicks,
                Loopback.HOST, hostStats, Loopback.GUEST.name(), guestStats, a.position(), b.position());
            if (guest) send(host, KEY_Z, 1, 0);
            send(host, KEY_F6, 1, 192);
            require(host.gui.screen() instanceof PlayerSelection, "manager not available at end");
            send(host, KEY_RETURN, 1, 0);
            phase = 4;
            return;
        }
        if (switches % 4 == 1) {
            send(host, KEY_F6, 1, 0);
            require(host.gui.screen() instanceof PlayerSelection, "F6 selector did not open");
            send(host, KEY_F6, 1, 0);
        } else send(host, KEY_Z, 1, 0);
        switches++;
        require(peer.controllingGuest() != guest && host.getCameraEntity() == (guest ? host.player : b), "Tandem switch failed");
        switchedAt = now;
        prepareRound(host, !guest, now);
        PlanA.LOG.info("[PLAN A] LOOPBACK SWITCH #{} t={} active={} host={} guest={}",
            switches, (now - started) / 1e9, guest ? Loopback.HOST : Loopback.GUEST.name(), a.position(), b.position());
    }

    private static boolean movementPassed(Stats s) {
        return s.walked >= 22 && s.span >= 7 && s.chunks.size() >= 2
            && s.forward >= secs(11.5) && s.backward >= secs(11.5);
    }

    private void prepareRound(Minecraft host, boolean guest, long now) {
        readingGui = guiDone = loggedTerrain = false;
        lastGrounded = now;
        backwards = (switches % 4) >= 2;
        route = null;
        lastDirection = now - secs(1);
        direction = 35 * switches;
        KeyMapping.click(host.options.keyHotbarSlots[guest ? 4 : 1].getDefaultKey());
    }

    private void tryNaturalBlock(Minecraft display, Minecraft actor, Minecraft observer, Stats stats, boolean guest, long now) {
        if (actor.player.distanceToSqr(observer.player.position()) > 38 * 38 || !actor.player.onGround()
                || actor.player.position().subtract(anchor).horizontalDistance() < 14
                || actor.level.players().stream().anyMatch(p -> !p.getUUID().equals(HOST_UUID)
                    && !p.getUUID().equals(Loopback.GUEST.id()) && p.distanceToSqr(actor.player.position()) < 20 * 20)) {
            releaseAttack(display);
            return;
        }
        actor.player.setXRot(88f);
        if (!(actor.player.pick(actor.player.blockInteractionRange(), 1f, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) { releaseAttack(display); return; }
        var pos = hit.getBlockPos().immutable();
        var state = actor.level.getBlockState(pos);
        if (!safeSurface(actor, observer, pos, state)) { releaseAttack(display); return; }
        // Actual host uses vanilla targeting; do not send a hit if the display picks some other target/entity.
        if (!guest && (!(display.hitResult instanceof BlockHitResult shown) || !shown.getBlockPos().equals(pos))) {
            releaseAttack(display);
            return;
        }
        if (target == null || (now - target.started > secs(4))) {
            target = new Task(observer, pos, actor.player.getUUID(), BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), now);
            if (!guest) KeyMapping.click(display.options.keyAttack.getDefaultKey());
            attackDown = true;
        }
        if (target != null && target.pos.equals(pos) && attackDown) display.options.keyAttack.setDown(true);
    }

    private static boolean safeSurface(Minecraft actor, Minecraft observer, BlockPos pos, BlockState state) {
        var respawn = actor.level.getRespawnData();
        if (respawn == null || respawn.dimension() != actor.level.dimension()
                || pos.closerThan(respawn.pos(), 18)) return false;
        if (!(state.is(Blocks.SNOW) || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)
                || state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT))) return false;
        if (!observer.level.hasChunkAt(pos) || !observer.level.getBlockState(pos).is(state.getBlock())) return false;
        // Conservative guard for structures: all surrounding supports must be common natural ground.
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
            var foot = pos.offset(x, 0, z);
            if (!actor.level.hasChunkAt(foot)) return false;
            for (int y = -1; y <= 1; y++) {
                var s = actor.level.getBlockState(foot.above(y));
                if (!(s.isAir() || s.is(Blocks.SNOW) || s.is(Blocks.SHORT_GRASS) || s.is(Blocks.FERN)
                        || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.STONE)
                        || s.is(Blocks.SAND) || s.is(Blocks.GRAVEL))) return false;
            }
        }
        return true;
    }

    private void releaseAttack(Minecraft host) {
        host.options.keyAttack.setDown(false);
        attackDown = false;
    }

    private void releaseMotion(Minecraft host, long now) {
        host.options.keyUp.setDown(false);
        host.options.keyDown.setDown(false);
        host.options.keyJump.setDown(false);
        if (!motion) return;
        var stats = (switches & 1) == 1 ? guestStats : hostStats;
        long held = now - motionSince;
        if (backwards) stats.backward = Math.max(stats.backward, held);
        else stats.forward = Math.max(stats.forward, held);
        PlanA.LOG.info("[PLAN A] LOOPBACK HELD END active={} key={} seconds={}",
            (switches & 1) == 1 ? Loopback.GUEST.name() : Loopback.HOST, backwards ? "BACK" : "FORWARD", held / 1e9);
        motion = false;
    }

    private void release(Minecraft host, long now) { releaseMotion(host, now); releaseAttack(host); }

    private static void send(Minecraft host, int key, int action, int modifiers) {
        host.keyboardHandler.keyPress(host.getWindow().handle(), action, new KeyEvent(key, 0, modifiers));
    }

    private static void require(boolean condition, String why) {
        if (!condition) throw new IllegalStateException(why);
    }

    void fail(Minecraft host, String reason) {
        if (done) return;
        failReason = reason;
        PlanA.LOG.error("[PLAN A] LOOPBACK FAIL phase={} switches={} reason={} host={} guest={}",
            phase, switches, failReason, hostStats, guestStats);
        finish(host);
    }

    private void finish(Minecraft host) {
        done = true;
        target = null;
        release(host, System.nanoTime());
        PlanA.stop();
        host.schedule(host::stop);
    }
}
