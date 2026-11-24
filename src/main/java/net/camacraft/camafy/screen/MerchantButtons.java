package net.camacraft.camafy.screen;

import net.camacraft.camafy.Camafy;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.IEventBus;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;

/**
 * Buttons a server-side mod adds to the vanilla merchant screen (0.1.116): a mod registers a button with an id, a
 * label, a tooltip, a rule for which merchant and player get it, and what a click does. When a player's trade menu
 * opens, the server asks each rule (any thread may answer, through a future) and sends the buttons that apply to that
 * client, which draws them above the trade window ({@code client.screen.MerchantButtonsClient}). A click comes back
 * as the button's id alone: the server checks that the player still has that trade menu open with a living merchant
 * within reach, asks the rule again, holds each player to one click in {@link #CLICK_TICKS} ticks, and only then
 * runs the handler. Nothing in the message is trusted. A client without the screen channel is sent nothing.
 *
 * <p>CamaCraft Economy's market is one: a "Market" button on the wandering trader's own screen, in place of a
 * replaced right click.</p>
 */
public final class MerchantButtons {
    /** The ticks a player waits between clicks the server honours. */
    public static final int CLICK_TICKS = 5;
    /** The distance within which a merchant counts as the player's; vanilla closes a trade past about this. */
    public static final double REACH = 10;
    public static final int MAX_ID = 64;
    public static final int MAX_BUTTONS = 8;

    /** A registered button. */
    public record Entry(String id, Component label, @Nullable Component tooltip,
                        BiFunction<ServerPlayer, Entity, CompletableFuture<Boolean>> shows,
                        BiConsumer<ServerPlayer, Entity> click) {}

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();
    private static final Map<UUID, Long> LAST_CLICK = new ConcurrentHashMap<>();

    private MerchantButtons() {}

    /** Called once from Camafy's mod constructor, on either side (the events fire on the server only). */
    public static void init(IEventBus forge) {
        forge.addListener(MerchantButtons::onOpen);
        forge.addListener((ServerStoppedEvent e) -> LAST_CLICK.clear());
    }

    /**
     * Registers a button, or replaces the one with that id. {@code shows} answers whether this player sees it at this
     * merchant (asked on the server thread; it may answer later on any thread, the send waits for it);
     * {@code click} runs on the server thread with the merchant the player is trading with.
     */
    public static synchronized void registerAsync(String id, Component label, @Nullable Component tooltip,
                                                  BiFunction<ServerPlayer, Entity, CompletableFuture<Boolean>> shows,
                                                  BiConsumer<ServerPlayer, Entity> click) {
        if (id.length() > MAX_ID) throw new IllegalArgumentException("a merchant button id over " + MAX_ID + " characters: " + id);
        ENTRIES.put(id, new Entry(id, label, tooltip, shows, click));
    }

    /** {@link #registerAsync} with a rule that answers at once. */
    public static void register(String id, Component label, @Nullable Component tooltip,
                                BiPredicate<ServerPlayer, Entity> shows, BiConsumer<ServerPlayer, Entity> click) {
        registerAsync(id, label, tooltip, (p, m) -> CompletableFuture.completedFuture(shows.test(p, m)), click);
    }

    public static synchronized void unregister(String id) {
        ENTRIES.remove(id);
    }

    public static synchronized List<Entry> entries() {
        return new ArrayList<>(ENTRIES.values());
    }

    private static void onOpen(PlayerContainerEvent.Open e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(e.getContainer() instanceof MerchantMenu menu)) return;
        List<Entry> entries = entries();
        if (entries.isEmpty() || !ScreenNet.NET.hasChannel(p)) return;
        Entity merchant = merchantOf(p);
        if (merchant == null) return;
        int containerId = menu.containerId;
        List<CompletableFuture<Boolean>> answers = new ArrayList<>(entries.size());
        for (Entry entry : entries) {
            CompletableFuture<Boolean> answer;
            try {
                answer = entry.shows.apply(p, merchant);
            } catch (RuntimeException ex) {
                Camafy.LOGGER.warn("[camafy] the merchant button {} threw while asked: {}", entry.id, ex.toString());
                answer = CompletableFuture.completedFuture(false);
            }
            answers.add(answer == null ? CompletableFuture.completedFuture(false) : answer.exceptionally(t -> false));
        }
        CompletableFuture.allOf(answers.toArray(new CompletableFuture[0])).whenComplete((v, t) -> p.server.execute(() -> {
            if (p.isRemoved() || !(p.containerMenu instanceof MerchantMenu open) || open.containerId != containerId) return;
            List<ScreenNet.MerchantButton> shown = new ArrayList<>();
            for (int i = 0; i < entries.size() && shown.size() < MAX_BUTTONS; i++) {
                if (Boolean.TRUE.equals(answers.get(i).getNow(false))) {
                    Entry entry = entries.get(i);
                    shown.add(new ScreenNet.MerchantButton(entry.id, entry.label, entry.tooltip));
                }
            }
            if (!shown.isEmpty()) ScreenNet.NET.toPlayer(p, new ScreenNet.MerchantButtonList(containerId, shown));
        }));
    }

    /** A click from a client: judged against what the server knows, then the handler. */
    static void clicked(ServerPlayer p, int containerId, String id) {
        if (!(p.containerMenu instanceof MerchantMenu menu) || menu.containerId != containerId) return;
        Entry entry;
        synchronized (MerchantButtons.class) {
            entry = ENTRIES.get(id);
        }
        if (entry == null) return;
        long now = p.server.getTickCount();
        Long last = LAST_CLICK.put(p.getUUID(), now);
        if (last != null && now - last < CLICK_TICKS) return;
        Entity merchant = merchantOf(p);
        if (merchant == null) return;
        CompletableFuture<Boolean> answer;
        try {
            answer = entry.shows.apply(p, merchant);
        } catch (RuntimeException ex) {
            return;
        }
        if (answer == null) return;
        answer.exceptionally(t -> false).thenAccept(ok -> p.server.execute(() -> {
            if (!Boolean.TRUE.equals(ok) || p.isRemoved()) return;
            if (!(p.containerMenu instanceof MerchantMenu open) || open.containerId != containerId) return;
            Entity again = merchantOf(p);
            if (again == null || again != merchant) return;
            entry.click.accept(p, merchant);
        }));
    }

    /** The living merchant the player is trading with, within reach, or null. */
    @Nullable
    public static Entity merchantOf(ServerPlayer p) {
        AABB box = p.getBoundingBox().inflate(REACH);
        for (Entity e : p.serverLevel().getEntities(p, box, en -> en instanceof Merchant m && m.getTradingPlayer() == p && en.isAlive())) {
            if (e.distanceToSqr(p) <= REACH * REACH) return e;
        }
        return null;
    }
}
