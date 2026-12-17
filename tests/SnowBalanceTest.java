package dev.tln.guardian;

/** Numeric assertions for the pure snow balance policy ({@link SnowBalance}). */
class SnowBalanceTest {
  static int count;

  static void check(boolean v) {
    count++;
    if (!v) throw new AssertionError("assertion " + count);
  }

  static void eq(double a, double b) {
    check(Math.abs(a - b) < 1e-6);
  }

  public static void main(String[] args) {
    check(SnowBalance.seekHealing(799, 1000, false));
    check(!SnowBalance.seekHealing(800, 1000, false));
    check(SnowBalance.seekHealing(800, 1000, true));
    check(SnowBalance.seekHealing(899, 1000, true));
    check(!SnowBalance.seekHealing(900, 1000, true));
    check(!SnowBalance.seekHealing(0, 1000, false));
    check(!SnowBalance.seekHealing(10, 0, false));
    eq(SnowBalance.healAmount(500, 1000, 3), 3);
    eq(SnowBalance.healAmount(999, 1000, 3), 1);
    eq(SnowBalance.healAmount(1000, 1000, 3), 0);
    eq(SnowBalance.healAmount(500, 1000, 20), 3);
    eq(SnowBalance.healAmount(500, 1000, 0), 0);
    eq(SnowBalance.shieldUsed(40, 60), 40);
    eq(SnowBalance.shieldUsed(80, 60), 60);
    eq(SnowBalance.shieldUsed(80, 0), 0);
    check(!SnowBalance.normalReady(119, 120));
    check(SnowBalance.normalReady(120, 120));
    check(SnowBalance.normalReady(121, 120));
    eq(SnowBalance.budgetedHeal(3, 12, 0), 3);
    eq(SnowBalance.budgetedHeal(3, 12, 9), 3);
    eq(SnowBalance.budgetedHeal(3, 12, 11), 1);
    eq(SnowBalance.budgetedHeal(3, 12, 12), 0);
    eq(SnowBalance.budgetedHeal(3, 0, 99), 3);
    check(SnowBalance.seekHealing(119, 150, false));
    check(!SnowBalance.seekHealing(120, 150, false));
    check(!SnowBalance.seekHealing(135, 150, true));
    eq(SnowBalance.healAmount(149, 150, 3), 1);
    eq(SnowBalance.shieldUsed(60, 8), 8);
    eq(SnowBalance.budgetedHeal(3, 6, 3), 3);
    eq(SnowBalance.budgetedHeal(3, 6, 6), 0);
    eq(SnowBalance.stackBonus(0, .1, .5), 1);
    eq(SnowBalance.stackBonus(3, .1, .5), 1.3);
    eq(SnowBalance.stackBonus(5, .1, .5), 1.5);
    eq(SnowBalance.stackBonus(50, .1, .5), 1.5);
    eq(SnowBalance.stackBonus(-2, .1, .5), 1);
    eq(SnowBalance.stackBonus(4, 0, .5), 1);
    System.out.println("PASS: " + count + " numeric policy assertions");
  }
}
