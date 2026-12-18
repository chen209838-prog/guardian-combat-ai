package dev.tln.guardian;

import static dev.tln.guardian.SnowSettings.Skill.*;

import dev.tln.guardian.SnowSettings.Skill;
import java.util.*;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.*;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.event.entity.*;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * Snow golem combat brain.
 *
 * <p>Runs a ranged rotation (sniper / volley / burst / prison / shield / dodge / field / absolute
 * zero), keeps tactical distance, and — uniquely — heals nearby iron golems by landing normal
 * snowballs on them under a per-second budget. It also owns the snowball lifecycle: launch range
 * checks, freeze application/protection, ranged mitigation and environment-melt protection.
 *
 * <p>Balance math lives in {@link SnowBalance} and geometry in {@link SkillRange}, matching the
 * split used by {@link IronCombat}.
 */
final class SnowCombat {
  /** NBT key prefix for every persistent value this class writes. */
  private static final String PREFIX = "guardian_combat_ai.snow3.";

  private static final TagKey<EntityType<?>> EXTRA = tag("extra_hostile"),
      IMMUNE = tag("skill_immune"),
      CONTROL = tag("control_immune");
  private static final TagKey<DamageType> RANGED =
      TagKey.create(Registries.DAMAGE_TYPE, Combat.id("ranged_damage"));
  private static final ResourceLocation FREEZE = Combat.id("snow_freeze");
  private static final Map<SnowGolem, State> STATES = new WeakHashMap<>();

  /** Transient AI bookkeeping for a single snow golem. */
  private static final class State {
    UUID heal, volley, near, stackTarget;
    int shots, stacks;
    long volleyNext, lastCombat, nextRepair, nextScan, nextMove;
    Vec3 retreat;
    long retreatEnd;
    boolean returning;
  }

  private static TagKey<EntityType<?>> tag(String path) {
    return TagKey.create(Registries.ENTITY_TYPE, Combat.id(path));
  }

  private static boolean enabled(SnowGolem g) {
    return Settings.ENABLED.get() && Settings.SNOW.get() && g.isAlive() && !g.isNoAi();
  }

  private static CompoundTag nbt(Entity e) {
    return e.getPersistentData();
  }

  private static long now(Entity e) {
    return e.level().getGameTime();
  }

  private static long until(Entity e, String key) {
    return nbt(e).getLong(PREFIX + key);
  }

  private static void put(Entity e, String key, long time) {
    nbt(e).putLong(PREFIX + key, time);
  }

  private static double sq(double x) {
    return x * x;
  }

  private static boolean valid(SnowGolem g, LivingEntity t) {
    if (t == null
        || !t.isAlive()
        || t.isRemoved()
        || t.level() != g.level()
        || Combat.ally(g, t)
        || t.getType().is(IMMUNE)) return false;
    if (!(t instanceof Enemy) && !t.getType().is(EXTRA)) return false;
    if (t instanceof NeutralMob
        && g.getTarget() != t
        && !(t instanceof Mob m && m.getTarget() != null && Combat.ally(g, m.getTarget())))
      return false;
    return g.canAttack(t)
        && t.position().distanceToSqr(Combat.home(g)) <= sq(SnowSettings.LEASH.get());
  }

  private static boolean control(LivingEntity t) {
    return !(t instanceof EnderDragon) && !(t instanceof WitherBoss) && !t.getType().is(CONTROL);
  }

  private static boolean visible(SnowGolem g, LivingEntity t, double r) {
    return valid(g, t) && g.distanceToSqr(t) <= sq(r) && g.hasLineOfSight(t);
  }

  private static List<LivingEntity> enemies(SnowGolem g, double r) {
    return g
        .level()
        .getEntitiesOfClass(
            LivingEntity.class, g.getBoundingBox().inflate(r), t -> visible(g, t, r))
        .stream()
        .sorted(Comparator.comparingDouble(g::distanceToSqr))
        .limit(Settings.MAX_TARGETS.get())
        .toList();
  }

  private static List<LivingEntity> groundEnemies(SnowGolem g, double r, Skill k) {
    return g
        .level()
        .getEntitiesOfClass(
            LivingEntity.class,
            g.getBoundingBox().inflate(r, SkillRange.GROUND_HEIGHT, r),
            t ->
                valid(g, t)
                    && SkillRange.ground(g, t, r, SkillRange.height(k))
                    && g.hasLineOfSight(t)
                    && (k != FIELD || SkillRange.groundClear(g, t)))
        .stream()
        .sorted(Comparator.comparingDouble(g::distanceToSqr))
        .limit(Settings.MAX_TARGETS.get())
        .toList();
  }

  private static State state(SnowGolem g) {
    return STATES.computeIfAbsent(
        g,
        k -> {
          State s = new State();
          s.lastCombat = now(g);
          return s;
        });
  }

  // --- Attribute helpers (mirror IronCombat: snapshot once, restore on reset) ---

  private static void base(SnowGolem g, Holder<Attribute> a, String key, double v) {
    AttributeInstance i = g.getAttribute(a);
    if (i == null) return;
    String k = PREFIX + "original." + key;
    if (!nbt(g).contains(k)) nbt(g).putDouble(k, i.getBaseValue());
    if (Math.abs(i.getBaseValue() - v) > 1e-6) i.setBaseValue(v);
  }

  private static void restore(SnowGolem g, Holder<Attribute> a, String key) {
    AttributeInstance i = g.getAttribute(a);
    String k = PREFIX + "original." + key;
    if (i != null && nbt(g).contains(k)) {
      i.setBaseValue(nbt(g).getDouble(k));
      nbt(g).remove(k);
    }
  }

  /** Applies ({@code on=true}) or restores the module's base attributes, keeping health ratio. */
  private static void attributes(SnowGolem g, boolean on) {
    float hp = g.getHealth(), max = g.getMaxHealth();
    if (on) {
      base(g, Attributes.MAX_HEALTH, "hp", SnowSettings.HEALTH.get());
      base(g, Attributes.ARMOR, "armor", SnowSettings.ARMOR.get());
      base(g, Attributes.MOVEMENT_SPEED, "speed", SnowSettings.SPEED.get());
      base(g, Attributes.FOLLOW_RANGE, "follow", SnowSettings.FOLLOW.get());
      base(g, Attributes.KNOCKBACK_RESISTANCE, "kb", SnowSettings.KB.get());
    } else {
      restore(g, Attributes.MAX_HEALTH, "hp");
      restore(g, Attributes.ARMOR, "armor");
      restore(g, Attributes.MOVEMENT_SPEED, "speed");
      restore(g, Attributes.FOLLOW_RANGE, "follow");
      restore(g, Attributes.KNOCKBACK_RESISTANCE, "kb");
    }
    if (max != g.getMaxHealth() && max > 0 && g.isAlive())
      g.setHealth(Math.min(g.getMaxHealth(), hp / max * g.getMaxHealth()));
  }

  static void clear(Mob m) {
    if (m instanceof SnowGolem g) {
      STATES.remove(g);
      put(g, "fieldEnd", 0);
    }
  }

  static void leave(EntityLeaveLevelEvent e) {
    if (e.getEntity() instanceof SnowGolem g) STATES.remove(g);
  }

  // --- Healing -----------------------------------------------------------

  private static boolean eligibleHeal(SnowGolem g, LivingEntity t, boolean continuing) {
    return SnowSettings.HEAL_ENABLED.get()
        && SnowSettings.HEAL.get() > 0
        && t instanceof IronGolem
        && !t.getPersistentData().getBoolean("villager_defense_ai.temporary_golem")
        && t.isAlive()
        && t.level() == g.level()
        && Combat.ally(g, t)
        && t.position().distanceToSqr(Combat.home(g)) <= sq(SnowSettings.LEASH.get())
        && g.distanceToSqr(t) <= sq(SnowSettings.HEAL_RANGE.get())
        && g.hasLineOfSight(t)
        && SnowBalance.seekHealing(t.getHealth(), t.getMaxHealth(), continuing);
  }

  /** Picks the lowest-health eligible iron golem, keeping the current one while still valid. */
  private static LivingEntity healing(SnowGolem g, ServerLevel l, State s) {
    LivingEntity old = Combat.entity(l, s.heal);
    if (eligibleHeal(g, old, true)) return old;
    s.heal = null;
    var list =
        l.getEntitiesOfClass(
            IronGolem.class,
            g.getBoundingBox().inflate(SnowSettings.HEAL_RANGE.get()),
            t -> eligibleHeal(g, t, false));
    LivingEntity t =
        list.stream()
            .min(
                Comparator.<IronGolem>comparingDouble(x -> x.getHealth() / x.getMaxHealth())
                    .thenComparingDouble(g::distanceToSqr))
            .orElse(null);
    if (t != null) s.heal = t.getUUID();
    return t;
  }

  /** Preferred hostile target: focus marks, then ones attacking an iron golem, then spread out. */
  private static LivingEntity acquire(SnowGolem g) {
    var list = enemies(g, SnowSettings.FOLLOW.get());
    return list.stream()
        .min(
            Comparator.<LivingEntity>comparingInt(
                    t ->
                        Combat.focused(t)
                            ? 0
                            : t instanceof Mob m && m.getTarget() instanceof IronGolem ? 1 : 2)
                .thenComparingInt(t -> Combat.contested(g, t) ? 1 : 0)
                .thenComparingDouble(g::distanceToSqr))
        .orElse(null);
  }

  // --- Main AI tick ------------------------------------------------------

  static void tick(SnowGolem g, ServerLevel l) {
    if (!g.isAlive()) return;
    if (!enabled(g)) {
      attributes(g, false);
      STATES.remove(g);
      return;
    }
    attributes(g, true);
    long time = now(g);
    if (Math.floorMod(time + g.getId(), 10) == 0
        && time < until(g, "shieldEnd")
        && nbt(g).getDouble(PREFIX + "shield") > 0) SkillVisuals.shieldPulse(l, g);
    if (!Combat.anchor(g)) {
      clear(g);
      return;
    }
    State s = state(g);

    // Home leash.
    double leash = SnowSettings.LEASH.get();
    if (g.position().distanceToSqr(Combat.home(g)) > sq(leash)) s.returning = true;
    if (s.returning) {
      s.heal = null;
      s.shots = 0;
      s.retreat = null;
      put(g, "fieldEnd", 0);
      g.setTarget(null);
      if (g.position().distanceToSqr(Combat.home(g)) <= sq(Math.min(8, leash / 2)))
        s.returning = false;
      else if (time % 10 == 0)
        g.getNavigation().moveTo(Combat.home(g).x, Combat.home(g).y, Combat.home(g).z, 1);
      return;
    }
    if (SnowSettings.COLD_IMMUNITY.get() && time % 5 == 0) {
      g.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
      g.setTicksFrozen(0);
    }

    // Validate the current target and re-acquire on the scan cadence.
    LivingEntity t = g.getTarget();
    if (!valid(g, t) || g.distanceToSqr(t) > sq(SnowSettings.FOLLOW.get())) {
      if (t != null) g.setTarget(null);
      t = null;
    }
    if (time >= s.nextScan) {
      s.nextScan = time + Settings.SCAN_INTERVAL.get();
      if (Settings.COOPERATE.get() && s.heal == null) {
        LivingEntity best = acquire(g);
        if (best != null
            && (t == null || best instanceof Mob m && m.getTarget() instanceof IronGolem)) {
          g.setTarget(best);
          t = g.getTarget();
        }
      }
      healing(g, l, s);
    }
    LivingEntity heal = Combat.entity(l, s.heal);
    if (!eligibleHeal(g, heal, true)) {
      s.heal = null;
      heal = null;
    }
    if (Math.floorMod(time + g.getId(), Settings.SCAN_INTERVAL.get()) == 0) {
      var close = enemies(g, 8);
      s.near = close.isEmpty() ? null : close.getFirst().getUUID();
    }
    LivingEntity near = Combat.entity(l, s.near);
    if (!visible(g, near, 8)) near = null;
    boolean threatened = visible(g, t, 8) || near != null;

    if (valid(g, t) || threatened) s.lastCombat = time;
    if (SnowSettings.REPAIR.get() && time - s.lastCombat >= 600 && time >= s.nextRepair) {
      s.nextRepair = time + 100;
      g.heal(1);
    }

    // Continue an active retreat, if any.
    if (s.retreat != null) {
      if (time >= s.retreatEnd || g.distanceToSqr(s.retreat) < 1 || !SnowSettings.MOVEMENT.get())
        s.retreat = null;
      else if (time % 5 == 0) g.getNavigation().moveTo(s.retreat.x, s.retreat.y, s.retreat.z, 1.2);
    }

    // Field: a periodic ground AoE while its window is open.
    if (time < until(g, "fieldEnd") && time >= until(g, "fieldPulse")) {
      put(g, "fieldPulse", time + 20);
      if (config(FIELD).enabled().get()) {
        for (var e : groundEnemies(g, range(FIELD), FIELD)) hit(g, e, damage(FIELD), 30, 1);
        SkillVisuals.fieldPulse(l, g, range(FIELD));
      }
    }

    // Fire the remaining shots of an active volley.
    if (s.shots > 0 && time >= s.volleyNext) {
      LivingEntity v = Combat.entity(l, s.volley);
      if (visible(g, v, range(VOLLEY)) && config(VOLLEY).enabled().get()) {
        fire(g, l, v, "volley");
        s.shots--;
        s.volleyNext = time + 4;
      } else s.shots = 0;
    }

    // Skill priority chain, evaluated every 5 ticks.
    if (time >= until(g, "global") && s.shots == 0 && Math.floorMod(time + g.getId(), 5) == 0) {
      LivingEntity dodgeThreat =
          ready(g, DODGE)
              ? groundEnemies(g, range(DODGE), DODGE).stream().findFirst().orElse(null)
              : null;
      if (g.getHealth() / g.getMaxHealth() <= .3
          && ready(g, ZERO)
          && !groundEnemies(g, range(ZERO), ZERO).isEmpty()) {
        use(g, l, ZERO);
        for (var e : groundEnemies(g, range(ZERO), ZERO)) {
          // Damage + lingering chill: a long slow and weakness back up the hard freeze.
          hit(g, e, damage(ZERO), 100, 2);
          if (valid(g, e) && control(e))
            e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 1), g);
          freeze(g, e, 40);
        }
      } else if (g.getHealth() / g.getMaxHealth() <= .55
          && (valid(g, t) || near != null)
          && ready(g, SHIELD)) {
        use(g, l, SHIELD);
        nbt(g).putDouble(PREFIX + "shield", SnowSettings.SHIELD.get());
        put(g, "shieldEnd", time + 200);
      } else if (dodgeThreat != null
          && SnowSettings.MOVEMENT.get()
          && ready(g, DODGE)
          && retreat(g, s, dodgeThreat, (int) Math.floor(range(DODGE)))) {
        use(g, l, DODGE, dodgeThreat);
      } else if (ready(g, BURST) && !groundEnemies(g, range(BURST), BURST).isEmpty()) {
        use(g, l, BURST);
        for (var e : groundEnemies(g, range(BURST), BURST)) hit(g, e, damage(BURST), 40, 2);
      } else if ((heal == null || threatened) && valid(g, t)) {
        if (ready(g, FIELD) && groundEnemies(g, range(FIELD), FIELD).size() >= 3) {
          use(g, l, FIELD);
          put(g, "fieldEnd", time + 160);
          put(g, "fieldPulse", time);
        } else if (ready(g, PRISON)
            && visible(g, t, range(PRISON))
            && control(t)
            && time >= until(t, "freezeImmune")) {
          use(g, l, PRISON, t);
          freeze(g, t, 30);
        } else if (ready(g, VOLLEY) && visible(g, t, range(VOLLEY))) {
          use(g, l, VOLLEY);
          s.volley = t.getUUID();
          s.shots = 6;
          s.volleyNext = time;
        } else if (ready(g, SNIPER) && visible(g, t, range(SNIPER))) {
          use(g, l, SNIPER);
          fire(g, l, t, "sniper");
        }
      }
    }

    // A single normal shot timer serves hostile fire and healing. No healing rate bonus.
    if (s.shots == 0 && SnowBalance.normalReady(time, until(g, "nextNormal"))) {
      if (heal != null && !threatened) {
        fire(g, l, heal, "heal");
        put(g, "nextNormal", time + SnowSettings.NORMAL_CD.get());
      } else if (SnowSettings.BALL.get() && visible(g, t, SnowSettings.RANGE.get())) {
        fire(g, l, t, "normal");
        put(g, "nextNormal", time + SnowSettings.NORMAL_CD.get());
      }
    }

    // Do not give vanilla AI a friendly attack target; while healing, cancel its hostile pursuit.
    if (heal != null && !threatened && s.shots == 0) {
      if (g.getTarget() != null) g.setTarget(null);
      if (s.retreat == null && SnowSettings.MOVEMENT.get() && time >= s.nextMove) {
        s.nextMove = time + 10;
        if (g.distanceToSqr(heal) < sq(8)) retreat(g, s, heal, 6);
        else g.getNavigation().stop();
      }
      return;
    }

    // Tactical repositioning: back off when too close, close in when too far.
    if (SnowSettings.MOVEMENT.get() && s.retreat == null && valid(g, t) && time >= s.nextMove) {
      s.nextMove = time + 10;
      double d = g.distanceToSqr(t);
      if (d < sq(12)) retreat(g, s, t, 7);
      else if (d > sq(24) || !g.hasLineOfSight(t)) g.getNavigation().moveTo(t, 1.0);
      else g.getNavigation().stop();
    }
  }

  /** Attempts to path away from {@code t}; returns false (and stays put) if no safe spot exists. */
  private static boolean retreat(SnowGolem g, State s, LivingEntity t, int r) {
    if (r < 1) return false;
    Vec3 v = LandRandomPos.getPosAway(g, r, 3, t.position());
    if (v == null
        || Math.abs(v.y - g.getY()) > 1.5
        || !SkillRange.point(g.position(), v, r)
        || v.distanceToSqr(Combat.home(g)) > sq(SnowSettings.LEASH.get())
        || v.distanceToSqr(t.position()) <= g.distanceToSqr(t)
        || !g.getNavigation().moveTo(v.x, v.y, v.z, 1.2)) return false;
    s.retreat = v;
    s.retreatEnd = now(g) + 30;
    return true;
  }

  private static SnowSettings.SkillConfig config(Skill k) {
    return SnowSettings.SKILLS.get(k);
  }

  private static boolean ready(SnowGolem g, Skill k) {
    return config(k).enabled().get() && now(g) >= until(g, k.name());
  }

  private static double range(Skill k) {
    return config(k).range().get();
  }

  private static double damage(Skill k) {
    return config(k).damage().get();
  }

  private static void use(SnowGolem g, ServerLevel l, Skill k) {
    use(g, l, k, g.getTarget());
  }

  /** Writes cooldowns and plays the cast visuals for a skill. */
  private static void use(SnowGolem g, ServerLevel l, Skill k, LivingEntity visualTarget) {
    put(g, k.name(), now(g) + config(k).cd().get());
    put(g, "global", now(g) + SnowSettings.GLOBAL.get());
    SkillVisuals.snowCast(l, g, k, visualTarget, range(k));
    if (visualTarget != null) Combat.glow(visualTarget, 60);
    if (k == ZERO || k == FIELD || k == PRISON)
      Combat.warn(l, g.position(), "Snow Golem: " + k + " incoming");
    if (k == DODGE && state(g).retreat != null) SkillVisuals.dodgePath(l, g, state(g).retreat);
  }

  // --- Snowball lifecycle ------------------------------------------------

  static void trail(Snowball ball, ServerLevel l) {
    if (!(ball.getOwner() instanceof SnowGolem g) || !enabled(g)) return;
    if (!shotWithin(ball, ball.position())) {
      ball.discard();
      return;
    }
    if (!Settings.PARTICLES.get() || ball.tickCount % 3 != 0) return;
    String kind = nbt(ball).getString(PREFIX + "shot");
    if (kind.isEmpty()) return;
    SkillVisuals.shotTrail(l, ball, kind);
  }

  private static double shotRange(String kind) {
    return switch (kind) {
      case "sniper" -> range(SNIPER);
      case "volley" -> range(VOLLEY);
      case "heal" -> SnowSettings.HEAL_RANGE.get();
      default -> SnowSettings.RANGE.get();
    };
  }

  private static boolean shotWithin(Snowball b, Vec3 point) {
    return !nbt(b).contains(PREFIX + "shotRange")
        || SkillRange.point(
            new Vec3(
                nbt(b).getDouble(PREFIX + "originX"),
                nbt(b).getDouble(PREFIX + "originY"),
                nbt(b).getDouble(PREFIX + "originZ")),
            point,
            Math.min(
                nbt(b).getDouble(PREFIX + "shotRange"),
                shotRange(nbt(b).getString(PREFIX + "shot"))));
  }

  /** Launches a custom snowball of the given kind after validating range and line of sight. */
  private static void fire(SnowGolem g, ServerLevel l, LivingEntity t, String kind) {
    if (!g.hasLineOfSight(t)) return;
    Snowball b = new Snowball(l, g);
    double r = shotRange(kind);
    if (!SkillRange.point(b.position(), SkillRange.center(t), r)
        || !SkillRange.clear(g, b.position(), SkillRange.center(t))) return;
    nbt(b).putString(PREFIX + "shot", kind);
    nbt(b).putDouble(PREFIX + "originX", b.getX());
    nbt(b).putDouble(PREFIX + "originY", b.getY());
    nbt(b).putDouble(PREFIX + "originZ", b.getZ());
    nbt(b).putDouble(PREFIX + "shotRange", r);
    Vec3 d = t.position().add(0, t.getBbHeight() * .55, 0).subtract(b.position());
    double h = Math.sqrt(d.x * d.x + d.z * d.z);
    float speed = kind.equals("sniper") ? 2.4f : 1.6f;
    double flight = h / speed;
    double lift = .0165 * flight * flight;
    b.shoot(d.x, d.y + lift, d.z, speed, kind.equals("volley") ? 3f : 0.5f);
    l.addFreshEntity(b);
    Combat.sound(l, g, SoundEvents.SNOW_GOLEM_SHOOT, 1, 1);
  }

  // When enabled, the custom normal fire owns cadence and range. Cancel only new, unmarked vanilla
  // snowballs.
  static void join(EntityJoinLevelEvent e) {
    if (!(e.getLevel() instanceof ServerLevel)
        || e.loadedFromDisk()
        || !(e.getEntity() instanceof Snowball b)
        || !(b.getOwner() instanceof SnowGolem g)
        || !enabled(g)
        || !SnowSettings.BALL.get()) return;
    if (!nbt(b).contains(PREFIX + "shot")) e.setCanceled(true);
  }

  /** Resolves a snowball impact: heal allies, damage hostiles, apply chill/freeze, then consume. */
  static void impact(ProjectileImpactEvent event) {
    if (event.isCanceled()
        || !(event.getProjectile() instanceof Snowball ball)
        || !(ball.level() instanceof ServerLevel l)
        || !(ball.getOwner() instanceof SnowGolem g)
        || !(event.getRayTraceResult() instanceof EntityHitResult h)
        || !(h.getEntity() instanceof LivingEntity t)) return;
    String kind = nbt(ball).getString(PREFIX + "shot");
    if (!kind.isEmpty()
        && (!shotWithin(ball, event.getRayTraceResult().getLocation())
            || (!nbt(ball).contains(PREFIX + "shotRange")
                && !SkillRange.point(g.position(), t.position(), shotRange(kind))))) {
      consume(event, l, ball);
      return;
    }
    boolean special = kind.equals("sniper") || kind.equals("volley");
    if (Combat.ally(g, t)) {
      if (enabled(g)
          && SnowSettings.HEAL_ENABLED.get()
          && !special
          && t instanceof IronGolem iron
          && !iron.getPersistentData().getBoolean("villager_defense_ai.temporary_golem")
          && iron.isAlive()) {
        double amount =
            SnowBalance.healAmount(iron.getHealth(), iron.getMaxHealth(), SnowSettings.HEAL.get());
        int cap = Settings.HEAL_BUDGET.get();
        long time = now(iron);
        if (time >= until(iron, "healWindowEnd")) {
          put(iron, "healWindowEnd", time + 20);
          nbt(iron).putDouble(PREFIX + "healUsed", 0);
        }
        amount = SnowBalance.budgetedHeal(amount, cap, nbt(iron).getDouble(PREFIX + "healUsed"));
        if (amount > 0) {
          nbt(iron)
              .putDouble(PREFIX + "healUsed", nbt(iron).getDouble(PREFIX + "healUsed") + amount);
          iron.heal((float) amount);
          Combat.particle(l, iron, Combat.blockFx(Blocks.SNOW_BLOCK), 8, .4);
          Combat.particle(l, iron, ParticleTypes.HAPPY_VILLAGER, 2, .3);
        }
      }
      if (Combat.protection() || enabled(g)) {
        consume(event, l, ball);
        return;
      }
    }
    if (!enabled(g)) return;
    if (kind.equals("heal")) {
      consume(event, l, ball);
      return;
    }
    if (!valid(g, t)) {
      if (!kind.isEmpty() || SnowSettings.BALL.get()) consume(event, l, ball);
      return;
    }
    if (!special && !SnowSettings.BALL.get()) {
      if (!kind.isEmpty()) consume(event, l, ball);
      return;
    }
    if (special && !config(kind.equals("sniper") ? SNIPER : VOLLEY).enabled().get()) {
      consume(event, l, ball);
      return;
    }
    double dmg =
        kind.equals("sniper")
            ? damage(SNIPER)
            : kind.equals("volley") ? damage(VOLLEY) : SnowSettings.BALL_DAMAGE.get();
    if (special) {
      // Consecutive sniper/volley hits on the same victim ramp the damage; a new victim resets it.
      State s = state(g);
      s.stacks = t.getUUID().equals(s.stackTarget) ? Math.min(20, s.stacks + 1) : 0;
      s.stackTarget = t.getUUID();
      dmg *=
          SnowBalance.stackBonus(s.stacks, SnowSettings.STACK_STEP.get(), SnowSettings.STACK_MAX.get());
    }
    dmg *= Combat.comboMultiplier(t, g.getUUID(), Settings.COMBO.get());
    Combat.markHit(t, g.getUUID(), now(t));
    boolean landed = dmg > 0 && t.hurt(ball.damageSources().thrown(ball, g), (float) dmg);
    if (landed)
      Combat.particle(
          l,
          t,
          Combat.blockFx(
              kind.equals("sniper")
                  ? Blocks.BLUE_ICE
                  : kind.equals("volley") ? Blocks.PACKED_ICE : Blocks.SNOW_BLOCK),
          8,
          .3);
    if (landed && valid(g, t) && control(t)) {
      int amp = kind.equals("sniper") ? 2 : 0;
      if (!special) {
        int stacks = now(t) < until(t, "chillEnd") ? nbt(t).getInt(PREFIX + "chill") : 0;
        stacks = Math.min(3, stacks + 1);
        nbt(t).putInt(PREFIX + "chill", stacks);
        put(t, "chillEnd", now(t) + 60);
        amp = stacks - 1;
      }
      t.addEffect(
          new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, kind.equals("sniper") ? 40 : 30, amp),
          g);
    }
    consume(event, l, ball);
  }

  private static void consume(ProjectileImpactEvent e, ServerLevel l, Snowball ball) {
    e.setCanceled(true);
    l.broadcastEntityEvent(ball, (byte) 3);
    ball.discard();
  }

  private static void hit(SnowGolem g, LivingEntity t, double dmg, int slow, int amp) {
    if (!valid(g, t)) return;
    boolean landed = dmg == 0 || t.hurt(g.damageSources().mobAttack(g), (float) dmg);
    if (landed && slow > 0 && valid(g, t) && control(t))
      t.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, slow, amp), g);
  }

  // --- Freeze ------------------------------------------------------------

  private static void freeze(SnowGolem g, LivingEntity t, int ticks) {
    if (!valid(g, t) || !control(t) || now(t) < until(t, "freezeImmune")) return;
    nbt(t).putUUID(PREFIX + "freezeOwner", g.getUUID());
    put(t, "freezeEnd", now(t) + ticks);
    put(t, "freezeImmune", now(t) + ticks + 160);
    freezeTick(t);
  }

  private static boolean frozen(LivingEntity t) {
    if (!Settings.ENABLED.get()
        || !Settings.SNOW.get()
        || now(t) >= until(t, "freezeEnd")
        || !control(t)
        || !nbt(t).hasUUID(PREFIX + "freezeOwner")
        || !(t.level() instanceof ServerLevel l)) return false;
    return l.getEntity(nbt(t).getUUID(PREFIX + "freezeOwner")) instanceof SnowGolem g
        && enabled(g)
        && valid(g, t);
  }

  /**
   * Breaks an active freeze early for an incoming iron combo hit: clears the marker and speed
   * modifier and reports whether the entity was actually frozen (so the caller can add bonus
   * damage). Shares the freeze NBT with {@link #freeze}, keeping the two modules in sync.
   */
  static boolean shatter(LivingEntity t) {
    if (!frozen(t)) return false;
    nbt(t).remove(PREFIX + "freezeEnd");
    nbt(t).remove(PREFIX + "freezeOwner");
    AttributeInstance i = t.getAttribute(Attributes.MOVEMENT_SPEED);
    if (i != null && i.getModifier(FREEZE) != null) i.removeModifier(FREEZE);
    return true;
  }

  static void freezeTick(LivingEntity t) {
    // Runs for every living entity each tick, so bail out on a cheap NBT probe before touching the
    // attribute map: an entity only needs maintenance if it carries one of our markers.
    CompoundTag n = nbt(t);
    boolean freezing = n.contains(PREFIX + "freezeEnd");
    if (!freezing && !n.contains(PREFIX + "chillEnd")) return;
    if (freezing && frozen(t)) {
      AttributeInstance i = t.getAttribute(Attributes.MOVEMENT_SPEED);
      if (i == null) return;
      if (Math.floorMod(t.tickCount + t.getId(), 10) == 0 && t.level() instanceof ServerLevel l)
        SkillVisuals.cage(l, t);
      if (i.getModifier(FREEZE) == null)
        i.addTransientModifier(
            new AttributeModifier(FREEZE, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
      if (t instanceof Mob m) m.getNavigation().stop();
      return;
    }
    // Not (or no longer) frozen: drop the marker and any lingering modifier.
    if (freezing) {
      AttributeInstance i = t.getAttribute(Attributes.MOVEMENT_SPEED);
      if (i != null && i.getModifier(FREEZE) != null) i.removeModifier(FREEZE);
      n.remove(PREFIX + "freezeEnd");
      n.remove(PREFIX + "freezeOwner");
    }
    // Expired chill stacks are transient; clear them so they never linger on the victim.
    if (n.contains(PREFIX + "chillEnd") && now(t) >= until(t, "chillEnd")) {
      n.remove(PREFIX + "chillEnd");
      n.remove(PREFIX + "chill");
    }
  }

  /**
   * Incoming-damage hook: blocks frozen attackers, applies ranged mitigation and the shield pool,
   * cancels environment melt/cold damage, and treats any hit as combat activity.
   */
  static void incoming(LivingIncomingDamageEvent e) {
    if (e.isCanceled() || !(e.getEntity().level() instanceof ServerLevel)) return;
    Entity attacker = e.getSource().getEntity();
    if (attacker instanceof LivingEntity a && e.getSource().getDirectEntity() == a && frozen(a)) {
      e.setCanceled(true);
      return;
    }
    if (!(e.getEntity() instanceof SnowGolem g) || !enabled(g)) return;
    attributes(g, true);
    if (SnowSettings.MELT_PROTECTION.get()
        && attacker == null
        && ((e.getSource().is(DamageTypes.DROWN) && g.isInWaterOrRain())
            || (e.getSource().is(DamageTypes.ON_FIRE)
                && !g.isOnFire()
                && g.level().getBiome(g.blockPosition()).is(BiomeTags.SNOW_GOLEM_MELTS)))) {
      e.setCanceled(true);
      return;
    }
    if (SnowSettings.COLD_IMMUNITY.get() && e.getSource().is(DamageTypes.FREEZE)) {
      e.setCanceled(true);
      return;
    }
    state(g).lastCombat = now(g);
    double amount = e.getAmount();
    if (e.getSource().is(DamageTypeTags.IS_PROJECTILE)
        || e.getSource().is(RANGED)
        || e.getSource().getDirectEntity() instanceof Projectile)
      amount *= 1 - SnowSettings.REDUCTION.get();
    if (config(SHIELD).enabled().get()
        && now(g) < until(g, "shieldEnd")
        && !e.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
      double remain = Math.min(nbt(g).getDouble(PREFIX + "shield"), SnowSettings.SHIELD.get()),
          used = SnowBalance.shieldUsed(amount, remain);
      nbt(g).putDouble(PREFIX + "shield", remain - used);
      amount -= used;
    }
    if (amount <= 0) e.setCanceled(true);
    else e.setAmount((float) amount);
  }

  /** Human-readable state summary for the {@code /guardian} debug command. */
  static String describe(SnowGolem g) {
    long t = now(g);
    StringBuilder sb =
        new StringBuilder(
            String.format("SnowGolem %.0f/%.0f hp", g.getHealth(), g.getMaxHealth()));
    sb.append(g.getTarget() != null ? " → " + g.getTarget().getName().getString() : " (idle)");
    State s = state(g);
    if (s.stacks > 0) sb.append(" stacks=").append(s.stacks);
    for (Skill k : Skill.values()) {
      long left = until(g, k.name()) - t;
      if (left > 0) sb.append(' ').append(k).append(':').append(left);
    }
    return sb.toString();
  }
}
