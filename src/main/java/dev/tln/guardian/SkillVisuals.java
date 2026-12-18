package dev.tln.guardian;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Particle silhouettes and sounds for each ability.
 *
 * <p>Every emitter is gated on {@link Settings#PARTICLES} / {@link Settings#SOUNDS} and routes
 * through {@link Combat#sendBudgeted} so the shared per-level visual budget applies. Visuals only;
 * no combat effect is applied here.
 */
final class SkillVisuals {
  private SkillVisuals() {}

  // --- Shape primitives ---

  private static void at(ServerLevel l, ParticleOptions p, Vec3 v, int count, double spread) {
    if (Settings.PARTICLES.get())
      Combat.sendBudgeted(l, p, v.x, v.y, v.z, count, spread, spread, spread, .025);
  }

  private static Vec3 center(Entity e) {
    return e.position().add(0, e.getBbHeight() * .5, 0);
  }

  private static Vec3 dir(Mob m, LivingEntity t) {
    Vec3 d = t == null ? m.getLookAngle() : t.position().subtract(m.position());
    d = d.multiply(1, 0, 1);
    return d.lengthSqr() < .001 ? new Vec3(0, 0, 1) : d.normalize();
  }

  /** Scale a particle count for a skill's power, never dropping below one. */
  private static int cnt(int base, double f) {
    return Math.max(1, (int) Math.round(base * f));
  }

  private static void ring(ServerLevel l, ParticleOptions p, Vec3 o, double r, int n) {
    for (int i = 0; i < n; i++) {
      double a = i * Math.PI * 2 / n;
      at(l, p, o.add(r * Math.cos(a), 0, r * Math.sin(a)), 2, .09);
    }
  }

  private static void line(ServerLevel l, ParticleOptions p, Vec3 a, Vec3 b, int n) {
    for (int i = 0; i <= n; i++) at(l, p, a.lerp(b, i / (double) n), 1, .06);
  }

  private static void pillars(ServerLevel l, ParticleOptions p, Vec3 o, double r, double h, int n) {
    for (int i = 0; i < n; i++) {
      double a = i * Math.PI * 2 / n;
      Vec3 q = o.add(r * Math.cos(a), 0, r * Math.sin(a));
      line(l, p, q, q.add(0, h, 0), 5);
    }
  }

  private static void spokes(ServerLevel l, ParticleOptions p, Vec3 o, double r, int n) {
    for (int i = 0; i < n; i++) {
      double a = i * Math.PI * 2 / n;
      line(l, p, o, o.add(r * Math.cos(a), 0, r * Math.sin(a)), 5);
    }
  }

  private static void arc(ServerLevel l, ParticleOptions p, Vec3 o, Vec3 d, double r) {
    Vec3 side = new Vec3(-d.z, 0, d.x);
    for (int i = -6; i <= 6; i++) {
      double a = i * Math.PI / 16;
      at(l, p, o.add(d.scale(r * Math.cos(a))).add(side.scale(r * Math.sin(a))), 2, .07);
    }
  }

  /** Hollow hemisphere shell: rings of latitude shrinking toward the dome cap. */
  private static void dome(ServerLevel l, ParticleOptions p, Vec3 o, double r, int rings) {
    if (r <= 0) return;
    for (int j = 1; j <= rings; j++) {
      double lat = Math.PI * .5 * j / (rings + 1);
      double rr = r * Math.cos(lat), y = r * Math.sin(lat) * .7;
      int m = Math.max(6, (int) Math.round(14 * Math.cos(lat)));
      for (int i = 0; i < m; i++) {
        double a = i * Math.PI * 2 / m;
        at(l, p, o.add(rr * Math.cos(a), y, rr * Math.sin(a)), 1, .05);
      }
    }
  }

  /** Rising helix of particles. */
  private static void spiral(
      ServerLevel l, ParticleOptions p, Vec3 o, double r, double h, int turns, int steps) {
    for (int i = 0; i <= steps; i++) {
      double t = i / (double) steps, a = t * turns * Math.PI * 2;
      at(l, p, o.add(r * Math.cos(a), t * h, r * Math.sin(a)), 1, .05);
    }
  }

  /** Outward spokes at alternating radii, like a ground bloom. */
  private static void burst(ServerLevel l, ParticleOptions p, Vec3 o, double r, int n) {
    for (int i = 0; i < n; i++) {
      double a = i * Math.PI * 2 / n, rr = r * (i % 2 == 0 ? 1 : .6);
      at(l, p, o.add(rr * Math.cos(a), .05, rr * Math.sin(a)), 2, .08);
    }
  }

  /** Thick multi-strand beam between two points, for punch streaks and shock lines. */
  private static void beam(
      ServerLevel l, ParticleOptions p, Vec3 a, Vec3 b, double w, int n, int strands) {
    Vec3 d = b.subtract(a);
    if (d.lengthSqr() < 1e-4) return;
    Vec3 fw = d.normalize();
    Vec3 side = new Vec3(-fw.z, 0, fw.x);
    side = side.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : side.normalize();
    Vec3 up = fw.cross(side).normalize();
    for (int s = 0; s < strands; s++) {
      double ang = s * Math.PI * 2 / strands;
      Vec3 off = side.scale(Math.cos(ang) * w).add(up.scale(Math.sin(ang) * w));
      line(l, p, a.add(off), b.add(off), n);
    }
  }

  /** Visual intensity for the iron golem, tied to the same awakening curve as its damage. */
  private static double power(Mob g) {
    return 1
        + (IronBalance.damageScale(g.getHealth(), g.getMaxHealth(), IronSettings.LOW_HP.get()) - 1)
            * 2;
  }

  // --- Iron golem ---

  /** Wind-up visual for an iron skill, drawn while the cast is charging. */
  static void ironCast(ServerLevel l, Mob g, IronSettings.Skill k, LivingEntity t) {
    if (!Settings.PARTICLES.get() && !Settings.SOLID_SHAPES.get()) return;
    Vec3 o = center(g), d = dir(g, t);
    ParticleOptions p = Combat.ironFx(k);
    switch (k) {
      case PUNCH -> {
        Vec3 fist = o.add(d.scale(.85)).add(0, .3, 0);
        at(l, p, fist, 16, .22);
        at(l, ParticleTypes.ELECTRIC_SPARK, fist, 10, .12);
        spiral(l, ParticleTypes.ELECTRIC_SPARK, g.position().add(0, .2, 0), .6, 1.5, 2, 8);
      }
      case SLAM -> {
        for (int i = 0; i < 4; i++)
          at(l, p, g.position().add((i % 2 == 0 ? -.5 : .5), 1.8 + i * .22, 0), 4, .15);
        at(l, ParticleTypes.LARGE_SMOKE, g.position().add(0, .1, 0), 6, .4);
      }
      case CHARGE -> {
        line(l, p, o, o.add(d.scale(3)), 8);
        at(l, ParticleTypes.CLOUD, o.add(0, .1, 0), 10, .35);
      }
      case PULL -> {
        ring(l, p, g.position().add(0, .25, 0), 2.5, 12);
        spiral(l, Combat.blockFx(Blocks.CHAIN), g.position().add(0, .2, 0), 2.2, 1.2, 1, 14);
      }
      case WAVE -> {
        arc(l, p, o, d, 1.8);
        at(l, ParticleTypes.ENCHANTED_HIT, o.add(d.scale(1.2)), 8, .2);
      }
      case TAUNT -> {
        ring(l, p, o.add(0, .8, 0), 1.2, 12);
        at(l, ParticleTypes.NOTE, o.add(0, 2.4, 0), 6, .5);
      }
      case GUARD -> {
        if (Settings.SOLID_SHAPES.get()) {
          DisplayVisuals.pillars(
              l, g.position().add(0, .15, 0), 1.2, 2.4, 4, Blocks.IRON_BLOCK, 30);
          DisplayVisuals.halo(l, g.position(), 1.5, Blocks.IRON_BLOCK, 30);
        } else {
          pillars(l, p, g.position().add(0, .15, 0), 1.2, 2.4, 4);
          dome(l, ParticleTypes.END_ROD, g.position().add(0, .1, 0), 1.5, 2);
        }
      }
      case LAST -> {
        if (Settings.SOLID_SHAPES.get()) {
          DisplayVisuals.ring(l, g.position(), 1.4, 8, Blocks.SMOOTH_STONE, 40);
          DisplayVisuals.pillars(
              l, g.position().add(0, .1, 0), 1.5, 3.0, 6, Blocks.IRON_BLOCK, 40);
        } else {
          at(l, p, o, 36, .6);
          ring(l, ParticleTypes.CRIT, o, 1.1, 12);
          spiral(l, ParticleTypes.FLAME, g.position().add(0, .1, 0), 1.4, 3.2, 3, 12);
        }
      }
    }
  }

  /** Impact visual and sound for an iron skill, drawn when it resolves. */
  static void ironRelease(ServerLevel l, Mob g, IronSettings.Skill k, LivingEntity t, double r) {
    Vec3 o = g.position().add(0, .18, 0), d = dir(g, t);
    ParticleOptions p = Combat.ironFx(k);
    double f = power(g);
    r = Math.max(0, r);
    if (Settings.PARTICLES.get() || Settings.SOLID_SHAPES.get())
      switch (k) {
        case PUNCH -> {
          if (t != null) {
            Vec3 q = center(t);
            beam(l, ParticleTypes.CRIT, o.add(0, .9, 0), q, .12, 12, 1);
            arc(l, p, q, d, .8);
            arc(l, ParticleTypes.SWEEP_ATTACK, q, d, .75);
            at(l, ParticleTypes.CRIT, q, cnt(18, f), .35);
            at(l, ParticleTypes.ELECTRIC_SPARK, q, cnt(12, f), .25);
          }
        }
        case SLAM -> {
          if (Settings.SOLID_SHAPES.get()) {
            DisplayVisuals.halo(l, o, r, Blocks.STONE, 16);
            DisplayVisuals.ring(l, o, r * .55, 12, Blocks.COBBLESTONE, 16);
          } else {
            ring(l, p, o, r * .45, 16);
            ring(l, p, o, r, 24);
            spokes(l, p, o, r, 8);
            dome(l, ParticleTypes.CLOUD, o.add(0, .05, 0), r, 2);
          }
          at(l, ParticleTypes.DUST_PLUME, o, cnt(28, f), .6);
          at(l, ParticleTypes.EXPLOSION, o.add(0, .2, 0), 2, .3);
        }
        case CHARGE -> {
          Vec3 side = new Vec3(-d.z, 0, d.x);
          for (int i = 0; i < 2; i++) {
            Vec3 q = o.add(side.scale(i == 0 ? -.65 : .65));
            line(l, p, q, q.add(d.scale(4)), 10);
          }
          at(l, ParticleTypes.CLOUD, o, cnt(16, f), .5);
          at(l, ParticleTypes.GUST, o.add(0, .3, 0), 6, .4);
        }
        case PULL -> {
          for (int i = 0; i < 3; i++) ring(l, p, o.add(0, .3 + i * .3, 0), r * (1 - i * .28), 16);
          spokes(l, Combat.blockFx(Blocks.CHAIN), o.add(0, .5, 0), r, 6);
          spiral(l, Combat.blockFx(Blocks.CHAIN), o.add(0, .2, 0), r, 1.4, 2, 16);
          at(l, ParticleTypes.CLOUD, o.add(0, .4, 0), cnt(14, f), .5);
        }
        case WAVE -> {
          if (t != null) {
            Vec3 end = SkillRange.center(t), start = SkillRange.center(g);
            Vec3 side = new Vec3(-d.z, 0, d.x);
            for (int i = -1; i <= 1; i++)
              line(
                  l,
                  p,
                  start.add(side.scale(i * SkillRange.WAVE_WIDTH)),
                  end.add(side.scale(i * SkillRange.WAVE_WIDTH)),
                  24);
            ring(l, p, end, .3, 8);
            at(l, ParticleTypes.SONIC_BOOM, start.add(d.scale(r * .6)), 1, .1);
            at(l, ParticleTypes.ENCHANTED_HIT, end, cnt(18, f), .35);
          }
        }
        case TAUNT -> {
          for (int i = 0; i < 3; i++) ring(l, p, o.add(0, .45 + i * .8, 0), r * (i + 1) / 3, 16);
          at(l, ParticleTypes.NOTE, center(g).add(0, 2.4, 0), 10, .6);
          at(l, ParticleTypes.END_ROD, center(g).add(0, 2.2, 0), 12, .5);
        }
        case GUARD -> {
          if (Settings.SOLID_SHAPES.get()) {
            DisplayVisuals.pillars(l, o, 1.3, 2.7, 8, Blocks.IRON_BLOCK, 30);
            DisplayVisuals.ring(l, o.add(0, 1.4, 0), 1.3, 12, Blocks.IRON_BLOCK, 30);
          } else {
            pillars(l, p, o, 1.3, 2.7, 8);
            ring(l, p, o.add(0, 1.4, 0), 1.3, 16);
            dome(l, ParticleTypes.END_ROD, o, 1.5, 3);
          }
        }
        case LAST -> {
          if (Settings.SOLID_SHAPES.get()) {
            DisplayVisuals.halo(l, o, r, Blocks.SMOOTH_STONE, 40);
            DisplayVisuals.pillars(l, o, r * .65, 3, 8, Blocks.IRON_BLOCK, 40);
          } else {
            ring(l, p, o, r, 24);
            pillars(l, Combat.blockFx(Blocks.IRON_BLOCK), o, r * .65, 3, 8);
            dome(l, ParticleTypes.END_ROD, o, r * .8, 3);
          }
          at(l, ParticleTypes.CRIT, center(g), cnt(36, f), .8);
          at(l, ParticleTypes.EXPLOSION_EMITTER, o.add(0, .5, 0), 1, .1);
          at(l, ParticleTypes.FLAME, o.add(0, .1, 0), cnt(20, f), .5);
        }
      }
    switch (k) {
      case PUNCH -> Combat.sound(l, g, SoundEvents.IRON_GOLEM_ATTACK, 1.2f, 1.15f);
      case SLAM -> Combat.sound(l, g, SoundEvents.STONE_BREAK, 1.2f, .55f);
      case CHARGE -> Combat.sound(l, g, SoundEvents.IRON_GOLEM_STEP, 1.3f, .85f);
      case PULL -> Combat.sound(l, g, SoundEvents.CHAIN_PLACE, 1.2f, .65f);
      case WAVE -> Combat.sound(l, g, SoundEvents.WARDEN_SONIC_BOOM, 1f, 1.4f);
      case TAUNT -> Combat.sound(l, g, SoundEvents.ANVIL_LAND, .8f, .65f);
      case GUARD -> Combat.sound(l, g, SoundEvents.IRON_GOLEM_REPAIR, 1, .65f);
      case LAST -> {
        Combat.sound(l, g, SoundEvents.ANVIL_LAND, 1.15f, 1.15f);
        Combat.sound(l, g, SoundEvents.BEACON_ACTIVATE, 1.2f, 1.2f);
      }
    }
  }

  /** One-shot "awakening" flourish the first time an iron golem drops into its lowest phase. */
  static void ironAwaken(ServerLevel l, Mob g) {
    if (!Settings.PARTICLES.get() && !Settings.SOLID_SHAPES.get()) return;
    Vec3 o = g.position().add(0, .15, 0);
    if (Settings.SOLID_SHAPES.get()) {
      DisplayVisuals.halo(l, o, 2.2, Blocks.IRON_BLOCK, 40);
      DisplayVisuals.pillars(l, o, 1.4, 3, 8, Blocks.IRON_BLOCK, 40);
    } else {
      burst(l, ParticleTypes.FLAME, o.add(0, .1, 0), 2.2, 20);
      burst(l, ParticleTypes.CRIT, o.add(0, .1, 0), 1.4, 16);
      spiral(l, ParticleTypes.ELECTRIC_SPARK, o, 1.6, 2.8, 3, 16);
      ring(l, ParticleTypes.CRIT, o, 2.4, 24);
      pillars(l, Combat.blockFx(Blocks.IRON_BLOCK), o, 1.4, 3, 8);
      dome(l, ParticleTypes.END_ROD, o, 1.8, 3);
    }
  }

  /** Repeating ring while Iron Bulwark is active. */
  static void guardPulse(ServerLevel l, Mob g) {
    if (!Settings.PARTICLES.get() && !Settings.SOLID_SHAPES.get()) return;
    Vec3 o = g.position().add(0, .3, 0);
    if (Settings.SOLID_SHAPES.get()) {
      DisplayVisuals.halo(l, o, 1.3, Blocks.IRON_BLOCK, 12);
    } else {
      ParticleOptions p = Combat.blockFx(Blocks.IRON_BLOCK);
      ring(l, p, o, 1.3, 12);
      ring(l, p, o.add(0, 1.8, 0), 1.3, 12);
      at(l, ParticleTypes.END_ROD, o.add(0, 1.85, 0), 4, .5);
    }
  }

  // --- Snow golem ---

  /** Cast visual and sound for a snow skill. */
  static void snowCast(ServerLevel l, Mob g, SnowSettings.Skill k, LivingEntity target, double r) {
    Vec3 o = g.position().add(0, .14, 0), d = dir(g, target);
    ParticleOptions p = Combat.snowFx(k);
    r = Math.max(0, r);
    if (Settings.PARTICLES.get() || Settings.SOLID_SHAPES.get())
      switch (k) {
        case SNIPER -> {
          Vec3 q = center(g).add(d.scale(.65));
          line(l, p, q, q.add(d.scale(2.4)), 8);
          at(l, p, q, 12, .15);
          line(l, ParticleTypes.END_ROD, q, q.add(d.scale(2.4)), 6);
        }
        case VOLLEY -> {
          for (int i = -2; i <= 2; i++) arc(l, p, center(g).add(0, i * .16, 0), d, .8);
          at(l, ParticleTypes.CLOUD, center(g).add(d.scale(.5)), 8, .25);
        }
        case BURST -> {
          spokes(l, p, o, r, 10);
          ring(l, p, o, r, 20);
          at(l, ParticleTypes.SNOWFLAKE, center(g), 32, .8);
          burst(l, ParticleTypes.ITEM_SNOWBALL, o.add(0, .4, 0), r, 14);
          at(l, ParticleTypes.POOF, o.add(0, .2, 0), 10, .5);
        }
        case PRISON -> {
          if (target != null) cage(l, target);
        }
        case SHIELD -> {
          if (Settings.SOLID_SHAPES.get()) {
            DisplayVisuals.pillars(l, o, .85, 1.9, 6, Blocks.PACKED_ICE, 40);
            DisplayVisuals.cube(l, o.add(0, 1.8, 0), .5, Blocks.PACKED_ICE, 40);
          } else {
            pillars(l, p, o, .85, 1.9, 6);
            ring(l, p, o.add(0, 1.8, 0), .85, 12);
            dome(l, ParticleTypes.SNOWFLAKE, o, 1.0, 2);
          }
        }
        case DODGE -> {
          at(l, ParticleTypes.SNOWFLAKE, center(g), 20, .4);
          at(l, ParticleTypes.POOF, o, 12, .35);
        }
        case FIELD -> {
          if (Settings.SOLID_SHAPES.get()) {
            DisplayVisuals.ring(l, o, r, 20, Blocks.POWDER_SNOW, 30);
          } else {
            ring(l, p, o, r, 24);
            ring(l, ParticleTypes.SNOWFLAKE, o, r * .55, 16);
            dome(l, ParticleTypes.SNOWFLAKE, o, r * .9, 2);
          }
        }
        case ZERO -> {
          if (Settings.SOLID_SHAPES.get()) {
            DisplayVisuals.halo(l, o, r, Blocks.BLUE_ICE, 60);
            DisplayVisuals.pillars(l, o, r * .75, 2.8, 10, Blocks.BLUE_ICE, 60);
            DisplayVisuals.ring(l, o.add(0, 1.2, 0), r, 20, Blocks.PACKED_ICE, 60);
          } else {
            ring(l, p, o, r, 24);
            pillars(l, p, o, r * .75, 2.8, 10);
            spokes(l, p, o, r, 8);
            dome(l, ParticleTypes.SNOWFLAKE, o, r * .9, 3);
          }
          at(l, ParticleTypes.SNOWFLAKE, center(g), 48, .9);
          at(l, ParticleTypes.SONIC_BOOM, center(g).add(d.scale(r * .5)), 1, .1);
          at(l, ParticleTypes.EXPLOSION, o.add(0, .4, 0), 3, .5);
        }
      }
    switch (k) {
      case SNIPER -> Combat.sound(l, g, SoundEvents.SNOW_GOLEM_SHOOT, 1, 1.45f);
      case VOLLEY -> Combat.sound(l, g, SoundEvents.SNOW_GOLEM_SHOOT, 1, .8f);
      case BURST -> Combat.sound(l, g, SoundEvents.SNOW_BREAK, 1.3f, .65f);
      case PRISON -> Combat.sound(l, g, SoundEvents.GLASS_BREAK, 1, .85f);
      case SHIELD -> Combat.sound(l, g, SoundEvents.GLASS_PLACE, 1, .65f);
      case DODGE -> Combat.sound(l, g, SoundEvents.SNOW_STEP, 1, 1.5f);
      case FIELD -> Combat.sound(l, g, SoundEvents.SNOW_PLACE, 1, .65f);
      case ZERO -> {
        Combat.sound(l, g, SoundEvents.GLASS_BREAK, 1.3f, .5f);
        Combat.sound(l, g, SoundEvents.AMETHYST_BLOCK_CHIME, 1.4f, .6f);
      }
    }
  }

  /** Trail drawn along a planned Frost Dodge escape path. */
  static void dodgePath(ServerLevel l, Mob g, Vec3 end) {
    if (Settings.PARTICLES.get())
      line(
          l,
          Combat.blockFx(Blocks.SNOW_BLOCK),
          g.position().add(0, .14, 0),
          end.add(0, .14, 0),
          12);
  }

  /** Ice cage built around a Frost Prison target. */
  static void cage(ServerLevel l, LivingEntity t) {
    if (!Settings.PARTICLES.get() && !Settings.SOLID_SHAPES.get()) return;
    Vec3 o = t.position().add(0, .1, 0);
    double r = Math.max(.45, t.getBbWidth() * .68), h = Math.min(4, t.getBbHeight() + .3);
    if (Settings.SOLID_SHAPES.get()) {
      DisplayVisuals.pillars(l, o, r, h, 4, Blocks.PACKED_ICE, 60);
      DisplayVisuals.ring(l, o, r, 6, Blocks.PACKED_ICE, 60);
      DisplayVisuals.ring(l, o.add(0, h, 0), r, 6, Blocks.PACKED_ICE, 60);
    } else {
      ParticleOptions p = Combat.blockFx(Blocks.PACKED_ICE);
      pillars(l, p, o, r, h, 4);
      ring(l, p, o, r, 8);
      ring(l, p, o.add(0, h, 0), r, 8);
      at(l, ParticleTypes.SNOWFLAKE, o.add(0, h * .5, 0), 8, r * .9);
    }
  }

  /** Repeating field ring while Winter Field is active. */
  static void fieldPulse(ServerLevel l, Mob g, double r) {
    if (!Settings.PARTICLES.get() && !Settings.SOLID_SHAPES.get()) return;
    Vec3 o = g.position().add(0, .15, 0);
    if (Settings.SOLID_SHAPES.get()) {
      DisplayVisuals.halo(l, o, r, Blocks.POWDER_SNOW, 22);
    } else {
      ring(l, Combat.blockFx(Blocks.POWDER_SNOW), o, r, 24);
      for (int i = 0; i < 8; i++) {
        double a = i * Math.PI / 4 + g.tickCount * .03;
        at(
            l,
            ParticleTypes.SNOWFLAKE,
            o.add(Math.cos(a) * r * .6, .35, Math.sin(a) * r * .6),
            3,
            .2);
      }
    }
  }

  /** Repeating ring while Frost Shield is up. */
  static void shieldPulse(ServerLevel l, Mob g) {
    if (!Settings.PARTICLES.get() && !Settings.SOLID_SHAPES.get()) return;
    Vec3 o = g.position().add(0, .2, 0);
    if (Settings.SOLID_SHAPES.get()) {
      DisplayVisuals.halo(l, o, .85, Blocks.PACKED_ICE, 12);
    } else {
      ParticleOptions p = Combat.blockFx(Blocks.PACKED_ICE);
      ring(l, p, o, .85, 12);
      ring(l, p, o.add(0, 1.5, 0), .85, 12);
      at(l, ParticleTypes.SNOWFLAKE, o.add(0, .9, 0), 4, .6);
    }
  }

  /** Per-tick trail for a fired snowball, keyed by its shot kind. */
  static void shotTrail(ServerLevel l, Entity b, String kind) {
    if (!Settings.PARTICLES.get()) return;
    Vec3 p = center(b), d = b.getDeltaMovement().normalize();
    if (kind.equals("sniper")) {
      line(l, Combat.blockFx(Blocks.BLUE_ICE), p, p.subtract(d.scale(1.8)), 5);
      at(l, ParticleTypes.END_ROD, p, 1, .04);
    } else if (kind.equals("volley")) {
      at(l, Combat.blockFx(Blocks.PACKED_ICE), p, 3, .09);
    } else if (kind.equals("heal")) {
      at(l, ParticleTypes.HAPPY_VILLAGER, p, 1, .07);
      at(l, Combat.blockFx(Blocks.SNOW_BLOCK), p, 2, .06);
    } else at(l, Combat.blockFx(Blocks.SNOW_BLOCK), p, 2, .07);
  }
}
