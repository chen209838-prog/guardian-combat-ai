package dev.tln.guardian;

/** Cap, reuse and no-underflow checks for {@link DisplayBudget}. */
public final class DisplayBudgetTest {
  static int n;

  static void check(boolean b) {
    n++;
    if (!b) throw new AssertionError("display budget " + n);
  }

  public static void main(String[] args) {
    // Region ceiling and slot reuse.
    DisplayBudget r = new DisplayBudget();
    check(r.live() == 0);
    for (int i = 0; i < 24; i++) check(r.admit(0, 0));
    check(!r.admit(0, 0));
    check(r.live() == 24);
    check(r.admit(64, 0)); // a neighbouring region still has room
    r.release(0, 0); // free one in the crowded region
    check(r.admit(0, 0)); // ...and it fits again
    check(r.live() == 25);
    r.release(128, 0); // releasing an empty region is a no-op
    check(r.live() == 25);

    // Non-finite coordinates never consume a slot.
    DisplayBudget f = new DisplayBudget();
    check(!f.admit(Double.NaN, 0));
    check(!f.admit(0, Double.POSITIVE_INFINITY));
    check(f.live() == 0);

    // World ceiling across regions: 96 live, then refused.
    DisplayBudget w = new DisplayBudget();
    for (int g = 0; g < 4; g++) for (int i = 0; i < 24; i++) check(w.admit(g * 64, 0));
    check(w.live() == 96);
    check(!w.admit(4 * 64, 0));

    // Draining an empty budget never underflows.
    DisplayBudget d = new DisplayBudget();
    for (int i = 0; i < 40; i++) d.release(0, 0);
    check(d.live() == 0);

    System.out.println("DisplayBudget: " + n + " checks passed");
  }
}
