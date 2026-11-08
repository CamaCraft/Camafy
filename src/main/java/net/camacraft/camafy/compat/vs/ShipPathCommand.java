package net.camacraft.camafy.compat.vs;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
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
 * the player, else the one they look at; {@code node add <name> [pauseSeconds] [face]} adds the player's position as a
 * node ({@code face}: the ship arrives with the heading it has now); {@code node list|remove|clear}, {@code mode <name>
 * loop|bounce|once}, {@code speed <name> <m/s>}, {@code start|stop|remove <name>}, {@code goto <name> <node>},
 * {@code bind <name>} (another ship), {@code list}, {@code info <name>}. Since 0.1.82.
 */
public final class ShipPathCommand {
    private ShipPathCommand() {}

    public static void onRegister(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("shippath").requires(s -> s.hasPermission(2));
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
            path.holdYaw = Double.NaN;
            ShipPaths.changed(path);
            return ok(ctx, "Path '" + path.name + "' now moves ship " + ship.id() + ".");
        })));
        root.then(Commands.literal("node")
                .then(Commands.literal("add").then(named()
                        .executes(ctx -> addNode(ctx, 0, false))
                        .then(Commands.argument("pauseSeconds", IntegerArgumentType.integer(0, 3600))
                                .executes(ctx -> addNode(ctx, IntegerArgumentType.getInteger(ctx, "pauseSeconds"), false))
                                .then(Commands.literal("face").executes(ctx -> addNode(ctx, IntegerArgumentType.getInteger(ctx, "pauseSeconds"), true))))))
                .then(Commands.literal("list").then(named().executes(ctx -> {
                    ShipPaths.Path path = path(ctx);
                    if (path == null) return 0;
                    StringBuilder sb = new StringBuilder("Path '" + path.name + "': " + path.nodes.size() + " node(s)");
                    for (int i = 0; i < path.nodes.size(); i++) {
                        ShipPaths.Node n = path.nodes.get(i);
                        sb.append(String.format(Locale.ROOT, "\n %d%s: %.1f %.1f %.1f%s%s", i, i == path.index ? " <" : "", n.x(), n.y(), n.z(),
                                n.pauseTicks() > 0 ? ", wait " + n.pauseTicks() / 20 + "s" : "", Double.isNaN(n.yaw()) ? "" : ", face " + Math.round(n.yaw()) + " deg"));
                    }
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
                .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("loop", "bounce", "once"), b)).executes(ctx -> {
                    ShipPaths.Path path = path(ctx);
                    if (path == null) return 0;
                    try {
                        path.mode = ShipPaths.Mode.valueOf(StringArgumentType.getString(ctx, "mode").toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException e) {
                        return fail(ctx, "Mode is loop, bounce or once.");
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
        root.then(Commands.literal("start").then(named().executes(ctx -> {
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            if (!ShipPaths.available()) return fail(ctx, "Ship paths aren't available here (valkyrienSkies.shipPaths, Valkyrien Skies).");
            if (!ShipPaths.start(path.name)) return fail(ctx, "Path '" + path.name + "' has no nodes.");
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
            ShipPaths.changed(path);
            return ok(ctx, "Path '" + path.name + "' heads for node " + i + ".");
        }))));
        root.then(Commands.literal("remove").then(named().executes(ctx -> {
            ShipPaths.Path path = path(ctx);
            if (path == null) return 0;
            ShipPaths.remove(path.name);
            return ok(ctx, "Path '" + path.name + "' removed.");
        })));
        root.then(Commands.literal("list").executes(ctx -> {
            StringBuilder sb = new StringBuilder("Ship paths: " + ShipPaths.all().size());
            for (ShipPaths.Path p : ShipPaths.all()) {
                sb.append(String.format(Locale.ROOT, "\n %s: ship %d, %d node(s), %s, %.1f m/s, %s", p.name, p.shipId, p.nodes.size(),
                        p.mode.name().toLowerCase(Locale.ROOT), p.speed, p.running ? "running (node " + p.index + ")" : "stopped"));
            }
            return ok(ctx, sb.toString());
        }));
        root.then(Commands.literal("info").then(named().executes(ctx -> {
            ShipPaths.Path p = path(ctx);
            if (p == null) return 0;
            return ok(ctx, String.format(Locale.ROOT, "Path '%s': ship %d in %s, %d node(s), %s, %.1f m/s, %s%s", p.name, p.shipId,
                    p.dimension.location(), p.nodes.size(), p.mode.name().toLowerCase(Locale.ROOT), p.speed,
                    p.running ? "running toward node " + p.index : "stopped", p.pauseLeft > 0 ? ", waiting " + p.pauseLeft / 20 + "s" : ""));
        })));
        dispatcher.register(root);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> named() {
        return Commands.argument("name", StringArgumentType.word()).suggests((c, b) -> {
            List<String> names = new ArrayList<>();
            for (ShipPaths.Path p : ShipPaths.all()) names.add(p.name);
            return SharedSuggestionProvider.suggest(names, b);
        });
    }

    private static int addNode(CommandContext<CommandSourceStack> ctx, int pauseSeconds, boolean face) {
        ServerPlayer p = ctx.getSource().getPlayer();
        ShipPaths.Path path = path(ctx);
        if (path == null) return 0;
        if (p == null) return fail(ctx, "A player must run this.");
        double yaw = Double.NaN;
        if (face) {
            ShipRef ship = Ships.byId(p.serverLevel(), path.shipId);
            if (ship == null || !ship.exists()) return fail(ctx, "The path's ship isn't loaded, so its heading can't be read.");
            yaw = Math.toDegrees(ShipPaths.headingOf(ship));
        }
        path.nodes.add(new ShipPaths.Node(p.getX(), p.getY(), p.getZ(), yaw, pauseSeconds * 20));
        ShipPaths.changed(path);
        return ok(ctx, String.format(Locale.ROOT, "Node %d at %.1f %.1f %.1f%s%s.", path.nodes.size() - 1, p.getX(), p.getY(), p.getZ(),
                pauseSeconds > 0 ? ", wait " + pauseSeconds + "s" : "", face ? ", facing as the ship does now" : ""));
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
