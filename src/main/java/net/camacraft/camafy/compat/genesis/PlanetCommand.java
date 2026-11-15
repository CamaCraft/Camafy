package net.camacraft.camafy.compat.genesis;

import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.ModPresence;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code /planet}: VS Genesis' bodies for admins (permission 2). Since 0.1.50.
 * <ul>
 *   <li>{@code list}, {@code info <body>}: every body with its kind, size, gravity, what it orbits and how far, and
 *   Camafy's settings for it.</li>
 *   <li>{@code create <id> <kind> [around <body>] [distance <blocks>] [size <blocks>] [gravity <g>]} (the options in any
 *   order): a new world (through Multiworld) that is a planet of that kind from the start: its terrain from the kind's
 *   own world (Genesis' moon or malachite, Ad Astra's Mars, Venus, Mercury or Glacio when Ad Astra is there, vanilla's
 *   three), and a body with that kind's atmosphere and look, round Genesis' sun (or the star or planet named) one
 *   {@code genesis.runtimePlanetSpacing} beyond what already orbits it, or at the distance given. Its size is the kind's
 *   unless given (1 to 20,000); its gravity goes with its size at the kind's density (a planet twice as wide pulls twice
 *   as hard; 0.01 to 4 g) unless given. An id without a namespace is Multiworld's ({@code multiworld:<name>}, as
 *   {@code /mw create} names it): {@code minecraft:} worlds aren't reopened by Multiworld.</li>
 *   <li>{@code moon <planet> <id> [kind] [distance|size|gravity ...]}: the same as a moon of {@code planet} (kind
 *   {@code moon} by default), sized to its planet unless given. A planet takes any number of moons: each one goes
 *   {@code 3 x} the planet's size beyond the outermost.</li>
 *   <li>{@code add <world> [kind] [around|distance|size|gravity ...]}: a world that exists (one Multiworld made, any
 *   world without a body) put in space as a planet of that kind (by default its own kind: an overworld is earthlike,
 *   a Nether nether, an End end, anything else a moon), its terrain untouched. Worlds made by Multiworld don't become
 *   planets by themselves since 0.1.50 ({@code genesis.runtimeWorldPlanets} is empty): this or {@code create} puts them
 *   there.</li>
 *   <li>{@code orbit <body> [altitude]}: the player put in Genesis' space beside a body (with what they ride), where
 *   Genesis puts a ship leaving it ({@code size + 20} blocks above its centre) or {@code altitude} blocks above its
 *   surface, or for a star just outside its heat; counted as having left it ({@link Celestials#departure}), so its pull
 *   leaves them be for a while. The owner (2026-10-24): "Surely there has to be an easier way for me to get into orbit of
 *   any planet right?"</li>
 *   <li>{@code remove <body>}: a body Camafy made out of space (the sky, its file and settings) with its world kept.</li>
 *   <li>{@code delete <body>}: a body made by Camafy (this command or a world made a planet) out of the sky at once, on
 *   the server and every client, with its file and settings; its world (anyone in it is sent to the overworld's spawn)
 *   deleted by Multiworld at once when Fantasy has it open, else taken out of the save at the next start
 *   ({@code world.WorldRemovals}). Not Genesis' own bodies, and not a body something still orbits.</li>
 *   <li>{@code star <id> <x> <y> <z> [size]}: a second star (no world) for a system of its own; planets made
 *   {@code around} it light by it.</li>
 *   <li>{@code set <body> gravity|gravityRange|heat|tint|look|reset ...}: Camafy's settings ({@link CelestialSettings}),
 *   live; {@code set <body> orbit|size <n>}: the body's file, from the next start.</li>
 * </ul>
 */
public final class PlanetCommand {
    private static final SimpleCommandExceptionType NO_GENESIS = new SimpleCommandExceptionType(Component.literal("VS Genesis 0.7 isn't loaded"));
    private static final SimpleCommandExceptionType NO_MULTIWORLD = new SimpleCommandExceptionType(Component.literal(
            "making a world needs Multiworld"));
    private static final double EARTH_ORBIT = 15000, EARTH_YEAR = 4600000, SUN_SIZE = 1440;
    private static final double MOON_ORBIT = 750, MOON_MONTH = 184329, EARTH_SIZE = 96;

    /**
     * A kind of planet: the Multiworld environment its terrain comes from (a vanilla one, or a level stem's dimension type
     * whose generator Camafy registers with Multiworld), its body, and its look.
     */
    record Kind(String name, String env, @Nullable ResourceLocation stem, double size, double gravity, double density, double thickness,
                boolean rain, boolean breathable, int[] airColour, @Nullable String look, int[] tints) {
    }

    private static final Map<String, Kind> KINDS = new LinkedHashMap<>();

    static {
        add(new Kind("earthlike", "NORMAL", null, 96, 1.0, 1.0, 1.0, true, true, null, "earth",
                new int[]{0x7fd6c9, 0xd9b26f, 0xb59ad9, 0xd98f8f, 0x9fd98f, 0x8fb8d9}));
        add(new Kind("moon", "genesis:moon", rl("genesis", "moon"), 29, 0.1622, 0.1, 0.2, false, false, new int[]{5, 5, 10}, "moon",
                new int[]{0xb8b0a8, 0xa8b0b8, 0xc4b494, 0x9c9c9c, 0xb8a090, 0xa0a8a0}));
        add(new Kind("malachite", "genesis:malachite", rl("genesis", "malachite"), 48, 0.6, 0.3, 0.4, false, false, new int[]{20, 60, 30}, "moon",
                new int[]{0x5fae7a}));
        add(new Kind("nether", "NETHER", null, 64, 1.0, 0.4, 0.6, false, true, new int[]{120, 30, 20}, "moon", new int[]{0xa8402a}));
        add(new Kind("end", "END", null, 48, 0.8, 0.4, 0.6, false, true, new int[]{30, 20, 45}, "moon", new int[]{0xd8d29a}));
        add(new Kind("mars", "ad_astra:mars", rl("ad_astra", "mars"), 52, 0.38, 0.2, 0.4, false, false, new int[]{150, 80, 50}, "moon",
                new int[]{0xc8643c}));
        add(new Kind("venus", "ad_astra:venus", rl("ad_astra", "venus"), 92, 0.9, 2.0, 1.5, false, false, new int[]{200, 160, 80}, "moon",
                new int[]{0xe3bf72}));
        add(new Kind("mercury", "ad_astra:mercury", rl("ad_astra", "mercury"), 36, 0.38, 0.05, 0.1, false, false, new int[]{10, 10, 10}, "moon",
                new int[]{0xa09488}));
        add(new Kind("glacio", "ad_astra:glacio", rl("ad_astra", "glacio"), 70, 0.38, 0.8, 0.8, true, true, new int[]{150, 190, 230}, "earth",
                new int[]{0x9fd0f0}));
    }

    private static void add(Kind kind) {
        KINDS.put(kind.name(), kind);
    }

    private static ResourceLocation rl(String ns, String path) {
        return new ResourceLocation(ns, path);
    }

    private PlanetCommand() {
    }

    public static void init(IEventBus forge) {
        forge.addListener((RegisterCommandsEvent e) -> register(e.getDispatcher()));
        // before Multiworld opens its worlds again (at server start): the generators of its planet kinds
        forge.addListener(EventPriority.HIGHEST, (ServerAboutToStartEvent e) -> Multiworld.registerGenerators(e.getServer()));
    }

    // ---- the command ----------------------------------------------------------------------------------------------

    private static final SuggestionProvider<CommandSourceStack> BODIES = (ctx, b) -> {
        Registry<Object> registry = Celestials.registry(ctx.getSource().getServer().overworld());
        return SharedSuggestionProvider.suggestResource(registry == null ? List.of() : registry.keySet(), b);
    };
    private static final SuggestionProvider<CommandSourceStack> KIND_NAMES = (ctx, b) ->
            SharedSuggestionProvider.suggest(available(ctx.getSource().getServer()), b);

    private static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("planet").requires(net.camacraft.camafy.permission.Permissions.require("camafy", "command.planet", 2))
                .then(Commands.literal("list").executes(PlanetCommand::list))
                .then(Commands.literal("info").then(body("body").executes(ctx -> info(ctx, id(ctx, "body")))))
                .then(Commands.literal("create").then(Commands.argument("id", ResourceLocationArgument.id())
                        .then(Commands.argument("kind", StringArgumentType.word()).suggests(KIND_NAMES)
                                .executes(ctx -> create(ctx, ""))
                                .then(Commands.argument("options", StringArgumentType.greedyString()).suggests(optionsSuggestions(true))
                                        .executes(ctx -> create(ctx, StringArgumentType.getString(ctx, "options")))))))
                .then(Commands.literal("moon").then(body("planet").then(Commands.argument("id", ResourceLocationArgument.id())
                        .executes(ctx -> moon(ctx, "moon", ""))
                        .then(Commands.argument("kind", StringArgumentType.word()).suggests(KIND_NAMES)
                                .executes(ctx -> moon(ctx, StringArgumentType.getString(ctx, "kind"), ""))
                                .then(Commands.argument("options", StringArgumentType.greedyString()).suggests(optionsSuggestions(false))
                                        .executes(ctx -> moon(ctx, StringArgumentType.getString(ctx, "kind"),
                                                StringArgumentType.getString(ctx, "options"))))))))
                .then(Commands.literal("add").then(Commands.argument("world", net.minecraft.commands.arguments.DimensionArgument.dimension())
                        .executes(ctx -> add(ctx, null, ""))
                        .then(Commands.argument("kind", StringArgumentType.word()).suggests(KIND_NAMES)
                                .executes(ctx -> add(ctx, StringArgumentType.getString(ctx, "kind"), ""))
                                .then(Commands.argument("options", StringArgumentType.greedyString()).suggests(optionsSuggestions(true))
                                        .executes(ctx -> add(ctx, StringArgumentType.getString(ctx, "kind"),
                                                StringArgumentType.getString(ctx, "options")))))))
                .then(Commands.literal("orbit").then(body("body")
                        .executes(ctx -> orbit(ctx, Double.NaN))
                        .then(Commands.argument("altitude", DoubleArgumentType.doubleArg(0, 1_000_000))
                                .executes(ctx -> orbit(ctx, DoubleArgumentType.getDouble(ctx, "altitude"))))))
                .then(Commands.literal("remove").then(body("body").executes(PlanetCommand::remove)))
                .then(Commands.literal("delete").then(body("body").executes(PlanetCommand::delete)))
                .then(Commands.literal("star").then(Commands.argument("id", ResourceLocationArgument.id())
                        .then(Commands.argument("x", DoubleArgumentType.doubleArg()).then(Commands.argument("y", DoubleArgumentType.doubleArg())
                                .then(Commands.argument("z", DoubleArgumentType.doubleArg())
                                        .executes(ctx -> star(ctx, SUN_SIZE))
                                        .then(Commands.argument("size", DoubleArgumentType.doubleArg(16))
                                                .executes(ctx -> star(ctx, DoubleArgumentType.getDouble(ctx, "size")))))))))
                .then(Commands.literal("set").then(body("body")
                        .then(Commands.literal("gravity").then(Commands.argument("scale", DoubleArgumentType.doubleArg(0, 100))
                                .executes(ctx -> settings(ctx, e -> e.withGravity(DoubleArgumentType.getDouble(ctx, "scale"), e.gravityRange()),
                                        "gravity x" + DoubleArgumentType.getDouble(ctx, "scale")))))
                        .then(Commands.literal("gravityRange").then(Commands.argument("radii", DoubleArgumentType.doubleArg(0, 10000))
                                .executes(ctx -> settings(ctx, e -> e.withGravity(e.gravityScale(), DoubleArgumentType.getDouble(ctx, "radii")),
                                        "gravity reach " + DoubleArgumentType.getDouble(ctx, "radii") + " radii"))))
                        .then(Commands.literal("heat").then(Commands.argument("radii", DoubleArgumentType.doubleArg(0, 10000))
                                .executes(ctx -> settings(ctx, e -> e.withHeat(DoubleArgumentType.getDouble(ctx, "radii")),
                                        "heat reach " + DoubleArgumentType.getDouble(ctx, "radii") + " radii"))))
                        .then(Commands.literal("tint").then(Commands.argument("colour", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("auto", "none", "#c8643c"), b))
                                .executes(PlanetCommand::tint)))
                        .then(Commands.literal("look").then(Commands.argument("picture", StringArgumentType.word())
                                .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("earth", "moon", "own"), b))
                                .executes(PlanetCommand::look)))
                        .then(Commands.literal("reset").executes(ctx -> settings(ctx, e -> CelestialSettings.Entry.DEFAULT, "Camafy's defaults")))
                        .then(Commands.literal("orbit").then(Commands.argument("distance", DoubleArgumentType.doubleArg(1))
                                .executes(ctx -> rewrite(ctx, "orbit", DoubleArgumentType.getDouble(ctx, "distance")))))
                        .then(Commands.literal("size").then(Commands.argument("size", DoubleArgumentType.doubleArg(1))
                                .executes(ctx -> rewrite(ctx, "size", DoubleArgumentType.getDouble(ctx, "size"))))))));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> body(String name) {
        return Commands.argument(name, ResourceLocationArgument.id()).suggests(BODIES);
    }

    private static ResourceLocation id(CommandContext<CommandSourceStack> ctx, String name) {
        return ResourceLocationArgument.getId(ctx, name);
    }

    private static Level level(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        if (!Celestials.available()) throw NO_GENESIS.create();
        return ctx.getSource().getServer().overworld();
    }

    private static Celestials.Body known(CommandContext<CommandSourceStack> ctx, ResourceLocation id) throws CommandSyntaxException {
        Celestials.Body body = Celestials.body(level(ctx), id);
        if (body == null) throw new SimpleCommandExceptionType(Component.literal("no Genesis body " + id)).create();
        return body;
    }

    private static int list(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        List<Celestials.Body> bodies = Celestials.bodies(level(ctx));
        ctx.getSource().sendSuccess(() -> Component.literal(bodies.size() + " bodies:"), false);
        for (Celestials.Body b : bodies) ctx.getSource().sendSuccess(() -> Component.literal(" " + line(ctx.getSource().getServer(), b, bodies)), false);
        return bodies.size();
    }

    private static int info(CommandContext<CommandSourceStack> ctx, ResourceLocation id) throws CommandSyntaxException {
        Level level = level(ctx);
        Celestials.Body b = known(ctx, id);
        List<Celestials.Body> bodies = Celestials.bodies(level);
        CelestialSettings.Entry e = b.settings();
        String world = ctx.getSource().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id)) != null ? "a world" : "no world";
        String text = line(ctx.getSource().getServer(), b, bodies) + "\n at " + fmt(b.position().x) + ", " + fmt(b.position().y) + ", "
                + fmt(b.position().z) + " (space blocks), " + world
                + "\n gravity x" + e.gravityScale() + " out to " + e.gravityRangeFor(b.kind()) + " radii"
                + (b.kind() == Celestials.Kind.STAR ? ", heat out to " + e.heatRangeFor(b.kind()) + " radii" : "")
                + "\n look " + (e.look() == null ? "Camafy's choice" : e.look()) + ", tint " + (e.tint() < 0 ? "none" : String.format(Locale.ROOT, "#%06x", e.tint()));
        ctx.getSource().sendSuccess(() -> Component.literal(text), false);
        return 1;
    }

    private static String line(MinecraftServer server, Celestials.Body b, List<Celestials.Body> bodies) {
        String orbit = "";
        if (b.parent() != null) {
            for (Celestials.Body p : bodies) {
                if (p.id().equals(b.parent())) orbit = ", " + fmt(b.position().distanceTo(p.position())) + " from " + p.id();
            }
        }
        return b.id() + ": " + b.kind().name().toLowerCase(Locale.ROOT).replace('_', ' ') + ", size " + fmt(b.size()) + ", gravity "
                + b.gravity() + orbit;
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, Math.abs(v) >= 100 ? "%.0f" : "%.2f", v);
    }

    // ---- making bodies --------------------------------------------------------------------------------------------

    private static List<String> available(MinecraftServer server) {
        List<String> out = new ArrayList<>();
        Registry<LevelStem> stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
        for (Kind k : KINDS.values()) {
            if (k.stem() == null || stems.containsKey(k.stem())) out.add(k.name());
        }
        return out;
    }

    private static Kind kind(CommandContext<CommandSourceStack> ctx, String name) throws CommandSyntaxException {
        Kind k = KINDS.get(name.toLowerCase(Locale.ROOT));
        if (k == null || !available(ctx.getSource().getServer()).contains(k.name())) {
            throw new SimpleCommandExceptionType(Component.literal("no planet kind " + name + " here; kinds: "
                    + String.join(", ", available(ctx.getSource().getServer())))).create();
        }
        return k;
    }

    /** {@code around}, {@code distance}, {@code size} and {@code gravity} after the kind, in any order (NaN / null: not given). */
    private record Options(@Nullable ResourceLocation around, double distance, double size, double gravity) {
    }

    private static final List<String> OPTION_WORDS = List.of("around", "distance", "size", "gravity");

    private static Options options(String text, boolean aroundAllowed) throws CommandSyntaxException {
        ResourceLocation around = null;
        double distance = Double.NaN, size = Double.NaN, gravity = Double.NaN;
        String[] t = text == null ? new String[0] : text.trim().split("\\s+");
        for (int i = 0; i < t.length; i++) {
            if (t[i].isEmpty()) continue;
            String word = t[i].toLowerCase(Locale.ROOT);
            if (!OPTION_WORDS.contains(word) || "around".equals(word) && !aroundAllowed) {
                throw bad("unknown option \"" + t[i] + "\"; options: " + (aroundAllowed ? "around <body>, " : "")
                        + "distance <blocks>, size <blocks>, gravity <g>");
            }
            if (i + 1 >= t.length) throw bad(word + " needs a value");
            String v = t[++i];
            if ("around".equals(word)) {
                around = ResourceLocation.tryParse(v);
                if (around == null) throw bad("\"" + v + "\" isn't a body id");
                continue;
            }
            double x;
            try {
                x = Double.parseDouble(v);
            } catch (NumberFormatException e) {
                throw bad(word + " takes a number, not \"" + v + "\"");
            }
            switch (word) {
                case "distance" -> {
                    if (x <= 0) throw bad("distance must be above 0");
                    distance = x;
                }
                case "size" -> {
                    if (x < 1 || x > 20000) throw bad("size goes from 1 to 20000");
                    size = x;
                }
                default -> {
                    if (x < 0 || x > 100) throw bad("gravity goes from 0 to 100 (Earth is 1)");
                    gravity = x;
                }
            }
        }
        return new Options(around, distance, size, gravity);
    }

    private static CommandSyntaxException bad(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }

    /** The option words not used yet, or body ids after {@code around}. */
    private static SuggestionProvider<CommandSourceStack> optionsSuggestions(boolean aroundAllowed) {
        return (ctx, b) -> {
            String rem = b.getRemaining();
            int lastSpace = rem.lastIndexOf(' ');
            String[] done = rem.substring(0, lastSpace + 1).trim().isEmpty() ? new String[0] : rem.substring(0, lastSpace + 1).trim().split("\\s+");
            var sub = b.createOffset(b.getStart() + lastSpace + 1);
            String previous = done.length == 0 ? "" : done[done.length - 1].toLowerCase(Locale.ROOT);
            if ("around".equals(previous)) {
                Registry<Object> registry = Celestials.registry(ctx.getSource().getServer().overworld());
                return SharedSuggestionProvider.suggestResource(registry == null ? List.of() : registry.keySet(), sub);
            }
            if (OPTION_WORDS.contains(previous)) return sub.buildFuture();
            List<String> left = new ArrayList<>();
            for (String w : OPTION_WORDS) {
                if ("around".equals(w) && !aroundAllowed) continue;
                boolean used = false;
                for (String d : done) used |= d.equalsIgnoreCase(w);
                if (!used) left.add(w);
            }
            return SharedSuggestionProvider.suggest(left, sub);
        };
    }

    private static int create(CommandContext<CommandSourceStack> ctx, String optionText) throws CommandSyntaxException {
        Kind k = kind(ctx, StringArgumentType.getString(ctx, "kind"));
        Options o = options(optionText, true);
        double size = Double.isNaN(o.size()) ? k.size() : o.size();
        return make(ctx, id(ctx, "id"), k, o.around() == null ? new ResourceLocation(GenesisRuntimePlanets.SUN) : o.around(), o.distance(), size,
                o.gravity());
    }

    private static int moon(CommandContext<CommandSourceStack> ctx, String kindName, String optionText) throws CommandSyntaxException {
        Kind k = kind(ctx, kindName);
        Options o = options(optionText, false);
        Celestials.Body planet = known(ctx, id(ctx, "planet"));
        if (planet.kind() == Celestials.Kind.STAR) throw bad(planet.id() + " is a star: /planet create <id> <kind> around " + planet.id());
        // a moon is sized to its planet as Genesis' moon is to Earth (29 to 96) when its kind is a moon
        double scale = "moon".equals(k.name()) ? planet.size() / EARTH_SIZE : Math.min(1.0, 0.3 * planet.size() / k.size());
        double size = Double.isNaN(o.size()) ? Math.max(2, Math.round(k.size() * scale)) : o.size();
        return make(ctx, id(ctx, "id"), k, planet.id(), o.distance(), size, o.gravity());
    }

    private static int make(CommandContext<CommandSourceStack> ctx, ResourceLocation asked, Kind k, ResourceLocation parentId, double distance,
                            double size, double gravityAsked) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        Level level = level(ctx);
        if (!Multiworld.present()) throw NO_MULTIWORLD.create();
        // an id typed without a namespace reads as minecraft:, which Multiworld never reopens: Multiworld's own default
        ResourceLocation id = "minecraft".equals(asked.getNamespace()) ? new ResourceLocation("multiworld", asked.getPath()) : asked;
        if (server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) != null || Celestials.registry(level).containsKey(id)) {
            throw new SimpleCommandExceptionType(Component.literal(id + " is already a world or a body")).create();
        }
        Celestials.Body parent = known(ctx, parentId);
        // the same density as the kind: surface gravity grows with size
        double gravity = !Double.isNaN(gravityAsked) ? gravityAsked : Math.max(0.01, Math.min(4.0, k.gravity() * size / k.size()));
        double closest = parent.radius() + size / 2 + 16;
        double d = Double.isNaN(distance) ? Math.max(closest, nextOrbit(level, parent)) : distance;
        if (d < closest) {
            throw bad("at " + fmt(d) + " " + id + " would be inside or touching " + parent.id() + " (its orbit must be at least " + fmt(closest) + ")");
        }
        String crossing = crossingOrbit(level, parent, d, size);
        JsonObject body = body(k, id, parent, d, size, gravity);
        long seed = server.overworld().getSeed() ^ id.hashCode() * 0x9E3779B97F4A7C15L;
        GenesisRuntimePlanets.expect(id, body);
        ServerLevel world;
        try {
            world = Multiworld.create(server, id, k, seed);
        } catch (ReflectiveOperationException | RuntimeException e) {
            GenesisRuntimePlanets.unexpect(id);
            Camafy.LOGGER.warn("[Camafy] /planet couldn't make the world {}", id, e);
            throw new SimpleCommandExceptionType(Component.literal("Multiworld couldn't make " + id + ": " + e)).create();
        }
        GenesisRuntimePlanets.unexpect(id);
        int tint = k.tints()[Math.floorMod(id.hashCode(), k.tints().length)];
        Celestials.changeSettings(id, CelestialSettings.of(id).withLook(tint, k.look()));
        boolean planet = Celestials.registry(level).containsKey(id);
        ctx.getSource().sendSuccess(() -> Component.literal("Made " + id + " (" + k.name() + ", size " + fmt(size) + ", gravity "
                + fmt(gravity) + "), " + fmt(d) + " from " + parent.id() + (planet ? "" : "; Genesis has no body for it yet: see the log")
                + (crossing == null ? "" : "; its orbit crosses " + crossing + "'s")
                + ". Travel there with /mw tp " + id + " or fly to it from space."), true);
        return world == null ? 0 : 1;
    }

    /** One spacing beyond what already orbits {@code parent}; a first orbit sized to it (Earth's 15,000 round the sun, the moon's 750 round Earth). */
    private static double nextOrbit(Level level, Celestials.Body parent) {
        boolean star = parent.kind() == Celestials.Kind.STAR || parent.kind() == Celestials.Kind.BLACK_HOLE;
        double first = star ? EARTH_ORBIT * parent.size() / SUN_SIZE : MOON_ORBIT * parent.size() / EARTH_SIZE;
        double step = star ? CamafyConfig.genesisRuntimePlanetSpacing() : 3 * parent.size();
        double outermost = 0;
        for (Celestials.Body b : Celestials.bodies(level)) {
            if (parent.id().equals(b.parent())) outermost = Math.max(outermost, b.position().distanceTo(parent.position()));
        }
        return outermost <= 0 ? first : Math.max(first, outermost + step);
    }

    /** Another body round the same parent whose orbit band overlaps this one's (they may pass through each other), or null. */
    private static @Nullable String crossingOrbit(Level level, Celestials.Body parent, double distance, double size) {
        for (Celestials.Body b : Celestials.bodies(level)) {
            if (!parent.id().equals(b.parent())) continue;
            double r = b.position().distanceTo(parent.position());
            if (Math.abs(r - distance) < (b.size() + size) / 2) return b.id().toString();
        }
        return null;
    }

    private static JsonObject body(Kind k, ResourceLocation id, Celestials.Body parent, double distance, double size, double gravity) {
        boolean star = parent.kind() == Celestials.Kind.STAR || parent.kind() == Celestials.Kind.BLACK_HOLE;
        // Kepler, with the parent's mass going as its size cubed: an orbit sized to its parent takes Earth's year (or the moon's month)
        double period = star ? EARTH_YEAR * Math.pow(distance / EARTH_ORBIT, 1.5) * Math.pow(SUN_SIZE / parent.size(), 1.5)
                : MOON_MONTH * Math.pow(distance / MOON_ORBIT, 1.5) * Math.pow(EARTH_SIZE / parent.size(), 1.5);
        JsonObject orbit = new JsonObject();
        orbit.addProperty("type", "genesis:orbiting");
        orbit.addProperty("parentID", parent.id().toString());
        orbit.addProperty("seed", Math.floorMod(id.hashCode(), 100000));
        orbit.addProperty("orbitDistance", distance);
        orbit.addProperty("orbitTime", Math.max(2400, Math.round(period)));
        orbit.addProperty("dayLength", star ? 24000 : 0);

        JsonObject colour = new JsonObject();
        if (k.airColour() == null) {
            colour.addProperty("type", "genesis:overworld");
        } else {
            colour.addProperty("type", "genesis:rgb");
            colour.addProperty("r", k.airColour()[0]);
            colour.addProperty("g", k.airColour()[1]);
            colour.addProperty("b", k.airColour()[2]);
        }
        JsonObject atmosphere = new JsonObject();
        atmosphere.addProperty("density", k.density());
        atmosphere.addProperty("thickness", k.thickness());
        atmosphere.addProperty("precipitation", k.rain());
        atmosphere.addProperty("isBreathable", k.breathable());
        atmosphere.add("color", colour);
        JsonObject properties = new JsonObject();
        properties.add("atmosphere", atmosphere);

        JsonObject body = new JsonObject();
        body.addProperty("type", "genesis:body");
        body.addProperty("size", size);
        body.addProperty("gravity", gravity);
        body.add("transformProvider", orbit);
        body.add("properties", properties);
        return body;
    }

    /** {@code /planet add}: a world that exists put in space, its terrain untouched. */
    private static int add(CommandContext<CommandSourceStack> ctx, @Nullable String kindName, String optionText) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        Level level = level(ctx);
        ServerLevel world = net.minecraft.commands.arguments.DimensionArgument.getDimension(ctx, "world");
        ResourceLocation id = world.dimension().location();
        if (Celestials.isSpace(world)) throw bad(id + " is Genesis' space itself");
        if (Celestials.registry(level).containsKey(id)) throw bad(id + " is in space already");
        Kind k;
        if (kindName != null) {
            k = kind(ctx, kindName);
        } else {
            k = KINDS.get(switch (net.camacraft.camafy.world.Dimensions.kind(world)) {
                case OVERWORLD -> "earthlike";
                case NETHER -> "nether";
                case END -> "end";
                default -> "moon";
            });
        }
        Options o = options(optionText, true);
        Celestials.Body parent = known(ctx, o.around() == null ? new ResourceLocation(GenesisRuntimePlanets.SUN) : o.around());
        double size = Double.isNaN(o.size()) ? k.size() : o.size();
        double gravity = !Double.isNaN(o.gravity()) ? o.gravity() : Math.max(0.01, Math.min(4.0, k.gravity() * size / k.size()));
        double closest = parent.radius() + size / 2 + 16;
        double d = Double.isNaN(o.distance()) ? Math.max(closest, nextOrbit(level, parent)) : o.distance();
        if (d < closest) {
            throw bad("at " + fmt(d) + " " + id + " would be inside or touching " + parent.id() + " (its orbit must be at least " + fmt(closest) + ")");
        }
        String crossing = crossingOrbit(level, parent, d, size);
        JsonObject body = body(k, id, parent, d, size, gravity);
        try {
            if (!GenesisRuntimePlanets.publish(server, id, body)) throw bad("Genesis wouldn't take " + id + "'s body; see the log");
        } catch (IOException e) {
            throw bad("couldn't write " + id + "'s body: " + e);
        }
        int tint = k.tints()[Math.floorMod(id.hashCode(), k.tints().length)];
        Celestials.changeSettings(id, CelestialSettings.of(id).withLook(tint, k.look()));
        ctx.getSource().sendSuccess(() -> Component.literal("Put " + id + " in space (" + k.name() + ", size " + fmt(size) + ", gravity "
                + fmt(gravity) + "), " + fmt(d) + " from " + parent.id() + (crossing == null ? "" : "; its orbit crosses " + crossing + "'s")
                + ". Its terrain is as it was; fly to it from space or up out of it."), true);
        return 1;
    }

    /** {@code /planet orbit}: the player into Genesis' space beside a body. */
    private static int orbit(CommandContext<CommandSourceStack> ctx, double altitude) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        level(ctx);
        net.minecraft.server.level.ServerPlayer player = ctx.getSource().getPlayerOrException();
        ServerLevel space = server.getLevel(ResourceKey.create(Registries.DIMENSION, Celestials.SPACE));
        if (space == null) throw bad("Genesis' space (" + Celestials.SPACE + ") isn't loaded");
        Celestials.Body b = Celestials.body(space, id(ctx, "body"));
        if (b == null) throw bad("no Genesis body " + id(ctx, "body"));
        double above;
        if (!Double.isNaN(altitude)) {
            above = b.radius() + altitude;
        } else if (b.kind() == Celestials.Kind.STAR) {
            // outside its heat (Camafy's star heat) with room to spare
            above = b.radius() * Math.max(1.0, b.settings().heatRangeFor(b.kind())) + 64;
        } else {
            above = b.size() + 20;
        }
        net.minecraft.world.phys.Vec3 at = b.position().add(0, above, 0);
        Celestials.noteEntityDeparture(player, b.id(), space.getGameTime());
        for (var p : player.getRootVehicle().getIndirectPassengers()) Celestials.noteEntityDeparture(p, b.id(), space.getGameTime());
        Celestials.noteEntityDeparture(player.getRootVehicle(), b.id(), space.getGameTime());
        net.camacraft.camafy.world.DimensionRedirects.send(player.getRootVehicle(), space, at);
        ctx.getSource().sendSuccess(() -> Component.literal("In orbit of " + b.id() + ", " + fmt(above - b.radius()) + " blocks above its surface"
                + (b.kind() == Celestials.Kind.STAR ? " (outside its heat)" : "") + ". Space has no air: a whole space suit or creative."), true);
        return 1;
    }

    /** {@code /planet remove}: a body Camafy made out of space, its world kept. */
    private static int remove(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        Level level = level(ctx);
        Celestials.Body b = known(ctx, id(ctx, "body"));
        ResourceLocation id = b.id();
        if (GenesisRuntimePlanets.bodyJson(server, id) == null) {
            throw bad(id + " comes from Genesis or another datapack, not Camafy: it can't be taken out here");
        }
        List<String> children = new ArrayList<>();
        for (Celestials.Body c : Celestials.bodies(level)) if (id.equals(c.parent())) children.add(c.id().toString());
        if (!children.isEmpty()) throw bad(id + " still has " + String.join(", ", children) + " round it: take those out first");
        boolean gone;
        try {
            gone = GenesisRuntimePlanets.unpublish(server, id);
        } catch (IOException e) {
            throw bad("couldn't delete " + id + "'s body file: " + e);
        }
        Celestials.changeSettings(id, CelestialSettings.Entry.DEFAULT);
        boolean world = server.getLevel(ResourceKey.create(Registries.DIMENSION, id)) != null;
        ctx.getSource().sendSuccess(() -> Component.literal("Took " + id + " out of space" + (gone ? "" : " (the sky lets it go at the next start)")
                + (world ? "; its world is kept (/planet add puts it back)" : "") + "."), true);
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        Level level = level(ctx);
        Celestials.Body b = known(ctx, id(ctx, "body"));
        ResourceLocation id = b.id();
        if (GenesisRuntimePlanets.bodyJson(server, id) == null) {
            throw bad(id + " comes from Genesis or another datapack, not Camafy: it can't be deleted here");
        }
        List<String> children = new ArrayList<>();
        for (Celestials.Body c : Celestials.bodies(level)) if (id.equals(c.parent())) children.add(c.id().toString());
        if (!children.isEmpty()) throw bad(id + " still has " + String.join(", ", children) + " round it: delete those first");
        ServerLevel world = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
        String worldNote = "";
        if (world != null) {
            ServerLevel overworld = server.overworld();
            net.minecraft.core.BlockPos spawn = overworld.getSharedSpawnPos();
            int y = overworld.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spawn.getX(), spawn.getZ());
            for (var p : new ArrayList<>(world.players())) p.teleportTo(overworld, spawn.getX() + 0.5, y, spawn.getZ() + 0.5, p.getYRot(), p.getXRot());
            net.camacraft.camafy.world.WorldRemovals.schedule(server, id);
            worldNote = "; its world is taken out of this save at the next start";
            if (net.camacraft.camafy.compat.fantasy.FantasyWorlds.isRuntimeWorld(world) && Multiworld.present()) {
                try {
                    Object creator = Class.forName("me.isaiah.multiworld.MultiworldMod").getMethod("get_world_creator").invoke(null);
                    creator.getClass().getMethod("delete_world", String.class).invoke(creator, id.toString());
                    net.camacraft.camafy.world.WorldRemovals.forgetListEntry(server, id);
                    worldNote = "; its world is deleted";
                } catch (ReflectiveOperationException | RuntimeException e) {
                    Camafy.LOGGER.warn("[Camafy] Multiworld couldn't delete {} now; it goes at the next start", id, e);
                }
            }
        }
        boolean gone;
        try {
            gone = GenesisRuntimePlanets.unpublish(server, id);
        } catch (IOException e) {
            throw bad("couldn't delete " + id + "'s file: " + e);
        }
        Celestials.changeSettings(id, CelestialSettings.Entry.DEFAULT);
        String note = worldNote;
        ctx.getSource().sendSuccess(() -> Component.literal("Deleted " + id + (gone ? ": gone from the sky" : ": gone from the sky at the next start")
                + note + "."), true);
        return 1;
    }

    private static int star(CommandContext<CommandSourceStack> ctx, double size) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        level(ctx);
        ResourceLocation asked = id(ctx, "id");
        ResourceLocation id = "minecraft".equals(asked.getNamespace()) ? new ResourceLocation("multiworld", asked.getPath()) : asked;
        Vec3 at = new Vec3(DoubleArgumentType.getDouble(ctx, "x"), DoubleArgumentType.getDouble(ctx, "y"), DoubleArgumentType.getDouble(ctx, "z"));
        JsonObject t = new JsonObject();
        t.addProperty("type", "genesis:static");
        t.addProperty("x", at.x);
        t.addProperty("y", at.y);
        t.addProperty("z", at.z);
        JsonObject props = new JsonObject();
        // Genesis' sun's colours (its rim and its face)
        props.addProperty("r0", 255);
        props.addProperty("g0", 0);
        props.addProperty("b0", 0);
        props.addProperty("r1", 255);
        props.addProperty("g1", 204);
        props.addProperty("b1", 38);
        JsonObject body = new JsonObject();
        body.addProperty("type", "genesis:star");
        body.addProperty("size", size);
        body.addProperty("gravity", 2.0 * size / SUN_SIZE);
        body.add("transformProvider", t);
        body.add("properties", props);
        try {
            if (!GenesisRuntimePlanets.publish(server, id, body)) {
                throw new SimpleCommandExceptionType(Component.literal(id + " is already a body, or Genesis wouldn't read it")).create();
            }
        } catch (IOException e) {
            throw new SimpleCommandExceptionType(Component.literal("couldn't write " + id + ": " + e)).create();
        }
        ctx.getSource().sendSuccess(() -> Component.literal("Made star " + id + " (size " + fmt(size) + ") at " + fmt(at.x) + ", " + fmt(at.y)
                + ", " + fmt(at.z) + ". Make planets round it with /planet create <id> <kind> around " + id + "."), true);
        return 1;
    }

    // ---- settings ---------------------------------------------------------------------------------------------------

    private interface Change {
        CelestialSettings.Entry apply(CelestialSettings.Entry e) throws CommandSyntaxException;
    }

    private static int settings(CommandContext<CommandSourceStack> ctx, Change change, String what) throws CommandSyntaxException {
        Celestials.Body b = known(ctx, id(ctx, "body"));
        Celestials.changeSettings(b.id(), change.apply(CelestialSettings.of(b.id())));
        ctx.getSource().sendSuccess(() -> Component.literal(b.id() + ": " + what), true);
        return 1;
    }

    private static int tint(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String arg = StringArgumentType.getString(ctx, "colour").toLowerCase(Locale.ROOT);
        ResourceLocation id = id(ctx, "body");
        int rgb;
        if (arg.equals("none")) {
            rgb = -1;
        } else if (arg.equals("auto")) {
            // a hue from the id, light enough to keep the picture readable
            float hue = Math.floorMod(id.hashCode(), 360) / 360F;
            rgb = net.minecraft.util.Mth.hsvToRgb(hue, 0.45F, 0.9F) & 0xFFFFFF;
        } else {
            try {
                rgb = Integer.parseInt(arg.startsWith("#") ? arg.substring(1) : arg, 16) & 0xFFFFFF;
            } catch (NumberFormatException e) {
                throw new SimpleCommandExceptionType(Component.literal("a tint is #rrggbb, auto or none")).create();
            }
        }
        final int tint = rgb;
        return settings(ctx, e -> e.withLook(tint, e.look()), tint < 0 ? "untinted" : String.format(Locale.ROOT, "tint #%06x", tint));
    }

    private static int look(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        String arg = StringArgumentType.getString(ctx, "picture").toLowerCase(Locale.ROOT);
        if (!arg.equals("earth") && !arg.equals("moon") && !arg.equals("own")) {
            throw new SimpleCommandExceptionType(Component.literal("a look is earth, moon or own")).create();
        }
        String look = arg.equals("own") ? null : arg;
        return settings(ctx, e -> e.withLook(e.tint(), look), "drawn with " + (look == null ? "its own picture (or Camafy's choice)" : look + "'s picture"));
    }

    private static int rewrite(CommandContext<CommandSourceStack> ctx, String what, double value) throws CommandSyntaxException {
        MinecraftServer server = ctx.getSource().getServer();
        Celestials.Body b = known(ctx, id(ctx, "body"));
        JsonObject body = GenesisRuntimePlanets.bodyJson(server, b.id());
        if (body == null) {
            throw new SimpleCommandExceptionType(Component.literal(b.id() + " comes from Genesis or another datapack: copy its file into the"
                    + " world's datapacks/" + GenesisRuntimePlanets.PACK + " to change it")).create();
        }
        if (what.equals("size")) {
            body.addProperty("size", value);
        } else {
            JsonObject t = body.getAsJsonObject("transformProvider");
            if (t == null || !t.has("orbitDistance")) throw new SimpleCommandExceptionType(Component.literal(b.id() + " has no orbit")).create();
            double old = t.get("orbitDistance").getAsDouble();
            t.addProperty("orbitDistance", value);
            if (t.has("orbitTime")) t.addProperty("orbitTime", Math.max(2400, Math.round(t.get("orbitTime").getAsDouble() * Math.pow(value / old, 1.5))));
        }
        try {
            GenesisRuntimePlanets.rewrite(server, b.id(), body);
        } catch (IOException e) {
            throw new SimpleCommandExceptionType(Component.literal("couldn't write " + b.id() + ": " + e)).create();
        }
        ctx.getSource().sendSuccess(() -> Component.literal(b.id() + ": " + what + " " + fmt(value) + " from the next start"), true);
        return 1;
    }

    // ---- Multiworld, by reflection ------------------------------------------------------------------------------------

    /** Multiworld's own calls, as its {@code /mw create} makes them (its world list then opens the world at every start). */
    static final class Multiworld {
        private Multiworld() {
        }

        static boolean present() {
            return ModPresence.isLoaded("multiworld");
        }

        /**
         * The generators of the planet kinds whose worlds exist here (Genesis' moon and malachite, Ad Astra's planets), as
         * Multiworld environments named by their dimension type: {@code /mw create <id> genesis:moon} works too, and a world
         * made so opens again at the next start with the same terrain.
         */
        static void registerGenerators(MinecraftServer server) {
            if (!present()) return;
            try {
                Registry<LevelStem> stems = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM);
                Class<?> create = Class.forName("me.isaiah.multiworld.command.CreateCommand");
                var register = create.getMethod("registerCustomGenerator", ResourceLocation.class, ChunkGenerator.class);
                for (Kind k : KINDS.values()) {
                    if (k.stem() == null) continue;
                    LevelStem stem = stems.get(k.stem());
                    if (stem == null) continue;
                    ResourceLocation type = stem.type().unwrapKey().map(ResourceKey::location).orElse(null);
                    if (type == null || !type.toString().equals(k.env())) continue;
                    register.invoke(null, type, stem.generator());
                }
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                Camafy.LOGGER.warn("[Camafy] couldn't give Multiworld the planet kinds' generators: {}", e.toString());
            }
        }

        static ServerLevel create(MinecraftServer server, ResourceLocation id, Kind k, long seed) throws ReflectiveOperationException {
            Class<?> create = Class.forName("me.isaiah.multiworld.command.CreateCommand");
            Class<?> mod = Class.forName("me.isaiah.multiworld.MultiworldMod");
            ChunkGenerator gen;
            ResourceLocation type;
            switch (k.env()) {
                case "NORMAL" -> {
                    gen = server.overworld().getChunkSource().getGenerator();
                    type = new ResourceLocation("overworld");
                }
                case "NETHER" -> {
                    gen = level(server, Level.NETHER).getChunkSource().getGenerator();
                    type = new ResourceLocation("the_nether");
                }
                case "END" -> {
                    gen = level(server, Level.END).getChunkSource().getGenerator();
                    type = new ResourceLocation("the_end");
                }
                default -> {
                    LevelStem stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(k.stem());
                    if (stem == null) throw new IllegalStateException("no " + k.stem() + " here");
                    gen = stem.generator();
                    type = new ResourceLocation(k.env());
                    // Multiworld reads the generator back by this name at the next start
                    create.getMethod("registerCustomGenerator", ResourceLocation.class, ChunkGenerator.class).invoke(null, type, gen);
                }
            }
            ServerLevel world = (ServerLevel) mod.getMethod("create_world", String.class, ResourceLocation.class, ChunkGenerator.class,
                    Difficulty.class, long.class).invoke(null, id.toString(), type, gen, Difficulty.NORMAL, seed);
            create.getMethod("make_config", ServerLevel.class, String.class, long.class, String.class).invoke(null, world, k.env(), seed, "");
            return world;
        }

        private static ServerLevel level(MinecraftServer server, ResourceKey<Level> key) {
            ServerLevel level = server.getLevel(key);
            if (level == null) throw new IllegalStateException("no " + key.location());
            return level;
        }
    }
}
