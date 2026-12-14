package dev.schism.plana;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** Development-only integration test. Never opens an existing world, accepts a EULA or touches public servers. */
final class Smoke {
    private final String world = "PlanATest-" + UUID.randomUUID();
    private final AtomicReference<Sample> result = new AtomicReference<>();
    private record Sample(double height, boolean grounded, int tick, int players) {}
    private int steps, phase, guestTicks, lastServerTick, initialHostAge;
    private double base, peak;
    private boolean finished;
    private long deadline;

    void advance(Minecraft host, LocalPeer peer) throws ReflectiveOperationException {
        if (finished) return;
        if (++steps == 1) deadline = System.nanoTime() + 150_000_000_000L;
        if (System.nanoTime() > deadline) { fail(host, "timeout phase=" + phase); return; }
        if (steps % 100 == 0) PlanA.LOG.info("[PLAN A] Waiting phase={} screen={} guest={} ready={}",
            phase, host.gui.screen() == null ? "-" : host.gui.screen().getClass().getSimpleName(),
            peer == null ? -1 : peer.ticks, peer != null && peer.ready());
        if (phase == 0) {
            if (!host.isGameLoadFinished() || host.gui.overlay() != null) return;
            require(host.level == null && host.getSingleplayerServer() == null, "unexpected world at startup");
            host.options.pauseOnLostFocus = false;
            host.options.renderDistance().set(3);
            host.options.simulationDistance().set(5);
            phase = 1;
            PlanA.LOG.info("[PLAN A] Creating disposable flat world");
            host.schedule(() -> host.createWorldOpenFlows().createFreshLevel(world,
                new LevelSettings(world, GameType.SURVIVAL,
                    new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), false,
                    WorldDataConfiguration.DEFAULT), new WorldOptions(117L, false, false),
                WorldPresets::createTestWorldDimensions, new TitleScreen()));
            return;
        }
        if (phase == 1) {
            if (!LocalPeer.supported(host) || !host.player.connection.hasClientLoaded() || host.gui.screen() != null) return;
            require(world.equals(host.getSingleplayerServer().getWorldData().getLevelName()), "world mismatch");
            LocalPeer guest = PlanA.start(host);
            require(guest.game.getClass().getClassLoader() == host.getClass().getClassLoader(), "classloader mismatch");
            require(guest.game.getWindow() == host.getWindow(), "different windows");
            Scope.run(guest.game, () -> require(Minecraft.getInstance() == guest.game, "guest static lookup"));
            require(Minecraft.getInstance() == host, "host static lookup");
            PlanA.LOG.info("[PLAN A] Distinct Minecraft objects; same JVM, class and window; per-client packet queues");
            phase = 2;
            return;
        }
        require(peer != null, "unexpected disconnect");
        if (!peer.ready()) return;
        var server = host.getSingleplayerServer();
        server.execute(() -> {
            var list = server.getPlayerList();
            var player = list.getPlayer(LocalPeer.PROFILE.id());
            if (player != null) result.set(new Sample(player.getY(), player.onGround(), server.getTickCount(), list.getPlayerCount()));
        });
        var s = result.get();
        if (s == null || s.tick == lastServerTick || s.players != 2) return;
        lastServerTick = s.tick;
        if (phase == 2) {
            if (!s.grounded || !peer.game.player.onGround()) return;
            require(host.player != peer.game.player && host.level != peer.game.level && host.gameMode != peer.game.gameMode
                && host.getConnection() != peer.game.getConnection() && host.player.connection.getConnection() != peer.connection
                && peer.game.player.connection.getConnection() == peer.connection, "shared live client state");
            require(host.level.players().stream().anyMatch(p -> LocalPeer.PROFILE.id().equals(p.getUUID())), "guest not visible");
            guestTicks = peer.ticks;
            initialHostAge = host.player.tickCount;
            peak = base = s.height;
            peer.movement(true);
            peer.jumpForTest();
            PlanA.LOG.info("[PLAN A] Host + guest online; separate worlds, players & connections. Guest jumped from Y={}", base);
            phase = 3;
        } else if (phase == 3) {
            peak = Math.max(peak, s.height);
            if (peak - base > 0.4) {
                peer.movement(false);
                phase = 4;
                PlanA.LOG.info("[PLAN A] Movement returned to host in midair: server Y={}", peak);
            }
        } else if (phase == 4) {
            peak = Math.max(peak, s.height);
            if (!s.grounded || Math.abs(s.height - base) > 0.1 || !peer.game.player.onGround()
                    || Math.abs(peer.game.player.getY() - s.height) > 0.1 || peer.ticks - guestTicks < 18) return;
            require(host.player.tickCount > initialHostAge && !peer.controllingGuest(), "host did not advance");
            PlanA.LOG.info("[PLAN A] PASS: two real players, guest stayed connected and landed; base={} peak={} final={} ticks={}",
                base, peak, s.height, peer.ticks - guestTicks);
            finish(host);
        }
    }

    private static void require(boolean condition, String what) {
        if (!condition) throw new IllegalStateException(what);
    }
    void fail(Minecraft host, String reason) {
        PlanA.LOG.error("[PLAN A] FAIL phase={}: {}", phase, reason);
        finish(host);
    }
    private void finish(Minecraft host) {
        if (finished) return;
        finished = true;
        PlanA.stop();
        host.schedule(host::stop);
    }
}
