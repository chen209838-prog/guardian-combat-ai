package dev.tln.villager;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
@GameTestHolder(Defense.ID)
@PrefixGameTestTemplate(false)
public final class JointAcceptanceTests {
 @GameTest(template="arena",batch="joint_guardian",timeoutTicks=120)
 public static void guardianCompatibility(GameTestHelper h){
  h.assertTrue(ModList.get().isLoaded("guardian_combat_ai"),"Guardian module must actually be loaded");
  Villager v=VillageGameTests.villager(h,VillagerProfession.NONE);v.setNoAi(true);
  IronGolem normal=h.spawn(EntityType.IRON_GOLEM,new BlockPos(3,2,3));VillageGameTests.place(h,normal,3,3);normal.setNoAi(false);
  IronGolem temporary=EntityType.IRON_GOLEM.create(h.getLevel());h.assertTrue(temporary!=null,"temporary creation");
  VillageGameTests.place(h,temporary,7,3);temporary.setNoAi(true);temporary.getPersistentData().putBoolean(Defense.TEMP,true);
  temporary.getPersistentData().putLong(Defense.TEMP+".end",h.getLevel().getGameTime()+80);temporary.setHealth(100);
  h.assertTrue(h.getLevel().addFreshEntity(temporary),"temporary joins");
  SnowGolem snow=h.spawn(EntityType.SNOW_GOLEM,new BlockPos(7,2,7));VillageGameTests.place(h,snow,7,7);
  h.runAfterDelay(20,()->{
   System.out.println("TLN_JOINT normal="+normal.getMaxHealth()+" temporary="+temporary.getMaxHealth()+" snow="+snow.getMaxHealth()+" villager="+v.getMaxHealth());
   h.assertTrue(normal.getMaxHealth()==150,"permanent iron health must be 150");
   h.assertTrue(temporary.getMaxHealth()==20,"temporary iron must not be upgraded");
   h.assertTrue(snow.getMaxHealth()==20,"snow health must be 20");
   h.assertTrue(v.getMaxHealth()==40,"villager health must be 40");
   float hp=v.getHealth();v.hurt(temporary.damageSources().mobAttack(temporary),5);h.assertTrue(v.getHealth()==hp,"temporary friendly fire blocked");
  });
  h.runAfterDelay(90,()->{h.assertTrue(temporary.isRemoved(),"temporary expires even with Guardian loaded");h.assertTrue(normal.isAlive(),"normal guardian remains");h.succeed();});
 }
}