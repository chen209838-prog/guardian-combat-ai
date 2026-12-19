package dev.tln.guardian;

import com.mojang.math.Transformation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Solid skill shapes built from {@link net.minecraft.world.entity.Display.BlockDisplay}s.
 *
 * <p>An alternative to the particle silhouettes in {@link SkillVisuals}: each shape is a handful of
 * scaled vanilla block models, so no texture or resource pack is needed. Displays persist across
 * ticks, so every spawned entity carries an expiry and is despawned by {@link #tick}; a per-level
 * {@link DisplayBudget} caps how many may be live at once. Gated on {@link Settings#SOLID_SHAPES}.
 */
final class DisplayVisuals {
  private static final class Ledger {
    final DisplayBudget budget = new DisplayBudget();
    final List<Entry> entries = new ArrayList<>();
  }

  private record Entry(Display.BlockDisplay display, long expire, double x, double z) {}

  private static final Map<ServerLevel, Ledger> LIVE = new WeakHashMap<>();

  private DisplayVisuals() {}

  /** Despawns expired display shapes; driven from a per-server tick. */
  static void tick(ServerTickEvent.Post event) {
    for (ServerLevel l : event.getServer().getAllLevels()) {
      Ledger led = LIVE.get(l);
      if (led == null) continue;
      long now = l.getGameTime();
      led.entries.removeIf(
          e -> {
            if (e.display().isAlive() && now < e.expire()) return false;
            e.display().discard();
            led.budget.release(e.x(), e.z());
            return true;
          });
      if (led.entries.isEmpty()) LIVE.remove(l);
    }
  }

  /** Drops a level's bookkeeping when it unloads. */
  static void unload(LevelEvent.Unload event) {
    if (event.getLevel() instanceof ServerLevel l) LIVE.remove(l);
  }

  /** A single upright column of {@code block} rising {@code height} from {@code base}. */
  static void column(ServerLevel l, Vec3 base, double height, double width, Block block, int life) {
    box(l, base.add(0, height * .5, 0), width, height, width, block, life);
  }

  /** A flat disc of {@code block} laid on the ground at {@code center}. */
  static void halo(ServerLevel l, Vec3 center, double radius, Block block, int life) {
    box(l, center.add(0, .04, 0), radius * 2, .08, radius * 2, block, life);
  }

  /** A cube of {@code block} centered at {@code center}. */
  static void cube(ServerLevel l, Vec3 center, double size, Block block, int life) {
    box(l, center, size, size, size, block, life);
  }

  /** {@code n} columns evenly spaced on a ring of radius {@code r} around {@code base}. */
  static void pillars(
      ServerLevel l, Vec3 base, double r, double height, int n, Block block, int life) {
    for (int i = 0; i < n; i++) {
      double a = i * Math.PI * 2 / n;
      column(l, base.add(Math.cos(a) * r, 0, Math.sin(a) * r), height, .28, block, life);
    }
  }

  /** A ring of small cubes on the ground at {@code center}. */
  static void ring(ServerLevel l, Vec3 center, double radius, int n, Block block, int life) {
    for (int i = 0; i < n; i++) {
      double a = i * Math.PI * 2 / n;
      cube(l, center.add(Math.cos(a) * radius, .25, Math.sin(a) * radius), .4, block, life);
    }
  }

  private static void box(
      ServerLevel l, Vec3 pos, double sx, double sy, double sz, Block block, int life) {
    if (!Settings.SOLID_SHAPES.get() || l.players().isEmpty()) return;
    Ledger led = LIVE.computeIfAbsent(l, k -> new Ledger());
    if (!led.budget.admit(pos.x, pos.z)) return;
    Display.BlockDisplay d = new Display.BlockDisplay(EntityType.BLOCK_DISPLAY, l);
    d.setBlockState(block.defaultBlockState());
    d.setTransformation(
        new Transformation(
            new Vector3f(),
            new Quaternionf(),
            new Vector3f((float) sx, (float) sy, (float) sz),
            new Quaternionf()));
    d.setPos(pos.x, pos.y, pos.z);
    d.setBillboardConstraints(Display.BillboardConstraints.FIXED);
    d.setViewRange((float) Math.max(16, Math.max(sx, sz) * 2));
    l.addFreshEntity(d);
    led.entries.add(new Entry(d, l.getGameTime() + life, pos.x, pos.z));
  }
}
