# Team voice (agent `voice`, round 11, 2026-10-30)

Owner's decisions: `F:\GITHUB\CURRENT\COMMS_PLAN.md`. The owner: "free-for-all chat so you can talk to people not on your
team, but ... factions to automatically have groups ... they can toggle between a global and faction/team chat ... a
keybind to make that toggle quicker ... The toggle should also work on Minigames from gamestart".

## Done
- `compat/voicechat/VoiceRouting` (plain routing: who hears a packet and how), `TeamVoice` (server snapshot per tick,
  team listeners from `Teams.onlineMembers`, `/teamvoice`, the team mark), `VoiceConfig` (`[voice]` in
  camafy-common.toml), `VoiceNet` (`camafy:voice`, optional both sides), `impl/CamafyVoicePlugin` (the
  `@ForgeVoicechatPlugin`).
- `client/voicechat/TeamVoiceClient` (key `key.camafy.team_voice`, default J, under Voice Chat; hold or toggle on the
  press edge; the mark and its release tail; HUD mark bottom right), `VoiceClientConfig` (`[voice]` in camafy-client.toml).
- Mixins `mixin/client/voicechat/PttKeyHandlerTeamVoiceMixin`, `MicThreadTeamVoiceMixin` (SVC 2.6.x only).
- build.gradle block SIMPLE VOICE CHAT (compileOnly `voicechat-api:2.6.20`), isolation rules.
- Gametests `src/weatherTest/.../gametest/voice/TeamVoiceRoutingGameTests` (`-PweatherTests`, batches `camafy_voice`,
  `camafy_voice_ship`): 5/5 pass.
- Harness `voice_team` (`VoiceTeamScenario`, `VoiceWatchPlugin`), main pack: every case as decided (README numbers).
- README bullet under "New in 0.1.65", CLAUDE.md bullet and a "Team voice" regression line.

## Findings (SVC 2.6.22, Simple Radio 4.5.7.9, VibrativeVoice 1.2.0, decompiled)
- SVC hands a microphone packet to plugins on its own packet thread (`Server.onMicPacket` -> `PluginManager.onMicPacket`);
  `dispatchEvent` walks listeners by descending priority and stops at the first cancel. Simple Radio and VibrativeVoice
  register `MicrophonePacketEvent` at the default priority 0 and never check the flag. The main pack's other SVC plugins
  (Sound Physics Perfected, Ping Wheel, Doppler) only touch client audio.
- A player in an SVC group: every packet goes to the whole group (`processGroupPacket`), proximity only for OPEN groups,
  and `broadcast` skips same-group receivers for proximity. Managed groups would have meant redoing SVC's proximity voice
  for team mates by hand and cancelling group packets per receiver; routing alone leaves proximity voice SVC's.
- `MicrophonePacket` has no sequence getter; a builder carries it. Builders take `sequenceNumber` only from API 2.6.20.
- SVC's client plays a channel's packet only if its sequence number is above the last one (`AudioChannel`, reset by the
  empty stop packet): the team mark must be cleared before anything is sent on (it is).
- SVC's client sends packets only while `PTTKeyHandler.isPTTDown()` (PTT mode) or voice activation says so; the PTT
  deactivation delay keeps 5 frames (100 ms) going after release; an empty "stop" packet ends a burst.
- VS 2.4.11 moves a `setPos`, `setPosRaw` or teleport into a shipyard back out to the world unless the entity rides
  something there; a seated player keeps shipyard coordinates (tests set the position field).
- Spice of Life: Sweet Potato's login listener throws for mock players in the main pack.

## Open
- No "who on my team is talking" list on the HUD (SVC's own talking icons over heads still work for players in view).
- Simple Radio carrying faction voice further: players talk into a radio in proximity mode as before; team voice itself
  never goes through radios (the owner's "fully private").
