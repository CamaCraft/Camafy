package net.camacraft.camafy.portal.ticket;

import net.camacraft.camafy.Camafy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;

/**
 * The other mods' portals, for {@link DimensionTickets}: the Aether's, the Undergarden's and the Twilight Forest's own
 * code that finds a frame and fills it, reached one member at a time through method handles (these run on dedicated
 * servers, and a list-building lookup would load every member's types). Each bridge is resolved on first use and stays
 * off, with one warning, when the mod is absent or a member is not there (another version): its portal kind is then
 * left as the mod has it.
 */
final class TicketMods {
    private TicketMods() {}

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();

    private static void warn(String mod, Throwable t) {
        Camafy.LOGGER.warn("[Camafy] dimension tickets: {}'s portal code is not as expected, its portal is left alone: {}", mod, t.toString());
    }

    // ---- the Aether: water in a glowstone frame -----------------------------------------------------------------------

    static final class Aether {
        private static volatile int state; // 0 unresolved, 1 ready, 2 off
        private static MethodHandle findEmpty, create, returnDimension, destinationDimension, serverConfig, disabled;

        static boolean ready() {
            int s = state;
            if (s == 0) s = resolve();
            return s == 1;
        }

        private static synchronized int resolve() {
            if (state != 0) return state;
            if (!ModList.get().isLoaded("aether")) return state = 2;
            try {
                Class<?> shape = Class.forName("com.aetherteam.aether.block.portal.AetherPortalShape");
                findEmpty = LOOKUP.findStatic(shape, "findEmptyAetherPortalShape",
                        MethodType.methodType(Optional.class, LevelAccessor.class, BlockPos.class, Direction.Axis.class));
                create = LOOKUP.findVirtual(shape, "createPortalBlocks", MethodType.methodType(void.class));
                Class<?> levelUtil = Class.forName("com.aetherteam.aether.world.LevelUtil");
                returnDimension = LOOKUP.findStatic(levelUtil, "returnDimension", MethodType.methodType(ResourceKey.class));
                destinationDimension = LOOKUP.findStatic(levelUtil, "destinationDimension", MethodType.methodType(ResourceKey.class));
                Class<?> config = Class.forName("com.aetherteam.aether.AetherConfig");
                Class<?> server = Class.forName("com.aetherteam.aether.AetherConfig$Server");
                serverConfig = LOOKUP.findStaticGetter(config, "SERVER", server);
                disabled = LOOKUP.findGetter(server, "disable_aether_portal", ForgeConfigSpec.ConfigValue.class);
                return state = 1;
            } catch (Throwable t) {
                warn("the Aether", t);
                return state = 2;
            }
        }

        /** Whether the Aether makes portals in this world at all: its return or destination dimension, water portals on. */
        static boolean portalWorld(Level level) {
            try {
                Object value = ((ForgeConfigSpec.ConfigValue<?>) disabled.invoke(serverConfig.invoke())).get();
                if (Boolean.TRUE.equals(value)) return false;
                ResourceKey<?> here = level.dimension();
                return here == returnDimension.invoke() || here == destinationDimension.invoke();
            } catch (Throwable t) {
                return false;
            }
        }

        /** The empty frame round {@code pos} (air, water), or null. */
        static Object emptyFrame(LevelAccessor level, BlockPos pos) {
            try {
                Optional<?> found = (Optional<?>) findEmpty.invoke(level, pos, Direction.Axis.X);
                return found.orElse(null);
            } catch (Throwable t) {
                return null;
            }
        }

        static boolean fill(Object frame) {
            try {
                create.invoke(frame);
                return true;
            } catch (Throwable t) {
                warn("the Aether", t);
                return false;
            }
        }
    }

    // ---- the Undergarden: a frame its Catalyst lights -----------------------------------------------------------------

    static final class Undergarden {
        static final String SHAPE = "quek.undergarden.block.UndergardenPortalBlock$UGPortalShape";
        private static final ResourceLocation PORTAL = new ResourceLocation("undergarden", "undergarden_portal");
        private static final ResourceLocation DIMENSION = new ResourceLocation("undergarden", "undergarden");
        private static volatile int state;
        private static MethodHandle trySpawn;
        private static Block portal;

        static boolean ready() {
            int s = state;
            if (s == 0) s = resolve();
            return s == 1;
        }

        private static synchronized int resolve() {
            if (state != 0) return state;
            if (!ModList.get().isLoaded("undergarden")) return state = 2;
            try {
                Class<?> block = Class.forName("quek.undergarden.block.UndergardenPortalBlock");
                trySpawn = LOOKUP.findVirtual(block, "trySpawnPortal", MethodType.methodType(boolean.class, LevelAccessor.class, BlockPos.class));
                portal = ForgeRegistries.BLOCKS.getValue(PORTAL);
                if (portal == null || !block.isInstance(portal)) throw new IllegalStateException(PORTAL + " is not the Undergarden's portal block");
                return state = 1;
            } catch (Throwable t) {
                warn("the Undergarden", t);
                return state = 2;
            }
        }

        /** Where the Undergarden's own item lights frames: the overworld and the Undergarden. */
        static boolean portalWorld(Level level) {
            return level.dimension() == Level.OVERWORLD || level.dimension().location().equals(DIMENSION);
        }

        /** The mod's own lighting of the frame round {@code pos}; it posts the portal event itself. */
        static boolean light(ServerLevel level, BlockPos pos) {
            try {
                return (boolean) trySpawn.invoke(portal, (LevelAccessor) level, pos);
            } catch (Throwable t) {
                warn("the Undergarden", t);
                return false;
            }
        }
    }

    // ---- the Twilight Forest: a pool ringed with plants ---------------------------------------------------------------

    static final class Twilight {
        private static final ResourceLocation PORTAL = new ResourceLocation("twilightforest", "twilight_portal");
        private static volatile int state;
        private static MethodHandle tryCreate, canForm, isDestination, commonConfig, origin, otherDimensions, adminOnly, disabled;
        private static Block portal;

        static boolean ready() {
            int s = state;
            if (s == 0) s = resolve();
            return s == 1;
        }

        private static synchronized int resolve() {
            if (state != 0) return state;
            if (!ModList.get().isLoaded("twilightforest")) return state = 2;
            try {
                Class<?> block = Class.forName("twilightforest.block.TFPortalBlock");
                tryCreate = LOOKUP.findVirtual(block, "tryToCreatePortal",
                        MethodType.methodType(boolean.class, Level.class, BlockPos.class, ItemEntity.class, Player.class));
                canForm = LOOKUP.findVirtual(block, "canFormPortal", MethodType.methodType(boolean.class, BlockState.class));
                isDestination = LOOKUP.findStatic(Class.forName("twilightforest.world.registration.TFGenerationSettings"),
                        "isTwilightPortalDestination", MethodType.methodType(boolean.class, Level.class));
                Class<?> config = Class.forName("twilightforest.TFConfig");
                Class<?> common = Class.forName("twilightforest.TFConfig$Common");
                commonConfig = LOOKUP.findStaticGetter(config, "COMMON_CONFIG", common);
                origin = LOOKUP.findGetter(common, "originDimension", ForgeConfigSpec.ConfigValue.class);
                otherDimensions = LOOKUP.findGetter(common, "allowPortalsInOtherDimensions", ForgeConfigSpec.BooleanValue.class);
                adminOnly = LOOKUP.findGetter(common, "adminOnlyPortals", ForgeConfigSpec.BooleanValue.class);
                disabled = LOOKUP.findGetter(common, "disablePortalCreation", ForgeConfigSpec.BooleanValue.class);
                portal = ForgeRegistries.BLOCKS.getValue(PORTAL);
                if (portal == null || !block.isInstance(portal)) throw new IllegalStateException(PORTAL + " is not the Twilight Forest's portal block");
                return state = 1;
            } catch (Throwable t) {
                warn("the Twilight Forest", t);
                return state = 2;
            }
        }

        private static boolean flag(MethodHandle getter, Object common) throws Throwable {
            return ((ForgeConfigSpec.BooleanValue) getter.invoke(common)).get();
        }

        /** Whether the Twilight Forest lets this player make a portal in this world: its own rules for a thrown item. */
        static boolean portalWorld(Level level, Player player) {
            try {
                Object common = commonConfig.invoke();
                if (flag(disabled, common)) return false;
                if (flag(adminOnly, common) && (level.getServer() == null || level.getServer().getProfilePermissions(player.getGameProfile()) == 0)) return false;
                if (flag(otherDimensions, common) || (boolean) isDestination.invoke(level)) return true;
                Object id = ((ForgeConfigSpec.ConfigValue<?>) origin.invoke(common)).get();
                return level.dimension().location().toString().equals(String.valueOf(id));
            } catch (Throwable t) {
                return false;
            }
        }

        static boolean pool(BlockState state) {
            try {
                return (boolean) canForm.invoke(portal, state);
            } catch (Throwable t) {
                return false;
            }
        }

        /**
         * The mod's own opening of the pool at {@code pos}, as for an item thrown in: it checks the pool, takes one of
         * the item entity's stack, strikes its lightning and fills the pool.
         */
        static boolean open(ServerLevel level, BlockPos pos, ItemEntity thrown, Player player) {
            try {
                return (boolean) tryCreate.invoke(portal, (Level) level, pos, thrown, player);
            } catch (Throwable t) {
                warn("the Twilight Forest", t);
                return false;
            }
        }
    }
}
