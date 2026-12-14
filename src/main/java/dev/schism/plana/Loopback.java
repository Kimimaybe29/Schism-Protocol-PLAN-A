package dev.schism.plana;

import com.mojang.authlib.GameProfile;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;

public final class Loopback {
    public static final String IP = "127.0.0.1";
    public static final int PORT = 25565;
    public static final String ADDRESS = IP + ":" + PORT;
    public static final String HOST = "SchismA1";
    public static final GameProfile GUEST = UUIDUtil.createOfflineProfile("SchismA2");
    private Loopback() {}

    static boolean allowed() { return Boolean.getBoolean("schism.planA.loopback"); }

    static boolean test() {
        return allowed() && Boolean.getBoolean("schism.planA.loopbackTest")
            && FabricLoader.getInstance().isDevelopmentEnvironment()
            && "run-loopback".equals(FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().getFileName().toString());
    }

    static InetSocketAddress address() {
        try { return new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), PORT); }
        catch (UnknownHostException e) { throw new AssertionError(e); }
    }

    public static boolean endpoint(SocketAddress remote) {
        return address().equals(remote);
    }

    public static boolean restricted(Minecraft game, Connection connection) {
        if (!allowed() || game == null) return false;
        String name = game.getUser().getName();
        return (HOST.equals(name) || GUEST.name().equals(name)) && endpoint(connection.getRemoteAddress());
    }

    static boolean host(Minecraft display) {
        return allowed() && HOST.equals(display.getUser().getName())
            && display.getSingleplayerServer() == null && display.getCurrentServer() != null
            && ADDRESS.equals(display.getCurrentServer().ip) && display.getConnection() != null
            && endpoint(display.getConnection().getConnection().getRemoteAddress());
    }

    static ServerData data() {
        var data = new ServerData("Schism authorized loopback", ADDRESS, ServerData.Type.OTHER);
        data.setResourcePackStatus(ServerData.ServerPackStatus.DISABLED);
        return data;
    }
}
