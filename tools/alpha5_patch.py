from pathlib import Path
import sys
root=Path(sys.argv[1])
j=root/'src/main/java/dev/tln/guardian'
def edit(path,pairs):
 p=j/path if path.endswith('.java') and '/' not in path else root/path
 s=p.read_text()
 for a,b in pairs:
  if a not in s: raise RuntimeError(f'{path}: missing {a[:100]}')
  s=s.replace(a,b)
 p.write_text(s)
edit('IronSettings.java',[
 ('b.push("ironV2")','b.push("ironV5")'),
 ('d(b,"health",1000,','d(b,"health",150,'),
 ('d(b,"lowArmorHealth",200,','d(b,"lowArmorHealth",30,'),
 ('d(b,"projectileReduction",.5,','d(b,"projectileReduction",.2,'),
 ('d(b,"projectileMaxReduction",.75,','d(b,"projectileMaxReduction",.4,'),
 ('d(b,"extraReductionCap",.8,','d(b,"extraReductionCap",.65,'),
 ('d(b,"guardReduction",.6,','d(b,"guardReduction",.4,'),
 ('Skill.PUNCH,18,3.5','Skill.PUNCH,12,3.5'),
 ('Skill.SLAM,10,5','Skill.SLAM,7,4'),
 ('Skill.CHARGE,12,24','Skill.CHARGE,8,20'),
 ('Skill.WAVE,10,24','Skill.WAVE,6,20'),
 ('Skill.LAST,16,8','Skill.LAST,10,6')])
edit('SnowSettings.java',[
 ('b.push("snowV3")','b.push("snowV5")'),
 ('"maxHealth",300.0','"maxHealth",20.0'),
 ('"armor",5.0','"armor",0.0'),
 ('"knockbackResistance",.5','"knockbackResistance",.1'),
 ('"rangedReduction",.3','"rangedReduction",.1'),
 ('"snowballDamage",6.0','"snowballDamage",4.0'),
 ('"shieldCapacity",60.0','"shieldCapacity",8.0'),
 ('"sniper",20,32','"sniper",8,32'),
 ('"volley",5,24','"volley",2,24'),
 ('"burst",12,6','"burst",5,6'),
 ('"field",3,12','"field",1,10'),
 ('"absoluteZero",30,16','"absoluteZero",10,12')])
edit('Settings.java',[('"healBudgetPerSecond",12,0,300','"healBudgetPerSecondV5",6,0,300')])
edit('Combat.java',[
 ('import net.minecraft.core.particles.ParticleOptions;','''import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.projectile.Snowball;'''),
 ('    static void particle(ServerLevel','''    static ParticleOptions blockFx(Block b){return new BlockParticleOption(ParticleTypes.BLOCK,b.defaultBlockState());}
    static ParticleOptions ironFx(IronSettings.Skill k){return blockFx(switch(k){
        case PUNCH, GUARD -> Blocks.IRON_BLOCK;
        case SLAM -> Blocks.COBBLESTONE;
        case CHARGE -> Blocks.STONE;
        case PULL -> Blocks.CRACKED_STONE_BRICKS;
        case WAVE -> Blocks.STONE_BRICKS;
        case TAUNT -> Blocks.ANVIL;
        case LAST -> Blocks.SMOOTH_STONE;
    });}
    static ParticleOptions snowFx(SnowSettings.Skill k){return blockFx(switch(k){
        case SNIPER, ZERO -> Blocks.BLUE_ICE;
        case VOLLEY, PRISON, SHIELD -> Blocks.PACKED_ICE;
        case BURST, DODGE -> Blocks.SNOW_BLOCK;
        case FIELD -> Blocks.POWDER_SNOW;
    });}
    static void particle(ServerLevel'''),
 ('        if(!(event.getEntity() instanceof LivingEntity entity)||!(entity.level() instanceof ServerLevel level))return;','''        if(!(event.getEntity().level() instanceof ServerLevel level))return;
        if(event.getEntity() instanceof Snowball ball){SnowCombat.trail(ball,level);return;}
        if(!(event.getEntity() instanceof LivingEntity entity))return;''')])
edit('IronCombat.java',[
 ('Combat.particle(l,g,ParticleTypes.CRIT,8,.55)','Combat.particle(l,g,Combat.ironFx(c.skill()),4,.4)'),
 ('Combat.particle(l,g,ParticleTypes.CRIT,16,.6)','Combat.particle(l,g,Combat.ironFx(k),12,.6)'),
 ('Combat.ring(l,g,ParticleTypes.CRIT,r)','Combat.ring(l,g,Combat.ironFx(k),r)'),
 ('Combat.ring(l,g,ParticleTypes.ENCHANT,r)','Combat.ring(l,g,Combat.ironFx(k),r)'),
 ('Combat.particle(l,g,ParticleTypes.ENCHANT,30,.7)','Combat.particle(l,g,Combat.ironFx(k),20,.7)'),
 ('l.sendParticles(ParticleTypes.CRIT,p.x,p.y,p.z,3,.15,.15,.15,.03)','l.sendParticles(Combat.ironFx(k),p.x,p.y,p.z,2,.15,.15,.15,.03)'),
 ('if(t%5==0&&!g.getNavigation().moveTo(target,1))','if(t%5==0)Combat.particle(l,g,Combat.ironFx(CHARGE),4,.3);if(t%5==0&&!g.getNavigation().moveTo(target,1))'),
 ('if(!landed||!valid(g,e)||!control(e))return;','if(landed&&g.level() instanceof ServerLevel level)Combat.particle(level,e,Combat.ironFx(k),8,.35);if(!landed||!valid(g,e)||!control(e))return;')])
edit('SnowCombat.java',[
 ('g.heal(5);','g.heal(1);'),
 ('s.shots=8;','s.shots=6;'),
 ('freeze(g,t,60);','freeze(g,t,30);'),
 ('freeze(g,e,80);','freeze(g,e,40);'),
 ('hit(g,e,damage(BURST),60,3)','hit(g,e,damage(BURST),40,2)'),
 ('hit(g,e,damage(FIELD),40,1)','hit(g,e,damage(FIELD),30,1)'),
 ('Combat.ring(l,g,ParticleTypes.SNOWFLAKE,range(FIELD))','Combat.ring(l,g,Combat.snowFx(FIELD),range(FIELD))'),
 ('Combat.ring(l,g,ParticleTypes.SNOWFLAKE,range(ZERO))','Combat.ring(l,g,Combat.snowFx(ZERO),range(ZERO))'),
 ('Combat.ring(l,g,ParticleTypes.SNOWFLAKE,range(BURST))','Combat.ring(l,g,Combat.snowFx(BURST),range(BURST))'),
 ('Combat.particle(l,g,ParticleTypes.ENCHANT,25,.5)','Combat.particle(l,g,Combat.snowFx(SHIELD),16,.5)'),
 ('Combat.particle(l,g,ParticleTypes.SNOWFLAKE,15,.5)','Combat.particle(l,g,Combat.snowFx(DODGE),10,.5)'),
 ('Combat.particle(l,g,ParticleTypes.SNOWFLAKE,12,.5)','Combat.particle(l,g,Combat.snowFx(k),10,.5)'),
 ('Combat.particle(l,iron,ParticleTypes.HAPPY_VILLAGER,4,.4)','Combat.particle(l,iron,Combat.blockFx(net.minecraft.world.level.block.Blocks.SNOW_BLOCK),8,.4);Combat.particle(l,iron,ParticleTypes.HAPPY_VILLAGER,2,.3)'),
 ('kind.equals("sniper")?80:40','kind.equals("sniper")?40:30'),
 ('double remain=n(g).getDouble(P+"shield"),used=','double remain=Math.min(n(g).getDouble(P+"shield"),SnowSettings.SHIELD.get()),used='),
 ('    private static void fire(SnowGolem','''    static void trail(Snowball ball,ServerLevel l){
        if(!Settings.PARTICLES.get()||ball.tickCount%3!=0||!(ball.getOwner() instanceof SnowGolem g)||!enabled(g))return;
        String kind=n(ball).getString(P+"shot");if(kind.isEmpty())return;
        var material=kind.equals("sniper")?net.minecraft.world.level.block.Blocks.BLUE_ICE:kind.equals("volley")?net.minecraft.world.level.block.Blocks.PACKED_ICE:net.minecraft.world.level.block.Blocks.SNOW_BLOCK;
        Combat.particle(l,ball,Combat.blockFx(material),2,.07);
    }
    private static void fire(SnowGolem'''),
 ('boolean landed=dmg>0&&t.hurt(ball.damageSources().thrown(ball,g),(float)dmg);','''boolean landed=dmg>0&&t.hurt(ball.damageSources().thrown(ball,g),(float)dmg);
        if(landed)Combat.particle(l,t,Combat.blockFx(kind.equals("sniper")?net.minecraft.world.level.block.Blocks.BLUE_ICE:kind.equals("volley")?net.minecraft.world.level.block.Blocks.PACKED_ICE:net.minecraft.world.level.block.Blocks.SNOW_BLOCK),8,.3);'''),
 ('if(frozen){if(i.getModifier(FREEZE)==null)','if(frozen){if(t.tickCount%10==0&&t.level() instanceof ServerLevel l)Combat.particle(l,t,Combat.snowFx(PRISON),4,.3);if(i.getModifier(FREEZE)==null)')])
edit('build.gradle',[("version = '1.0.0-alpha.4'","version = '1.0.0-alpha.5'")])
edit('src/main/resources/META-INF/neoforge.mods.toml',[('version="1.0.0-alpha.4"','version="1.0.0-alpha.5"')])
edit('tests/IronBalanceTest.java',[('    System.out.println','''    check(IronBalance.armor(31,30,10,20),10);check(IronBalance.armor(30,30,10,20),20);
    check(IronBalance.cooldownScale(30,150,30),.75);check(IronBalance.migrateHealth(1000,1000,150),150);
    check(IronBalance.migrateHealth(200,1000,150),30);check(IronBalance.migrateHealth(150,300,20),10);
    check(IronBalance.rangedReduction(.2,.4,20),.4);
    System.out.println''')])
edit('tests/SnowBalanceTest.java',[('  System.out.println','''  check(SnowBalance.seekHealing(119,150,false));check(!SnowBalance.seekHealing(120,150,false));check(!SnowBalance.seekHealing(135,150,true));
  eq(SnowBalance.healAmount(149,150,3),1);eq(SnowBalance.shieldUsed(60,8),8);eq(SnowBalance.budgetedHeal(3,6,3),3);eq(SnowBalance.budgetedHeal(3,6,6),0);
  System.out.println''')])
