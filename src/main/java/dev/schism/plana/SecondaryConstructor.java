package dev.schism.plana;

import static org.objectweb.asm.Opcodes.*;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A second, logic-only constructor. Runs the actual super constructor (new task queue).
 * It does not run the window/device bootstrap or write the game's singleton.
 * This transformer is intentionally version-locked to 26.3; no game bytecode is shipped.
 */
public final class SecondaryConstructor implements IMixinConfigPlugin {
    static final String MC = "net/minecraft/client/Minecraft";
    static final String USER = "net/minecraft/client/User";
    static final String DESC = "(L" + MC + ";L" + USER + ";)V";
    static final String FACTORY = "dev/schism/plana/WorkerResources";
    static final Set<String> REQUIRED = Set.of("window", "level", "player", "gameMode", "packetProcessor",
        "user", "profileFuture", "profileKeyPairManager", "gui", "levelRenderer", "levelExtractor", "gameThread");

    @Override public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) {
        if (!mixin.endsWith(".MinecraftHooks")) return;
        install(target);
    }

    static void install(ClassNode target) {
        if (!MC.equals(target.name) || !target.superName.equals("net/minecraft/util/thread/ReentrantBlockableEventLoop"))
            throw new IllegalStateException("Unexpected Minecraft hierarchy: " + target.name);
        if (target.methods.stream().anyMatch(m -> m.name.equals("<init>") && m.desc.equals(DESC)))
            throw new IllegalStateException("PLAN A constructor conflict");
        var missing = new HashSet<>(REQUIRED);
        MethodVisitor m = target.visitMethod(ACC_PUBLIC | ACC_SYNTHETIC, "<init>", DESC, null, null);
        m.visitCode();
        m.visitVarInsn(ALOAD, 0);
        m.visitLdcInsn("Schism local client");
        m.visitInsn(ICONST_0); // Do not register this short-lived loop for global profiling.
        m.visitMethodInsn(INVOKESPECIAL, target.superName, "<init>", "(Ljava/lang/String;Z)V", false);
        for (FieldNode f : target.fields) {
            if ((f.access & ACC_STATIC) != 0) continue;
            missing.remove(f.name);
            switch (f.name) {
                // Never copy the host's world, live connection, integrated server, tasks or a cached selection.
                case "level", "player", "gameMode", "singleplayerServer", "pendingConnection", "isLocalServer",
                     "crosshairPickEntity", "hitResult", "pendingReload", "tracyLevelSection", "pause",
                     "clientTickCount", "gui", "levelRenderer", "levelExtractor" -> { continue; }
                case "user" -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitVarInsn(ALOAD, 2);
                }
                case "packetProcessor", "perTickGizmos", "drainedLatestTickGizmos", "profileKeyPairManager",
                     "profileFuture", "reloadStateTracker" -> {
                    m.visitVarInsn(ALOAD, 0);
                    m.visitMethodInsn(INVOKESTATIC, FACTORY, f.name, "()" + f.desc, false);
                }
                default -> {
                    // Reuse the display's resources (including options, asset managers, SDL window and device).
                    // Skip unrelated mutable mixin fields, which may hold an extension's active player.
                    if ((f.access & ACC_FINAL) == 0 && !Set.of("gameThread", "running", "gameLoadFinished",
                        "multiDrawIndirect", "smartCull", "lastInputType", "metricsRecorder", "reportingContext").contains(f.name))
                        continue;
                    m.visitVarInsn(ALOAD, 0);
                    m.visitVarInsn(ALOAD, 1);
                    m.visitFieldInsn(GETFIELD, MC, f.name, f.desc);
                }
            }
            m.visitFieldInsn(PUTFIELD, MC, f.name, f.desc);
        }
        if (!missing.isEmpty()) throw new IllegalStateException("Missing Minecraft fields: " + missing);
        // These use already initialized fields. Do not depend on declaration order.
        for (String field : List.of("gui", "levelRenderer", "levelExtractor")) {
            FieldNode f = target.fields.stream().filter(v -> field.equals(v.name)).findFirst().orElseThrow();
            m.visitVarInsn(ALOAD, 0);
            m.visitVarInsn(ALOAD, 0);
            m.visitMethodInsn(INVOKESTATIC, FACTORY, field, "(L" + MC + ";)" + f.desc, false);
            m.visitFieldInsn(PUTFIELD, MC, field, f.desc);
        }
        m.visitInsn(RETURN);
        m.visitMaxs(3, 3);
        m.visitEnd();
    }

    public void onLoad(String pkg) {}
    public String getRefMapperConfig() { return null; }
    public boolean shouldApplyMixin(String target, String mixin) { return true; }
    public void acceptTargets(Set<String> mine, Set<String> others) {}
    public List<String> getMixins() { return List.of(); }
    public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
