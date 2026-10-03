package net.camacraft.camafy.compat.vs.impl;

import net.camacraft.camafy.CamafyConfig;
import net.camacraft.camafy.compat.vs.ShipRef;
import net.camacraft.camafy.compat.vs.Ships;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.primitives.AABBi;
import org.valkyrienskies.core.api.physics.blockstates.LiquidState;
import org.valkyrienskies.core.api.ships.LoadedServerShip;
import org.valkyrienskies.mod.api.ValkyrienSkies;
import org.valkyrienskies.mod.api.events.RegisterBlockStateEvent;
import org.valkyrienskies.mod.common.BlockStateInfo;

import java.util.HashSet;
import java.util.Set;

/**
 * Light blocks are nothing to Valkyrien Skies 2.4.11's physics ({@code valkyrienSkies.weightlessLightBlocks}):
 * {@code minecraft:light} (the invisible debug light, and every light Lively Lighting places, on ships too) and
 * {@code minecraft:structure_void}.
 *
 * <p><b>Volume.</b> VS builds a block's physics state from its shape, and a light block's (none) came out as a solid
 * block with no collision that still displaces water: nine light blocks under a raft's deck lifted it 0.36 blocks
 * out of the water (the owner's report; harness {@code ship_light}). Through VS's own {@code registerBlockStateEvent}
 * (its public API, as for moving pistons) every dry state of these blocks is an empty liquid instead: no density, no
 * drag, so it neither collides nor buoys, in a ship or in the world. A waterlogged one keeps VS's handling of a
 * waterlogged block (its water). VS builds its block table once per game, so this takes effect at the next start.</p>
 *
 * <p><b>Mass.</b> VS gives any block that isn't air and has no data-pack mass its {@code defaultBlockMass}, a ton
 * (this pack's data gives a light block 0.1 kg): the mass is set to nothing where VS works it out
 * ({@code BlockStateInfoWeightlessMixin}); a waterlogged one weighs what its water does.</p>
 *
 * <p>VS keeps a ship's mass as a running sum, adding a block's mass when it appears and taking the mass VS gives
 * it <em>now</em> away when it goes. A ship saved with lights in it carries their old ton each, which taking the
 * light away would no longer remove, so a loaded ship that holds any of these blocks has its mass worked out again
 * once ({@code BlockStateInfo.remassShip}, what {@code /vs remass} does), the first time Camafy sees it loaded.</p>
 *
 * <p>Only with VS 2.4.11, the build the mixin is written for: with another the mixin isn't applied and nothing
 * here runs.</p>
 */
public final class WeightlessBlocks {
    private static final Set<Block> BLOCKS = Set.of(Blocks.LIGHT, Blocks.STRUCTURE_VOID);
    /** Ships looked at this server run (server thread only). */
    private static final Set<Long> CHECKED = new HashSet<>();
    /** How often loaded ships are looked at for ones not yet checked (ticks). */
    private static final int EVERY = 20;
    private static boolean registered;
    private static Boolean vs2411;

    private WeightlessBlocks() {}

    /** Whether VS's mass for {@code state} is replaced: the switch is on and it's one of the blocks. */
    public static boolean applies(BlockState state) {
        return BLOCKS.contains(state.getBlock()) && CamafyConfig.weightlessLightBlocks();
    }

    /** The block of the liquid a waterlogged weightless state holds (what it weighs), or null when it holds none. */
    @Nullable
    public static BlockState liquidOf(BlockState state) {
        FluidState fluid = state.getFluidState();
        return fluid.isEmpty() ? null : fluid.createLegacyBlock();
    }

    /** Common setup, VS present: the physics states (before the first world loads) and the once-per-ship remass. */
    static synchronized void register() {
        if (registered) return;
        registered = true;
        if (!isVs2411()) return;
        ValkyrienSkies.api().getRegisterBlockStateEvent().on(WeightlessBlocks::onRegister);
        MinecraftForge.EVENT_BUS.addListener(WeightlessBlocks::onServerTick);
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> CHECKED.clear());
    }

    private static void onRegister(RegisterBlockStateEvent event) {
        if (!CamafyConfig.weightlessLightBlocks()) return;
        // the whole cell, holding nothing: no collision, no buoyancy, no drag
        LiquidState nothing = event.newLiquidStateBuilder()
                .boxShape(new AABBi(0, 0, 0, 15, 15, 15))
                .density(0.0)
                .dragCoefficient(0.0)
                .velocity(new Vector3d())
                .build();
        int states = 0;
        for (Block block : BLOCKS) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                if (!state.getFluidState().isEmpty()) continue;
                event.register(state, nothing);
                states++;
            }
        }
        net.camacraft.camafy.Camafy.LOGGER.info("[Camafy] Valkyrien Skies: light blocks and structure voids ({} block states) have no"
                + " physics volume or mass (valkyrienSkies.weightlessLightBlocks)", states);
    }

    private static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !CamafyConfig.weightlessLightBlocks()) return;
        if (event.getServer().getTickCount() % EVERY != 0) return;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Ships.forEachLoaded(level, ref -> {
                if (!CHECKED.add(ref.id())) return;
                if (holdsAny(level, ref)) remass(level, ref);
            });
        }
    }

    /** How far beyond VS's box of the ship to look: VS leaves a layer of nothing but these blocks out of it. */
    private static final int MARGIN = 2;

    /** Whether the ship's shipyard holds any of these blocks (palette-checked a section at a time). */
    private static boolean holdsAny(ServerLevel level, ShipRef ref) {
        BoundingBox b = ref.shipyardBlocks();
        if (b == null) return false;
        int minX = b.minX() - MARGIN, minY = b.minY() - MARGIN, minZ = b.minZ() - MARGIN;
        int maxX = b.maxX() + MARGIN, maxY = b.maxY() + MARGIN, maxZ = b.maxZ() + MARGIN;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int index = 0; index < sections.length; index++) {
                    LevelChunkSection section = sections[index];
                    if (section == null || section.hasOnlyAir() || !section.maybeHas(WeightlessBlocks::isOne)) continue;
                    int baseY = SectionPos.sectionToBlockCoord(level.getSectionYFromSectionIndex(index));
                    if (baseY + 15 < minY || baseY > maxY) continue;
                    int bx = SectionPos.sectionToBlockCoord(cx), bz = SectionPos.sectionToBlockCoord(cz);
                    for (int y = Math.max(minY, baseY); y <= Math.min(maxY, baseY + 15); y++) {
                        for (int z = Math.max(minZ, bz); z <= Math.min(maxZ, bz + 15); z++) {
                            for (int x = Math.max(minX, bx); x <= Math.min(maxX, bx + 15); x++) {
                                if (isOne(section.getBlockState(x - bx, y - baseY, z - bz))) return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }

    private static boolean isOne(BlockState state) {
        return BLOCKS.contains(state.getBlock());
    }

    private static void remass(ServerLevel level, ShipRef ref) {
        LoadedServerShip ship = VsTyped.loadedServer(level, ref.id());
        if (ship == null) return;
        double before = ship.getInertiaData().getMass();
        if (BlockStateInfo.INSTANCE.remassShip(level, ship)) {
            net.camacraft.camafy.Camafy.LOGGER.info("[Camafy] ship {} held light blocks: its mass worked out again, {} kg -> {} kg"
                    + " (valkyrienSkies.weightlessLightBlocks)", ref.id(), Math.round(before), Math.round(ship.getInertiaData().getMass()));
        }
    }

    private static boolean isVs2411() {
        if (vs2411 == null) {
            vs2411 = ModList.get().getModContainerById("valkyrienskies")
                    .map(c -> c.getModInfo().getVersion().toString().startsWith("2.4.11"))
                    .orElse(false);
        }
        return vs2411;
    }
}
