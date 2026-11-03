# npclist (2026-10-30): player NPCs in chat completion and the single-player tab list

Owner: "NPC players were showing up in the tab complete in chat, and also the tab menu would open on single player if an NPC player was spawned even though the NPC name wasn't listed in the tab menu."

## Causes
- `npc.NpcLooks` keeps an UNLISTED player-list entry on every client that sees a player NPC (until it leaves the view).
- Chat completion: vanilla `ClientSuggestionProvider.getOnlinePlayerNames()` lists every entry of `getOnlinePlayers()`, listed or not (plain words use the same list via `getCustomTabSugggestions`).
- Tab list: Forge's `ForgeGui.renderPlayerList` opens the list when `getOnlinePlayers().size() > 1` (47.4.16 sources; 47.4.26's bytecode calls `m_105142_` = getOnlinePlayers), vanilla's `Gui` counts `getListedOnlinePlayers()`. So the NPC's unlisted entry opened an empty tab list in single player.

## Fix (Camafy 0.1.66)
- Server: `NpcLooks.paired` (mixin `npc.ServerEntityNpcMixin` addPairing TAIL) sends a ping (id `0x434Exxxx`) after the pairing bundle; `npc.ServerGamePacketListenerNpcPongMixin` (handlePong HEAD) records the answer; a second after it the entry is removed (`ClientboundPlayerInfoRemovePacket`); unanswered: after 60 s. Unpaired: dropped. Switch `[npcLooks] hiddenFromPlayerList`, `-Dcamafy.npcsHiddenFromPlayerList=false`.
- The entry carries an unsigned `camafy:npc` profile property; a Camafy client (`client.npc.NpcListEntries`, mixin `client.npc.ClientPacketListenerNpcEntryMixin`) caches the entry in the new player (`getPlayerInfo`, accessor) and removes a marked entry at once.
- Client second layer: `client.gui.TabListRule` + mixin `client.npc.ForgeGuiTabListMixin` (renderPlayerList HEAD, cancels only where vanilla keeps the list shut); `[playerList] tabListCountsListedPlayers` in camafy-client.toml, `-Dcamafy.tabListCountsListedPlayers=false`.

## Tests
- Harness `npc_list` (NpcListScenario, laneless). Results below.
- uhhh clean, JARS camafy 0.1.65 (`old_clean`): reproduced. onlinePlayers [PackHarness, Guide], listed [PackHarness], objective none, forgeRule true / vanillaRule false, tab overlay visible=true, `/msg ` suggests Guide, "Gu" completes Guide; 25 problems over 7 phases. Skin `skins/507b...` (Guide's).
- uhhh clean, 0.1.66 jar (`new_clean`): problems []. Entry gone, completion clean, tab shut in every phase; Guide's skin kept (cached entry) after away/back, 3 s client stall with client layers off, respawn, Nether, rename. Control (fixed delay, waitForAnswer=false): entry removed in the same drain, cachedEntry false, skin `textures/entity/player/wide/ari.png` (proves the stall test). takenOutByClient 3.
- uhhh clean regressions with 0.1.66: npc_more, npc_round3, npc_possess all pass (possess problems []), 0 "Mixin apply failed".
- main pack (`--source main`), JARS 0.1.65: same 25 problems (objective none, only the player listed, tab opened). 0.1.66: npc_list problems [] (control lost the skin: zuri default), npc_emote problems [] (playing/stopped/loops on the client). Mixin warnings 209 both runs; no new conflict; "Mixin apply failed" 0.
- final uhhh clean run (harness with the TabListRule-alone check): npc_list problems [], entryStillPresentWithTabHeld true, tabListOpenedByRuleAlone false. npc_basics FAILED "the guide appears on the client" (stale since 0.1.52: looks up the old profile UUID).
- Camafy gametests -PweatherTests: 60 run, 5 failed (abodyaturningshipletsgoofkeepsitsturn, amobwalkingalongaraftdoesntjump, abigraftlightseverylampalongitsside, aworldleverworksapistononaraft, israiningatlocalvsbackground), all seen failing in earlier runs tonight. Without the flag 0 tests run.
- JARS camafy-0.1.66.jar via build-mods (identical classes to the tested jar), published to mavenLocal.
