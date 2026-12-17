package dev.tln.guardian;

import java.util.EnumMap;
import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Snow golem config tree (top-level {@code snowV8.*}): base attributes, the snowball/healing/shield
 * knobs, and one {@link SkillConfig} per {@link Skill} (damage / range / cooldown). Purely
 * declarative.
 */
final class SnowSettings {
  /** Every snow golem ability; also drives the cooldown and visual tables. */
  enum Skill {
    SNIPER, // Frost Sniper
    VOLLEY, // Blizzard Volley
    BURST, // Frost Burst
    PRISON, // Frost Prison
    SHIELD, // Frost Shield
    DODGE, // Frost Dodge
    FIELD, // Winter Field
    ZERO // Absolute Zero
  }

  record SkillConfig(
      ModConfigSpec.BooleanValue enabled,
      ModConfigSpec.DoubleValue damage,
      ModConfigSpec.DoubleValue range,
      ModConfigSpec.IntValue cd) {}

  static final EnumMap<Skill, SkillConfig> SKILLS = new EnumMap<>(Skill.class);
  static ModConfigSpec.DoubleValue HEALTH,
      ARMOR,
      SPEED,
      FOLLOW,
      RANGE,
      KB,
      REDUCTION,
      BALL_DAMAGE,
      HEAL,
      HEAL_RANGE,
      SHIELD,
      LEASH,
      STACK_STEP,
      STACK_MAX;
  static ModConfigSpec.BooleanValue BALL,
      HEAL_ENABLED,
      MOVEMENT,
      COLD_IMMUNITY,
      MELT_PROTECTION,
      REPAIR;
  static ModConfigSpec.IntValue NORMAL_CD, GLOBAL;

  static void define(ModConfigSpec.Builder b) {
    b.push("snowV8");
    // Base attributes.
    HEALTH = b.defineInRange("maxHealth", 20.0, 1, 1024);
    ARMOR = b.defineInRange("armor", 0.0, 0, 30);
    SPEED = b.defineInRange("movementSpeed", .3, 0.05, 1);
    FOLLOW = b.defineInRange("followRange", 48.0, 8, 128);
    RANGE = b.defineInRange("attackRange", 32.0, 2, 64);
    KB = b.defineInRange("knockbackResistance", .1, 0, 1);
    REDUCTION = b.defineInRange("rangedReduction", .1, 0, .9);
    // Normal snowballs, shooting cadence and snowball healing.
    BALL =
        b.comment(
                "Disable custom normal shots and normal hostile impact damage when another mod owns"
                    + " snowballs.")
            .define("snowballEnabled", true);
    BALL_DAMAGE = b.defineInRange("snowballDamage", 4.0, 0, 100);
    NORMAL_CD = b.defineInRange("normalShotCooldownTicks", 12, 10, 200);
    HEAL_ENABLED = b.define("healingEnabled", true);
    HEAL = b.defineInRange("healPerNormalSnowball", 3.0, 0, 3);
    HEAL_RANGE = b.defineInRange("healRange", 24.0, 2, 32);
    // Survival behaviours and shared timing.
    LEASH = b.defineInRange("guardRadius", 64.0, 16, 128);
    MOVEMENT = b.define("tacticalMovementEnabled", true);
    COLD_IMMUNITY = b.define("coldImmunity", true);
    MELT_PROTECTION = b.define("environmentMeltProtection", true);
    REPAIR = b.define("outOfCombatRepair", true);
    SHIELD = b.defineInRange("shieldCapacity", 8.0, 0, 300);
    GLOBAL = b.defineInRange("globalCooldownTicks", 24, 12, 200);
    // Consecutive-hit bonus: each repeated sniper/volley hit on the same target adds this fraction,
    // capped at the max, so focused fire ramps up.
    STACK_STEP = b.defineInRange("stackDamageStep", .1, 0, 1);
    STACK_MAX = b.defineInRange("stackDamageMax", .5, 0, 5);
    // Per-skill tables: damage, range, base cooldown in ticks.
    skill(b, Skill.SNIPER, "sniper", 8, 32, 72);
    skill(b, Skill.VOLLEY, "volley", 2, 24, 120);
    skill(b, Skill.BURST, "burst", 5, 6, 144);
    skill(b, Skill.PRISON, "prison", 0, 24, 180);
    skill(b, Skill.SHIELD, "shield", 0, 0, 375);
    skill(b, Skill.DODGE, "dodge", 0, 6, 60);
    skill(b, Skill.FIELD, "field", 1, 10, 360);
    skill(b, Skill.ZERO, "absoluteZero", 10, 12, 1800);
    b.pop();
  }

  private static void skill(
      ModConfigSpec.Builder b, Skill k, String name, double damage, double range, int cd) {
    b.push(name);
    SKILLS.put(
        k,
        new SkillConfig(
            b.define("enabled", true),
            b.defineInRange("damage", damage, 0, 200),
            b.defineInRange("range", range, 0, 64),
            b.defineInRange("cooldownTicks", cd, 20, 7200)));
    b.pop();
  }
}
