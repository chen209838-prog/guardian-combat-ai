package dev.tln.guardian;

/**
 * Pure iron golem balance math.
 *
 * <p>No game types, so every function is directly unit-testable (see {@code IronBalanceTest}). The
 * live controller reads the config-tuned constants and delegates the arithmetic here.
 */
final class IronBalance {
  private IronBalance() {}

  /**
   * Phase-based armor: {@code low} once health reaches {@code threshold}, otherwise {@code normal}.
   */
  static double armor(double hp, double threshold, double normal, double low) {
    return hp <= threshold ? low : normal;
  }

  /**
   * Smooth melee damage multiplier by health phase: 1.0 at full health, ramping linearly to 1.3 as
   * the golem drops to the low-health floor and staying capped below it. Replaces the old binary
   * jump so the "awakening" curve reads as a gradual rise instead of a step at the threshold.
   */
  static double damageScale(double hp, double max, double floor) {
    if (max <= 0) return 1;
    double frac = hp / max, low = Math.min(.999, Math.max(0, floor / max));
    if (frac <= low) return 1.3;
    return 1 + .3 * (1 - frac) / (1 - low);
  }

  /** Skill cooldown multiplier by health phase: 0.75 in Last Stand, 0.9 below 60%, else 1. */
  static double cooldownScale(double hp, double max, double threshold) {
    return hp <= threshold ? .75 : hp / max <= .6 ? .9 : 1;
  }

  /** Out-of-melee pursuit speed bonus (<=0.5), ramping up the longer the target stays away. */
  static double pursuitBonus(long ticks, double base, double max) {
    double bonus = ticks < 100 ? 0 : Math.min(.5, ((ticks - 100) / 20 + 1) * .1);
    return Math.min(bonus, Math.max(0, max / base - 1));
  }

  /** Damage fraction surviving layered adaptation/guard/ranged mitigation, floored by the cap. */
  static double remainingDamage(double adapt, double guard, double ranged, double cap) {
    return Math.max(1 - cap, (1 - adapt) * (1 - guard) * (1 - ranged));
  }

  /** Ranged mitigation that grows 5pp per hit, from {@code base} up to {@code max}. */
  static double rangedReduction(double base, double max, int count) {
    return Math.max(base, Math.min(max, base + count * .05));
  }

  /** Rescale current health into a new max, preserving the health fraction on migration. */
  static float migrateHealth(float health, float previousMax, float newMax) {
    return previousMax > 0 ? Math.min(newMax, health / previousMax * newMax) : health;
  }
}
