package dev.tln.guardian;

import net.minecraft.world.entity.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Ability geometry in world space.
 *
 * <p>Turns entities into the relative offsets expected by {@link RangeRules}, adds per-skill foot
 * bands, and probes line-of-sight with a collision clip. Distances are in blocks.
 */
final class SkillRange {
  static final double GROUND_HEIGHT = 2.5,
      WAVE_WIDTH = 1.5,
      CHARGE_WIDTH = 1.4,
      CHARGE_HEIGHT = 1.0;

  private SkillRange() {}

  static boolean ground(Entity origin, Entity target, double r, double height) {
    Vec3 d = target.position().subtract(origin.position());
    return RangeRules.ground(d.x, d.y, d.z, r, height);
  }

  /** Foot band (half-height) for an iron skill, matching the visual silhouette. */
  static double height(IronSettings.Skill k) {
    return switch (k) {
      case SLAM, LAST -> 1.25;
      case PULL, TAUNT, GUARD -> 2;
      default -> 2;
    };
  }

  /** Foot band (half-height) for a snow skill, matching the visual silhouette. */
  static double height(SnowSettings.Skill k) {
    return switch (k) {
      case FIELD -> 1.25;
      case BURST -> 1.5;
      case ZERO -> 2.5;
      case DODGE -> 1.5;
      default -> 2;
    };
  }

  /** Melee reach: same-level cylinder plus a tight vertical-overlap band. */
  static boolean nearMelee(Entity a, Entity b, double r) {
    Vec3 d = b.position().subtract(a.position());
    return RangeRules.ground(d.x, 0, d.z, r, 0)
        && RangeRules.verticalOverlap(
            a.getBoundingBox().minY,
            a.getBoundingBox().maxY,
            b.getBoundingBox().minY,
            b.getBoundingBox().maxY,
            .25)
        && Math.abs(d.y) <= 1.5;
  }

  static boolean chargeTarget(Entity a, Entity b, double r) {
    Vec3 d = b.position().subtract(a.position());
    return RangeRules.ground(d.x, d.y, d.z, r, 2) && point(a.position(), b.position(), r);
  }

  static boolean groundClear(Entity a, Entity b) {
    return clear(a, a.position().add(0, .35, 0), b.position().add(0, .35, 0));
  }

  static boolean point(Vec3 origin, Vec3 target, double r) {
    Vec3 d = target.subtract(origin);
    return RangeRules.sphere(d.x, d.y, d.z, r);
  }

  static boolean segment(Vec3 a, Vec3 b, Vec3 q, double w) {
    Vec3 d = b.subtract(a), p = q.subtract(a);
    return RangeRules.segment(p.x, p.y, p.z, d.x, d.y, d.z, w);
  }

  static boolean sweep(Vec3 a, Vec3 b, Entity q) {
    Vec3 d = b.subtract(a), p = q.position().subtract(a);
    return RangeRules.slopedSweep(p.x, p.y, p.z, d.x, d.y, d.z, CHARGE_WIDTH, CHARGE_HEIGHT);
  }

  static Vec3 center(Entity e) {
    return e.position().add(0, e.getBbHeight() * .55, 0);
  }

  /** True when nothing blocks the line from {@code a} to {@code b}. */
  static boolean clear(Entity source, Vec3 a, Vec3 b) {
    return source
            .level()
            .clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source))
            .getType()
        == HitResult.Type.MISS;
  }
}
