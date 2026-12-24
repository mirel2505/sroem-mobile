// Gold Farm & Monster Autopilot bridge for mobile/native controls.
const GoldFarm = {
  townOfPoint(point) {
    if (!point || typeof TOWN_TABLE === 'undefined') return null;
    let best = null;
    let bestD = Infinity;
    for (const town of TOWN_TABLE) {
      if (!town?.arrival) continue;
      const d = dist2D(point, town.arrival);
      if (Number.isFinite(d) && d < bestD) {
        best = town;
        bestD = d;
      }
    }
    return best ? { key: best.key, name: best.name, distM: Math.round(bestD / 10) } : null;
  },

  status() {
    const inWorld = Boolean(World.inWorld && World.inWorld());
    const pose = inWorld && World.pose ? World.pose() : null;
    const H = Hunt.cfg();
    const gp = World.gp || {};
    const prog = gp.progression || {};
    const level = Number(prog.level || 0);
    const gold = prog.gold !== undefined && prog.gold !== null ? String(prog.gold) : '0';
    const sessionGold = Stats.session && Stats.session.gold !== undefined ? String(Stats.session.gold) : '0';
    const freeBag = inWorld && World.freeBagSlots ? Number(World.freeBagSlots() || 0) : 0;

    let targetName = '';
    if (inWorld && Hunt.targetGid && World.ents) {
      const target = World.ents.get(Hunt.targetGid);
      if (target && target.name) {
        const hp = World.hpPctOf ? World.hpPctOf(target) : null;
        targetName = hp !== null && hp !== undefined
          ? `${target.name} (${Math.round(hp)}%)`
          : String(target.name);
      }
    }

    const currentTownObj = pose && typeof Town !== 'undefined' && Town.detect ? Town.detect(pose) : null;
    const homeTownObj = typeof Town !== 'undefined' && Town.detect && Town.cfg().arrival
      ? Town.detect(Town.cfg().arrival)
      : null;

    let spotSummary = 'No spot saved';
    if (H.center) {
      const spotTown = this.townOfPoint(H.center);
      const distUnits = pose ? dist2D(pose, H.center) : NaN;
      if (Number.isFinite(distUnits)) {
        spotSummary = `${spotTown ? spotTown.name + ' · ' : ''}${Math.round(distUnits / 10)}m away`;
      } else if (spotTown) {
        spotSummary = `${spotTown.name} area`;
      } else {
        spotSummary = 'Saved spot';
      }
    }

    const walking = Boolean(WalkBack.active || (typeof Travel !== 'undefined' && Travel.active));
    const inTownTrip = Boolean(typeof Town !== 'undefined' && Town.trip);
    const running = Boolean(Hunt.running);
    const mode = (typeof Controller !== 'undefined' && Controller.mode)
      || (walking ? 'walkback' : inTownTrip ? 'town' : running ? 'hunt' : 'idle');

    let stateText = 'Idle';
    if (!inWorld) stateText = 'Not in world';
    else if (World.isDead && World.isDead()) stateText = 'Dead';
    else if (inTownTrip) stateText = Town.message || 'Town trip';
    else if (walking) {
      const dest = WalkBack.active?.destination;
      const leftM = pose && dest && Number.isFinite(dist2D(pose, dest))
        ? ` (${Math.round(dist2D(pose, dest) / 10)}m)`
        : '';
      stateText = 'Walking to spot' + leftM;
    } else if (running) {
      stateText = targetName ? `Hunting · ${targetName}` : 'Searching for mobs';
    }

    return {
      inWorld,
      charName: String(World.charName || ''),
      level,
      gold,
      sessionGold,
      freeBag,
      running,
      walking,
      inTownTrip,
      mode: String(mode),
      targetName,
      currentTown: currentTownObj ? String(currentTownObj.name) : '',
      homeTown: homeTownObj ? String(homeTownObj.name) : '',
      huntInclude: String(H.include || ''),
      huntExclude: String(H.exclude || ''),
      levelMin: Number(H.levelMin || 0),
      levelMax: Number(H.levelMax || 0),
      hasSpot: Boolean(H.center),
      spotSummary,
      stateText,
    };
  },

  nearbyMobs() {
    if (!World.inWorld || !World.inWorld()) return [];
    const pose = World.pose();
    if (!pose || !World.ents) return [];
    const H = Hunt.cfg();
    const include = splitList(H.include || '');
    const exclude = splitList(H.exclude || '');
    const groups = new Map();

    for (const e of World.ents.values()) {
      if (!isAttackableMob(e)) continue;
      if (World.isAlive && !World.isAlive(e)) continue;
      const d = dist2D(pose, e);
      if (!Number.isFinite(d)) continue;

      const name = String(e.name || 'Monster').trim() || 'Monster';
      const level = Number(e.level || 0);
      const key = `${name.toLowerCase()}|${level}`;
      const existing = groups.get(key);
      if (existing) {
        existing.count += 1;
        if (d < existing.minDist) {
          existing.minDist = d;
          existing.regionId = e.regionId;
          existing.x = Math.round(e.x);
          existing.y = Math.round(e.y || 0);
          existing.z = Math.round(e.z);
        }
      } else {
        const lower = name.toLowerCase();
        groups.set(key, {
          name,
          level,
          count: 1,
          minDist: d,
          regionId: e.regionId,
          x: Math.round(e.x),
          y: Math.round(e.y || 0),
          z: Math.round(e.z),
          included: include.some(w => lower.includes(w)),
          excluded: exclude.some(w => lower.includes(w)),
        });
      }
    }

    return [...groups.values()]
      .sort((a, b) => a.minDist - b.minDist)
      .slice(0, 30)
      .map(item => ({
        name: item.name,
        level: item.level,
        count: item.count,
        minDistM: Math.round(item.minDist / 10),
        regionId: item.regionId,
        x: item.x,
        y: item.y,
        z: item.z,
        included: item.included,
        excluded: item.excluded,
      }));
  },

  findSpots(targetLevel, townKey = '', limit = 12) {
    if (typeof LEVEL_SPOTS === 'undefined' || !Array.isArray(LEVEL_SPOTS)) return [];
    const fallbackLevel = Math.max(1, Number(World.gp?.progression?.level || 20) - 10);
    const requested = Number(targetLevel) > 0 ? Number(targetLevel) : fallbackLevel;
    const goalLevel = Math.max(1, Math.min(88, Math.round(requested)));
    const wantedTown = String(townKey || '').trim().toUpperCase();
    const maxCount = Math.max(1, Math.min(30, Number(limit) || 12));
    const pose = World.inWorld() ? World.pose() : null;

    const seen = new Set();
    const collected = [];

    for (const tolerance of [3, 6, 12, 35]) {
      for (const s of LEVEL_SPOTS) {
        const lv = Number(s[4] || 0);
        if (Math.abs(lv - goalLevel) > tolerance) continue;
        const point = { regionId: s[0], x: s[1], y: s[2], z: s[3] };
        const town = this.townOfPoint(point);
        if (wantedTown && town?.key !== wantedTown) continue;
        const key = `${s[0]}:${s[1]}:${s[3]}`;
        if (seen.has(key)) continue;
        seen.add(key);

        const d = pose ? dist2D(pose, point) : NaN;
        collected.push({
          regionId: s[0],
          x: Math.round(s[1]),
          y: Math.round(s[2]),
          z: Math.round(s[3]),
          level: lv,
          minLevel: Number(s[5] || lv),
          maxLevel: Number(s[6] || lv),
          spawns: Number(s[7] || 1),
          townKey: town ? town.key : '',
          townName: town ? town.name : 'Wild',
          distM: Number.isFinite(d) ? Math.round(d / 10) : -1,
        });
      }
      if (collected.length >= Math.max(6, maxCount)) break;
    }

    collected.sort((a, b) => {
      const ld = Math.abs(a.level - goalLevel) - Math.abs(b.level - goalLevel);
      if (ld !== 0) return ld;
      const sd = Math.min(b.spawns, 16) - Math.min(a.spawns, 16);
      if (sd !== 0) return sd;
      const ad = a.distM >= 0 ? a.distM : 999999;
      const bd = b.distM >= 0 ? b.distM : 999999;
      return ad - bd;
    });

    return collected.slice(0, maxCount);
  },

  _toggleListToken(rawList, token) {
    const clean = String(token || '').trim();
    if (!clean) return String(rawList || '').trim();
    const lower = clean.toLowerCase();
    const parts = String(rawList || '')
      .split(',')
      .map(s => s.trim())
      .filter(Boolean);
    const idx = parts.findIndex(p => p.toLowerCase() === lower);
    if (idx >= 0) parts.splice(idx, 1);
    else parts.push(clean);
    return parts.join(', ');
  },

  _removeListToken(rawList, token) {
    const clean = String(token || '').trim().toLowerCase();
    if (!clean) return String(rawList || '').trim();
    return String(rawList || '')
      .split(',')
      .map(s => s.trim())
      .filter(p => p && p.toLowerCase() !== clean)
      .join(', ');
  },

  toggleMobInclude(mobName) {
    const H = Hunt.cfg();
    const before = H.include || '';
    const updated = this._toggleListToken(before, mobName);
    H.include = updated;
    if (updated.length >= before.length) {
      H.exclude = this._removeListToken(H.exclude, mobName);
    }
    Hunt.targetGid = 0;
    Settings.saveProfile();
    UI.draw();
    return this.status();
  },

  toggleMobExclude(mobName) {
    const H = Hunt.cfg();
    const before = H.exclude || '';
    const updated = this._toggleListToken(before, mobName);
    H.exclude = updated;
    if (updated.length >= before.length) {
      H.include = this._removeListToken(H.include, mobName);
    }
    Hunt.targetGid = 0;
    Settings.saveProfile();
    UI.draw();
    return this.status();
  },

  clearMobFilter() {
    const H = Hunt.cfg();
    H.include = '';
    H.exclude = '';
    H.levelMin = 0;
    H.levelMax = 0;
    Hunt.targetGid = 0;
    Settings.saveProfile();
    UI.draw();
    return this.status();
  },

  startGoldFarm(opts = {}) {
    if (!World.inWorld()) return { ok: false, message: 'Enter the game world first.' };
    if (World.isDead && World.isDead()) return { ok: false, message: 'Character is dead; revive first.' };
    const pose = World.pose();
    if (!pose) return { ok: false, message: 'Character position not ready yet.' };

    const regionId = Number(opts.regionId);
    const x = Number(opts.x);
    const y = Number(opts.y || 0);
    const z = Number(opts.z);
    if (!Number.isInteger(regionId) || !Number.isFinite(x) || !Number.isFinite(z)) {
      return { ok: false, message: 'Invalid spot coordinates.' };
    }

    if (Hunt.running) Hunt.stop();
    WalkBack.cancel();
    if (typeof Town !== 'undefined' && Town.trip) Town.trip = null;

    if (Settings.profile.leveling) Settings.profile.leveling.on = false;

    const H = Hunt.cfg();
    H.center = { regionId, x, y, z };
    H.attack = true;
    H.radius = 450;
    H.chase = 750;
    H.returnToCenter = true;
    H.search = H.search || {};
    H.search.enabled = true;
    H.travel = true;

    const mobName = String(opts.mobName || '').trim();
    H.include = mobName;
    if (mobName) H.exclude = '';

    const targetLv = Number(opts.targetLevel || 0);
    if (opts.limitLevelBand !== false && targetLv > 0) {
      H.levelMin = Math.max(1, targetLv - 4);
      H.levelMax = targetLv + 4;
    } else {
      H.levelMin = 0;
      H.levelMax = 0;
    }

    H.classes = {
      normal: true,
      champion: true,
      giant: true,
      giantParty: false,
      party: false,
      elite: false,
      unique: false,
      titan: false,
    };

    const M = Settings.profile.macro;
    M.normalAttack = true;
    M.fallbackToNormal = true;

    const P = H.pickup;
    P.enabled = true;
    P.soxOnly = false;
    P.gold = true;
    P.equipment = true;
    P.elixirs = true;
    P.powders = true;
    P.magicStones = true;
    P.attrStones = true;
    P.alchemy = true;
    P.potions = true;
    P.others = true;
    P.collector = Loot.pet() ? 'pet' : 'character';

    if (typeof Town !== 'undefined') {
      const T = Town.cfg();
      const hereTown = Town.detect ? Town.detect(pose) : null;
      if (hereTown) {
        Town.fill(hereTown, true, pose);
      } else if (!T.arrival && typeof TOWN_TABLE !== 'undefined') {
        const nearSpot = this.townOfPoint(H.center);
        const townEntry = nearSpot ? TOWN_TABLE.find(t => t.key === nearSpot.key) : null;
        if (townEntry) Town.fill(townEntry, true, townEntry.arrival);
      }
      T.enabled = true;
      T.sellBag = opts.sellGear !== false;
      T.storeSox = true;
      T.broken = true;
      T.petFull = true;
      T.revive = true;
      T.returnBy = 'reverse';
    }

    Settings.saveProfile();
    UI.draw();
    // Mobile fork: Monster hunt saves the spot here and does its own travel.
    if (opts.noTravel) return { ok: true, message: 'Hunting spot saved.' };
    Settings.profile.monsterHunt = null; // a plain farm spot is not a monster hunt
    if (typeof RunIntent !== 'undefined') RunIntent.set(true);

    const d = dist2D(pose, H.center);
    if (Number.isFinite(d) && d <= 450) {
      Hunt.start();
      return {
        ok: true,
        message: mobName ? `Farming ${mobName} here.` : 'Gold farming started at spot.',
      };
    }
    WalkBack.start(true);
    return {
      ok: true,
      message: mobName ? `Walking to spot to farm ${mobName}.` : 'Walking/teleporting to spot and starting gold farm.',
    };
  },

  farmHereForMob(mobName = '', sellGear = true) {
    if (!World.inWorld()) return { ok: false, message: 'Enter the game world first.' };
    if (World.isDead && World.isDead()) return { ok: false, message: 'Character is dead; revive first.' };
    const pose = World.pose();
    if (!pose) return { ok: false, message: 'Character position not ready yet.' };

    const cleanName = String(mobName || '').trim();
    let spot = { regionId: pose.regionId, x: pose.x, y: pose.y || 0, z: pose.z };
    let matchedNearby = false;

    if (cleanName && World.ents) {
      const lower = cleanName.toLowerCase();
      let bestD = Infinity;
      for (const e of World.ents.values()) {
        if (!isAttackableMob(e)) continue;
        if (!String(e.name || '').toLowerCase().includes(lower)) continue;
        const d = dist2D(pose, e);
        if (Number.isFinite(d) && d < bestD) {
          bestD = d;
          spot = { regionId: e.regionId, x: e.x, y: e.y || 0, z: e.z };
          matchedNearby = true;
        }
      }
    }

    if (!matchedNearby && typeof Town !== 'undefined' && Town.detect && Town.detect(pose)) {
      return {
        ok: false,
        message: 'You are standing in town. Pick a Lower-Level Spot first to walk out.',
      };
    }

    return this.startGoldFarm({
      regionId: spot.regionId,
      x: spot.x,
      y: spot.y,
      z: spot.z,
      targetLevel: 0,
      mobName: cleanName,
      sellGear,
      limitLevelBand: false,
    });
  },

  goToTown() {
    if (!World.inWorld()) return { ok: false, message: 'Enter the game world first.' };
    if (World.isDead && World.isDead()) return { ok: false, message: 'Character is dead; revive first.' };
    if (typeof Town === 'undefined') return { ok: false, message: 'Town module unavailable.' };

    const pose = World.pose();
    if (!Town.cfg().arrival && typeof TOWN_TABLE !== 'undefined') {
      const town = (pose && Town.detect ? Town.detect(pose) : null) || TOWN_TABLE[0];
      if (town) Town.fill(town, true, pose || town.arrival);
    }
    Town.cfg().enabled = true;
    // Town.begin() is NIX's trip entry (Town.start never existed, so this button used to throw).
    if (Town.trip) return { ok: true, message: 'A town trip is already under way.' };
    Town.begin();
    return Town.trip ? { ok: true, message: 'Starting town trip.' } : { ok: false, message: Town.message || 'The town trip could not start.' };
  },

  stop() {
    userStop();
    return { ok: true, message: 'Bot stopped.' };
  },
};
