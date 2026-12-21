package net.camacraft.camafy.combat;

import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.data.SavedDataUtil;
import net.camacraft.camafy.npc.NpcLooks;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Containers;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.world.InteractionResult;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The body a player leaves when they log out in combat (the owner's choice, 2026-10-24): a figure of them where they stood
 * (their skin and name, their armor and held items, "(logged out)" over it), for the rest of their tag. It takes hits as the
 * player would (their health and armor when they left; hitting it puts the attacker in combat and keeps the body there).
 * Killed, that is the player's death: everyone hears the death message, it drops what they carried and their experience,
 * and the player comes back already dead, on the death screen, and respawns as after any death; when the tag runs out
 * first it goes away and the player comes back with everything.
 *
 * <p>On the server it is what the {@link BodyCarrier} makes: Camafy NPCs' player NPC when that mod is installed (the
 * owner's choice, 2026-10-25), else Camafy's own armor stand ({@link StandBodies}); either is shown to every client as a
 * player ({@link NpcLooks}: a client without Camafy sees it too). What it wears are display copies, marked so that they
 * can never drop as items; nobody can click anything off it.
 * The bodies are saved with the overworld ({@code camafy_combat_bodies}): a body's end and a killed body's news last
 * through a restart.</p>
 * @since 0.1.51
 */
public final class CombatBodies {
    /** The entity tag every body carries (for selectors: {@code @e[tag=camafy_combat_body]}). */
    public static final String TAG = "camafy_combat_body";
    public static final ResourceKey<DamageType> COMBAT_LOGOUT = ResourceKey.create(Registries.DAMAGE_TYPE, Camafy.id("combat_logout"));
    static final String OWNER = "camafy:combatBodyOwner";
    private static BodyCarrier carrier = StandBodies.INSTANCE;
    private static final String COPY = "CamafyCombatBodyCopy";

    static final class Body {
        UUID owner;
        String name = "";
        String skinValue = "";
        String skinSignature = "";
        /** Its entity (a stand or a player NPC: {@link BodyCarrier}). */
        UUID stand;
        ResourceKey<Level> dimension = Level.OVERWORLD;
        double x, y, z;
        long expires;
        ListTag inventory = new ListTag();
        /** Copies of what the player carried in other mods' slots ({@code inventory.ExtraSlots}, 0.1.89), dropped with the inventory. */
        ListTag extra = new ListTag();
        /** Whether those slots were copied at the logout: only then are they emptied for a player returning dead. */
        boolean extraTaken;
        float health;
        float armor;
        float toughness;
        boolean killed;
        String killer = "";
        /** The death message the body's death made (JSON): the returning player's death screen shows it. */
        String deathMessage = "";
        int xpLevel;
        long lastHurt = Long.MIN_VALUE / 2;
        float lastAmount;

        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("owner", owner);
            t.putString("name", name);
            t.putString("skinValue", skinValue);
            t.putString("skinSignature", skinSignature);
            t.putUUID("stand", stand);
            t.putString("dimension", dimension.location().toString());
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            t.putLong("expires", expires);
            t.put("inventory", inventory);
            t.put("extra", extra);
            t.putBoolean("extraTaken", extraTaken);
            t.putFloat("health", health);
            t.putFloat("armor", armor);
            t.putFloat("toughness", toughness);
            t.putBoolean("killed", killed);
            t.putString("killer", killer);
            t.putString("deathMessage", deathMessage);
            t.putInt("xpLevel", xpLevel);
            return t;
        }

        static Body load(CompoundTag t) {
            Body b = new Body();
            b.owner = t.getUUID("owner");
            b.name = t.getString("name");
            b.skinValue = t.getString("skinValue");
            b.skinSignature = t.getString("skinSignature");
            b.stand = t.getUUID("stand");
            ResourceLocation dim = ResourceLocation.tryParse(t.getString("dimension"));
            if (dim != null) b.dimension = ResourceKey.create(Registries.DIMENSION, dim);
            b.x = t.getDouble("x");
            b.y = t.getDouble("y");
            b.z = t.getDouble("z");
            b.expires = t.getLong("expires");
            b.inventory = t.getList("inventory", Tag.TAG_COMPOUND);
            b.extra = t.getList("extra", Tag.TAG_COMPOUND);
            b.extraTaken = t.getBoolean("extraTaken");
            b.health = t.getFloat("health");
            b.armor = t.getFloat("armor");
            b.toughness = t.getFloat("toughness");
            b.killed = t.getBoolean("killed");
            b.killer = t.getString("killer");
            b.deathMessage = t.getString("deathMessage");
            b.xpLevel = t.getInt("xpLevel");
            return b;
        }

        /** What clients are shown: the player's skin under a made-up profile (their own id is theirs when they return). */
        NpcLooks.Look look() {
            return new NpcLooks.Fixed(UUID.nameUUIDFromBytes(("camafy-body:" + owner).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    name, skinValue, skinSignature);
        }
    }

    static final class Data extends SavedData {
        final Map<UUID, Body> bodies = new LinkedHashMap<>();

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Body b : bodies.values()) list.add(b.save());
            tag.put("bodies", list);
            return tag;
        }

        static Data load(CompoundTag tag) {
            Data d = new Data();
            for (Tag t : tag.getList("bodies", Tag.TAG_COMPOUND)) {
                try {
                    Body b = Body.load((CompoundTag) t);
                    d.bodies.put(b.owner, b);
                } catch (RuntimeException e) {
                    Camafy.LOGGER.warn("Camafy: a saved combat body couldn't be read: {}", e.toString());
                }
            }
            return d;
        }
    }

    private CombatBodies() {}

    /** Players who came back dead, until they respawn (see {@link #staysDead}). */
    private static final java.util.Set<UUID> STAY_DEAD = new java.util.HashSet<>();
    private static final String STAYS_DEAD = "camafy:staysDeadUntilRespawn";

    /**
     * Whether {@code entity} is a player who came back dead and hasn't respawned: nothing may give them health
     * ({@code mixin.combat.LivingEntityStayDeadMixin}; The Aether restored its saved health two ticks after the login).
     */
    public static boolean staysDead(net.minecraft.world.entity.LivingEntity entity) {
        return !STAY_DEAD.isEmpty() && entity instanceof ServerPlayer p && p.getHealth() <= 0 && STAY_DEAD.contains(p.getUUID());
    }

    static void init(IEventBus forge) {
        // the respawn ends it (a new player object; the marker isn't copied to it), and a logout forgets it until the
        // dead player logs in again
        forge.addListener((net.minecraftforge.event.entity.player.PlayerEvent.Clone e) -> STAY_DEAD.remove(e.getOriginal().getUUID()));
        forge.addListener((net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) -> STAY_DEAD.remove(e.getEntity().getUUID()));
        forge.addListener(EventPriority.HIGHEST, false, net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer p && p.getPersistentData().getBoolean(STAYS_DEAD)) {
                if (p.getHealth() <= 0) STAY_DEAD.add(p.getUUID());
                else p.getPersistentData().remove(STAYS_DEAD);
            }
        });
        forge.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> STAY_DEAD.clear());
        // nobody takes or swaps what a body wears: a right click on one does nothing (a hit still lands)
        forge.addListener(EventPriority.HIGHEST, true, PlayerInteractEvent.EntityInteractSpecific.class, e -> {
            if (!isBody(e.getTarget())) return;
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        });
        forge.addListener(EventPriority.HIGHEST, true, PlayerInteractEvent.EntityInteract.class, e -> {
            if (!isBody(e.getTarget())) return;
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        });
        forge.addListener(EventPriority.HIGH, false, EntityJoinLevelEvent.class, e -> {
            if (e.getLevel().isClientSide) return;
            Entity en = e.getEntity();
            if (en instanceof ItemEntity item && item.getItem().hasTag() && item.getItem().getTag().getBoolean(COPY)) {
                e.setCanceled(true); // a body's display copy never becomes an item
            } else if (isBody(en) && en.getServer() != null) {
                Body b = body(en.getServer(), en);
                if (b == null || b.killed) e.setCanceled(true); // a body whose time ran out while its chunk was away
                else if (en instanceof ArmorStand) NpcLooks.show(en, b.look()); // Camafy's own: the player again
            } else if (en.getTags().contains(StandBodies.LABEL_TAG) && en.getServer() != null) {
                Body b = en.getPersistentData().hasUUID(OWNER) ? data(en.getServer()).bodies.get(en.getPersistentData().getUUID(OWNER)) : null;
                if (b == null || b.killed) e.setCanceled(true);
            }
        });
        forge.addListener((EntityLeaveLevelEvent e) -> {
            Entity en = e.getEntity();
            if (!e.getLevel().isClientSide && en instanceof ArmorStand && isBody(en)) NpcLooks.forget(en);
            if (e.getLevel().isClientSide || !isBody(en) || en.getRemovalReason() != Entity.RemovalReason.KILLED) return;
            // /kill and the like remove it without a hit: it was killed all the same
            Body b = en.getServer() == null ? null : body(en.getServer(), en);
            if (b != null && !b.killed) killed((ServerLevel) en.level(), en, b, null, null);
        });
    }

    public static boolean isBody(Entity entity) {
        return entity instanceof LivingEntity && entity.getTags().contains(TAG);
    }

    /** Puts a mod's own bodies in place of Camafy's armor stands (from its common setup; null puts Camafy's back). */
    public static void setCarrier(@Nullable BodyCarrier bodies) {
        carrier = bodies == null ? StandBodies.INSTANCE : bodies;
    }

    /** The bodies waiting now: owner name, dimension and position, and whether it was killed. For {@code /combat bodies}. */
    public static List<String> describe(MinecraftServer server) {
        List<String> out = new ArrayList<>();
        long now = Combat.now(server);
        for (Body b : data(server).bodies.values()) {
            out.add(b.name + " in " + b.dimension.location() + " at " + (int) Math.floor(b.x) + " " + (int) Math.floor(b.y) + " "
                    + (int) Math.floor(b.z) + (b.killed ? ", killed" + (b.killer.isEmpty() ? "" : " by " + b.killer)
                    : ", " + Math.max(0, (b.expires - now + 19) / 20) + " s left, " + Math.round(b.health) + " health"));
        }
        return out;
    }

    private static Data data(MinecraftServer server) {
        return SavedDataUtil.getGlobal(server, "camafy_combat_bodies", Data::load, Data::new);
    }

    @Nullable
    private static Body body(MinecraftServer server, Entity stand) {
        if (!stand.getPersistentData().hasUUID(OWNER)) return null;
        Body b = data(server).bodies.get(stand.getPersistentData().getUUID(OWNER));
        return b != null && stand.getUUID().equals(b.stand) ? b : null;
    }

    /** A player logs out: in combat, they leave a body. */
    static void leave(ServerPlayer p) {
        if (!CombatConfig.enabled() || !CombatConfig.bodyOnLogout() || !Combat.counts(p) || !Combat.tagsAllowed(p)) return;
        long now = Combat.now(p.server);
        long end = Combat.tagEnd(p.getUUID());
        if (end <= now) return;
        ServerLevel level = p.serverLevel();
        Data d = data(p.server);
        Body old = d.bodies.remove(p.getUUID());
        if (old != null) removeStand(p.server, old); // one left over from before
        // a figure with the player's own skin and name, "(logged out)" over it
        com.mojang.authlib.properties.Property skin = p.getGameProfile().getProperties().get("textures").stream().findFirst().orElse(null);
        Body b = new Body();
        b.owner = p.getUUID();
        b.name = p.getGameProfile().getName();
        b.skinValue = skin == null ? "" : skin.getValue();
        b.skinSignature = skin == null || skin.getSignature() == null ? "" : skin.getSignature();
        LivingEntity stand = carrier.spawn(p, b.look(), Component.translatableWithFallback("camafy.combat.bodyLabel", "(logged out)").getString());
        if (stand == null) return;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack worn = p.getItemBySlot(slot);
            stand.setItemSlot(slot, worn.isEmpty() ? ItemStack.EMPTY : displayCopy(worn));
        }
        b.stand = stand.getUUID();
        b.dimension = level.dimension();
        b.x = p.getX();
        b.y = p.getY();
        b.z = p.getZ();
        b.expires = end;
        b.inventory = p.getInventory().save(new ListTag());
        // what sits in other mods' slots (trinkets) is the body's to drop too: copies now, the slots emptied if it dies
        b.extra = new ListTag();
        java.util.List<ItemStack> carried = net.camacraft.camafy.inventory.ExtraSlots.any()
                ? net.camacraft.camafy.inventory.ExtraSlots.copy(p) : null;
        // nothing is emptied on return that was not copied now (no such slots registered, or they could not be read)
        b.extraTaken = carried != null;
        if (carried != null) {
            for (ItemStack stack : carried) b.extra.add(stack.save(new CompoundTag()));
        }
        b.health = p.getHealth() + p.getAbsorptionAmount();
        b.armor = p.getArmorValue();
        b.toughness = (float) p.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        b.xpLevel = p.experienceLevel;
        d.bodies.put(b.owner, b);
        d.setDirty();
        stand.addTag(TAG); // from now on it is this body
        stand.getPersistentData().putUUID(OWNER, p.getUUID());
        Camafy.LOGGER.info("Camafy: {} logged out in combat; their body stays for {} s", b.name, (end - now + 19) / 20);
    }

    /** A player logs in: their body goes, or, if it was killed, so do they. */
    static void rejoin(ServerPlayer p) {
        Data d = data(p.server);
        Body b = d.bodies.remove(p.getUUID());
        if (b == null) return;
        d.setDirty();
        if (!b.killed) {
            removeStand(p.server, b);
            Combat.restore(p.getUUID(), b.expires);
            return;
        }
        returnDead(p, b);
    }

    /**
     * A player whose body was killed comes back dead, within the login itself (the owner, 2026-10-25: "if they join back
     * they should be met with the death screen ... no frame where they're alive"): what they carried is gone (the body
     * dropped it), health 0, and vanilla's own death (Forge's death and drop events run: other mods' slots drop where
     * the body fell) without a second death message, the body's having gone out already. The death screen packet with
     * that message reaches the client before it has drawn the world, so the loading screen turns straight into the death
     * screen; respawning is the ordinary button, to their spawn point.
     */
    private static void returnDead(ServerPlayer p, Body b) {
        ServerLevel level = p.serverLevel();
        if (!level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            p.getInventory().clearContent(); // dropped where the body fell
            // and so was what the other mods' slots held: emptied, or this death would drop it a second time
            if (b.extraTaken) net.camacraft.camafy.inventory.ExtraSlots.clear(p);
            p.experienceLevel = 0; // its orbs too
            p.experienceProgress = 0;
            p.totalExperience = 0;
        }
        Component message = deathMessage(b);
        DamageSource source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(COMBAT_LOGOUT));
        p.setHealth(0f);
        GameRules.BooleanValue show = level.getGameRules().getRule(GameRules.RULE_SHOWDEATHMESSAGES);
        boolean shown = show.get();
        show.set(false, p.server); // the body's death was announced; this is the same death
        try {
            p.die(source);
        } finally {
            show.set(shown, p.server);
        }
        STAY_DEAD.add(p.getUUID());
        p.getPersistentData().putBoolean(STAYS_DEAD, true); // through a logout on the death screen, too
        p.connection.send(new ClientboundPlayerCombatKillPacket(p.getId(), message));
        p.sendSystemMessage((b.killer.isEmpty()
                ? Component.translatableWithFallback("camafy.combat.bodyKilled", "Your body was killed while you were away")
                : Component.translatableWithFallback("camafy.combat.bodyKilledBy", "Your body was killed by %s while you were away", b.killer))
                .withStyle(ChatFormatting.RED));
    }

    private static Component deathMessage(Body b) {
        if (!b.deathMessage.isEmpty()) {
            try {
                Component c = Component.Serializer.fromJson(b.deathMessage);
                if (c != null) return c;
            } catch (RuntimeException ignored) {
                // an unreadable message: the plain one
            }
        }
        return Component.translatable("death.attack.camafy.combatLogout", b.name);
    }

    /** A hit on a body (server side, from the mixin): what {@code hurt} returns. */
    public static boolean hurt(LivingEntity stand, DamageSource source, float amount) {
        MinecraftServer server = stand.getServer();
        if (server == null) return false;
        Body b = body(server, stand);
        if (b == null || b.killed) {
            carrierOf(stand).remove(server, stand.level().dimension(), stand.getUUID());
            return false;
        }
        ServerLevel level = (ServerLevel) stand.level();
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) { // the void, /kill-like damage
            killed(level, stand, b, null, source);
            return true;
        }
        long now = Combat.now(server);
        if (now - b.lastHurt < 10) { // vanilla's half second: only the part above the last hit counts
            if (amount <= b.lastAmount) return false;
            float extra = amount - b.lastAmount;
            b.lastAmount = amount;
            amount = extra;
        } else {
            b.lastHurt = now;
            b.lastAmount = amount;
        }
        float dealt = source.is(DamageTypeTags.BYPASSES_ARMOR) ? amount : CombatRules.getDamageAfterAbsorb(amount, b.armor, b.toughness);
        b.health -= dealt;
        ServerPlayer attacker = Combat.attacker(source);
        if (attacker != null && Combat.counts(attacker)) {
            Combat.tag(attacker);
            b.expires = Math.max(b.expires, now + CombatConfig.tagSeconds() * 20L);
        }
        level.getChunkSource().broadcast(stand, new ClientboundHurtAnimationPacket(stand.getId(), 0f));
        level.playSound(null, stand.getX(), stand.getY(), stand.getZ(), SoundEvents.PLAYER_HURT, SoundSource.PLAYERS, 1f, 1f);
        if (b.health <= 0) killed(level, stand, b, attacker, source);
        data(server).setDirty();
        return true;
    }

    /**
     * The body died, so the player did: everyone hears it as a player's death ("X was slain by Y", or "X was killed"
     * for /kill), when deaths are shown; what they carried and their experience drop where it fell (unless keepInventory).
     */
    private static void killed(ServerLevel level, Entity stand, Body b, @Nullable ServerPlayer killer, @Nullable DamageSource source) {
        b.killed = true;
        b.killer = killer == null ? "" : killer.getGameProfile().getName();
        Component message = source != null && stand instanceof LivingEntity living
                ? source.getLocalizedDeathMessage(living)
                : Component.translatable("death.attack.genericKill", Component.literal(b.name));
        b.deathMessage = Component.Serializer.toJson(message);
        if (!level.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            for (Tag t : b.inventory) {
                ItemStack stack = ItemStack.of((CompoundTag) t);
                if (!stack.isEmpty()) Containers.dropItemStack(level, stand.getX(), stand.getY() + 0.5, stand.getZ(), stack);
            }
            for (Tag t : b.extra) {
                ItemStack stack = ItemStack.of((CompoundTag) t);
                if (!stack.isEmpty()) Containers.dropItemStack(level, stand.getX(), stand.getY() + 0.5, stand.getZ(), stack);
            }
            int xp = Math.min(b.xpLevel * 7, 100); // what a player's death drops
            if (xp > 0) ExperienceOrb.award(level, stand.position(), xp);
        }
        b.inventory = new ListTag(); // dropped once, never again
        b.extra = new ListTag();
        data(level.getServer()).setDirty();
        removeStand(level.getServer(), b); // the entity too, if it is still there
        if (level.getGameRules().getBoolean(GameRules.RULE_SHOWDEATHMESSAGES)) {
            level.getServer().getPlayerList().broadcastSystemMessage(message, false);
        }
        Camafy.LOGGER.info("Camafy: {}'s combat body was killed{}", b.name, b.killer.isEmpty() ? "" : " by " + b.killer);
        try {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post(new CombatBodyKilledEvent(b.owner, b.name, killer));
        } catch (RuntimeException e) {
            Camafy.LOGGER.warn("Camafy: a listener of a combat body's death failed", e);
        }
    }

    /** Every second: bodies whose time ran out go away. */
    static void tick(MinecraftServer server) {
        Data d = data(server);
        if (d.bodies.isEmpty()) return;
        long now = Combat.now(server);
        for (Iterator<Body> it = d.bodies.values().iterator(); it.hasNext(); ) {
            Body b = it.next();
            if (b.killed || b.expires > now) continue;
            removeStand(server, b);
            it.remove();
            d.setDirty();
        }
    }

    private static void removeStand(MinecraftServer server, Body b) {
        // one in an unloaded chunk is turned away when it loads; a carrier also forgets what it keeps of it (an NPC)
        ServerLevel level = server.getLevel(b.dimension);
        Entity stand = level == null ? null : level.getEntity(b.stand);
        (stand == null ? carrier : carrierOf(stand)).remove(server, b.dimension, b.stand);
    }

    /** The carrier that made {@code body}: Camafy's own for an armor stand, else the one in place. */
    private static BodyCarrier carrierOf(Entity body) {
        return body instanceof ArmorStand ? StandBodies.INSTANCE : carrier;
    }

    private static ItemStack displayCopy(ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.getOrCreateTag().putBoolean(COPY, true);
        return copy;
    }
}
