package dev.schism.plana;

import static com.mojang.blaze3d.platform.InputConstants.*;
import java.util.UUID;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Dev-only integrated gameplay test. No server socket, existing worlds, tokens, or placement/teleport shortcuts. */
final class Smoke {
    static final long SEED = 20261214L;
    static final long SUSTAIN_NS = TimeUnit.SECONDS.toNanos(122);
    static final long ROUND_NS = TimeUnit.SECONDS.toNanos(7);
    private final String world = "A-Natural-" + UUID.randomUUID();
    private final AtomicReference<Sample> last = new AtomicReference<>();
    private final AtomicReference<String> serverFailure = new AtomicReference<>();
    private final ConcurrentLinkedQueue<Break> breaks = new ConcurrentLinkedQueue<>();
    private final Set<UUID> broke = new HashSet<>();
    private volatile MinecraftServer tracked;
    private volatile UUID hostId;
    private record Player(UUID id, int entityId, Vec3 pos, boolean grounded, boolean alive) {
        static Player of(ServerPlayer p) {
            return p == null ? null : new Player(p.getUUID(), p.getId(), p.position(), p.onGround(), p.isAlive());
        }
    }
    private record Sample(int tick, Player host, Player guest, int count) {}
    private record Break(UUID actor, BlockPos pos, String block) {}
    private record Draw(Minecraft owner, UUID id, float health, int selected, String item) {}
    private Draw hud;
    private int phase, steps, switches, segment, hostTicks, peerTicks, serverTick, detachTick;
    private int hudHost, hudGuest, invHost, invGuest;
    private long startupDeadline, started, switchedAt;
    private boolean done, openedInventory, checkedInventory;
    private double minY, maxY, hostRise, guestRise, hostWalk, guestWalk;
    private Vec3 hostStart, guestStart, segmentStart;
    private boolean attackDown;
    private int actorHostEntity, actorGuestEntity;

    void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server != tracked) return;
            var list = server.getPlayerList();
            var a = list.getPlayer(hostId);
            var b = list.getPlayer(LocalPeer.PROFILE.id());
            int n = list.getPlayerCount();
            if (n != 2 || a == null || b == null || !a.isAlive() || !b.isAlive()
                    || a.level() != b.level() || a.level().dimension() != Level.OVERWORLD)
                serverFailure.compareAndSet(null, "both live players were not in the same Overworld on server tick " + server.getTickCount());
            last.set(new Sample(server.getTickCount(), Player.of(a), Player.of(b), n));
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (level.getServer() == tracked && tracked != null && level.getBlockState(pos).isAir())
                breaks.add(new Break(player.getUUID(), pos.immutable(), BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()));
        });
    }

    void drawn(Minecraft owner, Hud instance) {
        if (instance != owner.gui.hud) throw new IllegalStateException("HUD is not owned by its client");
        var p = owner.player;
        var inv = p.getInventory();
        hud = new Draw(owner, p.getUUID(), p.getHealth(), inv.getSelectedSlot(),
            BuiltInRegistries.ITEM.getKey(inv.getSelectedItem().getItem()).toString());
    }

    void advance(Minecraft host, LocalPeer peer) throws ReflectiveOperationException {
        if (done) return;
        long now = System.nanoTime();
        if (++steps == 1) startupDeadline = now + TimeUnit.SECONDS.toNanos(140);
        if (phase <= 3 && started == 0 && now > startupDeadline) throw new IllegalStateException("setup timed out phase=" + phase);
        if (phase >= 3 && now - started > TimeUnit.SECONDS.toNanos(185) && started != 0)
            throw new IllegalStateException("timed out after gameplay phase " + phase);
        if (phase == 0) {
            if (!host.isGameLoadFinished() || host.gui.overlay() != null) return;
            require(host.level == null && host.getSingleplayerServer() == null, "unexpected world at startup");
            host.options.pauseOnLostFocus = false;
            host.options.renderDistance().set(5);
            host.options.simulationDistance().set(5);
            phase = 1;
            PlanA.LOG.info("[PLAN A] Creating natural default world, seed={}", SEED);
            host.schedule(() -> host.createWorldOpenFlows().createFreshLevel(world,
                new LevelSettings(world, GameType.SURVIVAL,
                    new LevelSettings.DifficultySettings(Difficulty.EASY, false, false), false,
                    WorldDataConfiguration.DEFAULT), new WorldOptions(SEED, true, false),
                WorldPresets::createNormalWorldDimensions, new TitleScreen()));
            return;
        }
        if (phase == 1) {
            if (!LocalPeer.supported(host) || !host.player.connection.hasClientLoaded() || host.gui.screen() != null) return;
            var server = host.getSingleplayerServer();
            require(world.equals(server.getWorldData().getLevelName()), "world mismatch");
            require(server.overworld().getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator, "not naturally generated");
            send(host, KEY_F6, 1, 192);
            require(host.gui.screen() instanceof PlayerSelection, "Ctrl+F6 manager not opened by KeyboardHandler");
            send(host, KEY_RETURN, 1, 0);
            phase = 2;
            return;
        }
        if (phase == 2) {
            require(peer != null, "guest missing after manager Enter");
            if (!peer.ready() || peer.observer() == null || !host.player.onGround() || !peer.game.player.onGround()) return;
            require(peer.game != host && peer.game.getClass() == host.getClass() && peer.game.getWindow() == host.getWindow(),
                "client identity/window");
            require(peer.game.packetProcessor() != host.packetProcessor() && peer.game.level != host.level
                && peer.game.getConnection() != host.getConnection() && peer.game.player != host.player,
                "client state not independent");
            require(peer.connection.isMemoryConnection() && LocalPeer.supported(host) && host.getUser().getName().equals("SchismHost"),
                "not private offline");
            Scope.run(peer.game, () -> require(Minecraft.getInstance() == peer.game, "guest scope"));
            require(Minecraft.getInstance() == host, "host scope");
            hostId = host.player.getUUID();
            var server = host.getSingleplayerServer();
            server.execute(() -> {
                var a = server.getPlayerList().getPlayer(hostId);
                var b = server.getPlayerList().getPlayer(LocalPeer.PROFILE.id());
                if (a == null || b == null) { serverFailure.set("fixture players missing"); return; }
                setup(a, b);
                tracked = server;
            });
            phase = 3;
            return;
        }
        if (phase == 5) {
            require(peer == null && LocalPeer.supported(host), "guest detach disconnected host");
            if (steps - detachTick < 20 || host.level.players().stream().anyMatch(p -> p.getUUID().equals(LocalPeer.PROFILE.id()))) return;
            require(host.getCameraEntity() == host.player && host.player.connection.getConnection().isConnected(), "host camera after detach");
            PlanA.LOG.info("[PLAN A] PASS: host still online after guest left, camera restored");
            finish(host);
            return;
        }
        require(peer != null && peer.ready() && LocalPeer.supported(host), "unexpected guest loss");
        require(serverFailure.get() == null, serverFailure.get());
        var s = last.get();
        if (s == null) return;
        require(s.count == 2 && s.host != null && s.guest != null && s.host.alive && s.guest.alive, "expected two living players");
        if (phase == 3) {
            var ai = host.player.getInventory();
            var bi = peer.game.player.getInventory();
            if (!ai.getItem(1).is(Items.WOODEN_SHOVEL) || !bi.getItem(4).is(Items.STONE_SHOVEL)
                    || host.player.getHealth() != 19.0f || peer.game.player.getHealth() != 14.0f) return;
            ai.setSelectedSlot(1);
            bi.setSelectedSlot(4);
            phase = 4;
            started = switchedAt = now;
            hostStart = s.host.pos; guestStart = s.guest.pos;
            actorHostEntity = s.host.entityId; actorGuestEntity = s.guest.entityId;
            hostTicks = host.player.tickCount; peerTicks = peer.ticks; serverTick = s.tick;
            beginSegment(s.host);
            PlanA.LOG.info("[PLAN A] SOAK start: seed={} host={} guest={}", SEED, s.host, s.guest);
        }
        require(s.host.entityId == actorHostEntity && s.guest.entityId == actorGuestEntity, "spawn/identity changed");
        require(s.host.id.equals(hostId) && s.guest.id.equals(LocalPeer.PROFILE.id()), "server UUID changed");
        boolean guest = (switches & 1) == 1;
        require(peer.controllingGuest() == guest, "control lost before requested switch");
        require(host.getCameraEntity() == (guest ? peer.observer() : host.player), "camera bound to wrong player");
        var actor = guest ? s.guest : s.host;
        minY = Math.min(minY, actor.pos.y());
        maxY = Math.max(maxY, actor.pos.y());
        for (Break b; (b = breaks.poll()) != null; ) {
            broke.add(b.actor);
            boolean selectedActor = b.actor.equals(actor.id);
            require(selectedActor, "wrong actor broke block " + b);
            PlanA.LOG.info("[PLAN A] BLOCK server confirmed air, actor={} pos={} material={}", b.actor, b.pos, b.block);
        }
        long offset = now - switchedAt;
        tickActions(host, peer, actor, guest, offset);
        if (offset < ROUND_NS) return;
        require(hud != null && hud.owner == (guest ? peer.game : host) && hud.id.equals(actor.id),
            "no correctly owned HUD extraction in last segment");
        require(checkedInventory, "inventory not checked in last segment");
        var distance = actor.pos.subtract(segmentStart).horizontalDistance();
        if (guest) {
            guestWalk = Math.max(guestWalk, distance);
            guestRise = Math.max(guestRise, maxY - minY);
        } else {
            hostWalk = Math.max(hostWalk, distance);
            hostRise = Math.max(hostRise, maxY - minY);
        }
        if (now - started >= SUSTAIN_NS && switches >= 16) {
            require(broke.contains(hostId) && broke.contains(LocalPeer.PROFILE.id()), "each player must break at least one natural block");
            require(hostWalk >= 0.55 && guestWalk >= 0.55 && hostRise >= 0.35 && guestRise >= 0.35,
                "not enough independent movement");
            require(hudHost >= 8 && hudGuest >= 8 && invHost >= 8 && invGuest >= 8, "incomplete HUD/inventory checks");
            require(s.tick - serverTick >= 1500 && host.player.tickCount - hostTicks >= 1500 && peer.ticks - peerTicks >= 1500,
                "insufficient game ticks");
            PlanA.LOG.info("[PLAN A] SOAK OK: seconds={} switches={} serverTicks={} hostTicks={} guestTicks={} hostWalk={} guestWalk={} hostRise={} guestRise={} hudChecks={}/{} inventoryChecks={}/{} two block actors verified; finalHost={} finalGuest={}",
                (now - started) / 1e9, switches, s.tick - serverTick, host.player.tickCount - hostTicks, peer.ticks - peerTicks,
                hostWalk, guestWalk, hostRise, guestRise, hudHost, hudGuest, invHost, invGuest, s.host, s.guest);
            release(host);
            tracked = null;
            if (guest) send(host, KEY_Z, 1, 0);
            send(host, KEY_F6, 1, 192);
            require(host.gui.screen() instanceof PlayerSelection, "manager remove screen not opened");
            send(host, KEY_RETURN, 1, 0);
            detachTick = steps;
            phase = 5;
        } else {
            release(host);
            int next = switches + 1;
            if (next % 6 == 2) {
                send(host, KEY_F6, 1, 0);
                require(host.gui.screen() instanceof PlayerSelection, "F6 selector did not open");
                send(host, KEY_F6, 1, 0);
            } else if (next % 6 == 3) {
                send(host, KEY_F3, 1, 0);
                send(host, KEY_F6, 1, 0);
                send(host, KEY_F3, 0, 0);
            } else send(host, KEY_Z, 1, 0);
            switches = next;
            require(peer.controllingGuest() != guest, "Tandem key path failed to alternate");
            require(host.getCameraEntity() == (guest ? host.player : peer.observer()), "camera failed to rebind");
            switchedAt = now;
            beginSegment(guest ? s.host : s.guest);
            PlanA.LOG.info("[PLAN A] SWITCH #{} t={} actor={} serverTick={} host={} guest={}",
                switches, (now - started) / 1e9, guest ? s.host.id : s.guest.id, s.tick, s.host.pos, s.guest.pos);
        }
    }

    private static void setup(ServerPlayer a, ServerPlayer b) {
        // Test-visible fixture only: two health values and two real shovel stacks in different slots.
        a.setHealth(19); b.setHealth(14);
        for (var p : new ServerPlayer[] {a, b}) {
            p.getFoodData().setFoodLevel(12);
            p.getFoodData().setSaturation(0);
            p.getInventory().setItem(p == a ? 1 : 4, new ItemStack(p == a ? Items.WOODEN_SHOVEL : Items.STONE_SHOVEL));
            p.inventoryMenu.broadcastFullState();
        }
    }

    private void beginSegment(Player actor) {
        segment++;
        segmentStart = actor.pos;
        minY = maxY = actor.pos.y();
        openedInventory = checkedInventory = false;
    }

    private void tickActions(Minecraft host, LocalPeer peer, Player actor, boolean guest, long offset) {
        var active = guest ? peer.game : host;
        var intendedSlot = guest ? 4 : 1;
        var intendedItem = guest ? "minecraft:stone_shovel" : "minecraft:wooden_shovel";
        // The screen opens through E and vanilla keybinding processing. Its real InventoryMenu must be owned by the active player.
        if (!openedInventory && !checkedInventory && offset > TimeUnit.MILLISECONDS.toNanos(5200)) {
            require(hud != null && hud.owner == active && hud.id.equals(actor.id) && hud.selected == intendedSlot
                && hud.item.equals(intendedItem), "active hotbar not rendered: " + hud);
            require(Math.abs(hud.health - active.player.getHealth()) < 0.01, "stale drawn health");
            require(Math.abs(host.player.getHealth() - peer.game.player.getHealth()) >= 1f, "health fixture indistinguishable");
            if (guest) hudGuest++; else hudHost++;
            send(host, KEY_E, 1, 0); send(host, KEY_E, 0, 0);
            openedInventory = true;
        } else if (openedInventory && offset > TimeUnit.MILLISECONDS.toNanos(5600)) {
            require(host.gui.screen() instanceof InventoryScreen, "real InventoryScreen did not open for " + actor.id);
            var screen = (InventoryScreen) host.gui.screen();
            require(screen.getMenu() == active.player.inventoryMenu, "wrong inventory menu owner");
            require(screen.getMenu() != (guest ? host.player : peer.game.player).inventoryMenu, "shared inventory menu");
            require(active.player.getInventory().getSelectedSlot() == intendedSlot, "selected slot did not survive screen");
            if (guest) invGuest++; else invHost++;
            send(host, KEY_ESCAPE, 1, 0); send(host, KEY_ESCAPE, 0, 0);
            require(host.gui.screen() == null, "InventoryScreen ESC did not restore single display");
            openedInventory = false;
            checkedInventory = true;
        }
        if (host.gui.screen() != null) { release(host); return; }
        // Keep the two players near their own spawn, but exercise normal player-controlled input every segment.
        boolean travel = offset > TimeUnit.MILLISECONDS.toNanos(1800) && offset < TimeUnit.MILLISECONDS.toNanos(2190);
        if (travel) {
            active.player.setXRot(0f);
            active.player.setYRot((segment / 2 % 2 == 0) ? 0f : 180f);
        }
        host.options.keyUp.setDown(travel);
        host.options.keyJump.setDown(travel);
        boolean attack = !broke.contains(actor.id) && offset >= TimeUnit.MILLISECONDS.toNanos(2900)
            && offset < TimeUnit.MILLISECONDS.toNanos(5000) && (actor.grounded || attackDown);
        if (attack) {
            active.player.setXRot(90f);
            if (!(active.player.pick(active.player.blockInteractionRange(), 1f, false) instanceof BlockHitResult hit)
                    || hit.getType() != HitResult.Type.BLOCK || active.level.getBlockState(hit.getBlockPos()).isAir()) attack = false;
        }
        if (attack && !attackDown && !guest) {
            // Host uses vanilla startAttack/continueAttack on the normal key mappings.
            KeyMapping.click(host.options.keyAttack.getDefaultKey());
        }
        host.options.keyAttack.setDown(attack);
        attackDown = attack;
    }

    private void release(Minecraft host) {
        host.options.keyUp.setDown(false);
        host.options.keyJump.setDown(false);
        host.options.keyAttack.setDown(false);
        attackDown = false;
    }

    private static void send(Minecraft host, int key, int action, int modifiers) {
        host.keyboardHandler.keyPress(host.getWindow().handle(), action, new KeyEvent(key, 0, modifiers));
    }

    private static void require(boolean condition, String why) {
        if (!condition) throw new IllegalStateException(why);
    }

    void fail(Minecraft host, String message) {
        PlanA.LOG.error("[PLAN A] FAIL phase={} switches={}: {}", phase, switches, message);
        finish(host);
    }

    private void finish(Minecraft host) {
        if (done) return;
        done = true;
        tracked = null;
        release(host);
        PlanA.stop();
        host.schedule(host::stop);
    }
}
