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

  // --- Iron golem ---

  /** Wind-up visual for an iron skill, drawn while the cast is charging. */
  static void ironCast(ServerLevel l, Mob g, IronSettings.Skill k, LivingEntity t) {
    if (!Settings.PARTICLES.get()) return;
    Vec3 o = center(g), d = dir(g, t);
    ParticleOptions p = Combat.ironFx(k);
    switch (k) {
      case PUNCH -> {
        at(l, p, o.add(d.scale(.85)).add(0, .3, 0), 20, .24);
      }
      case SLAM -> {
        for (int i = 0; i < 4; i++)
          at(l, p, g.position().add((i % 2 == 0 ? -.5 : .5), 1.8 + i * .22, 0), 4, .15);
      }
      case CHARGE -> {
        line(l, p, o, o.add(d.scale(3)), 8);
      }
      case PULL -> {
        ring(l, p, g.position().add(0, .25, 0), 2.5, 12);
      }
      case WAVE -> {
        arc(l, p, o, d, 1.8);
      }
      case TAUNT -> {
        ring(l, p, o.add(0, .8, 0), 1.2, 12);
      }
      case GUARD -> {
        pillars(l, p, g.position().add(0, .15, 0), 1.2, 2.4, 4);
      }
      case LAST -> {
        at(l, p, o, 36, .6);
        ring(l, ParticleTypes.CRIT, o, 1.1, 12);
      }
    }
  }

  /** Impact visual and sound for an iron skill, drawn when it resolves. */
  static void ironRelease(ServerLevel l, Mob g, IronSettings.Skill k, LivingEntity t, double r) {
    Vec3 o = g.position().add(0, .18, 0), d = dir(g, t);
    ParticleOptions p = Combat.ironFx(k);
    r = Math.max(0, r);
    if (Settings.PARTICLES.get())
      switch (k) {
        case PUNCH -> {
          if (t != null) {
            Vec3 q = center(t);
            arc(l, p, q, d, .8);
            at(l, ParticleTypes.CRIT, q, 18, .35);
          }
        }
        case SLAM -> {
          ring(l, p, o, r * .45, 16);
          ring(l, p, o, r, 24);
          spokes(l, p, o, r, 8);
          at(l, p, o.add(0, .4, 0), 28, .6);
        }
        case CHARGE -> {
          Vec3 side = new Vec3(-d.z, 0, d.x);
          for (int i = 0; i < 2; i++) {
            Vec3 q = o.add(side.scale(i == 0 ? -.65 : .65));
            line(l, p, q, q.add(d.scale(4)), 10);
          }
        }
        case PULL -> {
          for (int i = 0; i < 3; i++) ring(l, p, o.add(0, .3 + i * .3, 0), r * (1 - i * .28), 16);
          spokes(l, Combat.blockFx(Blocks.CHAIN), o.add(0, .5, 0), r, 6);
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
          }
        }
        case TAUNT -> {
          for (int i = 0; i < 3; i++) ring(l, p, o.add(0, .45 + i * .8, 0), r * (i + 1) / 3, 16);
        }
        case GUARD -> {
          pillars(l, p, o, 1.3, 2.7, 8);
          ring(l, p, o.add(0, 1.4, 0), 1.3, 16);
        }
        case LAST -> {
          ring(l, p, o, r, 24);
          pillars(l, Combat.blockFx(Blocks.IRON_BLOCK), o, r * .65, 3, 8);
          at(l, ParticleTypes.CRIT, center(g), 36, .8);
        }
      }
    switch (k) {
      case PUNCH -> Combat.sound(l, g, SoundEvents.IRON_GOLEM_ATTACK, 1.2f, 1.15f);
      case SLAM -> Combat.sound(l, g, SoundEvents.STONE_BREAK, 1.2f, .55f);
      case CHARGE -> Combat.sound(l, g, SoundEvents.IRON_GOLEM_STEP, 1.3f, .85f);
      case PULL -> Combat.sound(l, g, SoundEvents.CHAIN_PLACE, 1.2f, .65f);
      case WAVE -> Combat.sound(l, g, SoundEvents.STONE_BREAK, 1.1f, 1.25f);
      case TAUNT -> Combat.sound(l, g, SoundEvents.ANVIL_LAND, .8f, .65f);
      case GUARD -> Combat.sound(l, g, SoundEvents.IRON_GOLEM_REPAIR, 1, .65f);
      case LAST -> Combat.sound(l, g, SoundEvents.ANVIL_LAND, 1.15f, 1.15f);
    }
  }

  /** Repeating ring while Iron Bulwark is active. */
  static void guardPulse(ServerLevel l, Mob g) {
    if (Settings.PARTICLES.get()) {
      Vec3 o = g.position().add(0, .3, 0);
      ring(l, Combat.blockFx(Blocks.IRON_BLOCK), o, 1.3, 12);
      ring(l, Combat.blockFx(Blocks.IRON_BLOCK), o.add(0, 1.8, 0), 1.3, 12);
    }
  }

  // --- Snow golem ---

  /** Cast visual and sound for a snow skill. */
  static void snowCast(ServerLevel l, Mob g, SnowSettings.Skill k, LivingEntity target, double r) {
    Vec3 o = g.position().add(0, .14, 0), d = dir(g, target);
    ParticleOptions p = Combat.snowFx(k);
    r = Math.max(0, r);
    if (Settings.PARTICLES.get())
      switch (k) {
        case SNIPER -> {
          Vec3 q = center(g).add(d.scale(.65));
          line(l, p, q, q.add(d.scale(2.4)), 8);
          at(l, p, q, 12, .15);
        }
        case VOLLEY -> {
          for (int i = -2; i <= 2; i++) arc(l, p, center(g).add(0, i * .16, 0), d, .8);
        }
        case BURST -> {
          spokes(l, p, o, r, 10);
          ring(l, p, o, r, 20);
          at(l, ParticleTypes.SNOWFLAKE, center(g), 32, .8);
        }
        case PRISON -> {
          if (target != null) cage(l, target);
        }
        case SHIELD -> {
          pillars(l, p, o, .85, 1.9, 6);
          ring(l, p, o.add(0, 1.8, 0), .85, 12);
        }
        case DODGE -> {
          at(l, ParticleTypes.SNOWFLAKE, center(g), 20, .4);
        }
        case FIELD -> {
          ring(l, p, o, r, 24);
          ring(l, ParticleTypes.SNOWFLAKE, o, r * .55, 16);
        }
        case ZERO -> {
          ring(l, p, o, r, 24);
          pillars(l, p, o, r * .75, 2.8, 10);
          spokes(l, p, o, r, 8);
          at(l, ParticleTypes.SNOWFLAKE, center(g), 48, .9);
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
      case ZERO -> Combat.sound(l, g, SoundEvents.GLASS_BREAK, 1.3f, .5f);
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
    if (!Settings.PARTICLES.get()) return;
    Vec3 o = t.position().add(0, .1, 0);
    double r = Math.max(.45, t.getBbWidth() * .68), h = Math.min(4, t.getBbHeight() + .3);
    ParticleOptions p = Combat.blockFx(Blocks.PACKED_ICE);
    pillars(l, p, o, r, h, 4);
    ring(l, p, o, r, 8);
    ring(l, p, o.add(0, h, 0), r, 8);
  }

  /** Repeating field ring while Winter Field is active. */
  static void fieldPulse(ServerLevel l, Mob g, double r) {
    if (Settings.PARTICLES.get()) {
      Vec3 o = g.position().add(0, .15, 0);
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
    if (Settings.PARTICLES.get()) {
      Vec3 o = g.position().add(0, .2, 0);
      ring(l, Combat.blockFx(Blocks.PACKED_ICE), o, .85, 12);
      ring(l, Combat.blockFx(Blocks.PACKED_ICE), o.add(0, 1.5, 0), .85, 12);
    }
  }

  /** Per-tick trail for a fired snowball, keyed by its shot kind. */
  static void shotTrail(ServerLevel l, Entity b, String kind) {
    if (!Settings.PARTICLES.get()) return;
    Vec3 p = center(b), d = b.getDeltaMovement().normalize();
    if (kind.equals("sniper")) {
      line(l, Combat.blockFx(Blocks.BLUE_ICE), p, p.subtract(d.scale(1.8)), 5);
      at(l, ParticleTypes.SNOWFLAKE, p, 1, .04);
    } else if (kind.equals("volley")) {
      at(l, Combat.blockFx(Blocks.PACKED_ICE), p, 3, .09);
    } else if (kind.equals("heal")) {
      at(l, ParticleTypes.HAPPY_VILLAGER, p, 1, .07);
      at(l, Combat.blockFx(Blocks.SNOW_BLOCK), p, 2, .06);
    } else at(l, Combat.blockFx(Blocks.SNOW_BLOCK), p, 2, .07);
  }
}
