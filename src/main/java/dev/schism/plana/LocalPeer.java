package dev.schism.plana;

import com.mojang.authlib.GameProfile;
import dev.schism.plana.mixin.EventLoopAccess;
import java.util.Optional;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;

/** Two clients, one game thread. Only the host owns the integrated server and SDL surface. */
final class LocalPeer implements AutoCloseable {
    static final GameProfile PROFILE = UUIDUtil.createOfflineProfile("SchismGuest");
    final Minecraft host;
    final GameProfile profile;
    final boolean tcpLoopback;
    final Minecraft game;
    final Connection connection;
    private final ClientInput neutral = new ClientInput();
    private final KeyboardInput keyboard;
    private final LocalPlayer originalPlayer;
    private final ClientLevel originalLevel;
    private Entity watched;
    private ClientInput savedInput;
    private boolean ownsMovement;
    InventoryScreen inventory;
    private boolean breaking;
    private boolean closed;
    int ticks;

    LocalPeer(Minecraft display) throws ReflectiveOperationException {
        if (!supported(display)) throw new IllegalStateException("Requires a private world or explicitly enabled loopback");
        host = display;
        tcpLoopback = Loopback.host(display);
        profile = tcpLoopback ? Loopback.GUEST : PROFILE;
        originalPlayer = host.player;
        originalLevel = host.level;
        var user = new User(profile.name(), profile.id(), "", Optional.empty(), Optional.empty());
        game = Minecraft.class.getConstructor(Minecraft.class, User.class).newInstance(host, user);
        keyboard = new KeyboardInput(host.options);
        if (game == host || game.getClass() != host.getClass() || game.packetProcessor() == host.packetProcessor()
                || game.level != null || game.player != null || game.gui == host.gui || game.getWindow() != host.getWindow()
                || !game.getGameProfile().id().equals(profile.id())) {
            game.levelRenderer.close();
            throw new IllegalStateException("Secondary Minecraft identity/ownership check failed");
        }
        var address = host.player.connection.getConnection().getRemoteAddress();
        Connection opened = null;
        try {
            if (!tcpLoopback) opened = Connection.connectToLocalServer(address);
            else {
                if (!Loopback.endpoint(address)) throw new IllegalStateException("Not the authorized loopback endpoint");
                opened = new Connection(PacketFlow.CLIENTBOUND);
                var attempt = Connection.connect(Loopback.address(), EventLoopGroupHolder.remote(false), opened);
                if (!attempt.awaitUninterruptibly(2000) || !attempt.isSuccess()) {
                    attempt.cancel(false);
                    attempt.channel().close();
                    throw new IllegalStateException("Could not connect to " + Loopback.ADDRESS, attempt.cause());
                }
            }
            connection = opened;
            Scope.run(game, () -> {
                var login = new ClientHandshakePacketListenerImpl(connection, game, tcpLoopback ? Loopback.data() : null,
                    null, false, null, ignored -> {}, new LevelLoadTracker(), null);
                connection.initiateServerboundPlayConnection(tcpLoopback ? Loopback.IP : address.toString(),
                    tcpLoopback ? Loopback.PORT : 0, login);
                connection.send(new ServerboundHelloPacket(profile.name(), profile.id()));
            });
        } catch (Throwable e) {
            if (opened != null) opened.disconnect(Component.literal("PLAN A failed to start"));
            game.packetProcessor().close();
            game.levelRenderer.close();
            throw e;
        }
    }

    static boolean supported(Minecraft display) {
        var server = display.getSingleplayerServer();
        if (display.player == null || display.level == null) return false;
        return Loopback.host(display) || (server != null && !server.isPublished()
            && display.player.connection.getConnection().isMemoryConnection()
            && !PROFILE.name().equalsIgnoreCase(display.getUser().getName()));
    }

    boolean ready() {
        return game.level != null && game.player != null && game.gameMode != null && game.player.connection.hasClientLoaded();
    }

    boolean stillAttached() {
        return host.player == originalPlayer && host.level == originalLevel;
    }

    Entity observer() {
        if (!ready() || !stillAttached()) return null;
        var replica = host.level.getEntity(game.player.getId());
        return replica != null && !replica.isRemoved() && profile.id().equals(replica.getUUID()) ? replica : null;
    }

    void tick() {
        if (ownsMovement && (observer() != watched || host.getCameraEntity() != watched)) movement(false);
        Scope.run(game, () -> {
            if (Minecraft.getInstance() != game) throw new IllegalStateException("Lost client scope");
            ((EventLoopAccess) game).schism$drain();
            game.packetProcessor().processQueuedPackets();
            if (game.level == null || game.player == null || game.gameMode == null) {
                connection.tick();
                return;
            }
            if (game.level.hasChunkAt(game.player.blockPosition())) {
                var notify = game.player.connection.getPlayerCompiledSectionCallback();
                if (notify != null) notify.run();
            }
            // MultiPlayerGameMode.tick advances its own Connection. Never tick the display connection here.
            game.gameMode.tick();
            if (host.isPaused()) return;
            game.player.input = ownsMovement && host.gui.screen() == null ? keyboard : neutral;
            game.level.tickRateManager().tick();
            game.level.update();
            game.level.tickEntities();
            if (ownsMovement && host.gui.screen() == null && host.options.keyAttack.isDown())
                attack();
            else endAttack();
            game.level.tick(() -> true);
            game.player.sendChanges();
            connection.send(ServerboundClientTickEndPacket.INSTANCE);
            game.gui.hud.tick(false);
            game.gui.chatListener().tick();
            ticks++;
        });
    }

    private void attack() {
        if (!(game.player.pick(game.player.blockInteractionRange(), 1.0f, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || game.level.getBlockState(hit.getBlockPos()).isAir()) {
            endAttack();
            return;
        }
        boolean acted = breaking
            ? game.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection())
            : game.gameMode.startDestroyBlock(hit.getBlockPos(), hit.getDirection());
        breaking = true;
        if (acted) game.player.swing(InteractionHand.MAIN_HAND, game.player.getMainHandItem().getAttackAnimation(), false);
    }

    private void endAttack() {
        if (!breaking) return;
        breaking = false;
        if (game.gameMode != null) game.gameMode.stopDestroyBlock();
    }

    void movement(boolean take) {
        if (ownsMovement == take) return;
        if (take) {
            var replica = observer();
            if (replica == null || host.getCameraEntity() != originalPlayer) return;
            savedInput = originalPlayer.input;
            originalPlayer.input = new ClientInput();
            originalPlayer.setSprinting(false);
            host.gameMode.stopDestroyBlock();
            if (originalPlayer.isUsingItem()) host.gameMode.releaseUsingItem(originalPlayer);
            watched = replica;
            host.setCameraEntity(watched);
        } else {
            if (inventory != null && host.gui.screen() == inventory) inventory.onClose();
            inventory = null;
            Scope.run(game, this::endAttack);
            if (savedInput != null) originalPlayer.input = savedInput;
            if (game.player != null) game.player.input = neutral;
            if (host.player != null && host.getCameraEntity() == watched) host.setCameraEntity(host.player);
            watched = null;
            savedInput = null;
        }
        ownsMovement = take;
        KeyMapping.releaseAll();
    }
    boolean controllingGuest() { return ownsMovement; }

    @Override public void close() {
        if (closed) return;
        closed = true;
        movement(false);
        Scope.run(game, () -> {
            try {
                if (connection.isConnected()) connection.disconnect(Component.literal("PLAN A guest left"));
            } finally {
                game.packetProcessor().close();
                try { if (game.level != null) game.levelExtractor.setLevel(null); }
                finally { game.levelRenderer.close(); }
                game.level = null;
                game.player = null;
                game.gameMode = null;
            }
        });
    }
}
