package dev.tln.guardian;

import static dev.tln.guardian.IronSettings.Skill.*;

import dev.tln.guardian.IronSettings.Skill;
import java.util.*;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Iron golem combat brain.
 *
 * <p>Drives a staged skill rotation (last stand → guard → taunt → slam → punch → pull → charge →
 * wave) selected from the golem's health phase, plus pursuit, adaptive damage reduction, ranged
 * retaliation tracking, out-of-combat repair and a home leash. All persistent values live in the
 * golem's persistent NBT (prefixed) so they survive chunk unloads; transient cast/charge state
 * lives in the {@link State} map and is rebuilt after a reload.
 *
 * <p>Skill execution is deliberately split from balance math: pure thresholds live in {@link
 * IronBalance} (unit-tested without a game runtime) and geometry lives in {@link SkillRange}.
 */
final class IronCombat {
  /** NBT key prefix for every persistent value this class writes. */
  private static final String PREFIX = "guardian_combat_ai.iron2.";

  // Entity-type tag filters loaded from data packs.
  private static final TagKey<EntityType<?>> EXTRA =
      TagKey.create(Registries.ENTITY_TYPE, Combat.id("extra_hostile"));
  private static final TagKey<EntityType<?>> IMMUNE =
      TagKey.create(Registries.ENTITY_TYPE, Combat.id("skill_immune"));
  private static final TagKey<EntityType<?>> CONTROL_IMMUNE =
      TagKey.create(Registries.ENTITY_TYPE, Combat.id("control_immune"));
  private static final TagKey<DamageType> RANGED =
      TagKey.create(Registries.DAMAGE_TYPE, Combat.id("ranged_damage"));

  /** Per-golem transient state, dropped when the entity unloads. */
  private static final Map<IronGolem, State> STATES = new WeakHashMap<>();

  /** Active taunts: victim -> the golem holding aggro and the target to restore afterwards. */
  private static final Map<Mob, Taunt> TAUNTS = new WeakHashMap<>();

  /** Marks the currently resolving melee hit so damage events can distinguish it. */
  private static final ThreadLocal<Strike> STRIKE = new ThreadLocal<>();

  /** One in-flight skill hit, used to apply punch armor penetration. */
  private record Strike(IronGolem attacker, LivingEntity victim, Skill skill) {}

  /** A skill waiting to resolve after its wind-up delay. */
  private record Cast(Skill skill, UUID target, long due) {}

  /** A taunt that should release the victim when it expires or leaves range. */
  private record Taunt(UUID guardian, UUID original, long end) {}

  /** Transient AI bookkeeping for a single iron golem. */
  private static final class State {
    Cast cast;
    UUID pursuit, chargeTarget, rangedAttacker;
    Vec3 lastPos, chargePrevious;
    double chargeDistance;
    long chaseStart,
        lastCombat,
        chargeEnd,
        chargeCheck,
        lockUntil,
        lastMove,
        lastHit,
        nextRepair,
        nextScan;
    int adapt, rangedStacks;
    Vec3 progress;
    int stalled;
    boolean returning;
    final Set<UUID> charged = new HashSet<>();
  }

  private static boolean enabled(IronGolem g) {
    return !g.getPersistentData().getBoolean("villager_defense_ai.temporary_golem")
        && Settings.ENABLED.get()
        && Settings.IRON.get()
        && g.isAlive()
        && !g.isNoAi();
  }

  private static CompoundTag nbt(IronGolem g) {
    return g.getPersistentData();
  }

  private static long now(IronGolem g) {
    return g.level().getGameTime();
  }

  private static long until(IronGolem g, String k) {
    return nbt(g).getLong(PREFIX + k);
  }

  private static void put(IronGolem g, String k, long v) {
    nbt(g).putLong(PREFIX + k, v);
  }

  private static boolean ready(IronGolem g, Skill k) {
    return IronSettings.SKILLS.get(k).enabled().get() && now(g) >= until(g, k.name());
  }

  private static double range(Skill k) {
    return IronSettings.SKILLS.get(k).range().get();
  }

  private static double healthFraction(IronGolem g) {
    return g.getHealth() / g.getMaxHealth();
  }

  /** Cooldown multiplier for the current health phase (see {@link IronBalance}). */
  private static double cooldownScale(IronGolem g) {
    return IronBalance.cooldownScale(g.getHealth(), g.getMaxHealth(), IronSettings.LOW_HP.get());
  }

  private static boolean boss(LivingEntity t) {
    return t instanceof EnderDragon || t instanceof WitherBoss;
  }

  /** Whether control effects may be applied to {@code t} (bosses and tagged types are immune). */
  private static boolean control(LivingEntity t) {
    return !boss(t) && !t.getType().is(CONTROL_IMMUNE);
  }

  private static Vec3 home(IronGolem g) {
    return Combat.home(g);
  }

  static void clear(Mob m) {
    if (m instanceof IronGolem g) {
      STATES.remove(g);
      mod(g, Attributes.MOVEMENT_SPEED, "pursuit", 0);
    }
  }

  private static boolean valid(IronGolem g, LivingEntity t) {
    if (t == null
        || t == g
        || !t.isAlive()
        || t.isRemoved()
        || t.level() != g.level()
        || Combat.ally(g, t)) return false;
    if (boss(t)) {
      if (!IronSettings.BOSS_DAMAGE.get()) return false;
    } else if (t.getType().is(IMMUNE)) return false;
    if (!(t instanceof Enemy) && !t.getType().is(EXTRA) && !boss(t)) return false;
    if (t instanceof Creeper && !IronSettings.CREEPER.get()) return false;
    if (t instanceof NeutralMob
        && g.getTarget() != t
        && !(t instanceof Mob m && (m.getTarget() == g || Combat.ally(g, m.getTarget()))))
      return false;
    return g.canAttack(t) && t.position().distanceToSqr(home(g)) <= sq(IronSettings.LEASH.get());
  }

  private static double sq(double x) {
    return x * x;
  }

  private static boolean visible(IronGolem g, LivingEntity t, double r) {
    return valid(g, t) && SkillRange.point(g.position(), t.position(), r) && g.hasLineOfSight(t);
  }

  private static List<LivingEntity> enemies(IronGolem g, double r) {
    return g
        .level()
        .getEntitiesOfClass(
            LivingEntity.class, g.getBoundingBox().inflate(r), t -> visible(g, t, r))
        .stream()
        .sorted(Comparator.comparingDouble(g::distanceToSqr))
        .limit(Settings.MAX_TARGETS.get())
        .toList();
  }

  private static List<LivingEntity> groundEnemies(IronGolem g, double r, Skill k) {
    return g
        .level()
        .getEntitiesOfClass(
            LivingEntity.class,
            g.getBoundingBox().inflate(r, SkillRange.GROUND_HEIGHT, r),
            t ->
                valid(g, t)
                    && SkillRange.ground(g, t, r, SkillRange.height(k))
                    && g.hasLineOfSight(t)
                    && ((k != SLAM && k != LAST) || SkillRange.groundClear(g, t)))
        .stream()
        .sorted(Comparator.comparingDouble(g::distanceToSqr))
        .limit(Settings.MAX_TARGETS.get())
        .toList();
  }

  // --- Attribute helpers -------------------------------------------------
  // Each of these snapshots the vanilla base value once (under "original.<key>") so reset() can
  // restore it, and installs/updates a transient modifier under the module namespace otherwise.

  private static void base(IronGolem g, Holder<Attribute> a, String key, double v) {
    AttributeInstance i = g.getAttribute(a);
    if (i == null) return;
    if (!nbt(g).contains(PREFIX + "original." + key))
      nbt(g).putDouble(PREFIX + "original." + key, i.getBaseValue());
    if (Math.abs(i.getBaseValue() - v) > 1e-6) i.setBaseValue(v);
  }

  private static void restore(IronGolem g, Holder<Attribute> a, String key) {
    AttributeInstance i = g.getAttribute(a);
    String k = PREFIX + "original." + key;
    if (i != null && nbt(g).contains(k)) {
      i.setBaseValue(nbt(g).getDouble(k));
      nbt(g).remove(k);
    }
  }

  private static void mod(IronGolem g, Holder<Attribute> a, String key, double v) {
    AttributeInstance i = g.getAttribute(a);
    if (i == null) return;
    ResourceLocation id = Combat.id(key);
    AttributeModifier old = i.getModifier(id);
    if (old != null && Math.abs(old.amount() - v) < 1e-6) return;
    if (old != null) i.removeModifier(id);
    if (v != 0)
      i.addTransientModifier(
          new AttributeModifier(id, v, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
  }

  private static void attributes(IronGolem g) {
    float before = g.getMaxHealth(), old = g.getHealth();
    boolean changed =
        g.getAttribute(Attributes.MAX_HEALTH).getBaseValue() != IronSettings.HEALTH.get();
    base(g, Attributes.MAX_HEALTH, "health", IronSettings.HEALTH.get());
    if (changed && before > 0)
      g.setHealth(IronBalance.migrateHealth(old, before, g.getMaxHealth()));
    base(
        g,
        Attributes.ARMOR,
        "armor",
        IronBalance.armor(
            g.getHealth(),
            IronSettings.LOW_HP.get(),
            IronSettings.ARMOR.get(),
            IronSettings.LOW_ARMOR.get()));
    base(g, Attributes.ARMOR_TOUGHNESS, "toughness", IronSettings.TOUGHNESS.get());
    base(g, Attributes.MOVEMENT_SPEED, "speed", IronSettings.SPEED.get());
    base(g, Attributes.FOLLOW_RANGE, "follow", IronSettings.FOLLOW.get());
    base(g, Attributes.KNOCKBACK_RESISTANCE, "knockback", 1);
    mod(
        g,
        Attributes.ATTACK_DAMAGE,
        "awakening",
        g.getHealth() <= IronSettings.LOW_HP.get() ? .3 : 0);
  }

  private static void reset(IronGolem g) {
    float old = g.getHealth(), max = g.getMaxHealth();
    restore(g, Attributes.MAX_HEALTH, "health");
    if (max != g.getMaxHealth() && max > 0 && g.isAlive())
      g.setHealth(old / max * g.getMaxHealth());
    restore(g, Attributes.ARMOR, "armor");
    restore(g, Attributes.ARMOR_TOUGHNESS, "toughness");
    restore(g, Attributes.MOVEMENT_SPEED, "speed");
    restore(g, Attributes.FOLLOW_RANGE, "follow");
    restore(g, Attributes.KNOCKBACK_RESISTANCE, "knockback");
    mod(g, Attributes.MOVEMENT_SPEED, "pursuit", 0);
    mod(g, Attributes.ATTACK_DAMAGE, "awakening", 0);
    nbt(g).remove(PREFIX + "awakened");
    STATES.remove(g);
  }

  static void leave(EntityLeaveLevelEvent e) {
    if (e.getLevel() instanceof ServerLevel) {
      if (e.getEntity() instanceof IronGolem g) STATES.remove(g);
      if (e.getEntity() instanceof Mob m) TAUNTS.remove(m);
    }
  }

  // --- Main AI tick ------------------------------------------------------

  static void tick(IronGolem g, ServerLevel l) {
    if (!g.isAlive() || g.getPersistentData().getBoolean("villager_defense_ai.temporary_golem"))
      return;
    if (!enabled(g)) {
      reset(g);
      return;
    }
    long t = now(g);
    attributes(g);
    // Awakening flourish: fire once the first time health drops into the lowest phase, and re-arm
    // after a real recovery so a golem that is fully healed can awaken again later.
    if (g.getHealth() <= IronSettings.LOW_HP.get()) {
      if (!nbt(g).getBoolean(PREFIX + "awakened")) {
        nbt(g).putBoolean(PREFIX + "awakened", true);
        SkillVisuals.ironAwaken(l, g);
        Combat.sound(l, g, SoundEvents.ANVIL_LAND, 1.2f, .6f);
      }
    } else if (g.getHealth() > IronSettings.LOW_HP.get() * 1.5) {
      nbt(g).remove(PREFIX + "awakened");
    }
    if (Math.floorMod(t + g.getId(), 10) == 0 && t < until(g, "guardActive"))
      SkillVisuals.guardPulse(l, g);
    if (!Combat.anchor(g)) {
      clear(g);
      return;
    }
    State s =
        STATES.computeIfAbsent(
            g,
            k -> {
              State fresh = new State();
              fresh.lastCombat = now(g);
              return fresh;
            });
    if (IronSettings.CONTROL_IMMUNE.get() && t % 5 == 0) {
      g.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
      g.removeEffect(MobEffects.POISON);
    }

    // Home leash: never teleport, just walk back inside the radius before resuming combat.
    double leash = IronSettings.LEASH.get();
    if (g.position().distanceToSqr(home(g)) > sq(leash)) s.returning = true;
    if (s.returning) {
      s.cast = null;
      if (s.chargeTarget != null) finishCharge(g, s);
      mod(g, Attributes.MOVEMENT_SPEED, "pursuit", 0);
      g.setTarget(null);
      if (g.position().distanceToSqr(home(g)) <= sq(Math.min(8, leash / 2))) s.returning = false;
      else if (t % 10 == 0) g.getNavigation().moveTo(home(g).x, home(g).y, home(g).z, 1.0);
      return;
    }

    // Drop a target that has wandered outside the leash (players are handled below).
    LivingEntity target = g.getTarget();
    if (target != null
        && !(target instanceof Player)
        && target.position().distanceToSqr(home(g)) > sq(leash)) {
      g.setTarget(null);
      g.getNavigation().stop();
      target = g.getTarget();
    }
    boolean fighting = valid(g, target);

    // Never fight players: vanilla retaliation is left untouched, but custom skills stop here.
    if (target instanceof Player) {
      s.cast = null;
      if (s.chargeTarget != null) finishCharge(g, s);
      s.pursuit = null;
      mod(g, Attributes.MOVEMENT_SPEED, "pursuit", 0);
      return;
    }

    if (fighting) s.lastCombat = t;
    else if (t - s.lastCombat >= 600 && t - until(g, "lastDamage") >= 600) {
      s.adapt = 0;
      s.rangedStacks = 0;
      s.rangedAttacker = null;
      if (IronSettings.REPAIR.get() && t >= s.nextRepair) {
        g.heal(2);
        s.nextRepair = t + 100;
      }
    }

    // Advance a pending cast, or keep showing its wind-up visuals.
    if (s.cast != null) {
      Cast c = s.cast;
      if (t >= c.due()) {
        s.cast = null;
        if (t <= c.due() + 2) resolve(g, l, s, c);
      } else if (t % 4 == 0) SkillVisuals.ironCast(l, g, c.skill(), Combat.entity(l, c.target()));
    }

    // An in-progress charge owns the tick until it finishes.
    if (s.chargeTarget != null) {
      chargeTick(g, l, s);
      if (s.chargeTarget != null) return;
    }

    // Target re-selection on a fixed scan cadence.
    if (Math.floorMod(t + g.getId(), Settings.SCAN_INTERVAL.get()) != 0) return;
    if ((!fighting || t >= s.lockUntil) && t >= s.nextScan) {
      s.nextScan = t + (fighting ? 20 : 40);
      LivingEntity best = choose(g, l, s, target);
      if (best != null && best != target) {
        g.setTarget(best);
        target = g.getTarget();
        s.lockUntil = t + 100;
      }
    }

    fighting = valid(g, target);
    if (!fighting) {
      s.pursuit = null;
      s.progress = null;
      s.stalled = 0;
      mod(g, Attributes.MOVEMENT_SPEED, "pursuit", t < until(g, "guardActive") ? -.3 : 0);
      return;
    }

    pursuit(g, s, target);
    if (s.cast != null || t < until(g, "global")) return;

    // Skill priority chain. Each branch is gated by its cooldown, health phase and geometry.
    if (ready(g, LAST) && healthFraction(g) <= .15) {
      begin(g, l, s, LAST, null, 0);
    } else if (ready(g, GUARD)
        && healthFraction(g) <= .4
        && (!groundEnemies(g, range(GUARD), GUARD).isEmpty())) {
      begin(g, l, s, GUARD, null, 0);
    } else if (ready(g, TAUNT)
        && groundEnemies(g, range(TAUNT), TAUNT).stream()
            .anyMatch(
                e ->
                    e instanceof Mob m
                        && control(m)
                        && Combat.ally(g, m.getTarget())
                        && m.getTarget() != g)) {
      begin(g, l, s, TAUNT, null, 10);
    } else if (ready(g, SLAM) && groundEnemies(g, range(SLAM), SLAM).size() >= 3) {
      begin(g, l, s, SLAM, null, 12);
    } else if (ready(g, PUNCH)
        && visible(g, target, range(PUNCH))
        && SkillRange.nearMelee(g, target, range(PUNCH))) {
      begin(g, l, s, PUNCH, target, 16);
    } else if (ready(g, PULL)
        && valid(g, target)
        && SkillRange.ground(g, target, range(PULL), SkillRange.height(PULL))
        && g.hasLineOfSight(target)
        && control(target)
        && g.distanceToSqr(target) > sq(4)) {
      begin(g, l, s, PULL, null, 10);
    } else if (ready(g, CHARGE)
        && visible(g, target, range(CHARGE))
        && SkillRange.chargeTarget(g, target, range(CHARGE))
        && g.distanceToSqr(target) >= sq(8)
        && IronSettings.PURSUIT.get()
        && !g.getNavigation().isDone()) {
      begin(g, l, s, CHARGE, target, 10);
    } else if (ready(g, WAVE)
        && visible(g, target, range(WAVE))
        && SkillRange.point(SkillRange.center(g), SkillRange.center(target), range(WAVE))
        && SkillRange.clear(g, SkillRange.center(g), SkillRange.center(target))
        && g.distanceToSqr(target) > sq(4)) {
      begin(g, l, s, WAVE, target, 8);
    }
  }

  /** Picks the next target, prioritising ranged attackers, allies under fire and shared targets. */
  private static LivingEntity choose(IronGolem g, ServerLevel l, State s, LivingEntity current) {
    if (!Settings.COOPERATE.get()) return valid(g, current) ? current : null;
    if (now(g) - s.lastHit < 200) {
      LivingEntity ranged = Combat.entity(l, s.rangedAttacker);
      if (visible(g, ranged, IronSettings.FOLLOW.get())) return ranged;
    }
    var nearby = enemies(g, Math.min(12, IronSettings.FOLLOW.get()));
    for (LivingEntity e : nearby) if (Combat.focused(e)) return e;
    for (LivingEntity e : nearby)
      if (e instanceof Mob m && Combat.ally(g, m.getTarget())) return e;
    if (valid(g, current)) return current;
    // Spread out: when picking a fresh victim, prefer one no sibling guardian is already fighting.
    for (LivingEntity e : nearby) if (!Combat.contested(g, e)) return e;
    for (Mob a :
        l.getEntitiesOfClass(
            Mob.class, g.getBoundingBox().inflate(12), m -> m != g && m instanceof AbstractGolem))
      if (visible(g, a.getTarget(), IronSettings.FOLLOW.get())) return a.getTarget();
    var list = enemies(g, IronSettings.FOLLOW.get());
    return list.isEmpty() ? null : list.getFirst();
  }

  /** Pursues the target, ramping speed over time and falling back to predicted/strafe motion. */
  private static void pursuit(IronGolem g, State s, LivingEntity t) {
    long now = now(g);
    if (!t.getUUID().equals(s.pursuit)) {
      s.pursuit = t.getUUID();
      s.chaseStart = now;
      s.lockUntil = now + 100;
      s.progress = null;
      s.stalled = 0;
    }
    if (g.distanceToSqr(t) <= sq(4)) s.chaseStart = now;
    double speed =
        IronSettings.PURSUIT.get()
            ? IronBalance.pursuitBonus(
                now - s.chaseStart, IronSettings.SPEED.get(), IronSettings.MAX_SPEED.get())
            : 0;
    if (now < until(g, "guardActive")) speed = (1 + speed) * .7 - 1;
    mod(g, Attributes.MOVEMENT_SPEED, "pursuit", speed);
    if (IronSettings.PURSUIT.get() && g.distanceToSqr(t) > sq(4) && now - s.lastMove >= 10) {
      s.lastMove = now;
      Vec3 pos = g.position();
      s.stalled = s.progress != null && s.progress.distanceToSqr(pos) < .09 ? s.stalled + 1 : 0;
      s.progress = pos;
      if (s.stalled < 2 && !g.getNavigation().isDone()) return;
      Vec3 v = t.getDeltaMovement();
      Vec3 predicted = t.position().add(v.x * 6, 0, v.z * 6);
      if (predicted.distanceToSqr(home(g)) <= sq(IronSettings.LEASH.get())
          && g.hasLineOfSight(t)
          && g.getNavigation().moveTo(predicted.x, predicted.y, predicted.z, 1)) return;
      if (g.getNavigation().moveTo(t, 1)) return;
      if (s.stalled >= 2) {
        Vec3 side = LandRandomPos.getPosTowards(g, 8, 4, t.position());
        if (side != null && side.distanceToSqr(home(g)) <= sq(IronSettings.LEASH.get()))
          g.getNavigation().moveTo(side.x, side.y, side.z, 1);
      }
    }
  }

  /**
   * Starts a skill: writes cooldowns and either resolves immediately (no wind-up) or queues a cast.
   */
  private static void begin(
      IronGolem g, ServerLevel l, State s, Skill k, LivingEntity target, int delay) {
    long now = now(g);
    int cd = (int) Math.ceil(IronSettings.SKILLS.get(k).cd().get() * cooldownScale(g));
    put(g, k.name(), now + Math.max(cd, delay + IronSettings.GLOBAL.get()));
    put(g, "global", now + delay + IronSettings.GLOBAL.get());
    SkillVisuals.ironCast(l, g, k, target);
    if (target != null) Combat.glow(target, delay + 60);
    if (delay > 0 && (k == SLAM || k == WAVE || k == CHARGE || k == LAST))
      Combat.warn(l, g.position(), "Iron Golem: " + k + " incoming");
    Cast c = new Cast(k, target == null ? null : target.getUUID(), now + delay);
    if (delay == 0) resolve(g, l, s, c);
    else s.cast = c;
  }

  /** Applies a cast's effect: damage, control, pull, taunt, guard window or last stand. */
  private static void resolve(IronGolem g, ServerLevel l, State s, Cast c) {
    Skill k = c.skill();
    if (!IronSettings.SKILLS.get(k).enabled().get()) return;
    LivingEntity target = Combat.entity(l, c.target());
    double r = range(k);
    if ((k == PUNCH || k == CHARGE || k == WAVE) && !visible(g, target, r)) return;
    if (k == WAVE
        && (!SkillRange.point(SkillRange.center(g), SkillRange.center(target), r)
            || !SkillRange.clear(g, SkillRange.center(g), SkillRange.center(target)))) return;
    switch (k) {
      case PUNCH -> {
        if (visible(g, target, r) && SkillRange.nearMelee(g, target, r))
          hit(g, target, k, 0, 0, 1.5, .45);
      }
      case SLAM -> {
        for (var e : groundEnemies(g, r, k)) hit(g, e, k, 60, 0, 1.1, .5);
      }
      case CHARGE -> {
        if (visible(g, target, r)
            && SkillRange.chargeTarget(g, target, r)
            && IronSettings.PURSUIT.get()) {
          s.chargeTarget = target.getUUID();
          s.chargeEnd = now(g) + 60;
          s.chargeCheck = now(g) + 10;
          s.lastPos = g.position();
          s.chargePrevious = g.position();
          s.chargeDistance = 0;
          s.charged.clear();
          if (!g.getNavigation().moveTo(target, 1)) finishCharge(g, s);
        }
      }
      case PULL -> {
        boolean pulled = false;
        for (var e : groundEnemies(g, r, k))
          if (control(e)) {
            Vec3 d = g.position().subtract(e.position());
            if (d.horizontalDistanceSqr() > .25) {
              e.push(d.normalize().x * 1.15, .08, d.normalize().z * 1.15);
              e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 2), g);
              pulled = true;
            }
          }
        // Successfully dragging someone in opens a short window for a boosted follow-up punch.
        if (pulled) put(g, "pullWindow", now(g) + 40);
      }
      case WAVE -> {
        if (visible(g, target, r)) {
          Vec3 start = SkillRange.center(g), end = SkillRange.center(target);
          if (SkillRange.point(start, end, r) && SkillRange.clear(g, start, end))
            for (var e : enemies(g, r)) {
              if (SkillRange.segment(start, end, SkillRange.center(e), SkillRange.WAVE_WIDTH)
                  && SkillRange.clear(g, start, SkillRange.center(e))) hit(g, e, k, 80, 1, 0, 0);
            }
        }
      }
      case TAUNT -> {
        for (var e : groundEnemies(g, r, k))
          if (e instanceof Mob m
              && control(m)
              && !TAUNTS.containsKey(m)
              && m.canAttack(g)
              && m.getTarget() != g) {
            LivingEntity old = m.getTarget();
            m.setTarget(g);
            if (m.getTarget() == g) {
              TAUNTS.put(
                  m, new Taunt(g.getUUID(), old == null ? null : old.getUUID(), now(g) + 120));
              // Broadcast the taunt victim so other golems (including snow) focus it too.
              Combat.focus(m, now(g) + 120);
            }
          }
      }
      case GUARD -> {
        put(g, "guardActive", now(g) + IronSettings.GUARD_TICKS.get());
      }
      case LAST -> {
        g.heal((float) (g.getMaxHealth() * IronSettings.LAST_HEAL.get()));
        attributes(g);
        g.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 1));
        for (var e : groundEnemies(g, r, k)) hit(g, e, k, 60, 1, 1.4, .35);
      }
    }
    SkillVisuals.ironRelease(l, g, k, target, r);
  }

  /** Moves an active charge each tick, sweeping for hits and enforcing the travel budget. */
  private static void chargeTick(IronGolem g, ServerLevel l, State s) {
    LivingEntity target = Combat.entity(l, s.chargeTarget);
    long t = now(g);
    if (!IronSettings.PURSUIT.get()
        || !visible(g, target, range(CHARGE))
        || !SkillRange.chargeTarget(g, target, range(CHARGE))
        || t >= s.chargeEnd
        || g.horizontalCollision
        || g.position().distanceToSqr(home(g)) > sq(IronSettings.LEASH.get())
        || (t >= s.chargeCheck && s.lastPos.distanceToSqr(g.position()) < .04)) {
      finishCharge(g, s);
      return;
    }
    double boost = Math.max(0, IronSettings.MAX_SPEED.get() / IronSettings.SPEED.get() - 1);
    if (t < until(g, "guardActive")) boost = (1 + boost) * .7 - 1;
    mod(g, Attributes.MOVEMENT_SPEED, "pursuit", boost);
    if (t % 5 == 0) Combat.particle(l, g, Combat.ironFx(CHARGE), 4, .3);
    if (t % 5 == 0 && !g.getNavigation().moveTo(target, 1)) {
      finishCharge(g, s);
      return;
    }
    if (t >= s.chargeCheck) {
      s.lastPos = g.position();
      s.chargeCheck = t + 10;
    }
    Vec3 from = s.chargePrevious == null ? g.position() : s.chargePrevious, to = g.position();
    double step = from.distanceTo(to);
    if (!RangeRules.withinBudget(s.chargeDistance, step, range(CHARGE))) {
      finishCharge(g, s);
      return;
    }
    s.chargeDistance += step;
    s.chargePrevious = to;
    Vec3 motion = to.subtract(from).multiply(1, 0, 1);
    Vec3 front =
        to.add(
            motion.normalize().scale(Math.min(1.5, Math.max(0, range(CHARGE) - s.chargeDistance))));
    for (var e :
        l.getEntitiesOfClass(
            LivingEntity.class,
            new AABB(from, front)
                .inflate(
                    SkillRange.CHARGE_WIDTH, SkillRange.CHARGE_HEIGHT, SkillRange.CHARGE_WIDTH),
            q ->
                motion.lengthSqr() > 1e-8
                    && valid(g, q)
                    && (SkillRange.sweep(from, to, q) || SkillRange.sweep(to, front, q))
                    && g.hasLineOfSight(q)
                    && SkillRange.clear(g, from.add(0, .8, 0), SkillRange.center(q)))) {
      if (s.charged.size() >= Settings.MAX_TARGETS.get()) break;
      if (s.charged.add(e.getUUID())) hit(g, e, CHARGE, 40, 0, 1.1, 0);
    }
    if (s.charged.contains(target.getUUID()) || s.chargeDistance >= range(CHARGE))
      finishCharge(g, s);
  }

  private static void finishCharge(IronGolem g, State s) {
    s.chargeTarget = null;
    s.chargePrevious = null;
    s.chargeDistance = 0;
    s.charged.clear();
    put(g, "global", now(g) + IronSettings.GLOBAL.get());
    mod(g, Attributes.MOVEMENT_SPEED, "pursuit", 0);
  }

  /**
   * Deals a skill hit and applies its slow/knockback/lift; punch ignores part of armor. Damage
   * scales smoothly with the golem's health phase, is boosted when a punch lands inside the pull
   * window, and is multiplied when the victim was frozen (then shatters the ice).
   */
  private static void hit(
      IronGolem g, LivingEntity e, Skill k, int slow, int amp, double kb, double lift) {
    if (!valid(g, e)) return;
    double damage =
        IronSettings.SKILLS.get(k).damage().get()
            * IronBalance.damageScale(
                g.getHealth(), g.getMaxHealth(), IronSettings.LOW_HP.get());
    if (k == PUNCH && now(g) <= until(g, "pullWindow")) damage *= IronSettings.PULL_COMBO.get();
    if (SnowCombat.shatter(e)) damage *= IronSettings.SHATTER.get();
    damage *= Combat.comboMultiplier(e, g.getUUID(), Settings.COMBO.get());
    Combat.markHit(e, g.getUUID(), now(g));
    Strike previous = STRIKE.get();
    boolean landed;
    STRIKE.set(new Strike(g, e, k));
    try {
      landed = damage == 0 || e.hurt(g.damageSources().mobAttack(g), (float) damage);
    } finally {
      if (previous == null) STRIKE.remove();
      else STRIKE.set(previous);
    }
    if (landed && g.level() instanceof ServerLevel level)
      Combat.particle(level, e, Combat.ironFx(k), 8, .35);
    if (!landed || !valid(g, e) || !control(e)) return;
    if (slow > 0) e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, slow, amp), g);
    if (kb > 0) e.knockback(kb, g.getX() - e.getX(), g.getZ() - e.getZ());
    if (lift > 0) e.push(0, lift, 0);
  }

  /** Re-asserts an active taunt each tick, releasing it when it expires or the victim escapes. */
  static void tauntTick(EntityTickEvent.Post e) {
    if (!(e.getEntity() instanceof Mob m) || !(m.level() instanceof ServerLevel l)) return;
    Taunt a = TAUNTS.get(m);
    if (a == null) return;
    LivingEntity entity = Combat.entity(l, a.guardian());
    if (!(entity instanceof IronGolem g)
        || !enabled(g)
        || !control(m)
        || !valid(g, m)
        || !SkillRange.ground(g, m, range(TAUNT), SkillRange.height(TAUNT))
        || !g.hasLineOfSight(m)
        || l.getGameTime() >= a.end()
        || !IronSettings.SKILLS.get(TAUNT).enabled().get()) {
      TAUNTS.remove(m);
      if (m.getTarget() == entity) {
        LivingEntity old = Combat.entity(l, a.original());
        m.setTarget(old != null && old.isAlive() && m.canAttack(old) ? old : null);
      }
      return;
    }
    if (l.getGameTime() % 10 == 0 && m.getTarget() != g) m.setTarget(g);
  }

  private static boolean ranged(LivingIncomingDamageEvent e) {
    return e.getSource().is(DamageTypeTags.IS_PROJECTILE)
        || e.getSource().is(RANGED)
        || e.getSource().getDirectEntity() instanceof Projectile;
  }

  /** Stacks adaptive, guard and ranged mitigation into a single capped damage multiplier. */
  static void incomingDamage(LivingIncomingDamageEvent e) {
    if (e.isCanceled()) return;
    Strike strike = STRIKE.get();
    if (strike != null
        && strike.victim() == e.getEntity()
        && strike.attacker() == e.getSource().getEntity()
        && strike.skill() == PUNCH)
      e.addReductionModifier(
          DamageContainer.Reduction.ARMOR,
          (container, reduction) ->
              (float) (reduction * (1 - IronSettings.PUNCH_PENETRATION.get())));
    if (!(e.getEntity() instanceof IronGolem g)
        || !(g.level() instanceof ServerLevel l)
        || !enabled(g)
        || e.getAmount() <= 0) return;
    Combat.anchor(g);
    attributes(g);
    State s =
        STATES.computeIfAbsent(
            g,
            k -> {
              State fresh = new State();
              fresh.lastCombat = now(g);
              return fresh;
            });
    double adapt = 0, guard = 0, remote = 0;
    if (e.getSource().getEntity() != null) {
      if (IronSettings.ADAPT.get()) adapt = Math.min(IronSettings.ADAPT_MAX.get(), s.adapt * .02);
      if (now(g) < until(g, "guardActive") && IronSettings.SKILLS.get(GUARD).enabled().get())
        guard = IronSettings.GUARD_REDUCTION.get();
    }
    if (ranged(e)) {
      UUID a = e.getSource().getEntity() == null ? null : e.getSource().getEntity().getUUID();
      int count = a != null && a.equals(s.rangedAttacker) ? s.rangedStacks : 0;
      remote =
          IronBalance.rangedReduction(
              IronSettings.PROJECTILE_REDUCTION.get(), IronSettings.PROJECTILE_MAX.get(), count);
    }
    e.setAmount(
        (float)
            (e.getAmount()
                * IronBalance.remainingDamage(
                    adapt, guard, remote, IronSettings.REDUCTION_CAP.get())));
  }

  /** Tracks damage taken for adaptation/ranged stacks and rolls the melee stun chance. */
  static void damagePost(LivingDamageEvent.Post e) {
    if (e.getNewDamage() <= 0 || !(e.getEntity().level() instanceof ServerLevel l)) return;
    if (e.getEntity() instanceof IronGolem g && enabled(g)) {
      State s =
          STATES.computeIfAbsent(
              g,
              k -> {
                State fresh = new State();
                fresh.lastCombat = now(g);
                return fresh;
              });
      put(g, "lastDamage", now(g));
      s.lastCombat = now(g);
      if (e.getSource().getEntity() != null) {
        s.adapt = Math.min(25, s.adapt + 1);
        if (e.getSource().is(DamageTypeTags.IS_PROJECTILE)
            || e.getSource().is(RANGED)
            || e.getSource().getDirectEntity() instanceof Projectile) {
          UUID a = e.getSource().getEntity().getUUID();
          s.rangedStacks = a.equals(s.rangedAttacker) ? Math.min(18, s.rangedStacks + 1) : 1;
          s.rangedAttacker = a;
          s.lastHit = now(g);
          // Broadcast the shooter so nearby snow golems retaliate at it.
          if (Settings.COOPERATE.get()) Combat.focus(e.getSource().getEntity(), now(g) + 100);
        }
      }
      attributes(g);
    }
    if (STRIKE.get() == null
        && e.getSource().getEntity() instanceof IronGolem g
        && e.getSource().getDirectEntity() == g
        && enabled(g)
        && IronSettings.STUN.get()
        && valid(g, e.getEntity())
        && control(e.getEntity())
        && g.getRandom().nextFloat() < .2f) {
      e.getEntity().addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 4), g);
      e.getEntity().addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 20, 1), g);
    }
  }

  /** Human-readable state summary for the {@code /guardian} debug command. */
  static String describe(IronGolem g) {
    long t = now(g);
    double f = healthFraction(g);
    StringBuilder sb =
        new StringBuilder(
            String.format(
                "IronGolem %.0f/%.0f hp [%s]",
                g.getHealth(), g.getMaxHealth(), f <= .2 ? "awakened" : f <= .6 ? "low" : "steady"));
    sb.append(g.getTarget() != null ? " → " + g.getTarget().getName().getString() : " (idle)");
    for (Skill k : Skill.values()) {
      long left = until(g, k.name()) - t;
      if (left > 0) sb.append(' ').append(k).append(':').append(left);
    }
    return sb.toString();
  }
}
