package dev.tln.villager;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.npc.*;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
@GameTestHolder(Defense.ID)
@PrefixGameTestTemplate(false)
public final class AcceptanceGameTests {
 static Villager other(GameTestHelper h,int x,int z){
  Villager v=h.spawn(EntityType.VILLAGER,new BlockPos(x,2,z));VillageGameTests.place(h,v,x,z);v.setAge(0);v.setNoAi(true);v.setPersistenceRequired();return v;
 }
 static void hurtForTest(GameTestHelper h,Villager v){v.setHealth(10);v.getPersistentData().putLong(Defense.ID+".hurt_at",h.getLevel().getGameTime());}
 @GameTest(template="arena",batch="accept_cloud",timeoutTicks=100)
 public static void cloudWallAndHeight(GameTestHelper h){
  Villager owner=VillageGameTests.villager(h,VillagerProfession.NONE);owner.setNoAi(true);
  Villager near=other(h,4,5),wall=other(h,6,5),upper=other(h,5,7);
  for(int y=1;y<4;y++)h.getLevel().setBlockAndUpdate(h.absolutePos(new BlockPos(6,y,4)),Blocks.STONE.defaultBlockState());
  // Wall recipient is behind a full-height barrier from cloud at (4,5).
  for(int y=1;y<5;y++)for(int z=3;z<=7;z++)h.getLevel().setBlockAndUpdate(h.absolutePos(new BlockPos(5,y,z)),Blocks.STONE.defaultBlockState());
  // Remove original owner from the new wall, and move upper recipient to a supported raised platform.
  VillageGameTests.place(h,owner,3,5);
  h.getLevel().setBlockAndUpdate(h.absolutePos(new BlockPos(4,2,7)),Blocks.STONE.defaultBlockState());
  var p=h.absolutePos(new BlockPos(4,3,7));upper.moveTo(p.getX()+.5,p.getY()+.01,p.getZ()+.5,0,0);
  h.assertTrue(!upper.isInWall(),"raised recipient fixture");
  h.runAfterDelay(8,()->{
   hurtForTest(h,near);hurtForTest(h,wall);hurtForTest(h,upper);
   var at=near.position();AreaEffectCloud c=new AreaEffectCloud(h.getLevel(),at.x,at.y+.04,at.z);c.setOwner(owner);c.setRadius(3);c.setDuration(600);c.setWaitTime(10);c.setRadiusOnUse(0);c.setRadiusPerTick(-3f/600);
   c.getPersistentData().putBoolean(Defense.ID+".healing_cloud",true);h.assertTrue(h.getLevel().addFreshEntity(c),"cloud spawned");
  });
  h.runAfterDelay(34,()->{h.assertTrue(near.getHealth()>10,"visible recipient must heal");h.assertTrue(wall.getHealth()==10,"no healing through wall");h.assertTrue(upper.getHealth()==10,"no healing to upper level");h.succeed();});
 }
 @GameTest(template="arena",batch="accept_farmer",timeoutTicks=150)
 public static void farmerDistribution(GameTestHelper h){
  Villager farmer=VillageGameTests.villager(h,VillagerProfession.FARMER);farmer.setVillagerXp(10);Villager a=other(h,4,5),b=other(h,5,4);
  h.runAfterDelay(8,()->{hurtForTest(h,a);hurtForTest(h,b);});
  for(int tick:new int[]{8,20,40,60,89})h.runAfterDelay(tick,()->System.out.println("VDA_FARMER tick="+tick+" profession="+farmer.getVillagerData().getProfession()+" held="+farmer.getMainHandItem()+" aBread="+a.getPersistentData().getBoolean(Defense.ID+".bread")+" bBread="+b.getPersistentData().getBoolean(Defense.ID+".bread")+" aHP="+a.getHealth()+" bHP="+b.getHealth()+" distanceA="+farmer.distanceTo(a)+" distanceB="+farmer.distanceTo(b)+" cd="+farmer.getPersistentData().getLong(Defense.ID+".cd.FOOD")));h.runAfterDelay(90,()->{h.assertTrue(farmer.getVillagerData().getProfession()==VillagerProfession.FARMER,"farmer fixture changed profession");h.assertTrue(a.getPersistentData().getBoolean(Defense.ID+".bread"),"first nearby recipient has bread");h.assertTrue(b.getPersistentData().getBoolean(Defense.ID+".bread"),"second nearby recipient has bread");h.succeed();});
 }
 @GameTest(template="arena",batch="accept_equipment",timeoutTicks=100)
 public static void genuineEquipment(GameTestHelper h){
  Villager v=VillageGameTests.villager(h,VillagerProfession.LEATHERWORKER);
  v.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.DIAMOND_SWORD));v.setItemSlot(EquipmentSlot.CHEST,new ItemStack(Items.IRON_CHESTPLATE));
  h.runAfterDelay(50,()->{h.assertTrue(v.getMainHandItem().is(Items.DIAMOND_SWORD),"genuine held item preserved");h.assertTrue(v.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE),"genuine chest armor preserved");h.succeed();});
 }
 @GameTest(template="arena",batch="accept_temporary",timeoutTicks=110)
 public static void temporaryGolem(GameTestHelper h){
  Villager v=VillageGameTests.villager(h,VillagerProfession.NONE);v.setNoAi(true);
  IronGolem g=EntityType.IRON_GOLEM.create(h.getLevel());h.assertTrue(g!=null,"golem created");VillageGameTests.place(h,g,3,3);g.setNoAi(true);
  g.getPersistentData().putBoolean(Defense.TEMP,true);g.getPersistentData().putLong(Defense.TEMP+".end",h.getLevel().getGameTime()+60);g.setHealth(100);h.assertTrue(h.getLevel().addFreshEntity(g),"temporary golem joins");
  h.runAfterDelay(8,()->{h.assertTrue(g.getMaxHealth()==20&&g.getHealth()<=20,"temporary golem stays 20 HP");float hp=v.getHealth();v.hurt(g.damageSources().mobAttack(g),10);h.assertTrue(v.getHealth()==hp,"temporary friendly damage canceled");});
  h.runAfterDelay(70,()->{h.assertTrue(g.isRemoved(),"temporary golem expired");h.assertTrue(h.getLevel().getEntitiesOfClass(ItemEntity.class,v.getBoundingBox().inflate(10)).isEmpty(),"expiration produces no item drops");h.succeed();});
 }
}
