package dev.tln.guardian;

import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.Snowball;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.*;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Cross-cutting helpers shared by the iron and snow golem controllers.
 *
 * <p>Owns the friendly-fire / ally classification, the guardian "home" anchor bookkeeping, the
 * single per-entity tick dispatcher, and the budgeted particle/sound emitters used by both.
 */
final class Combat {
  static final TagKey<EntityType<?>> FRIENDLY =
      TagKey.create(Registries.ENTITY_TYPE, id("friendly"));

  private static final String HOME = "guardian_combat_ai.home4.";

  /** Shared per-entity marker prefix; a "focus" mark tells allies to prioritise that victim. */
  private static final String MARK = "guardian_combat_ai.mark.";

  private static final Map<ServerLevel, VisualBudget> VISUAL_BUDGETS = new WeakHashMap<>();

  private Combat() {}

  // --- Identity and relationship checks ---

  static ResourceLocation id(String path) {
    return ResourceLocation.fromNamespaceAndPath(GuardianCombatAI.ID, path);
  }

  /** True for the two golem types this mod drives. */
  static boolean guardian(Entity e) {
    return e instanceof IronGolem || e instanceof SnowGolem;
  }

  /** True when {@code to} counts as friendly to {@code from} and must not be attacked. */
  static boolean ally(Entity from, Entity to) {
    return to != null
        && (from == to
            || to instanceof Player
            || to instanceof AbstractVillager
            || to instanceof AbstractGolem
            || to instanceof TamableAnimal
            || to.getType().is(FRIENDLY)
            || from.isAlliedTo(to)
            || to.isAlliedTo(from));
  }

  /** Resolves a stored UUID to a live living entity in {@code l}, or null if it has left. */
  static LivingEntity entity(ServerLevel l, UUID id) {
    return id != null && l.getEntity(id) instanceof LivingEntity t ? t : null;
  }

  /** Marks {@code e} as a focus target (e.g. a taunt victim) until the given game time. */
  static void focus(Entity e, long until) {
    e.getPersistentData().putLong(MARK + "focus", until);
  }

  /** True while {@code e} still carries an unexpired focus mark and allies should prefer it. */
  static boolean focused(Entity e) {
    return e.getPersistentData().getLong(MARK + "focus") > e.level().getGameTime();
  }

  /** Puts a glowing outline on {@code e} for {@code ticks}; lapses automatically in the tick. */
  static void glow(Entity e, long ticks) {
    if (e == null || !Settings.GLOW_MARKS.get()) return;
    e.getPersistentData().putLong(MARK + "glow", e.level().getGameTime() + Math.max(1, ticks));
    e.setGlowingTag(true);
  }

  /** Clears a lapsed glow outline; called once per living entity each tick. */
  private static void glowTick(LivingEntity e) {
    CompoundTag n = e.getPersistentData();
    long until = n.getLong(MARK + "glow");
    if (until != 0 && e.level().getGameTime() > until) {
      n.remove(MARK + "glow");
      e.setGlowingTag(false);
    }
  }

  /** Action-bar cast warning to players within 32 blocks of {@code p}; no world rendering. */
  static void warn(ServerLevel l, Vec3 p, String text) {
    if (!Settings.GLOW_MARKS.get()) return;
    Component msg = Component.literal(text);
    for (ServerPlayer sp : l.getPlayers(sp -> sp.position().distanceToSqr(p) <= 1024))
      sp.displayClientMessage(msg, true);
  }

  /** Records that {@code owner} just hit {@code victim}, for the cross-guardian combo window. */
  static void markHit(Entity victim, UUID owner, long time) {
    CompoundTag n = victim.getPersistentData();
    n.putLong(MARK + "hit", time);
    if (owner != null) n.putUUID(MARK + "hitter", owner);
  }

  /**
   * Returns {@code mult} when a different guardian hit {@code victim} within 30 ticks, else 1, so a
   * second golem striking the same enemy lands a combo blow.
   */
  static double comboMultiplier(Entity victim, UUID self, double mult) {
    if (!Settings.COOPERATE.get() || victim == null) return 1;
    CompoundTag n = victim.getPersistentData();
    return n.hasUUID(MARK + "hitter")
            && !n.getUUID(MARK + "hitter").equals(self)
            && victim.level().getGameTime() - n.getLong(MARK + "hit") <= 30
        ? mult
        : 1;
  }

  /** True when another guardian within a short radius is already fighting {@code victim}. */
  static boolean contested(Mob self, LivingEntity victim) {
    return victim != null
        && !self
            .level()
            .getEntitiesOfClass(
                Mob.class,
                self.getBoundingBox().inflate(24),
                m -> m != self && guardian(m) && m.getTarget() == victim)
            .isEmpty();
  }

  // --- Guardian home anchor ---

  /** Recorded home position, used to leash the golem back to where it first spawned. */
  static Vec3 home(Mob g) {
    var n = g.getPersistentData();
    return new Vec3(n.getDouble(HOME + "x"), n.getDouble(HOME + "y"), n.getDouble(HOME + "z"));
  }

  /** Re-anchor the golem to its current position and clear any target/patrol state. */
  static void rebind(Mob g) {
    var n = g.getPersistentData();
    n.putString(HOME + "dim", g.level().dimension().location().toString());
    n.putDouble(HOME + "x", g.getX());
    n.putDouble(HOME + "y", g.getY());
    n.putDouble(HOME + "z", g.getZ());
    n.remove(HOME + "riding");
    g.setTarget(null);
    g.getNavigation().stop();
  }

  /**
   * Ensure the golem has a valid home for the current dimension, migrating legacy alpha.3 iron data
   * when present. Returns false while the golem is riding something (leashing is suspended).
   */
  static boolean anchor(Mob g) {
    var n = g.getPersistentData();
    String dim = g.level().dimension().location().toString();
    if (!dim.equals(n.getString(HOME + "dim"))) {
      String old = "guardian_combat_ai.iron2.";
      if (g instanceof IronGolem
          && dim.equals(n.getString(old + "dimension"))
          && n.contains(old + "homeX")) {
        n.putString(HOME + "dim", dim);
        n.putDouble(HOME + "x", n.getDouble(old + "homeX"));
        n.putDouble(HOME + "y", n.getDouble(old + "homeY"));
        n.putDouble(HOME + "z", n.getDouble(old + "homeZ"));
      } else rebind(g);
    }
    if (g.isPassenger()) {
      n.putBoolean(HOME + "riding", true);
      g.setTarget(null);
      g.getNavigation().stop();
      return false;
    }
    if (n.getBoolean(HOME + "riding")) rebind(g);
    return true;
  }

  /** Sneak + empty-hand interaction by an operator rebinds a golem's home to this spot. */
  static void interact(EntityInteract e) {
    if (!(e.getLevel() instanceof ServerLevel)
        || !Settings.ENABLED.get()
        || e.getHand() != InteractionHand.MAIN_HAND
        || !e.getEntity().isShiftKeyDown()
        || !e.getEntity().hasPermissions(2)
        || !e.getItemStack().isEmpty()
        || !(e.getTarget() instanceof Mob g)
        || !guardian(g)) return;
    rebind(g);
    IronCombat.clear(g);
    SnowCombat.clear(g);
    e.getEntity()
        .displayClientMessage(
            Component.literal("Guardian home rebound: " + g.blockPosition().toShortString()), true);
  }

  // --- Friendly-fire protection ---

  static boolean protection() {
    return Settings.ENABLED.get() && Settings.FRIENDLY_FIRE_PROTECTION.get();
  }

  /** Stop golems from selecting a friendly entity as a target. */
  static void target(LivingChangeTargetEvent e) {
    if (protection()
        && guardian(e.getEntity())
        && ally(e.getEntity(), e.getNewAboutToBeSetTarget())) e.setNewAboutToBeSetTarget(null);
  }

  /** Cancel damage a golem deals to a friendly entity, following projectile ownership. */
  static void friendlyDamage(LivingIncomingDamageEvent e) {
    if (!protection() || !(e.getEntity().level() instanceof ServerLevel)) return;
    Entity a = e.getSource().getEntity(), d = e.getSource().getDirectEntity();
    if (!guardian(a) && d instanceof Projectile p) a = p.getOwner();
    if (guardian(a) && ally(a, e.getEntity())) e.setCanceled(true);
  }

  // --- Debug command ---

  /** Registers the {@code /guardian} operator command: a state report plus {@code home} rebinding. */
  static void commands(RegisterCommandsEvent e) {
    e.getDispatcher()
        .register(
            Commands.literal("guardian")
                .requires(s -> s.hasPermission(2))
                .executes(
                    ctx -> {
                      CommandSourceStack src = ctx.getSource();
                      Mob g = nearest(src);
                      if (g == null) src.sendFailure(Component.literal("No guardian within 32"));
                      else src.sendSuccess(() -> Component.literal(describe(g)), false);
                      return 1;
                    })
                .then(
                    Commands.literal("home")
                        .executes(
                            ctx -> {
                              CommandSourceStack src = ctx.getSource();
                              Mob g = nearest(src);
                              if (g == null) {
                                src.sendFailure(Component.literal("No guardian within 32"));
                                return 0;
                              }
                              rebind(g);
                              IronCombat.clear(g);
                              SnowCombat.clear(g);
                              src.sendSuccess(
                                  () ->
                                      Component.literal(
                                          "Rebound "
                                              + (g instanceof IronGolem ? "iron" : "snow")
                                              + " guardian home"),
                                  true);
                              return 1;
                            })));
  }

  private static Mob nearest(CommandSourceStack src) {
    Vec3 p = src.getPosition();
    return src.getLevel()
        .getEntitiesOfClass(Mob.class, new AABB(p, p).inflate(32), Combat::guardian)
        .stream()
        .min(Comparator.comparingDouble(m -> m.position().distanceToSqr(p)))
        .orElse(null);
  }

  private static String describe(Mob m) {
    return m instanceof IronGolem g
        ? IronCombat.describe(g)
        : m instanceof SnowGolem g ? SnowCombat.describe(g) : "guardian";
  }

  // --- Tick / lifecycle dispatch ---

  static void tick(EntityTickEvent.Post event) {
    if (!(event.getEntity().level() instanceof ServerLevel level)) return;
    if (event.getEntity() instanceof Snowball ball) {
      SnowCombat.trail(ball, level);
      return;
    }
    if (!(event.getEntity() instanceof LivingEntity entity)) return;
    glowTick(entity);
    SnowCombat.freezeTick(entity);
    if (entity instanceof Mob m && guardian(m) && protection() && ally(m, m.getTarget())) {
      m.setTarget(null);
      m.getNavigation().stop();
    }
    if (entity instanceof IronGolem g) IronCombat.tick(g, level);
    else if (entity instanceof SnowGolem g) SnowCombat.tick(g, level);
  }

  static void leave(EntityLeaveLevelEvent e) {
    IronCombat.leave(e);
    SnowCombat.leave(e);
  }

  // --- Budgeted particles and sounds ---

  static ParticleOptions blockFx(Block b) {
    return new BlockParticleOption(ParticleTypes.BLOCK, b.defaultBlockState());
  }

  static ParticleOptions ironFx(IronSettings.Skill k) {
    return blockFx(
        switch (k) {
          case PUNCH, GUARD -> Blocks.IRON_BLOCK;
          case SLAM -> Blocks.COBBLESTONE;
          case CHARGE -> Blocks.STONE;
          case PULL -> Blocks.CRACKED_STONE_BRICKS;
          case WAVE -> Blocks.STONE_BRICKS;
          case TAUNT -> Blocks.ANVIL;
          case LAST -> Blocks.SMOOTH_STONE;
        });
  }

  static ParticleOptions snowFx(SnowSettings.Skill k) {
    return blockFx(
        switch (k) {
          case SNIPER, ZERO -> Blocks.BLUE_ICE;
          case VOLLEY, PRISON, SHIELD -> Blocks.PACKED_ICE;
          case BURST, DODGE -> Blocks.SNOW_BLOCK;
          case FIELD -> Blocks.POWDER_SNOW;
        });
  }

  /** Emit particles only when clients are watching and the per-tick visual budget allows it. */
  static void sendBudgeted(
      ServerLevel l,
      ParticleOptions p,
      double x,
      double y,
      double z,
      int count,
      double sx,
      double sy,
      double sz,
      double speed) {
    if (!Settings.PARTICLES.get() || l.players().isEmpty()) return;
    int allowed =
        VISUAL_BUDGETS
            .computeIfAbsent(l, k -> new VisualBudget())
            .admit(l.getGameTime(), x, z, count);
    if (allowed > 0) l.sendParticles(p, x, y, z, allowed, sx, sy, sz, speed);
  }

  /** Scatter particles around an entity's mid-height. */
  static void particle(ServerLevel l, Entity e, ParticleOptions p, int count, double spread) {
    if (Settings.PARTICLES.get())
      sendBudgeted(
          l,
          p,
          e.getX(),
          e.getY() + e.getBbHeight() * .5,
          e.getZ(),
          Math.min(64, count * 2),
          spread * 1.15,
          spread * 1.15,
          spread * 1.15,
          .065);
  }

  /** Emit a horizontal ring of particles around a mob. */
  static void ring(ServerLevel l, Mob m, ParticleOptions p, double radius) {
    if (!Settings.PARTICLES.get()) return;
    for (int i = 0; i < 20; i++) {
      double a = i * Math.PI / 10;
      sendBudgeted(
          l,
          p,
          m.getX() + Math.cos(a) * radius,
          m.getY() + .35,
          m.getZ() + Math.sin(a) * radius,
          3,
          .18,
          .18,
          .18,
          .055);
    }
  }

  static void sound(ServerLevel l, Mob m, SoundEvent s, float volume, float pitch) {
    if (Settings.SOUNDS.get())
      l.playSound(null, m.getX(), m.getY(), m.getZ(), s, SoundSource.NEUTRAL, volume, pitch);
  }
}
