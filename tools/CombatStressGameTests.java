package dev.tln.villager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Defense.ID)
@PrefixGameTestTemplate(false)
public final class CombatStressGameTests {
    private static final int COLUMNS = 6;
    private static final int ROWS = 5;
    private static final int CELL = 11;
    private static final int WARMUP_END = 80;
    private static final int FINISH = 280;
    private static final List<VillagerProfession> PROFESSIONS = List.of(
            VillagerProfession.WEAPONSMITH, VillagerProfession.ARMORER, VillagerProfession.FLETCHER,
            VillagerProfession.FARMER, VillagerProfession.CLERIC, VillagerProfession.MASON);

    @GameTest(template = "arena", batch = "accept_combat_stress", timeoutTicks = 360)
    public static void thirtyVillagersAndSixtyZombies(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO).offset(192, 16, 192);
        List<ChunkPos> forced = prepareArena(level, origin);
        List<Villager> villagers = new ArrayList<>();
        List<Zombie> enemies = new ArrayList<>();
        long[] tickNanos = new long[FINISH - WARMUP_END];
        helper.runAfterDelay(25, () -> {
            for (int column = 0; column < COLUMNS; column++) {
                for (int row = 0; row < ROWS; row++) {
                    BlockPos cell = origin.offset(column * CELL, 0, row * CELL);
                    Villager v = EntityType.VILLAGER.create(level);
                    helper.assertTrue(v != null, "villager can spawn");
                    v.setVillagerData(v.getVillagerData().setProfession(PROFESSIONS.get(column)));
                    v.setVillagerXp(5);
                    place(helper, v, cell.offset(5, 0, 5));
                    villagers.add(v);
                    for (int offset : List.of(3, 7)) {
                        Zombie z = EntityType.ZOMBIE.create(level);
                        helper.assertTrue(z != null, "zombie can spawn");
                        z.setBaby(false);
                        z.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
                        z.setHealth(40);
                        z.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, FINISH + 20, 0, false, false));
                        place(helper, z, cell.offset(offset, 0, 3));
                        z.setTarget(v);
                        enemies.add(z);
                    }
                }
            }
        });
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(villagers.stream().filter(Mob::isAlive).count() == 30, "all 30 villagers loaded together");
            helper.assertTrue(enemies.stream().filter(z -> z.isAlive() && z.getTarget() instanceof Villager).count() == 60,
                    "all 60 enemies acquired a villager at the same time");
        });
        helper.onEachTick(() -> {
            long tick = helper.getTick();
            if (tick < WARMUP_END || tick >= FINISH) return;
            var server = level.getServer();
            var times = server.getTickTimesNanos();
            tickNanos[(int) (tick - WARMUP_END)] = times[Math.floorMod(server.getTickCount() - 1, times.length)];
        });
        helper.runAfterDelay(FINISH, () -> {
            try {
                long hurtEnemies = enemies.stream().filter(z -> z.getHealth() < 40).count();
                long aliveVillagers = villagers.stream().filter(Mob::isAlive).count();
                Arrays.sort(tickNanos);
                helper.assertTrue(tickNanos[0] > 0, "all 200 wall-clock tick samples recorded");
                helper.assertTrue(hurtEnemies >= 30, "actual defense inflicted damage in the stress scenario");
                int p95Index = (int) Math.ceil(.95 * tickNanos.length) - 1;
                double p95 = tickNanos[p95Index] / 1_000_000d;
                System.out.printf(java.util.Locale.ROOT,
                        "VDA_STRESS villagers=30 zombies=60 hurtZombies=%d survivors=%d samples=%d medianMs=%.2f p95Ms=%.2f%n",
                        hurtEnemies, aliveVillagers, tickNanos.length, tickNanos[(tickNanos.length - 1) / 2] / 1_000_000d, p95);
                helper.assertTrue(p95 <= 50, "95th-percentile tick must stay within Minecraft's 50 ms budget, actual " + p95);
                helper.succeed();
            } finally {
                villagers.forEach(Mob::discard);
                enemies.forEach(Mob::discard);
                forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            }
        });
    }

    private static List<ChunkPos> prepareArena(ServerLevel level, BlockPos origin) {
        var start = new ChunkPos(origin);
        var end = new ChunkPos(origin.offset(COLUMNS * CELL, 0, ROWS * CELL));
        List<ChunkPos> forced = new ArrayList<>();
        for (int x = start.x; x <= end.x; x++) {
            for (int z = start.z; z <= end.z; z++) {
                if (level.setChunkForced(x, z, true)) forced.add(new ChunkPos(x, z));
            }
        }
        for (int x = 0; x <= COLUMNS * CELL; x++) {
            for (int z = 0; z <= ROWS * CELL; z++) {
                level.setBlockAndUpdate(origin.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                if (x % CELL == 0 || z % CELL == 0) {
                    for (int y = 0; y < 3; y++) level.setBlockAndUpdate(origin.offset(x, y, z), Blocks.STONE.defaultBlockState());
                }
            }
        }
        return forced;
    }

    private static void place(GameTestHelper helper, Mob mob, BlockPos at) {
        mob.setPersistenceRequired();
        mob.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
        helper.assertTrue(helper.getLevel().noCollision(mob) && helper.getLevel().addFreshEntity(mob),
                "stress fixture position clear and mob added");
    }
}
