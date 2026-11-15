package net.camacraft.camafy.compat.voicechat.impl;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.CreateGroupEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.JoinGroupEvent;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import de.maxhenkel.voicechat.api.packets.MicrophonePacket;
import net.camacraft.camafy.Camafy;
import net.camacraft.camafy.compat.voicechat.TeamVoice;
import net.camacraft.camafy.compat.voicechat.VoiceConfig;
import net.camacraft.camafy.compat.voicechat.VoiceRouting;
import net.camacraft.camafy.util.log.LogOnce;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.UUID;

/**
 * Camafy's Simple Voice Chat plugin: team voice ({@link TeamVoice}, {@link VoiceRouting}) and no player-made groups.
 * Simple Voice Chat finds it by its {@link ForgeVoicechatPlugin} annotation and is the only thing that loads it, so
 * nothing here runs (or links) without Simple Voice Chat. Since 0.1.65.
 *
 * <p>Its microphone listener runs at the highest priority. Simple Voice Chat stops handing an event on once a listener
 * cancels it ({@code PluginManager.dispatchEvent}), and both other listeners in the packs (Simple Radio 4.5.7.9's
 * radios and transceivers, VibrativeVoice 1.2.0's sculk vibrations) listen at the default priority 0 without checking
 * the flag: a packet cancelled here never reaches a radio or sculk, one left alone reaches them as before. So team voice
 * (cancelled and sent by hand to the team as static sounds) is private from radios and sculk too, and proximity voice
 * is untouched. Packets are sent by hand through the API's {@code send*SoundPacketTo}, which goes through Simple Voice
 * Chat's own per-receiver checks (disabled voice chat, listen permission).
 */
@ForgeVoicechatPlugin
public final class CamafyVoicePlugin implements VoicechatPlugin {
    /** Before every other listener: a cancelled event goes no further. */
    private static final int FIRST = Integer.MAX_VALUE;

    private static volatile VoicechatServerApi api;

    @Override
    public String getPluginId() {
        return Camafy.MODID;
    }

    @Override
    public void initialize(VoicechatApi api) {
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        if ("false".equals(System.getProperty("camafy.teamVoice"))) {
            Camafy.LOGGER.info("[Camafy] team voice is off for this run (-Dcamafy.teamVoice=false): Simple Voice Chat as it is");
            return;
        }
        try {
            // API 2.6.20 (Simple Voice Chat 2.6.20): sound packet builders take the sequence number the team mark is cleared from
            de.maxhenkel.voicechat.api.packets.SoundPacket.Builder.class.getMethod("sequenceNumber", long.class);
        } catch (NoSuchMethodException e) {
            Camafy.LOGGER.warn("[Camafy] team voice needs Simple Voice Chat 2.6.20 or newer (its API can't pass a packet's sequence"
                    + " number on): it is off, Simple Voice Chat as it is");
            return;
        }
        registration.registerEvent(VoicechatServerStartedEvent.class, e -> {
            api = e.getVoicechat();
            TeamVoice.groupSweeper = CamafyVoicePlugin::sweepGroups;
            TeamVoice.pluginRunning(true);
            Camafy.LOGGER.info("[Camafy] team voice plugin running on Simple Voice Chat's server (voice.teamVoice {})",
                    VoiceConfig.teamVoice() ? "on" : "off");
        }, FIRST);
        registration.registerEvent(VoicechatServerStoppedEvent.class, e -> {
            TeamVoice.pluginRunning(false);
            TeamVoice.groupSweeper = null;
            api = null;
        }, FIRST);
        registration.registerEvent(MicrophonePacketEvent.class, CamafyVoicePlugin::onMicrophone, FIRST);
        registration.registerEvent(CreateGroupEvent.class, e -> refuseGroup(e.getConnection(), e), FIRST);
        registration.registerEvent(JoinGroupEvent.class, e -> refuseGroup(e.getConnection(), e), FIRST);
    }

    private static void onMicrophone(MicrophonePacketEvent event) {
        try {
            route(event);
        } catch (Throwable t) {
            // never let a fault here silence anyone or leak team voice: drop the packet, say so once
            event.cancel();
            LogOnce.error(Camafy.LOGGER, "camafy-voice-route", "[Camafy] team voice routing threw; that packet was dropped (logged once)", t);
        }
    }

    private static void route(MicrophonePacketEvent event) {
        VoicechatConnection sender = event.getSenderConnection();
        if (sender == null) return;
        VoicechatServerApi voice = event.getVoicechat();
        MicrophonePacket packet = event.getPacket();
        UUID id = sender.getPlayer().getUuid();
        if (net.camacraft.camafy.compat.voicechat.VoiceMutes.muted(id)) {
            // a server mod holds this player silent (a minigame's silent stage): neither proximity nor team voice
            event.cancel();
            return;
        }
        // the sequence number isn't on MicrophonePacket itself; a builder carries it
        long sequence = packet.staticSoundPacketBuilder().build().getSequenceNumber();
        boolean marked = (sequence & TeamVoice.TEAM_MARK) != 0;
        long clean = sequence & ~TeamVoice.TEAM_MARK;
        TeamVoice.STATS.packets.incrementAndGet();
        if (!TeamVoice.enabled()) {
            if (marked) {
                // a client still marking after the switch went off: never let it reach the people nearby
                event.cancel();
                TeamVoice.STATS.markedWhileOff.incrementAndGet();
            }
            return;
        }
        boolean team = marked || TeamVoice.commandTeam(id);
        if (team) TeamVoice.STATS.teamPackets.incrementAndGet();
        double talk = voice.getVoiceChatDistance();
        double whisper = voice.getServerConfig().getDouble("whisper_distance", talk / 2);
        VoiceRouting.Decision d = VoiceRouting.route(TeamVoice.member(id), team, packet.isWhispering(), TeamVoice.members(),
                TeamVoice.settings(talk, whisper), TeamVoice::listenersOf);
        if (d.outcome() == VoiceRouting.Outcome.SVC) {
            if (marked) {
                // can't happen (a marked packet is team voice); if it did, Simple Voice Chat would pass the mark on
                event.cancel();
                TeamVoice.STATS.dropped.incrementAndGet();
            }
            return;
        }
        event.cancel();
        TeamVoice.STATS.lastDecision = d.reason() + " -> " + d.receivers().size();
        if (d.outcome() == VoiceRouting.Outcome.DROP) {
            TeamVoice.STATS.dropped.incrementAndGet();
            return;
        }
        TeamVoice.STATS.routed.incrementAndGet();
        if (d.reason().startsWith("eliminated")) TeamVoice.STATS.eliminated.incrementAndGet();
        for (UUID receiver : d.receivers()) {
            VoicechatConnection to = voice.getConnectionOf(receiver);
            if (to == null) continue;
            if (d.how() == VoiceRouting.How.STATIC) {
                voice.sendStaticSoundPacketTo(to, packet.staticSoundPacketBuilder().sequenceNumber(clean).build());
            } else {
                voice.sendEntitySoundPacketTo(to, packet.entitySoundPacketBuilder().entityUuid(id).whispering(packet.isWhispering())
                        .distance(d.distance()).sequenceNumber(clean).build());
            }
            TeamVoice.STATS.sent.incrementAndGet();
        }
    }

    private static void refuseGroup(VoicechatConnection connection, de.maxhenkel.voicechat.api.events.Event event) {
        if (connection == null || !VoiceConfig.blockPlayerGroups() || !TeamVoice.enabled()) return;
        event.cancel();
        TeamVoice.STATS.groupsRefused.incrementAndGet();
        TeamVoice.tellGroupsRefused(connection.getPlayer().getUuid());
    }

    /** Takes every player out of any Simple Voice Chat group (server thread, every five seconds while groups are blocked). */
    private static void sweepGroups() {
        VoicechatServerApi voice = api;
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (voice == null || server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            VoicechatConnection c = voice.getConnectionOf(p.getUUID());
            if (c != null && c.isInGroup()) {
                c.setGroup(null);
                TeamVoice.STATS.groupsLeft.incrementAndGet();
            }
        }
    }
}
