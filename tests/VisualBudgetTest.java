package dev.tln.guardian;

/** Rate-limiter checks for {@link VisualBudget}: world/region caps and per-tick reset. */
public final class VisualBudgetTest {
  static int n;

  static void check(boolean b) {
    n++;
    if (!b) throw new AssertionError("visual budget " + n);
  }

  public static void main(String[] args) {
    VisualBudget b = new VisualBudget();
    check(b.admit(1, 0, 0, 100) == 64);
    for (int i = 1; i < 16; i++) check(b.admit(1, 0, 0, 64) == 64);
    check(b.admit(1, 0, 0, 1) == 0);
    check(b.admit(1, 64, 0, 1) == 1);
    check(b.admit(2, 0, 0, 1) == 1);
    for (int i = 1; i < 256; i++) check(b.admit(2, 0, 0, 1) == 1);
    check(b.admit(2, 0, 0, 1) == 0);
    check(b.admit(2, -1, 0, 1) == 1);
    check(b.admit(3, 0, 0, 0) == 0);
    check(b.admit(3, Double.NaN, 0, 5) == 0);
    for (int r = 0; r < 4; r++) for (int j = 0; j < 16; j++) check(b.admit(4, r * 64, 0, 64) == 64);
    check(b.admit(4, 256, 0, 1) == 0);
    check(b.admit(5, 256, 0, 1) == 1);
    System.out.println("VisualBudget: " + n + " checks passed");
  }
}
