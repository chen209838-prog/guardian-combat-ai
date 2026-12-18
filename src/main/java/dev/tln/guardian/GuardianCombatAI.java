package dev.tln.guardian;

import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Mod entry point.
 *
 * <p>Registers the SERVER config spec and wires every gameplay listener onto the NeoForge event
 * bus. The event priorities are load-bearing: damage and target handlers run at HIGHEST/LOWEST so
 * the shared friendly-fire veto and the target cleanup see the final state.
 */
@Mod(GuardianCombatAI.ID)
public final class GuardianCombatAI {
  public static final String ID = "guardian_combat_ai";

  public GuardianCombatAI(ModContainer container) {
    container.registerConfig(ModConfig.Type.SERVER, Settings.SPEC);

    // Per-tick and lifecycle dispatch.
    NeoForge.EVENT_BUS.addListener(EventPriority.NORMAL, Combat::tick);
    NeoForge.EVENT_BUS.addListener(Combat::leave);
    NeoForge.EVENT_BUS.addListener(Combat::interact);

    // Solid block-model skill shapes: per-server expiry sweep plus level-unload cleanup.
    NeoForge.EVENT_BUS.addListener(DisplayVisuals::tick);
    NeoForge.EVENT_BUS.addListener(DisplayVisuals::unload);

    // Operator debug command.
    NeoForge.EVENT_BUS.addListener(Combat::commands);

    // Friendly-fire vetoes.
    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, Combat::friendlyDamage);
    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, Combat::target);

    // Snowball lifecycle for the snow golem's custom projectiles.
    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, SnowCombat::join);
    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, SnowCombat::impact);

    // Incoming-damage pipeline for both golems.
    NeoForge.EVENT_BUS.addListener(EventPriority.LOW, SnowCombat::incoming);
    NeoForge.EVENT_BUS.addListener(EventPriority.LOW, IronCombat::incomingDamage);
    NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, IronCombat::damagePost);
    NeoForge.EVENT_BUS.addListener(IronCombat::tauntTick);
  }
}
