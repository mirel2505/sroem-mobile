// The tools an LLM gets. Each maps to one bot action (lean-brain.js); the bot checks the player's switches.
const obj = (properties = {}, required = []) => ({ type: 'object', properties, required, additionalProperties: false });
const num = description => ({ type: 'number', description });
const str = description => ({ type: 'string', description });

export const TOOLS = [
  { name: 'get_state', description: 'Read the game now: character, bot status, stats, bag, nearby monsters/players/NPCs/loot, skills, chat and new feed lines.', inputSchema: obj({ since: num('Only feed lines after this feedSeq (optional).') }), state: true },
  // Commander
  { name: 'find_monsters', description: 'Search the server spawn atlas for monsters by name; closest to the character level first.', inputSchema: obj({ query: str('Part of the name; empty lists by level.'), level: num('Level to sort around (default: character level).'), limit: num('1-40, default 15.') }) },
  { name: 'monster_areas', description: 'Best spawn areas of one monster: spawns, share of that monster, much stronger spawns nearby (danger), distance, and whether a reverse scroll can teleport there.', inputSchema: obj({ id: num('Monster id from find_monsters.'), name: str('Or its exact name.'), limit: num('1-8') }) },
  { name: 'hunt_monster', description: 'Hunt only this monster in one of its areas. The bot travels there (reverse scroll when possible, else walking), hunts, does town trips and recovers by itself. Prefer this over hands actions.', inputSchema: obj({ id: num('Monster id.'), name: str('Or its name.'), area: num('Area index from monster_areas, default 0 (best).') }) },
  { name: 'town_trip', description: 'Go to town now for potions, repairs and storage, then come back.', inputSchema: obj() },
  { name: 'start', description: 'Start the bot (hunt at the saved spot, walking back if needed).', inputSchema: obj() },
  { name: 'stop', description: 'Stop everything (like the player pressing Stop).', inputSchema: obj() },
  { name: 'pause', description: 'Stop automation for some seconds so nothing takes the character back.', inputSchema: obj({ seconds: num('5-900, default 90.') }) },
  { name: 'resume', description: 'End a pause or hands session and hand the character back to the bot.', inputSchema: obj() },
  { name: 'set_potions', description: 'HP/MP percentages at which potions are used.', inputSchema: obj({ hpPct: num('10-95'), mpPct: num('10-95') }) },
  { name: 'set_hunt', description: 'Adjust hunting: radius in metres, monster names to attack only / to skip (comma separated).', inputSchema: obj({ radius: num('15-150 m'), include: str('Only these names'), exclude: str('Skip these names') }) },
  { name: 'set_pickup', description: 'Loot pickup (character and pet). preset "valuable" = gold and real items, no trash (small potions, quest junk). Or enabled true/false for everything, or kinds per category: gold, potions, equipment, elixirs, powders, magicStones, attrStones, alchemy, others.', inputSchema: obj({ enabled: { type: 'boolean', description: 'Everything on or off.' }, preset: { type: 'string', enum: ['valuable'], description: 'Gold and items, no trash.' }, kinds: { type: 'object', description: 'Category -> true/false.' } }) },
  { name: 'party_mode', description: 'Hunt with the party: help with monsters members are fighting (no kill-steal avoidance against them), allow party monsters, hunt around the current position.', inputSchema: obj({ on: { type: 'boolean', description: 'false to switch off.' }, radius: num('Hunting radius in metres around here, optional.'), here: { type: 'boolean', description: 'false keeps the current hunting area.' } }) },
  { name: 'get_settings', description: 'Read any bot setting by dotted path (e.g. "hunt.pickup", "potion.hp", "macro.rotations"); no path lists the groups.', inputSchema: obj({ path: str('Dotted path, optional.') }) },
  { name: 'set_setting', description: 'Change any bot setting by dotted path to a value of the same type (read it first). This covers every module: hunting, loot, potions, skills, party, alchemy, Item Mall, trade, stall, leveling and more.', inputSchema: obj({ path: str('Dotted path, e.g. "hunt.radius".'), value: { description: 'New value: same type as now (boolean, number, string, array or object).' } }, ['path', 'value']) },
  { name: 'set_render', description: 'Pause (false) or resume (true) drawing the game: a black screen saves battery, heat and phone speed while the bot plays.', inputSchema: obj({ on: { type: 'boolean', description: 'true draws, false pauses drawing.' } }, ['on']) },
  { name: 'set_goal', description: 'Replace the standing goal (the player sets it in the app; change it only when asked).', inputSchema: obj({ goal: str('The goal.') }, ['goal']) },
  { name: 'note', description: 'Write one short line to the player feed explaining a decision. Use after every decision.', inputSchema: obj({ text: str('At most 200 characters.') }, ['text']) },
  { name: 'get_game', description: 'Read any part of the live game state by dotted path (e.g. "social.members", "progression", "inventory"; "session.x" for the session). No path lists the keys.', inputSchema: obj({ path: str('Dotted path, optional.') }) },
  { name: 'travel_to', description: 'Walk to any map point (ferries/teleports when needed), then hunt there unless hunt is false. Positions as in get_state (regionId, x, z).', inputSchema: obj({ regionId: num('Region id'), x: num('Region-local x'), z: num('Region-local z'), hunt: { type: 'boolean', description: 'Hunt on arrival (default true).' } }, ['x', 'z']) },
  { name: 'follow_member', description: 'Go to a party member (default: the leader) and keep hunting next to them, following as they move.', inputSchema: obj({ name: str('Member name, optional.'), distanceM: num('How close to stay, metres.') }) },
  { name: 'game_command', description: 'HANDS: send any raw game command object { kind, ...fields } as the web client defines them, for anything no other tool covers.', inputSchema: obj({ command: { type: 'object', description: '{ kind: "...", ... }' } }, ['command']) },
  // Hands (the player's Hands switch)
  { name: 'move_to', description: 'HANDS: one move of up to 100 m, by dxM/dzM metres from here or to region-local x/z. Pauses automation.', inputSchema: obj({ dxM: num('East(+)/west(-) metres'), dzM: num('North(+)/south(-) metres'), x: num('Region-local x'), z: num('Region-local z'), regionId: num('Region id') }) },
  { name: 'target', description: 'HANDS: select an entity by gid.', inputSchema: obj({ gid: num('Entity gid from get_state.') }, ['gid']) },
  { name: 'attack', description: 'HANDS: attack a monster by gid.', inputSchema: obj({ gid: num('Monster gid.') }, ['gid']) },
  { name: 'cast', description: 'HANDS: cast a learned skill, optionally on a gid.', inputSchema: obj({ skillId: num('Skill id from get_state.skills.'), gid: num('Target gid') }, ['skillId']) },
  { name: 'use_item', description: 'HANDS: use the item in a bag slot (not travel scrolls).', inputSchema: obj({ slot: num('Bag slot') }, ['slot']) },
  { name: 'pick_up', description: 'HANDS: pick up a ground item by gid.', inputSchema: obj({ gid: num('Item gid') }, ['gid']) },
  { name: 'talk_npc', description: 'HANDS: talk to an NPC within 8 m (first call selects it, the second opens its menu).', inputSchema: obj({ gid: num('NPC gid') }, ['gid']) },
  // Chat (the player's Chat switch)
  { name: 'say', description: 'CHAT: say something in general chat, or whisper a player with "to". Be brief and human.', inputSchema: obj({ text: str('At most 100 characters.'), to: str('Player name to whisper') }, ['text']) },
];

export const HANDS = new Set(['move_to', 'target', 'attack', 'cast', 'use_item', 'pick_up', 'talk_npc']);

// Runs one tool against the bot. Results are compact JSON text for the model.
export async function runTool(bot, name, args = {}) {
  const tool = TOOLS.find(t => t.name === name);
  if (!tool) return { ok: false, message: 'Unknown tool ' + name };
  if (tool.state) return bot.state(args.since);
  return bot.act(name, args);
}
