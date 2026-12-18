package dev.tln.guardian;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Root SERVER config.
 *
 * <p>Defines the shared {@code general} toggles plus the {@code iron} and {@code snow} master
 * switches. The per-skill tables and attribute defaults live in {@link IronSettings} and {@link
 * SnowSettings}, which are invoked from here so the whole tree is built in one place.
 */
final class Settings {
  static final ModConfigSpec SPEC;
  static final ModConfigSpec.BooleanValue ENABLED,
      COOPERATE,
      PARTICLES,
      SOUNDS,
      GLOW_MARKS,
      SOLID_SHAPES,
      FRIENDLY_FIRE_PROTECTION,
      IRON,
      SNOW;
  static final ModConfigSpec.IntValue MAX_TARGETS, SCAN_INTERVAL, HEAL_BUDGET;
  static final ModConfigSpec.DoubleValue COMBO;

  static {
    var b = new ModConfigSpec.Builder();
    b.push("general");
    ENABLED = b.define("enabled", true);
    COOPERATE = b.define("cooperate", true);
    COMBO =
        b.comment(
                "Bonus multiplier when two different guardians hit the same enemy within 30 ticks.")
            .defineInRange("comboStrikeMultiplier", 1.2, 1, 5);
    PARTICLES = b.define("particles", true);
    SOUNDS = b.define("sounds", true);
    GLOW_MARKS =
        b.comment("Glowing outlines on cast targets and action-bar cast warnings (no particles).")
            .define("glowMarks", true);
    SOLID_SHAPES =
        b.comment("Draw signature skills as solid block-model shapes instead of particle shapes.")
            .define("solidShapes", true);
    FRIENDLY_FIRE_PROTECTION = b.define("friendlyFireProtection", true);
    MAX_TARGETS = b.defineInRange("maxAreaTargets", 8, 1, 32);
    SCAN_INTERVAL = b.defineInRange("decisionIntervalTicks", 10, 5, 40);
    HEAL_BUDGET =
        b.comment("Maximum snowball healing per iron golem per 20 ticks; 0 disables the cap.")
            .defineInRange("healBudgetPerSecondV5", 6, 0, 300);
    b.pop();
    b.push("iron");
    IRON = b.define("enabled", true);
    b.pop();
    IronSettings.define(b);
    b.push("snow");
    SNOW = b.define("enabled", true);
    b.pop();
    SnowSettings.define(b);
    SPEC = b.build();
  }

  private Settings() {}
}
