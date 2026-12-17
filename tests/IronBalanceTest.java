package dev.tln.guardian;

/** Numeric assertions for the pure iron balance policy ({@link IronBalance}). */
class IronBalanceTest {
  static int count;

  static void check(double actual, double expected) {
    count++;
    if (Math.abs(actual - expected) > 1e-5) throw new AssertionError(actual + " != " + expected);
  }

  public static void main(String[] a) {
    check(IronBalance.armor(1000, 200, 10, 20), 10);
    check(IronBalance.armor(201, 200, 10, 20), 10);
    check(IronBalance.armor(200, 200, 10, 20), 20);
    check(IronBalance.armor(1, 200, 10, 20), 20);
    check(IronBalance.armor(201, 200, 10, 20), 10);
    check(IronBalance.cooldownScale(601, 1000, 200), 1);
    check(IronBalance.cooldownScale(600, 1000, 200), .9);
    check(IronBalance.cooldownScale(201, 1000, 200), .9);
    check(IronBalance.cooldownScale(200, 1000, 200), .75);
    check(IronBalance.pursuitBonus(99, .28, .42), 0);
    check(IronBalance.pursuitBonus(100, .28, .42), .1);
    check(IronBalance.pursuitBonus(140, .28, .42), .3);
    check(IronBalance.pursuitBonus(1000, .28, .42), .5);
    check(IronBalance.pursuitBonus(1000, .28, .35), .25);
    check(IronBalance.rangedReduction(.5, .75, 0), .5);
    check(IronBalance.rangedReduction(.5, .75, 1), .55);
    check(IronBalance.rangedReduction(.5, .75, 5), .75);
    check(IronBalance.rangedReduction(.5, .75, 50), .75);
    check(IronBalance.remainingDamage(0, 0, 0, .8), 1);
    check(IronBalance.remainingDamage(0, 0, .5, .8), .5);
    check(IronBalance.remainingDamage(.2, .6, .75, .8), .2);
    check(IronBalance.remainingDamage(.2, .6, 0, .8), .32);
    check(IronBalance.migrateHealth(100, 100, 1000), 1000);
    check(IronBalance.migrateHealth(30, 100, 1000), 300);
    check(IronBalance.migrateHealth(300, 1000, 100), 30);
    check(IronBalance.armor(31, 30, 10, 20), 10);
    check(IronBalance.armor(30, 30, 10, 20), 20);
    check(IronBalance.cooldownScale(30, 150, 30), .75);
    check(IronBalance.migrateHealth(1000, 1000, 150), 150);
    check(IronBalance.migrateHealth(200, 1000, 150), 30);
    check(IronBalance.migrateHealth(150, 300, 20), 10);
    check(IronBalance.rangedReduction(.2, .4, 20), .4);
    check(IronBalance.damageScale(150, 150, 30), 1);
    check(IronBalance.damageScale(30, 150, 30), 1.3);
    check(IronBalance.damageScale(15, 150, 30), 1.3);
    check(IronBalance.damageScale(90, 150, 30), 1.15);
    check(IronBalance.damageScale(0, 150, 30), 1.3);
    check(IronBalance.damageScale(100, 0, 30), 1);
    System.out.println("PASS: " + count + " numeric policy assertions");
  }
}
