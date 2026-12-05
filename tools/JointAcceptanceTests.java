package dev.tln.villager;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.entity.monster.*;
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

 private static Zombie zombie(GameTestHelper h,int x,int z){
  Zombie m=h.spawn(EntityType.ZOMBIE,new BlockPos(x,2,z));VillageGameTests.place(h,m,x,z);m.setBaby(false);m.setPersistenceRequired();return m;
 }
 @GameTest(template="arena",batch="joint_iron_combat",timeoutTicks=260)
 public static void actualIronCombat(GameTestHelper h){
  h.assertTrue(ModList.get().isLoaded("guardian_combat_ai"),"Guardian loaded");
  VillageGameTests.prepare(h);
  IronGolem g=h.spawn(EntityType.IRON_GOLEM,new BlockPos(5,2,4));VillageGameTests.place(h,g,5,4);
  Zombie m=zombie(h,5,7);m.setNoAi(false);
  h.runAfterDelay(220,()->{
   System.out.println("TLN_JOINT_IRON golem="+g.getHealth()+" enemy="+m.getHealth()+" removed="+m.getRemovalReason());
   h.assertTrue(g.isAlive(),"iron defender survives");h.assertTrue(m.getHealth()<=0,"actual iron attacks defeat enemy, not scripted damage");h.succeed();
  });
 }
 @GameTest(template="arena",batch="joint_snow_combat",timeoutTicks=260)
 public static void actualSnowCombat(GameTestHelper h){
  h.assertTrue(ModList.get().isLoaded("guardian_combat_ai"),"Guardian loaded");
  VillageGameTests.prepare(h);
  SnowGolem g=h.spawn(EntityType.SNOW_GOLEM,new BlockPos(5,2,3));VillageGameTests.place(h,g,5,3);
  Zombie m=zombie(h,5,7);m.setNoAi(true);
  float initial=m.getHealth();
  h.runAfterDelay(220,()->{
   System.out.println("TLN_JOINT_SNOW golem="+g.getHealth()+" enemy="+m.getHealth()+" initial="+initial);
   h.assertTrue(g.isAlive(),"snow defender survives");h.assertTrue(m.getHealth()<initial,"actual snow attack inflicts damage");h.succeed();
  });
 }
 @GameTest(template="arena",batch="joint_mixed_combat",timeoutTicks=680)
 public static void villageDefenseBattle(GameTestHelper h){
  h.assertTrue(ModList.get().isLoaded("guardian_combat_ai"),"Guardian loaded");
  Villager v=VillageGameTests.villager(h,VillagerProfession.WEAPONSMITH);
  IronGolem g=h.spawn(EntityType.IRON_GOLEM,new BlockPos(3,2,5));VillageGameTests.place(h,g,3,5);
  SnowGolem snow=h.spawn(EntityType.SNOW_GOLEM,new BlockPos(7,2,3));VillageGameTests.place(h,snow,7,3);
  Zombie a=zombie(h,3,8),b=zombie(h,5,8),c=zombie(h,7,8);
  for(Zombie m:java.util.List.of(a,b,c)){m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);m.setHealth(40);m.setTarget(v);}
  h.runAfterDelay(600,()->{
   int killed=(int)java.util.List.of(a,b,c).stream().filter(m->m.getHealth()<=0).count();
   System.out.println("TLN_JOINT_BATTLE kills="+killed+" villager="+v.getHealth()+" iron="+g.getHealth()+" snow="+snow.getHealth());
   h.assertTrue(killed==3,"defeat all three real 40 HP zombies");h.assertTrue(v.isAlive()&&g.isAlive()&&snow.isAlive(),"all defenders survive");h.succeed();
  });
 }
 @GameTest(template="arena",batch="joint_infected_rescue",timeoutTicks=340)
 public static void guardianActualRescue(GameTestHelper h){
  h.assertTrue(ModList.get().isLoaded("guardian_combat_ai"),"Guardian loaded");
  VillageGameTests.prepare(h);
  IronGolem g=h.spawn(EntityType.IRON_GOLEM,new BlockPos(5,2,3));VillageGameTests.place(h,g,5,3);
  ZombieVillager z=h.spawn(EntityType.ZOMBIE_VILLAGER,new BlockPos(5,2,7));VillageGameTests.place(h,z,5,7);
  z.setVillagerData(z.getVillagerData().setProfession(VillagerProfession.FARMER));z.setNoAi(true);z.setPersistenceRequired();
  h.runAfterDelay(300,()->{
   var cured=h.getLevel().getEntitiesOfClass(Villager.class,g.getBoundingBox().inflate(12),v->v.getVillagerData().getProfession()==VillagerProfession.FARMER);
   System.out.println("TLN_JOINT_RESCUE restored="+cured.size()+" oldRemoved="+z.isRemoved()+" iron="+g.getHealth());
   h.assertTrue(z.isRemoved()&&cured.size()==1,"real guardian combat restores one original profession villager");
   h.assertTrue(cured.getFirst().isAlive(),"restored villager must survive");h.succeed();
  });
 }
}