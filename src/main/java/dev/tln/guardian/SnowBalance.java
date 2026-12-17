package dev.tln.guardian;

/**
 * Pure snow golem balance math: healing thresholds, per-ball heal sizing, the healing budget cap,
 * shield absorption and the normal-shot readiness check.
 *
 * <p>No game types, so every function is directly unit-testable (see {@code SnowBalanceTest}).
 */
final class SnowBalance {
  private SnowBalance() {}

  /** Whether the golem should break off to heal; the threshold relaxes while already healing. */
  static boolean seekHealing(double health, double max, boolean continuing) {
    return max > 0 && health > 0 && health / max < (continuing ? .9 : .8);
  }

  /**
   * Heal actually granted by one snowball: the per-ball amount, capped at 3 and at missing health.
   */
  static double healAmount(double health, double max, double perBall) {
    return Math.max(0, Math.min(Math.min(3, perBall), max - health));
  }

  /** Clamp a heal to the remaining per-second budget; a cap of 0 means unlimited. */
  static double budgetedHeal(double amount, int cap, double used) {
    if (cap == 0) return Math.max(0, amount);
    return Math.max(0, Math.min(amount, cap - used));
  }

  /** Portion of an incoming hit absorbed by the shield, bounded by its remaining capacity. */
  static double shieldUsed(double amount, double remaining) {
    return Math.max(0, Math.min(amount, remaining));
  }

  /** Normal shot is ready once the current tick reaches the scheduled next shot. */
  static boolean normalReady(long now, long next) {
    return now >= next;
  }

  /**
   * Rising damage multiplier for repeated hits on the same target: {@code step} per stack, capped
   * at {@code max}. Stacks below zero are ignored, so a value of 0 stacks yields the base 1.0.
   */
  static double stackBonus(int stacks, double step, double max) {
    return 1 + Math.max(0, Math.min(max, stacks * step));
  }
}
