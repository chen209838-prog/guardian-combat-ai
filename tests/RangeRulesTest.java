package dev.tln.guardian;

/** Geometry checks for the pure range rules ({@link RangeRules}). */
public final class RangeRulesTest {
  static int n;

  static void check(boolean yes) {
    n++;
    if (!yes) throw new AssertionError("range test " + n);
  }

  public static void main(String[] a) {
    check(RangeRules.sphere(3, 4, 0, 5));
    check(!RangeRules.sphere(3, 4.01, 0, 5));
    check(RangeRules.ground(4, 2, 0, 4, 2));
    check(!RangeRules.ground(4.01, 0, 0, 4, 2));
    check(!RangeRules.ground(0, 2.01, 0, 4, 2));
    check(!RangeRules.ground(3, 0, 3, 4, 2));
    check(RangeRules.segment(20, 0, 0, 20, 0, 0, 1.5));
    check(!RangeRules.segment(20.01, 0, 0, 20, 0, 0, 1.5));
    check(!RangeRules.segment(-.1, 0, 0, 20, 0, 0, 1.5));
    check(RangeRules.segment(10, 0, 1.5, 20, 0, 0, 1.5));
    check(!RangeRules.segment(10, 0, 1.51, 20, 0, 0, 1.5));
    check(!RangeRules.segment(0, 0, 0, 0, 0, 0, 1.5));
    check(RangeRules.sweep(1, 2, 1.4, 2, 0, 1.4, 2));
    check(!RangeRules.sweep(1, 2.1, 0, 2, 0, 1.4, 2));
    check(!RangeRules.sweep(-.1, 0, 0, 2, 0, 1.4, 2));
    check(!RangeRules.sweep(2.1, 0, 0, 2, 0, 1.4, 2));
    check(RangeRules.withinBudget(19, 1, 20));
    check(!RangeRules.withinBudget(19, 1.01, 20));
    check(RangeRules.sphere(32, 0, 0, 32));
    check(!RangeRules.sphere(32.01, 0, 0, 32));
    check(!RangeRules.ground(0, 3, 0, 12, 2));
    check(RangeRules.ground(0, 1.25, 0, 4, 1.25));
    check(RangeRules.ground(0, -1.25, 0, 4, 1.25));
    check(!RangeRules.ground(0, 1.26, 0, 4, 1.25));
    check(!RangeRules.ground(0, -1.26, 0, 4, 1.25));
    check(RangeRules.slopedSweep(2, 1, 0, 4, 2, 0, 1.4, 1));
    check(RangeRules.slopedSweep(2, -1, 0, 4, -2, 0, 1.4, 1));
    check(!RangeRules.slopedSweep(2, 2.01, 0, 4, 2, 0, 1.4, 1));
    check(!RangeRules.slopedSweep(2, -2.01, 0, 4, -2, 0, 1.4, 1));
    check(RangeRules.slopedSweep(4, 2, 0, 4, 2, 0, 1.4, 1));
    check(!RangeRules.slopedSweep(4, 3.01, 0, 4, 2, 0, 1.4, 1));
    check(!RangeRules.slopedSweep(0, 0, 0, 0, 2, 0, 1.4, 1));
    check(RangeRules.verticalOverlap(0, 2.7, 2.8, 4, .25));
    check(!RangeRules.verticalOverlap(0, 2.7, 3, 4, .25));
    check(RangeRules.verticalOverlap(-2, 0, -.1, 1, .25));
    check(RangeRules.segment(0, 8, 0, 0, 16, 0, 1.5));
    check(!RangeRules.segment(0, 16.01, 0, 0, 16, 0, 1.5));
    check(RangeRules.sphere(0, 32, 0, 32));
    check(!RangeRules.sphere(0, 32.01, 0, 32));
    System.out.println("RangeRules: " + n + " checks passed");
  }
}
