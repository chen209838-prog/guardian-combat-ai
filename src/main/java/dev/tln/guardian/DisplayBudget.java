package dev.tln.guardian;

import java.util.HashMap;
import java.util.Map;

/**
 * Live cap for the block-display shapes drawn by {@link DisplayVisuals}.
 *
 * <p>Unlike the per-tick particle {@link VisualBudget}, display entities persist across ticks, so
 * this tracks concurrent live displays globally and per 64-block region, and frees a slot when a
 * display despawns. Pure arithmetic; no game types, so it unit-tests without a runtime.
 */
final class DisplayBudget {
  private static final int WORLD_LIVE = 96, REGION_LIVE = 24;

  private final Map<Long, Integer> regions = new HashMap<>();
  private int live;

  /** Returns true and reserves a slot when another display may spawn at (x, z). */
  boolean admit(double x, double z) {
    if (!Double.isFinite(x) || !Double.isFinite(z)) return false;
    if (live >= WORLD_LIVE) return false;
    long key = region(x, z);
    int r = regions.getOrDefault(key, 0);
    if (r >= REGION_LIVE) return false;
    live++;
    regions.put(key, r + 1);
    return true;
  }

  /** Frees the slot held by a display that despawned at (x, z); a no-op for an empty region. */
  void release(double x, double z) {
    if (!Double.isFinite(x) || !Double.isFinite(z)) return;
    long key = region(x, z);
    int r = regions.getOrDefault(key, 0);
    if (r <= 0) return;
    live--;
    if (r == 1) regions.remove(key);
    else regions.put(key, r - 1);
  }

  /** Number of currently reserved slots. */
  int live() {
    return live;
  }

  private static long region(double x, double z) {
    return ((long) (int) Math.floor(x / 64) << 32) | ((int) Math.floor(z / 64) & 0xffffffffL);
  }
}
