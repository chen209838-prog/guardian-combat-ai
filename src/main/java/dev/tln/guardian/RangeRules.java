package dev.tln.guardian;

/**
 * Pure geometric hit tests shared by both golems' abilities.
 *
 * <p>All inputs are relative offsets in blocks; a small epsilon absorbs floating-point error at the
 * boundaries. No game types, so the whole surface is unit-testable (see {@code RangeRulesTest}).
 */
final class RangeRules {
  private RangeRules() {}

  /** Point inside a sphere of radius {@code r} centered at the origin. */
  static boolean sphere(double dx, double dy, double dz, double r) {
    return r >= 0 && dx * dx + dy * dy + dz * dz <= r * r + 1e-8;
  }

  /** Point inside a vertical cylinder of radius {@code r} and half-height {@code height}. */
  static boolean ground(double dx, double dy, double dz, double r, double height) {
    return r >= 0 && Math.abs(dy) <= height && dx * dx + dz * dz <= r * r + 1e-8;
  }

  /** Point within {@code width} of the segment {@code (0,0,0) -> (dx,dy,dz)}. */
  static boolean segment(
      double x, double y, double z, double dx, double dy, double dz, double width) {
    double len = dx * dx + dy * dy + dz * dz;
    if (len < 1e-8) return false;
    double u = (x * dx + y * dy + z * dz) / len;
    if (u < 0 || u > 1) return false;
    return sphere(x - dx * u, y - dy * u, z - dz * u, width);
  }

  /** Horizontal {@link #segment}: ignores the segment's Y and bounds the point's Y instead. */
  static boolean sweep(
      double x, double y, double z, double dx, double dz, double width, double height) {
    return Math.abs(y) <= height && segment(x, 0, z, dx, 0, dz, width);
  }

  /** Diagonal sweep: projects the point onto the XZ segment and checks the Y slope as well. */
  static boolean slopedSweep(
      double x, double y, double z, double dx, double dy, double dz, double width, double height) {
    double len = dx * dx + dz * dz;
    if (len < 1e-8) return false;
    double u = (x * dx + z * dz) / len;
    if (u < 0 || u > 1) return false;
    return Math.abs(y - dy * u) <= height && sphere(x - dx * u, 0, z - dz * u, width);
  }

  /** Whether two vertical intervals overlap within {@code reach}. */
  static boolean verticalOverlap(double minA, double maxA, double minB, double maxB, double reach) {
    return reach >= 0 && minA <= maxB + reach && minB <= maxA + reach;
  }

  /** Distance budget check with epsilon slack. */
  static boolean withinBudget(double traveled, double next, double range) {
    return traveled >= 0 && next >= 0 && traveled + next <= range + 1e-8;
  }
}
