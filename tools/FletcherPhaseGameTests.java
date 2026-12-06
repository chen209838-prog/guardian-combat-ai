package dev.tln.villager;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.projectile.Arrow;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Verifies that the fletcher phase markers correspond to an owned arrow damaging a live target. */
@GameTestHolder(Defense.ID)
@PrefixGameTestTemplate(false)
public final class FletcherPhaseGameTests {
    @GameTest(template = "arena", batch = "vda_fletcher_phase", timeoutTicks = 210)
    public static void realBowReleaseAndRecovery(GameTestHelper helper) {
        var fletcher = VillageGameTests.villager(helper, VillagerProfession.FLETCHER);
        VillageGameTests.place(helper, fletcher, 2, 5);
        fletcher.setVillagerXp(1);
        fletcher.setNoAi(true);
        var target = helper.spawn(EntityType.RAVAGER, new BlockPos(8, 2, 5));
        VillageGameTests.place(helper, target, 8, 5);
        target.setNoAi(true);
        target.setPersistenceRequired();
        helper.runAfterDelay(8, () -> fletcher.setNoAi(false));

        class Witness {
            boolean draw;
            boolean release;
            boolean hit;
            boolean recovery;
        }
        Witness witness = new Witness();
        for (int tick = 10; tick < 190; tick++) {
            helper.runAfterDelay(tick, () -> {
                var bow = fletcher.getMainHandItem();
                witness.draw |= "BOW".equals(Defense.visualActionName(bow)) && fletcher.isUsingItem();
                witness.release |= witness.draw && !fletcher.isUsingItem() && Defense.bowReleased(bow)
                        && !helper.getLevel().getEntitiesOfClass(Arrow.class, fletcher.getBoundingBox().inflate(8),
                            arrow -> arrow.getOwner() == fletcher).isEmpty();
                var source = target.getLastDamageSource();
                witness.hit |= witness.release && target.getHealth() < target.getMaxHealth()
                        && source != null && source.getDirectEntity() instanceof Arrow arrow && arrow.getOwner() == fletcher;
                witness.recovery |= witness.hit && !fletcher.isUsingItem() && Defense.visualAction(bow) == 0;
            });
        }
        helper.runAfterDelay(190, () -> {
            System.out.println("VDA_FLETCHER_PHASE_SERVER draw=" + witness.draw + " release=" + witness.release
                    + " impact=" + witness.hit + " recovery=" + witness.recovery + " hp=" + target.getHealth()
                    + " profession=" + fletcher.getVillagerData().getProfession());
            helper.assertTrue(witness.draw && witness.release && witness.hit && witness.recovery,
                    "fletcher must draw, fire an owned arrow, damage the live target, and restore its carrying pose");
            helper.succeed();
        });
    }
}
