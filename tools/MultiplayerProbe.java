package dev.tln.villager;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.horse.TraderLlama;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.entity.projectile.LlamaSpit;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@EventBusSubscriber(modid = Defense.ID, value = Dist.CLIENT)
public final class MultiplayerProbe {
    private static final boolean HOST = "host".equals(System.getProperty("tln.multiplayer.role"));
    private static final String ROLE = HOST ? "host" : "observer";
    private static final Path EXCHANGE = Path.of(System.getProperty("tln.multiplayer.exchange", "."));
    private static final int PORT = 25593;
    private static boolean opening;
    private static boolean started;
    private static boolean sawProjectile;
    private static boolean complete;
    private static int worldWait;
    private static int stage;
    private static Fixture fixture;

    private record Fixture(WanderingTrader original, WanderingTrader next, TraderLlama llama, Zombie zombie) {}
    private record Ids(int original, int next, int llama, int zombie) {}

    @SubscribeEvent
    public static void clientTick(ClientTickEvent.Post event) {
        if (complete) return;
        var mc = Minecraft.getInstance();
        if (present("host-pass") && present("observer-pass")) {
            complete = true;
            System.out.println("VDA_MULTIPLAYER_PASS role=" + ROLE + " " + read(ROLE + "-pass"));
            mc.stop();
            return;
        }
        if (mc.getOverlay() == null && !opening && ++worldWait >= 60) {
            if (HOST) {
                opening = true;
                mc.options.pauseOnLostFocus = false;
                mc.options.renderDistance().set(5);
                mc.options.simulationDistance().set(5);
                var settings = new LevelSettings("TLN network acceptance", GameType.CREATIVE, false,
                        Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel("tln-multiplayer-" + System.nanoTime(), settings,
                        new WorldOptions(1423L, false, false),
                        registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            } else if (present("host-ready")) {
                opening = true;
                mc.options.pauseOnLostFocus = false;
                String address = "127.0.0.1:" + PORT;
                ConnectScreen.startConnecting(mc.screen, mc, ServerAddress.parseString(address),
                        new ServerData("TLN acceptance", address, ServerData.Type.LAN), false, null);
            }
        }

        if (mc.level == null || mc.player == null || mc.screen != null) return;
        if (HOST && !started && mc.getSingleplayerServer() != null) {
            started = true;
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    server.setUsesAuthentication(false);
                    server.getConnection().startTcpServerListener(InetAddress.getByName("127.0.0.1"), PORT);
                    mark("host-ready", "127.0.0.1:" + PORT);
                } catch (IOException error) {
                    throw new UncheckedIOException(error);
                }
            });
        }

        if (!present("fixture")) return;
        var ids = readIds();
        if (!(mc.level.getEntity(ids.llama()) instanceof TraderLlama llama)
                || !(mc.level.getEntity(ids.zombie()) instanceof Zombie zombie)) return;
        var leash = llama.getLeashHolder();
        if (leash == null) return;
        if (leash.getId() == ids.original()) markOnce(ROLE + "-original", "original trader seen from entity leash packet");
        if (leash.getId() != ids.next() || !present(ROLE + "-original")) return;
        markOnce(ROLE + "-rebound", "replacement trader seen from entity leash packet");
        var projectiles = mc.level.getEntitiesOfClass(LlamaSpit.class, new AABB(llama.position(), zombie.position()).inflate(2),
                p -> p.getOwner() == llama);
        if (projectiles.size() > 1) throw new IllegalStateException("Client observed duplicate spit from the active llama");
        sawProjectile |= projectiles.size() == 1;
        if (sawProjectile && present("server-hit") && Math.abs(zombie.getHealth() - Float.parseFloat(read("server-hit"))) < .001f) {
            markOnce(ROLE + "-pass", "owner=" + leash.getId() + " one owned projectile; targetHP=" + zombie.getHealth());
        }
    }

    @SubscribeEvent
    public static void serverTick(ServerTickEvent.Post event) {
        if (!HOST || !(event.getServer() instanceof IntegratedServer server) || !present("host-ready")) return;
        var level = server.overworld();
        if (stage == 0 && server.getPlayerList().getPlayerCount() == 2) {
            fixture = spawnFixture(server, level);
            mark("fixture", fixture.original().getId() + " " + fixture.next().getId() + " " + fixture.llama().getId() + " " + fixture.zombie().getId());
            stage = 1;
        } else if (stage == 1 && present("host-original") && present("observer-original")) {
            fixture.llama().setLeashedTo(fixture.next(), true);
            if (TraderDefense.owner(fixture.llama(), level) != fixture.next()) throw new IllegalStateException("Server rebind did not take effect");
            stage = 2;
        } else if (stage == 2 && present("host-rebound") && present("observer-rebound")) {
            if (TraderDefense.spit(fixture.llama(), fixture.original(), fixture.zombie(), level, 6, level.getGameTime())) {
                throw new IllegalStateException("Server accepted projectile from superseded merchant");
            }
            boolean launched = TraderDefense.spit(fixture.llama(), fixture.next(), fixture.zombie(), level, 6, level.getGameTime());
            if (!launched) throw new IllegalStateException("New merchant could not launch a real projectile");
            stage = 3;
        } else if (stage == 3 && fixture.zombie().getHealth() < 20) {
            var source = fixture.zombie().getLastDamageSource();
            if (source == null || source.getEntity() != fixture.llama() || !(source.getDirectEntity() instanceof LlamaSpit)) {
                throw new IllegalStateException("Unexpected damage source in multiplayer: " + source);
            }
            var target = fixture.zombie();
            float actual = target.getHealth();
            float expected = 20 - CombatRules.getDamageAfterAbsorb(target, 6, source, target.getArmorValue(),
                    (float) target.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            if (Math.abs(actual - expected) >= .001f) {
                throw new IllegalStateException("Expected exactly one armor-adjusted hit: actualHP=" + actual + " expectedHP=" + expected);
            }
            mark("server-hit", Float.toString(actual));
            System.out.println("VDA_MULTIPLAYER_HIT causing=" + fixture.llama().getId() + " targetHP=" + actual);
            stage = 4;
        }
    }

    private static Fixture spawnFixture(IntegratedServer server, ServerLevel level) {
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.setDayTime(18000);
        var base = level.getSharedSpawnPos().atY(72);
        for (int x = -8; x <= 8; x++) {
            for (int z = -10; z <= 13; z++) level.setBlockAndUpdate(base.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState());
        }
        for (var player : server.getPlayerList().getPlayers()) {
            player.teleportTo(level, base.getX() + .5, base.getY(), base.getZ() + 9.5, 180, 0);
        }
        WanderingTrader first = add(level, EntityType.WANDERING_TRADER, base.offset(-3, 0, 0));
        WanderingTrader next = add(level, EntityType.WANDERING_TRADER, base.offset(3, 0, 0));
        first.setDespawnDelay(4000);
        next.setDespawnDelay(4000);
        TraderLlama llama = add(level, EntityType.TRADER_LLAMA, base);
        llama.setLeashedTo(first, true);
        Zombie zombie = add(level, EntityType.ZOMBIE, base.offset(0, 0, -8));
        zombie.setBaby(false);
        return new Fixture(first, next, llama, zombie);
    }

    private static <T extends Mob> T add(ServerLevel level, EntityType<T> type, BlockPos pos) {
        T mob = type.create(level);
        if (mob == null) throw new IllegalStateException("Could not create " + type);
        mob.setNoAi(true);
        mob.setPersistenceRequired();
        mob.moveTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        if (!level.addFreshEntity(mob)) throw new IllegalStateException("Could not add " + type);
        return mob;
    }

    private static boolean present(String file) { return Files.isRegularFile(EXCHANGE.resolve(file)); }

    private static void markOnce(String file, String text) {
        if (!present(file)) mark(file, text);
    }

    private static void mark(String file, String text) {
        try {
            Path draft = EXCHANGE.resolve(file + ".partial");
            Files.writeString(draft, text);
            Files.move(draft, EXCHANGE.resolve(file));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static Ids readIds() {
        var ids = read("fixture").split(" ");
        return new Ids(Integer.parseInt(ids[0]), Integer.parseInt(ids[1]), Integer.parseInt(ids[2]), Integer.parseInt(ids[3]));
    }

    private static String read(String file) {
        try {
            return Files.readString(EXCHANGE.resolve(file));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
