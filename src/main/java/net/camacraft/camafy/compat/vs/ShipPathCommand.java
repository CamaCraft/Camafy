package net.camacraft.camafy.compat.vs;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /shippath} (permission 2): paths for {@link ShipPaths}. {@code create <name>} binds a path to the ship under
 * the player, else the one they look at; {@code node add <name> [pauseSeconds] [pose]} adds the player's position as a
 * node ({@code pose}: the ship arrives as it stands now, orientation and scale); {@code node set <name> <index>
 * rotation <yaw> <pitch> <roll>}, {@code ... scale <scale>}, {@code ... pause <seconds>}, {@code ... keep} (no
 * orientation or scale asked); {@code node list|remove|clear}, {@code mode <name> loop|bounce|once|restart}, {@code speed <name>
 * <m/s>}, {@code start|stop|remove <name>}, {@code goto <name> <node>}, {@code bind <name>} (another ship), {@code list},
 * {@code info <name>}, {@code view <name> [seconds]} (the path drawn as particles for the sender only; {@code unview}); {@code spin <name> <yaw/s> [pitch/s] [roll/s]} turns the ship continuously (0 stops it);
 * {@code base <name> [yaw] [pitch] [roll]} the orientation the nodes that ask none hold the ship in (no angles: upright at
 * the ship's heading now; since 0.1.138). Since 0.1.82.
 */
public final class ShipPathCommand {
    private ShipPathCommand() {}

    public static void onRegister(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("shippath").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.shippath", 2));
        root.then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.word()).executes(ctx -> {
            ServerPlayer p = ctx.getSource().getPlayer();
            if (p == null) return fail(ctx, "A player must run this.");
            ShipRef ship = shipOf(p);
            if (ship == null) return fail(ctx, "Stand on the ship or look at it.");
            String name = StringArgumentType.getString(ctx, "name");
            ShipPaths.Path path = ShipPaths.define(p.serverLevel(), ship.id(), name, List.of(), ShipPaths.Mode.LOOP, 4.0);
            if (path == null) return fail(ctx, "Ship paths aren't available here (valkyrienSkies.shipPaths, Valkyrien Skies).");
            return ok(ctx, "Path '" + path.name + "' bound to ship " + ship.id() + ". Add nodes with /shippath node add " + path.name);
        })));
        root.then(Commands.literal("bind").then(named().executes(ctx -> {
            ServerPlayer p = ctx.getSource().getPlayer();
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            if (p == null) return fail(ctx, "A player must run this.");
            ShipRef ship = shipOf(p);
            if (ship == null) return fail(ctx, "Stand on the ship or look at it.");
            path.shipId = ship.id();
            path.dimension = p.serverLevel().dimension();
            // the new ship's own heading, taken the next time the path runs
            ShipPaths.setBase(path, null);
            return ok(ctx, "Path '" + path.name + "' now moves ship " + ship.id() + ".");
        })));
        root.then(Commands.literal("node")
                .then(Commands.literal("add").then(named()
                        .executes(ctx -> addNode(ctx, 0, false))
                        .then(Commands.argument("pauseSeconds", IntegerArgumentType.integer(0, 3600))
                                .executes(ctx -> addNode(ctx, IntegerArgumentType.getInteger(ctx, "pauseSeconds"), false))
                                .then(Commands.literal("pose").executes(ctx -> addNode(ctx, IntegerArgumentType.getInteger(ctx, "pauseSeconds"), true))))))
                .then(Commands.literal("set").then(named().then(Commands.argument("node", IntegerArgumentType.integer(0))
                        .then(Commands.literal("rotation").then(Commands.argument("yaw", DoubleArgumentType.doubleArg(-360, 360))
                                .then(Commands.argument("pitch", DoubleArgumentType.doubleArg(-180, 180)).then(Commands.argument("roll", DoubleArgumentType.doubleArg(-180, 180)).executes(ctx ->
                                        setNode(ctx, n -> new ShipPaths.Node(n.x(), n.y(), n.z(), DoubleArgumentType.getDouble(ctx, "yaw"), DoubleArgumentType.getDouble(ctx, "pitch"),
                                                DoubleArgumentType.getDouble(ctx, "roll"), n.scale(), n.pauseTicks()), "rotation set"))))))
                        .then(Commands.literal("scale").then(Commands.argument("scale", DoubleArgumentType.doubleArg(0.01, 16.0)).executes(ctx ->
                                setNode(ctx, n -> new ShipPaths.Node(n.x(), n.y(), n.z(), n.yaw(), n.pitch(), n.roll(), DoubleArgumentType.getDouble(ctx, "scale"), n.pauseTicks()), "scale set"))))
                        .then(Commands.literal("pause").then(Commands.argument("seconds", IntegerArgumentType.integer(0, 3600)).executes(ctx ->
                                setNode(ctx, n -> new ShipPaths.Node(n.x(), n.y(), n.z(), n.yaw(), n.pitch(), n.roll(), n.scale(), IntegerArgumentType.getInteger(ctx, "seconds") * 20), "wait set"))))
                        .then(Commands.literal("keep").executes(ctx ->
                                setNode(ctx, n -> new ShipPaths.Node(n.x(), n.y(), n.z(), Double.NaN, Double.NaN, Double.NaN, Double.NaN, n.pauseTicks()), "keeps orientation and scale"))))))
                .then(Commands.literal("list").then(named().executes(ctx -> {
                    ShipPaths.Path path = path(ctx);
                    if (path == null) return 0;
                    StringBuilder sb = new StringBuilder("Path '" + path.name + "': " + path.nodes.size() + " node(s)");
                    for (int i = 0; i < path.nodes.size(); i++) sb.append("\n ").append(describe(i, path.nodes.get(i), i == path.index));
                    return ok(ctx, sb.toString());
                })))
                .then(Commands.literal("remove").then(named().then(Commands.argument("node", IntegerArgumentType.integer(0)).executes(ctx -> {
                    ShipPaths.Path path = path(ctx);
                    if (path == null) return 0;
                    int i = IntegerArgumentType.getInteger(ctx, "node");
                    if (i >= path.nodes.size()) return fail(ctx, "No node " + i + ".");
                    path.nodes.remove(i);
                    ShipPaths.changed(path);
                    return ok(ctx, "Node " + i + " removed; " + path.nodes.size() + " left.");
                }))))
                .then(Commands.literal("clear").then(named().executes(ctx -> {
                    ShipPaths.Path path = path(ctx);
                    if (path == null) return 0;
                    path.nodes.clear();
                    path.index = 0;
                    ShipPaths.changed(path);
                    return ok(ctx, "Path '" + path.name + "' has no nodes now.");
                }))));
        root.then(Commands.literal("mode").then(named().then(Commands.argument("mode", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("loop", "bounce", "once", "restart"), b)).executes(ctx -> {
                    ShipPaths.Path path = path(ctx);
                    if (path == null) return 0;
                    try {
                        path.mode = ShipPaths.Mode.valueOf(StringArgumentType.getString(ctx, "mode").toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException e) {
                        return fail(ctx, "Mode is loop, bounce, once or restart.");
                    }
                    ShipPaths.changed(path);
                    return ok(ctx, "Path '" + path.name + "' runs " + path.mode.name().toLowerCase(Locale.ROOT) + ".");
                }))));
        root.then(Commands.literal("speed").then(named().then(Commands.argument("mps", DoubleArgumentType.doubleArg(0.1, 60.0)).executes(ctx -> {
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            path.speed = DoubleArgumentType.getDouble(ctx, "mps");
            ShipPaths.changed(path);
            return ok(ctx, String.format(Locale.ROOT, "Path '%s' at %.1f m/s.", path.name, path.speed));
        }))));
        root.then(Commands.literal("spin").then(named().then(Commands.argument("yawPerSecond", DoubleArgumentType.doubleArg(-720, 720))
                .executes(ctx -> spin(ctx, DoubleArgumentType.getDouble(ctx, "yawPerSecond"), 0, 0))
                .then(Commands.argument("pitchPerSecond", DoubleArgumentType.doubleArg(-720, 720))
                        .executes(ctx -> spin(ctx, DoubleArgumentType.getDouble(ctx, "yawPerSecond"), DoubleArgumentType.getDouble(ctx, "pitchPerSecond"), 0))
                        .then(Commands.argument("rollPerSecond", DoubleArgumentType.doubleArg(-720, 720)).executes(ctx ->
                                spin(ctx, DoubleArgumentType.getDouble(ctx, "yawPerSecond"), DoubleArgumentType.getDouble(ctx, "pitchPerSecond"), DoubleArgumentType.getDouble(ctx, "rollPerSecond"))))))));
        root.then(Commands.literal("base").then(named()
                .executes(ctx -> base(ctx, Double.NaN, 0, 0))
                .then(Commands.argument("yaw", DoubleArgumentType.doubleArg(-360, 360))
                        .executes(ctx -> base(ctx, DoubleArgumentType.getDouble(ctx, "yaw"), 0, 0))
                        .then(Commands.argument("pitch", DoubleArgumentType.doubleArg(-180, 180))
                                .then(Commands.argument("roll", DoubleArgumentType.doubleArg(-180, 180)).executes(ctx -> base(ctx,
                                        DoubleArgumentType.getDouble(ctx, "yaw"), DoubleArgumentType.getDouble(ctx, "pitch"), DoubleArgumentType.getDouble(ctx, "roll"))))))));
        root.then(Commands.literal("start").then(named().executes(ctx -> {
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            if (!ShipPaths.available()) return fail(ctx, "Ship paths aren't available here (valkyrienSkies.shipPaths, Valkyrien Skies).");
            if (!ShipPaths.start(path.name)) return fail(ctx, "Path '" + path.name + "' has no nodes and no spin.");
            return ok(ctx, "Path '" + path.name + "' started toward node " + path.index + ".");
        })));
        root.then(Commands.literal("stop").then(named().executes(ctx -> {
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            ShipPaths.stop(path.name);
            return ok(ctx, "Path '" + path.name + "' stopped; the ship is free.");
        })));
        root.then(Commands.literal("goto").then(named().then(Commands.argument("node", IntegerArgumentType.integer(0)).executes(ctx -> {
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            int i = IntegerArgumentType.getInteger(ctx, "node");
            if (i >= path.nodes.size()) return fail(ctx, "No node " + i + ".");
            path.index = i;
            path.pauseLeft = 0;
            path.legFrom = null;
            path.legRot = null;
            ShipPaths.changed(path);
            return ok(ctx, "Path '" + path.name + "' heads for node " + i + ".");
        }))));
        root.then(Commands.literal("view").then(named()
                .executes(ctx -> view(ctx, 30))
                .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600)).executes(ctx -> view(ctx, IntegerArgumentType.getInteger(ctx, "seconds"))))));
        root.then(Commands.literal("unview").executes(ctx -> {
            ServerPlayer p = ctx.getSource().getPlayer();
            if (p == null) return fail(ctx, "A player must run this.");
            return ok(ctx, ShipPathView.hide(p) ? "Path view hidden." : "No path was shown.");
        }));
        root.then(Commands.literal("remove").then(named().executes(ctx -> {
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            ShipPaths.remove(path.name);
            return ok(ctx, "Path '" + path.name + "' removed.");
        })));
        root.then(Commands.literal("list").executes(ctx -> {
            StringBuilder sb = new StringBuilder("Ship paths: " + ShipPaths.all().size());
            for (ShipPaths.Path p : ShipPaths.all()) {
                sb.append(String.format(Locale.ROOT, "\n %s: ship %d, %d node(s), %s, %.1f m/s%s, %s", p.name, p.shipId, p.nodes.size(),
                        p.mode.name().toLowerCase(Locale.ROOT), p.speed, spinText(p), p.running ? "running (node " + p.index + ")" : "stopped"));
            }
            return ok(ctx, sb.toString());
        }));
        root.then(Commands.literal("info").then(named().executes(ctx -> {
            ShipPaths.Path p = path(ctx);
            if (p == null) return 0;
            return ok(ctx, String.format(Locale.ROOT, "Path '%s': ship %d in %s, %d node(s), %s, %.1f m/s%s, %s%s, base %s", p.name, p.shipId,
                    p.dimension.location(), p.nodes.size(), p.mode.name().toLowerCase(Locale.ROOT), p.speed, spinText(p),
                    p.running ? "running toward node " + p.index : "stopped", p.pauseLeft > 0 ? ", waiting " + p.pauseLeft / 20 + "s" : "",
                    baseText(p)));
        })));
        dispatcher.register(root);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> named() {
        return Commands.argument("name", StringArgumentType.word()).suggests((c, b) -> {
            List<String> names = new ArrayList<>();
            for (ShipPaths.Path p : ShipPaths.all()) names.add(p.name);
            return SharedSuggestionProvider.suggest(names, b);
        });
    }

    /** Draws the path for the sender only: nodes as columns (green first, red last), legs as dust from blue to red, the closing leg orange. */
    private static int view(CommandContext<CommandSourceStack> ctx, int seconds) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) return fail(ctx, "A player must run this.");
        ShipPaths.Path path = path(ctx);
        if (path == null) return 0;
        if (path.nodes.isEmpty()) return fail(ctx, "Path '" + path.name + "' has no nodes.");
        if (!path.dimension.equals(p.serverLevel().dimension())) return fail(ctx, "Path '" + path.name + "' is in " + path.dimension.location() + ".");
        ShipPathView.show(p, path.name, seconds);
        StringBuilder sb = new StringBuilder("Showing '" + path.name + "' for " + seconds + "s (" + path.mode.name().toLowerCase(Locale.ROOT)
                + "): green = first node, red = last, legs blue to red" + (ShipPathView.legCount(path) == path.nodes.size() ? ", orange = back to the first" : "") + ".");
        for (int i = 0; i < path.nodes.size(); i++) sb.append("\n ").append(describe(i, path.nodes.get(i), path.running && i == path.index));
        return ok(ctx, sb.toString());
    }

    private static String baseText(ShipPaths.Path p) {
        if (p.base == null) return "taken from the ship when it next runs";
        org.joml.Vector3d a = new org.joml.Quaterniond(p.base).getEulerAnglesYXZ(new org.joml.Vector3d());
        return String.format(Locale.ROOT, "yaw %.0f pitch %.0f roll %.0f", -Math.toDegrees(a.y), Math.toDegrees(a.x), Math.toDegrees(a.z));
    }

    /** {@code base}: NaN yaw takes the ship's heading now, upright. */
    private static int base(CommandContext<CommandSourceStack> ctx, double yaw, double pitch, double roll) {
        ShipPaths.Path path = path(ctx);
        if (path == null) return 0;
        if (Double.isNaN(yaw)) {
            ShipRef ship = Ships.byId(ctx.getSource().getLevel(), path.shipId);
            double[] angles = ship == null || !ship.exists() ? null : ShipPaths.eulerOf(ship);
            if (angles == null) return fail(ctx, "The path's ship isn't loaded here, so its heading can't be read. Give the angles: /shippath base " + path.name + " <yaw> [pitch roll]");
            yaw = angles[0];
            pitch = 0;
            roll = 0;
        }
        ShipPaths.setBase(path, ShipPaths.euler(yaw, pitch, roll));
        return ok(ctx, "Path '" + path.name + "': nodes that ask no orientation hold the ship at " + baseText(path) + ".");
    }

    private static String spinText(ShipPaths.Path p) {
        return p.spins() ? String.format(Locale.ROOT, ", spin %.0f/%.0f/%.0f deg/s", p.spinYaw, p.spinPitch, p.spinRoll) : "";
    }

    private static int spin(CommandContext<CommandSourceStack> ctx, double yaw, double pitch, double roll) {
        ShipPaths.Path path = path(ctx);
        if (path == null) return 0;
        path.spinYaw = yaw;
        path.spinPitch = pitch;
        path.spinRoll = roll;
        path.spun = null;
        // the spin goes on from the turn the ship has now (taken on the next tick)
        path.legRot = null;
        path.legFrom = null;
        ShipPaths.changed(path);
        return ok(ctx, path.spins() ? String.format(Locale.ROOT, "Path '%s' spins %.0f deg/s yaw, %.0f pitch, %.0f roll.", path.name, yaw, pitch, roll)
                : "Path '" + path.name + "' no longer spins.");
    }

    private interface NodeEdit {
        ShipPaths.Node apply(ShipPaths.Node node);
    }

    private static int setNode(CommandContext<CommandSourceStack> ctx, NodeEdit edit, String what) {
        ShipPaths.Path path = path(ctx);
        if (path == null) return 0;
        int i = IntegerArgumentType.getInteger(ctx, "node");
        if (i >= path.nodes.size()) return fail(ctx, "No node " + i + ".");
        path.nodes.set(i, edit.apply(path.nodes.get(i)));
        ShipPaths.changed(path);
        return ok(ctx, "Node " + i + ": " + what + ". " + describe(i, path.nodes.get(i), false));
    }

    static String describe(int i, ShipPaths.Node n, boolean current) {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "%d%s: %.1f %.1f %.1f", i, current ? " <" : "", n.x(), n.y(), n.z()));
        if (n.hasRotation()) sb.append(String.format(Locale.ROOT, ", yaw %.0f pitch %.0f roll %.0f", Double.isNaN(n.yaw()) ? 0 : n.yaw(),
                Double.isNaN(n.pitch()) ? 0 : n.pitch(), Double.isNaN(n.roll()) ? 0 : n.roll()));
        if (n.hasScale()) sb.append(String.format(Locale.ROOT, ", scale %.2f", n.scale()));
        if (n.pauseTicks() > 0) sb.append(", wait ").append(n.pauseTicks() / 20).append("s");
        return sb.toString();
    }

    private static int addNode(CommandContext<CommandSourceStack> ctx, int pauseSeconds, boolean pose) {
        ServerPlayer p = ctx.getSource().getPlayer();
        ShipPaths.Path path = path(ctx);
        if (path == null) return 0;
        if (p == null) return fail(ctx, "A player must run this.");
        double yaw = Double.NaN, pitch = Double.NaN, roll = Double.NaN, scale = Double.NaN;
        if (pose) {
            ShipRef ship = Ships.byId(p.serverLevel(), path.shipId);
            double[] angles = ship == null || !ship.exists() ? null : ShipPaths.eulerOf(ship);
            if (angles == null) return fail(ctx, "The path's ship isn't loaded, so its pose can't be read.");
            yaw = angles[0];
            pitch = angles[1];
            roll = angles[2];
            scale = ship.scale();
        }
        ShipPaths.Node node = new ShipPaths.Node(p.getX(), p.getY(), p.getZ(), yaw, pitch, roll, scale, pauseSeconds * 20);
        path.nodes.add(node);
        ShipPaths.changed(path);
        return ok(ctx, "Added " + describe(path.nodes.size() - 1, node, false));
    }

    @Nullable
    private static ShipPaths.Path path(CommandContext<CommandSourceStack> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        ShipPaths.Path path = ShipPaths.get(name);
        if (path == null) fail(ctx, "No path '" + name + "'. /shippath list");
        return path;
    }

    /** The ship under the player, else the one within 48 blocks of their look. */
    @Nullable
    static ShipRef shipOf(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        for (ShipRef ref : Ships.intersecting(level, p.getBoundingBox().inflate(0.5, 1.5, 0.5))) {
            if (ref.isUnderfoot(p)) return ref;
        }
        Vec3 eye = p.getEyePosition();
        Vec3 end = eye.add(p.getLookAngle().scale(48.0));
        BlockHitResult hit = Ships.clip(level, new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (hit == null || hit.getType() != HitResult.Type.BLOCK) return null;
        ShipRef ref = Ships.managing(level, hit.getBlockPos());
        return ref != null && ref.exists() ? ref : null;
    }

    private static int ok(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static int fail(CommandContext<CommandSourceStack> ctx, String text) {
        ctx.getSource().sendFailure(Component.literal(text));
        return 0;
    }
}
