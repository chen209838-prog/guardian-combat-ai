package dev.tln.guardian;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-level particle rate limiter.
 *
 * <p>Caps how many particle send calls and how many particles a single server level may emit per
 * game tick, both globally and per 64-block region, so massed golem abilities cannot flood clients.
 * Counters reset each tick. Instance state; one instance per {@link
 * net.minecraft.server.level.ServerLevel}.
 */
final class VisualBudget {
  private static final int WORLD_PACKETS = 1024,
      WORLD_PARTICLES = 4096,
      REGION_PACKETS = 256,
      REGION_PARTICLES = 1024;

  private static final class Counter {
    int packets, particles;
  }

  private final Map<Long, Counter> regions = new HashMap<>();
  private long tick = Long.MIN_VALUE;
  private int packets, particles;

  /** Returns how many of {@code requested} particles may be emitted, honoring world/region caps. */
  int admit(long now, double x, double z, int requested) {
    if (requested <= 0 || !Double.isFinite(x) || !Double.isFinite(z)) return 0;
    if (now != tick) {
      tick = now;
      packets = particles = 0;
      regions.clear();
    }
    if (packets >= WORLD_PACKETS || particles >= WORLD_PARTICLES) return 0;
    long key = ((long) (int) Math.floor(x / 64) << 32) | ((int) Math.floor(z / 64) & 0xffffffffL);
    Counter r = regions.computeIfAbsent(key, k -> new Counter());
    if (r.packets >= REGION_PACKETS || r.particles >= REGION_PARTICLES) return 0;
    int allowed =
        Math.min(
            64,
            Math.min(
                requested, Math.min(WORLD_PARTICLES - particles, REGION_PARTICLES - r.particles)));
    if (allowed <= 0) return 0;
    packets++;
    particles += allowed;
    r.packets++;
    r.particles += allowed;
    return allowed;
  }
}
