package dev.tln.ci;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.*;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
@EventBusSubscriber(modid="tln_combat_ci")
public class FieldCheck {
 static int t;
 @SubscribeEvent public static void impact(net.neoforged.neoforge.event.entity.ProjectileImpactEvent e){
  if(e.getProjectile() instanceof net.minecraft.world.entity.projectile.Snowball b && b.getOwner()==snow && e.getRayTraceResult() instanceof net.minecraft.world.phys.EntityHitResult h) System.out.println("FIELD snowball tick="+t+" hit="+h.getEntity().getType());
 }
 @SubscribeEvent public static void damage(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e){
  if(t>0 && t<=520 && e.getEntity().distanceToSqr(pos==null?0:pos.getX(),180,pos==null?0:pos.getZ())<625) System.out.println("FIELD damage tick="+t+" "+e.getSource().getEntity()+" -> "+e.getEntity().getType()+" amount="+e.getNewDamage());
 }
 static IronGolem iron;
 static SnowGolem snow;
 static BlockPos pos;
 @SubscribeEvent public static void tick(ServerTickEvent.Post ev){
  var server=ev.getServer();
  if(server.getPlayerList().getPlayers().isEmpty() || t>520)return;
  var p=server.getPlayerList().getPlayers().getFirst();
  var w=server.overworld();
  ++t;
  if(t==30){
   pos=new BlockPos(p.getBlockX(),180,p.getBlockZ());
   for(int x=-15;x<=15;x++)for(int z=-15;z<=15;z++)
    w.setBlockAndUpdate(pos.offset(x,-1,z),Blocks.SMOOTH_STONE.defaultBlockState());
   w.setDayTime(18000);
   p.setGameMode(GameType.CREATIVE);
   p.teleportTo(pos.getX()+0.5,180,pos.getZ()+10.5);
   p.connection.teleport(pos.getX()+0.5,180,pos.getZ()+10.5,180,6);
   iron=EntityType.IRON_GOLEM.spawn(w,pos.offset(0,0,1),MobSpawnType.COMMAND);
   iron.setHealth(45);
   snow=EntityType.SNOW_GOLEM.spawn(w,pos.offset(-4,0,2),MobSpawnType.COMMAND);
   System.out.println("FIELD initial "+iron.getHealth());
  }
  if(t==150){
   for(int i=-3;i<=3;i++){
    Mob mob=(i%2==0?EntityType.ZOMBIE:EntityType.SKELETON).spawn(w,pos.offset(i*2,0,-7),MobSpawnType.NATURAL);
    System.out.println("FIELD "+mob.getType()+" "+MobState.read(mob.getPersistentData()));
   }
  }
  if(t==110||t==175||t==220||t==270||t==310||t==390){
   var mc=net.minecraft.client.Minecraft.getInstance();
   String file="field-"+t+".png";
   mc.execute(()->net.minecraft.client.Screenshot.grab(mc.gameDirectory,file,mc.getMainRenderTarget(),msg->System.out.println(msg.getString())));
  }
  if(t>=30 && t%20==0){
   System.out.println("FIELD tick="+t+" hp="+iron.getHealth()+" snow="+snow.getHealth()+" "+iron.getPersistentData()+" "+snow.getPersistentData());
  }
 }
}
