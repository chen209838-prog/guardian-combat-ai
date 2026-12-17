package dev.tln.guardian;

import java.util.EnumMap;
import java.util.Locale;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Iron golem config tree (top-level {@code ironV8.*}): base attributes, the mitigation/adaptation
 * knobs, and one {@link Spec} per {@link Skill} (damage / range / cooldown). Purely declarative.
 */
final class IronSettings {
  /** Every iron golem ability; also drives the cooldown and visual tables. */
  enum Skill {
    PUNCH, // Iron Punch
    SLAM, // Ground Slam
    CHARGE, // Iron Charge
    PULL, // Gravity Pull
    WAVE, // Shockwave
    TAUNT, // Guard Command
    GUARD, // Iron Bulwark
    LAST // Last Stand
  }

  record Spec(
      ModConfigSpec.BooleanValue enabled,
      ModConfigSpec.DoubleValue damage,
      ModConfigSpec.DoubleValue range,
      ModConfigSpec.IntValue cd) {}

  static final EnumMap<Skill, Spec> SKILLS = new EnumMap<>(Skill.class);
  static ModConfigSpec.DoubleValue HEALTH,
      ARMOR,
      LOW_ARMOR,
      LOW_HP,
      TOUGHNESS,
      SPEED,
      MAX_SPEED,
      FOLLOW,
      LEASH,
      PROJECTILE_REDUCTION,
      PROJECTILE_MAX,
      REDUCTION_CAP,
      GUARD_REDUCTION,
      ADAPT_MAX,
      PUNCH_PENETRATION,
      LAST_HEAL,
      SHATTER,
      PULL_COMBO;
  static ModConfigSpec.BooleanValue PURSUIT,
      ADAPT,
      REPAIR,
      STUN,
      CONTROL_IMMUNE,
      BOSS_DAMAGE,
      CREEPER;
  static ModConfigSpec.IntValue GLOBAL, GUARD_TICKS;

  static void define(ModConfigSpec.Builder b) {
    b.push("ironV8");
    // Base attributes.
    HEALTH = d(b, "health", 150, 1, 1024);
    ARMOR = d(b, "armor", 10, 0, 30);
    LOW_ARMOR = d(b, "lowArmor", 20, 0, 30);
    LOW_HP = d(b, "lowArmorHealth", 30, 1, 1024);
    TOUGHNESS = d(b, "toughness", 4, 0, 20);
    SPEED = d(b, "speed", .28, .05, 1);
    MAX_SPEED = d(b, "maxPursuitSpeed", .42, .05, 1);
    FOLLOW = d(b, "followRange", 48, 8, 128);
    LEASH = d(b, "guardRadius", 64, 16, 128);
    // Layered mitigation and combat adaptation.
    PROJECTILE_REDUCTION = d(b, "projectileReduction", .2, 0, .9);
    PROJECTILE_MAX = d(b, "projectileMaxReduction", .4, 0, .9);
    REDUCTION_CAP = d(b, "extraReductionCap", .65, 0, .9);
    GUARD_REDUCTION = d(b, "guardReduction", .4, 0, .9);
    ADAPT_MAX = d(b, "adaptMaxReduction", .2, 0, .5);
    PUNCH_PENETRATION = d(b, "punchArmorReductionBypass", .35, 0, 1);
    LAST_HEAL = d(b, "lastStandHealFraction", .18, 0, 1);
    // Skill combos: shatter frozen victims, and reward a punch landed right after a pull.
    SHATTER = d(b, "shatterMultiplier", 1.5, 1, 5);
    PULL_COMBO = d(b, "pullComboMultiplier", 1.3, 1, 5);
    // Timings and behaviour toggles.
    GLOBAL = b.defineInRange("globalCooldownTicks", 24, 12, 200);
    GUARD_TICKS = b.defineInRange("guardDurationTicks", 140, 20, 1200);
    PURSUIT = b.define("pursuitEnabled", true);
    ADAPT = b.define("adaptEnabled", true);
    REPAIR = b.define("repairEnabled", true);
    STUN = b.define("stunEnabled", true);
    CONTROL_IMMUNE = b.define("slowAndPoisonImmune", true);
    BOSS_DAMAGE = b.define("bossSkillDamage", true);
    CREEPER = b.define("creeperSkills", false);
    // Per-skill tables: damage, range, base cooldown in ticks.
    skill(b, Skill.PUNCH, 12, 3.5, 96);
    skill(b, Skill.SLAM, 7, 4, 144);
    skill(b, Skill.CHARGE, 8, 20, 96);
    skill(b, Skill.PULL, 0, 12, 140);
    skill(b, Skill.WAVE, 6, 20, 72);
    skill(b, Skill.TAUNT, 0, 10, 200);
    skill(b, Skill.GUARD, 0, 10, 525);
    skill(b, Skill.LAST, 10, 6, 2400);
    b.pop();
  }

  private static ModConfigSpec.DoubleValue d(
      ModConfigSpec.Builder b, String k, double v, double min, double max) {
    return b.defineInRange(k, v, min, max);
  }

  private static void skill(ModConfigSpec.Builder b, Skill s, double damage, double range, int cd) {
    b.push(s.name().toLowerCase(Locale.ROOT));
    SKILLS.put(
        s,
        new Spec(
            b.define("enabled", true),
            d(b, "damage", damage, 0, 200),
            d(b, "range", range, 1, 32),
            b.defineInRange("cooldownTicks", cd, 20, 12000)));
    b.pop();
  }
}
