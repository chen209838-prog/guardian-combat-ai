package dev.tln.villager;

import java.nio.file.Files;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.horse.TraderLlama;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.WanderingTrader;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Defense.ID)
@PrefixGameTestTemplate(false)
public final class DiskLifecycleGameTests {
    private static final class Reload {
        final ServerLevel level;
        final ChunkPos chunk;
        final BlockPos base;
        final long expires;
        final UUID villager;
        final UUID merchant;
        final UUID expiredGuard;
        final UUID liveGuard;
        final UUID expiredGolem;
        boolean reloading;

        Reload(GameTestHelper h) {
            level = h.getLevel();
            chunk = new ChunkPos(h.absolutePos(BlockPos.ZERO).offset(512, 0, 0));
            base = chunk.getWorldPosition().atY(80);
            level.setChunkForced(chunk.x, chunk.z, true);
            for (int x = 2; x < 12; x++) {
                for (int z = 2; z < 12; z++) {
                    level.setBlockAndUpdate(base.offset(x, -1, z), Blocks.STONE.defaultBlockState());
                }
            }
            long now = level.getGameTime();
            expires = now + 70;
            Villager old = spawn(h, EntityType.VILLAGER, 4, 4);
            old.setAge(0);
            old.setVillagerData(old.getVillagerData().setProfession(VillagerProfession.FARMER).setLevel(2));
            old.setVillagerXp(18);
            old.getOffers().clear();
            var trade = new MerchantOffer(new ItemCost(Items.EMERALD, 3), new ItemStack(Items.BREAD, 4), 8, 2, .05f);
            trade.increaseUses();
            old.getOffers().add(trade);
            old.getPersistentData().remove(Defense.ID + ".health40");
            old.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
            old.setHealth(10);
            villager = old.getUUID();

            WanderingTrader trader = spawn(h, EntityType.WANDERING_TRADER, 7, 6);
            trader.setDespawnDelay(3000);
            merchant = trader.getUUID();
            expiredGuard = guard(h, 7, 4, expires).getUUID();
            liveGuard = guard(h, 9, 6, now + 700).getUUID();

            IronGolem golem = EntityType.IRON_GOLEM.create(level);
            h.assertTrue(golem != null, "temporary golem can be constructed");
            position(golem, 10, 9);
            golem.getPersistentData().putBoolean(Defense.TEMP, true);
            golem.getPersistentData().putLong(Defense.TEMP + ".end", expires);
            h.assertTrue(level.addFreshEntity(golem), "temporary golem joins before save");
            expiredGolem = golem.getUUID();

            level.save(null, true, false);
            var directory = level.getServer().getWorldPath(LevelResource.ROOT).resolve("entities");
            h.assertTrue(Files.isRegularFile(directory.resolve("r." + (chunk.x >> 5) + "." + (chunk.z >> 5) + ".mca")),
                    "entity region was written to disk");
            level.setChunkForced(chunk.x, chunk.z, false);
        }

        private <T extends Mob> T spawn(GameTestHelper h, EntityType<T> type, int x, int z) {
            T mob = type.create(level);
            h.assertTrue(mob != null, "fixture " + type + " created");
            position(mob, x, z);
            h.assertTrue(level.addFreshEntity(mob), "fixture " + type + " joins");
            return mob;
        }

        private void position(Mob mob, int x, int z) {
            mob.setNoAi(true);
            mob.setPersistenceRequired();
            mob.moveTo(base.getX() + x + .5, base.getY(), base.getZ() + z + .5, 0, 0);
        }

        private TraderLlama guard(GameTestHelper h, int x, int z, long deadline) {
            TraderLlama llama = EntityType.TRADER_LLAMA.create(level);
            h.assertTrue(llama != null, "temporary guard can be constructed");
            position(llama, x, z);
            llama.setDespawnDelay(720);
            var data = llama.getPersistentData();
            data.putBoolean(TraderDefense.TEMP, true);
            data.putUUID(TraderDefense.OWNER, merchant);
            data.putLong(TraderDefense.END, deadline);
            h.assertTrue(level.addFreshEntity(llama), "temporary guard joins before save");
            return llama;
        }

        void check(GameTestHelper h) {
            if (!reloading) {
                if (level.getGameTime() < expires + 4 || level.getEntity(villager) != null) {
                    return;
                }
                h.assertTrue(level.getEntity(merchant) == null && level.getEntity(liveGuard) == null,
                        "merchant and active guard actually unloaded");
                System.out.println("VDA_DISK_UNLOADED " + chunk + " tick=" + level.getGameTime());
                level.setChunkForced(chunk.x, chunk.z, true);
                reloading = true;
                return;
            }

            Entity resident = level.getEntity(villager);
            Entity trader = level.getEntity(merchant);
            if (!(resident instanceof Villager restored) || !(trader instanceof WanderingTrader original)
                    || !(level.getEntity(liveGuard) instanceof TraderLlama guard) || restored.getMaxHealth() != 40) {
                return;
            }
            try {
                h.assertTrue(Math.abs(restored.getHealth() - 20) < .01, "legacy half health preserved at 40 HP");
                h.assertTrue(restored.getVillagerData().getProfession() == VillagerProfession.FARMER
                        && restored.getVillagerData().getLevel() == 2 && restored.getVillagerXp() == 18,
                        "legacy profession, level and XP retained");
                var trades = restored.getOffers();
                h.assertTrue(trades.size() == 1 && trades.getFirst().getUses() == 1
                        && trades.getFirst().getBaseCostA().getCount() == 3 && trades.getFirst().getResult().getCount() == 4,
                        "legacy trade terms and usage retained");
                h.assertTrue(TraderDefense.owner(guard, level) == original && guard.getMaxHealth() == 20,
                        "living guard restores current owner and temporary HP");
                h.assertTrue(level.getEntity(expiredGuard) == null && level.getEntity(expiredGolem) == null,
                        "summoned guard and iron golem cannot return after expiry");
                AABB footprint = new AABB(base.getX(), base.getY(), base.getZ(),
                        base.getX() + 16, base.getY() + 5, base.getZ() + 16);
                h.assertTrue(level.getEntitiesOfClass(TraderLlama.class, footprint, TraderDefense::temporary).size() == 1
                        && level.getEntitiesOfClass(ItemEntity.class, footprint).isEmpty(),
                        "reload yields neither duplicates nor drops");
                System.out.println("VDA_DISK_RELOADED " + chunk + " legacyHP=" + restored.getHealth()
                        + " guardHP=" + guard.getMaxHealth() + " expiredGuard=false expiredGolem=false");
                h.succeed();
            } finally {
                level.setChunkForced(chunk.x, chunk.z, false);
            }
        }
    }

    @GameTest(template = "arena", batch = "accept_disk_reload", timeoutTicks = 800)
    public static void saveUnloadAndLoad(GameTestHelper h) {
        var reload = new Reload(h);
        h.onEachTick(() -> reload.check(h));
    }
}
