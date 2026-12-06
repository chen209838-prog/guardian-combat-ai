"""Prepare the Guardian module used by both the build and joint GameTests."""

import argparse
from pathlib import Path
import re
import subprocess
import sys
from zipfile import ZipFile


REPOSITORY = Path(__file__).resolve().parent.parent


def prepare_project(destination: Path) -> Path:
    if (REPOSITORY / 'build.gradle').is_file():
        return REPOSITORY
    archives = list(REPOSITORY.glob('Guardian-Combat-AI-*-source*.zip'))
    if len(archives) != 1:
        raise ValueError('Expected exactly one Guardian source archive in the repository.')
    destination.mkdir()
    with ZipFile(archives[0]) as archive:
        archive.extractall(destination)
    projects = [file.parent for file in destination.glob('**/build.gradle')
                if len(file.relative_to(destination).parts) <= 3]
    if len(projects) != 1:
        raise ValueError('Expected exactly one Gradle project in the Guardian source archive.')
    return projects[0]


def apply_alpha12(root: Path) -> None:
    p=root/'src/main/java/dev/tln/guardian/IronCombat.java'
    s=p.read_text()
    old='private static boolean enabled(IronGolem g){return Settings.ENABLED.get()'
    new='private static boolean enabled(IronGolem g){return !g.getPersistentData().getBoolean("villager_defense_ai.temporary_golem")&&Settings.ENABLED.get()'
    assert old in s
    s=s.replace(old,new,1)
    old='if(!g.isAlive())return;if(!enabled(g)){reset(g);return;}'
    assert old in s
    s=s.replace(old,'if(!g.isAlive()||g.getPersistentData().getBoolean("villager_defense_ai.temporary_golem"))return;if(!enabled(g)){reset(g);return;}',1)
    p.write_text(s)
    p=root/'src/main/java/dev/tln/guardian/SnowCombat.java'
    s=p.read_text()
    old='t instanceof IronGolem&&t.isAlive()'
    assert old in s
    s=s.replace(old,'t instanceof IronGolem&&!t.getPersistentData().getBoolean("villager_defense_ai.temporary_golem")&&t.isAlive()',1)
    old='t instanceof IronGolem iron&&iron.isAlive()'
    assert old in s
    s=s.replace(old,'t instanceof IronGolem iron&&!iron.getPersistentData().getBoolean("villager_defense_ai.temporary_golem")&&iron.isAlive()',1)
    p.write_text(s)
    # Tune only timing and visual intensity; leave damage, health and healing budget intact.
    for name,group in [('IronSettings.java','iron'),('SnowSettings.java','snow')]:
        p=root/'src/main/java/dev/tln/guardian'/name
        s=p.read_text().replace(group+'V5',group+'V8')
        s=s.replace('"globalCooldownTicks",40,20,200','"globalCooldownTicks",24,12,200')
        s=s.replace('"normalShotCooldownTicks",20,20,200','"normalShotCooldownTicks",12,10,200')
        def faster(m):
            skill=m.group(1)
            value=int(m.group(2))
            factor=.75 if skill in ('LAST','ZERO','GUARD','SHIELD') else .60
            return m.group(0)[:m.start(2)-m.start(0)]+str(max(20,round(value*factor)))+')'
        s,n=re.subn(r'skill\(b,Skill\.(\w+),[^;\n]*?,(\d+)\)',faster,s)
        assert n==8,(name,n)
        p.write_text(s)
    p=root/'src/main/java/dev/tln/guardian/Combat.java'
    s=p.read_text().replace('count,spread,spread,spread,.04','Math.min(64,count*2),spread*1.15,spread*1.15,spread*1.15,.065')
    s=s.replace('i<12;i++){double a=i*Math.PI/6;','i<20;i++){double a=i*Math.PI/10;')
    s=s.replace('Math.sin(a)*radius,2,.12,.12,.12,.04','Math.sin(a)*radius,3,.18,.18,.18,.055')
    p.write_text(s)
    # Distinct skill silhouettes, material cues and sounds. No balance changes.
    j=root/'src/main/java/dev/tln/guardian'
    (j/'SkillVisuals.java').write_text("package dev.tln.guardian;\nimport net.minecraft.core.particles.ParticleOptions;\nimport net.minecraft.core.particles.ParticleTypes;\nimport net.minecraft.server.level.ServerLevel;\nimport net.minecraft.sounds.SoundEvents;\nimport net.minecraft.world.entity.*;\nimport net.minecraft.world.level.block.Blocks;\nimport net.minecraft.world.phys.Vec3;\n\nfinal class SkillVisuals {\n private static void at(ServerLevel l,ParticleOptions p,Vec3 v,int count,double spread){\n  if(Settings.PARTICLES.get())l.sendParticles(p,v.x,v.y,v.z,count,spread,spread,spread,.025);\n }\n private static Vec3 center(Entity e){return e.position().add(0,e.getBbHeight()*.5,0);}\n private static Vec3 dir(Mob m,LivingEntity t){Vec3 d=t==null?m.getLookAngle():t.position().subtract(m.position());d=d.multiply(1,0,1);return d.lengthSqr()<.001?new Vec3(0,0,1):d.normalize();}\n private static void ring(ServerLevel l,ParticleOptions p,Vec3 o,double r,int n){\n  for(int i=0;i<n;i++){double a=i*Math.PI*2/n;at(l,p,o.add(r*Math.cos(a),0,r*Math.sin(a)),2,.09);}\n }\n private static void line(ServerLevel l,ParticleOptions p,Vec3 a,Vec3 b,int n){for(int i=0;i<=n;i++)at(l,p,a.lerp(b,i/(double)n),1,.06);}\n private static void pillars(ServerLevel l,ParticleOptions p,Vec3 o,double r,double h,int n){\n  for(int i=0;i<n;i++){double a=i*Math.PI*2/n;Vec3 q=o.add(r*Math.cos(a),0,r*Math.sin(a));line(l,p,q,q.add(0,h,0),5);}\n }\n private static void spokes(ServerLevel l,ParticleOptions p,Vec3 o,double r,int n){\n  for(int i=0;i<n;i++){double a=i*Math.PI*2/n;line(l,p,o,o.add(r*Math.cos(a),0,r*Math.sin(a)),5);}\n }\n private static void arc(ServerLevel l,ParticleOptions p,Vec3 o,Vec3 d,double r){\n  Vec3 side=new Vec3(-d.z,0,d.x);for(int i=-6;i<=6;i++){double a=i*Math.PI/16;at(l,p,o.add(d.scale(r*Math.cos(a))).add(side.scale(r*Math.sin(a))),2,.07);}\n }\n static void ironCast(ServerLevel l,Mob g,IronSettings.Skill k,LivingEntity t){\n  if(!Settings.PARTICLES.get())return;Vec3 o=center(g),d=dir(g,t);ParticleOptions p=Combat.ironFx(k);\n  switch(k){\n   case PUNCH -> {at(l,p,o.add(d.scale(.85)).add(0,.3,0),20,.24);}\n   case SLAM -> {for(int i=0;i<4;i++)at(l,p,g.position().add((i%2==0?-.5:.5),1.8+i*.22,0),4,.15);}\n   case CHARGE -> {line(l,p,o,o.add(d.scale(3)),8);}\n   case PULL -> {ring(l,p,g.position().add(0,.25,0),2.5,12);}\n   case WAVE -> {arc(l,p,o,d,1.8);}\n   case TAUNT -> {ring(l,p,o.add(0,.8,0),1.2,12);}\n   case GUARD -> {pillars(l,p,g.position().add(0,.15,0),1.2,2.4,4);}\n   case LAST -> {at(l,p,o,36,.6);ring(l,ParticleTypes.CRIT,o,1.1,12);}\n  }\n }\n static void ironRelease(ServerLevel l,Mob g,IronSettings.Skill k,LivingEntity t,double r){\n  Vec3 o=g.position().add(0,.18,0),d=dir(g,t);ParticleOptions p=Combat.ironFx(k);r=Math.min(r,32);\n  if(Settings.PARTICLES.get())switch(k){\n   case PUNCH -> {if(t!=null){Vec3 q=center(t);arc(l,p,q,d,.8);at(l,ParticleTypes.CRIT,q,18,.35);}}\n   case SLAM -> {ring(l,p,o,r*.45,16);ring(l,p,o,r,24);spokes(l,p,o,r,8);at(l,p,o.add(0,.4,0),28,.6);}\n   case CHARGE -> {Vec3 side=new Vec3(-d.z,0,d.x);for(int i=0;i<2;i++){Vec3 q=o.add(side.scale(i==0?-.65:.65));line(l,p,q,q.add(d.scale(4)),10);}}\n   case PULL -> {for(int i=0;i<3;i++)ring(l,p,o.add(0,.3+i*.3,0),r*(1-i*.28),16);spokes(l,Combat.blockFx(Blocks.CHAIN),o.add(0,.5,0),r,6);}\n   case WAVE -> {if(t!=null){Vec3 end=center(t),start=center(g);Vec3 side=new Vec3(-d.z,0,d.x);for(int i=-1;i<=1;i++)line(l,p,start.add(side.scale(i*.6)),end.add(side.scale(i*.6)),24);arc(l,p,end,d,1.2);}}\n   case TAUNT -> {for(int i=0;i<3;i++)ring(l,p,o.add(0,.45+i*.8,0),Math.min(r,2+i*1.5),16);}\n   case GUARD -> {pillars(l,p,o,1.3,2.7,8);ring(l,p,o.add(0,1.4,0),1.3,16);}\n   case LAST -> {ring(l,p,o,r,24);pillars(l,Combat.blockFx(Blocks.IRON_BLOCK),o,r*.65,3,8);at(l,ParticleTypes.CRIT,center(g),36,.8);}\n  }\n  switch(k){\n   case PUNCH -> Combat.sound(l,g,SoundEvents.IRON_GOLEM_ATTACK,1.2f,1.15f);\n   case SLAM -> Combat.sound(l,g,SoundEvents.STONE_BREAK,1.2f,.55f);\n   case CHARGE -> Combat.sound(l,g,SoundEvents.IRON_GOLEM_STEP,1.3f,.85f);\n   case PULL -> Combat.sound(l,g,SoundEvents.CHAIN_PLACE,1.2f,.65f);\n   case WAVE -> Combat.sound(l,g,SoundEvents.STONE_BREAK,1.1f,1.25f);\n   case TAUNT -> Combat.sound(l,g,SoundEvents.ANVIL_LAND,.8f,.65f);\n   case GUARD -> Combat.sound(l,g,SoundEvents.IRON_GOLEM_REPAIR,1,.65f);\n   case LAST -> Combat.sound(l,g,SoundEvents.ANVIL_LAND,1.15f,1.15f);\n  }\n }\n static void guardPulse(ServerLevel l,Mob g){if(Settings.PARTICLES.get()){Vec3 o=g.position().add(0,.3,0);ring(l,Combat.blockFx(Blocks.IRON_BLOCK),o,1.3,12);ring(l,Combat.blockFx(Blocks.IRON_BLOCK),o.add(0,1.8,0),1.3,12);}}\n static void snowCast(ServerLevel l,Mob g,SnowSettings.Skill k,LivingEntity target,double r){\n  Vec3 o=g.position().add(0,.14,0),d=dir(g,target);ParticleOptions p=Combat.snowFx(k);r=Math.min(r,32);\n  if(Settings.PARTICLES.get())switch(k){\n   case SNIPER -> {Vec3 q=center(g).add(d.scale(.65));line(l,p,q,q.add(d.scale(2.4)),8);at(l,p,q,12,.15);}\n   case VOLLEY -> {for(int i=-2;i<=2;i++)arc(l,p,center(g).add(0,i*.16,0),d,.8);}\n   case BURST -> {spokes(l,p,o,r,10);ring(l,p,o,r,20);at(l,ParticleTypes.SNOWFLAKE,center(g),32,.8);}\n   case PRISON -> {if(target!=null)cage(l,target);}\n   case SHIELD -> {pillars(l,p,o,.85,1.9,6);ring(l,p,o.add(0,1.8,0),.85,12);}\n   case DODGE -> {Vec3 back=d.scale(-3);line(l,p,o,o.add(back),12);at(l,ParticleTypes.SNOWFLAKE,center(g),20,.4);}\n   case FIELD -> {ring(l,p,o,r,24);ring(l,ParticleTypes.SNOWFLAKE,o,r*.55,16);}\n   case ZERO -> {ring(l,p,o,r,24);pillars(l,p,o,r*.75,2.8,10);spokes(l,p,o,r,8);at(l,ParticleTypes.SNOWFLAKE,center(g),48,.9);}\n  }\n  switch(k){\n   case SNIPER -> Combat.sound(l,g,SoundEvents.SNOW_GOLEM_SHOOT,1,1.45f);\n   case VOLLEY -> Combat.sound(l,g,SoundEvents.SNOW_GOLEM_SHOOT,1,.8f);\n   case BURST -> Combat.sound(l,g,SoundEvents.SNOW_BREAK,1.3f,.65f);\n   case PRISON -> Combat.sound(l,g,SoundEvents.GLASS_BREAK,1,.85f);\n   case SHIELD -> Combat.sound(l,g,SoundEvents.GLASS_PLACE,1,.65f);\n   case DODGE -> Combat.sound(l,g,SoundEvents.SNOW_STEP,1,1.5f);\n   case FIELD -> Combat.sound(l,g,SoundEvents.SNOW_PLACE,1,.65f);\n   case ZERO -> Combat.sound(l,g,SoundEvents.GLASS_BREAK,1.3f,.5f);\n  }\n }\n static void cage(ServerLevel l,LivingEntity t){if(!Settings.PARTICLES.get())return;Vec3 o=t.position().add(0,.1,0);double r=Math.max(.45,t.getBbWidth()*.68),h=Math.min(4,t.getBbHeight()+.3);ParticleOptions p=Combat.blockFx(Blocks.PACKED_ICE);pillars(l,p,o,r,h,4);ring(l,p,o,r,8);ring(l,p,o.add(0,h,0),r,8);}\n static void fieldPulse(ServerLevel l,Mob g,double r){if(Settings.PARTICLES.get()){Vec3 o=g.position().add(0,.15,0);ring(l,Combat.blockFx(Blocks.POWDER_SNOW),o,r,24);for(int i=0;i<8;i++){double a=i*Math.PI/4+g.tickCount*.03;at(l,ParticleTypes.SNOWFLAKE,o.add(Math.cos(a)*r*.6,.35,Math.sin(a)*r*.6),3,.2);}}}\n static void shieldPulse(ServerLevel l,Mob g){if(Settings.PARTICLES.get()){Vec3 o=g.position().add(0,.2,0);ring(l,Combat.blockFx(Blocks.PACKED_ICE),o,.85,12);ring(l,Combat.blockFx(Blocks.PACKED_ICE),o.add(0,1.5,0),.85,12);}}\n static void shotTrail(ServerLevel l,Entity b,String kind){\n  if(!Settings.PARTICLES.get())return;Vec3 p=center(b),d=b.getDeltaMovement().normalize();if(kind.equals(\"sniper\")){line(l,Combat.blockFx(Blocks.BLUE_ICE),p,p.subtract(d.scale(1.8)),5);at(l,ParticleTypes.SNOWFLAKE,p,1,.04);}\n  else if(kind.equals(\"volley\")){at(l,Combat.blockFx(Blocks.PACKED_ICE),p,3,.09);}\n  else if(kind.equals(\"heal\")){at(l,ParticleTypes.HAPPY_VILLAGER,p,1,.07);at(l,Combat.blockFx(Blocks.SNOW_BLOCK),p,2,.06);}\n  else at(l,Combat.blockFx(Blocks.SNOW_BLOCK),p,2,.07);\n }\n}")
    p=j/'IronCombat.java'
    s=p.read_text()
    def swap(a,b):
        nonlocal s
        assert a in s,a
        s=s.replace(a,b)
    swap('Combat.particle(l,g,Combat.ironFx(c.skill()),4,.4)','SkillVisuals.ironCast(l,g,c.skill(),entity(l,c.target()))')
    swap('Combat.particle(l,g,Combat.ironFx(k),12,.6);Combat.sound(l,g,SoundEvents.IRON_GOLEM_STEP,1,.65f);','SkillVisuals.ironCast(l,g,k,target);')
    swap('Combat.ring(l,g,Combat.ironFx(k),r);','')
    swap('Combat.particle(l,g,Combat.ironFx(k),20,.7);','')
    swap('if(Settings.PARTICLES.get())for(int i=0;i<=24;i++){Vec3 p=start.lerp(end,i/24.0);l.sendParticles(Combat.ironFx(k),p.x,p.y,p.z,2,.15,.15,.15,.03);}','')
    swap('Combat.sound(l,g,SoundEvents.IRON_GOLEM_ATTACK,1.2f,.7f);','SkillVisuals.ironRelease(l,g,k,target,r);')
    swap('long t=now(g);attributes(g);','long t=now(g);attributes(g);if(t%10==0&&t<until(g,"guardActive"))SkillVisuals.guardPulse(l,g);')
    p.write_text(s)
    p=j/'SnowCombat.java'
    s=p.read_text()
    swap('Combat.ring(l,g,Combat.snowFx(FIELD),range(FIELD))','SkillVisuals.fieldPulse(l,g,range(FIELD))')
    swap('Combat.ring(l,g,Combat.snowFx(ZERO),range(ZERO));','')
    swap('Combat.ring(l,g,Combat.snowFx(BURST),range(BURST));','')
    swap('Combat.particle(l,g,Combat.snowFx(SHIELD),16,.5);','')
    swap('Combat.particle(l,g,Combat.snowFx(DODGE),10,.5);','')
    swap('Combat.particle(l,g,Combat.snowFx(k),10,.5);','SkillVisuals.snowCast(l,g,k,g.getTarget(),range(k));')
    swap('Combat.particle(l,t,Combat.snowFx(PRISON),4,.3)','SkillVisuals.cage(l,t)')
    swap('Combat.particle(l,ball,Combat.blockFx(material),2,.07);','SkillVisuals.shotTrail(l,ball,kind);')
    swap('long time=now(g);if(!Combat.anchor(g))','long time=now(g);if(time%10==0&&time<until(g,"shieldEnd")&&n(g).getDouble(P+"shield")>0)SkillVisuals.shieldPulse(l,g);if(!Combat.anchor(g))')
    p.write_text(s)
    # Skill shape boundaries and projectile launch budgets.
    (j/'RangeRules.java').write_text("package dev.tln.guardian;\nfinal class RangeRules {\n private RangeRules(){}\n static boolean sphere(double dx,double dy,double dz,double r){return r>=0&&dx*dx+dy*dy+dz*dz<=r*r+1e-8;}\n static boolean ground(double dx,double dy,double dz,double r,double height){return r>=0&&Math.abs(dy)<=height&&dx*dx+dz*dz<=r*r+1e-8;}\n static boolean segment(double x,double y,double z,double dx,double dy,double dz,double width){\n  double len=dx*dx+dy*dy+dz*dz;if(len<1e-8)return false;double u=(x*dx+y*dy+z*dz)/len;\n  if(u<0||u>1)return false;return sphere(x-dx*u,y-dy*u,z-dz*u,width);\n }\n static boolean sweep(double x,double y,double z,double dx,double dz,double width,double height){\n  return Math.abs(y)<=height&&segment(x,0,z,dx,0,dz,width);\n }\n static boolean withinBudget(double traveled,double next,double range){return traveled>=0&&next>=0&&traveled+next<=range+1e-8;}\n}")
    (j/'SkillRange.java').write_text("package dev.tln.guardian;\nimport net.minecraft.world.entity.*;\nimport net.minecraft.world.phys.Vec3;\nimport net.minecraft.world.level.ClipContext;\nimport net.minecraft.world.phys.HitResult;\nfinal class SkillRange {\n static final double GROUND_HEIGHT=2, WAVE_WIDTH=1.5, CHARGE_WIDTH=1.4;\n static boolean ground(Entity origin,Entity target,double r){Vec3 d=target.position().subtract(origin.position());return RangeRules.ground(d.x,d.y,d.z,r,GROUND_HEIGHT);}\n static boolean point(Vec3 origin,Vec3 target,double r){Vec3 d=target.subtract(origin);return RangeRules.sphere(d.x,d.y,d.z,r);}\n static boolean segment(Vec3 a,Vec3 b,Vec3 q,double w){Vec3 d=b.subtract(a),p=q.subtract(a);return RangeRules.segment(p.x,p.y,p.z,d.x,d.y,d.z,w);}\n static boolean sweep(Vec3 a,Vec3 b,Entity q){Vec3 d=b.subtract(a),p=q.position().subtract(a);return RangeRules.sweep(p.x,p.y,p.z,d.x,d.z,CHARGE_WIDTH,GROUND_HEIGHT);}\n static Vec3 center(Entity e){return e.position().add(0,e.getBbHeight()*.55,0);}\n static boolean clear(Entity source,Vec3 a,Vec3 b){return source.level().clip(new ClipContext(a,b,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,source)).getType()==HitResult.Type.MISS;}\n}")
    (root/'tests/RangeRulesTest.java').write_text("package dev.tln.guardian;\npublic final class RangeRulesTest {\n static int n;static void check(boolean yes){n++;if(!yes)throw new AssertionError(\"range test \"+n);}\n public static void main(String[] a){\n check(RangeRules.sphere(3,4,0,5));check(!RangeRules.sphere(3,4.01,0,5));\n check(RangeRules.ground(4,2,0,4,2));check(!RangeRules.ground(4.01,0,0,4,2));check(!RangeRules.ground(0,2.01,0,4,2));check(!RangeRules.ground(3,0,3,4,2));\n check(RangeRules.segment(20,0,0,20,0,0,1.5));check(!RangeRules.segment(20.01,0,0,20,0,0,1.5));check(!RangeRules.segment(-.1,0,0,20,0,0,1.5));\n check(RangeRules.segment(10,0,1.5,20,0,0,1.5));check(!RangeRules.segment(10,0,1.51,20,0,0,1.5));check(!RangeRules.segment(0,0,0,0,0,0,1.5));\n check(RangeRules.sweep(1,2,1.4,2,0,1.4,2));check(!RangeRules.sweep(1,2.1,0,2,0,1.4,2));check(!RangeRules.sweep(-.1,0,0,2,0,1.4,2));check(!RangeRules.sweep(2.1,0,0,2,0,1.4,2));\n check(RangeRules.withinBudget(19,1,20));check(!RangeRules.withinBudget(19,1.01,20));\n check(RangeRules.sphere(32,0,0,32));check(!RangeRules.sphere(32.01,0,0,32));check(!RangeRules.ground(0,3,0,12,2));\n System.out.println(\"RangeRules: \"+n+\" checks passed\");\n }\n}")
    p=j/'IronCombat.java'
    s=p.read_text()
    swap('Vec3 lastPos;','Vec3 lastPos, chargePrevious; double chargeDistance;')
    swap('private static boolean visible(IronGolem g,LivingEntity t,double r){return valid(g,t)&&g.distanceToSqr(t)<=sq(r)&&g.hasLineOfSight(t);}','private static boolean visible(IronGolem g,LivingEntity t,double r){return valid(g,t)&&SkillRange.point(g.position(),t.position(),r)&&g.hasLineOfSight(t);}')
    swap('private static LivingEntity entity(ServerLevel l,UUID u)', 'private static List<LivingEntity> groundEnemies(IronGolem g,double r){return g.level().getEntitiesOfClass(LivingEntity.class,g.getBoundingBox().inflate(r,SkillRange.GROUND_HEIGHT,r),t->valid(g,t)&&SkillRange.ground(g,t,r)&&g.hasLineOfSight(t)).stream().sorted(Comparator.comparingDouble(g::distanceToSqr)).limit(Settings.MAX_TARGETS.get()).toList();}\n    private static LivingEntity entity(ServerLevel l,UUID u)')
    swap('visible(g,target,range(GUARD))||!enemies(g,range(GUARD)).isEmpty()','!groundEnemies(g,range(GUARD)).isEmpty()')
    swap('enemies(g,range(TAUNT)).stream()','groundEnemies(g,range(TAUNT)).stream()')
    swap('enemies(g,range(SLAM)).size()','groundEnemies(g,range(SLAM)).size()')
    swap('visible(g,target,range(PULL))&&control(target)','valid(g,target)&&SkillRange.ground(g,target,range(PULL))&&g.hasLineOfSight(target)&&control(target)')
    swap('case SLAM -> {for(var e:enemies(g,r))','case SLAM -> {for(var e:groundEnemies(g,r))')
    swap('case PULL -> {for(var e:enemies(g,r))','case PULL -> {for(var e:groundEnemies(g,r))')
    swap('case TAUNT -> {for(var e:enemies(g,r))','case TAUNT -> {for(var e:groundEnemies(g,r))')
    swap('for(var e:enemies(g,r))hit(g,e,k,60,1,1.4,.35)','for(var e:groundEnemies(g,r))hit(g,e,k,60,1,1.4,.35)')
    swap('s.lastPos=g.position();s.charged.clear();','s.lastPos=g.position();s.chargePrevious=g.position();s.chargeDistance=0;s.charged.clear();')
    swap('visible(g,target,range(CHARGE)+4)','visible(g,target,range(CHARGE))')
    swap('for(var e:enemies(g,2.8))if(s.charged.add(e.getUUID()))hit(g,e,CHARGE,40,0,1.1,0);','Vec3 from=s.chargePrevious==null?g.position():s.chargePrevious,to=g.position();double step=from.distanceTo(to);if(!RangeRules.withinBudget(s.chargeDistance,step,range(CHARGE))){finishCharge(g,s);return;}s.chargeDistance+=step;s.chargePrevious=to;Vec3 motion=to.subtract(from).multiply(1,0,1);Vec3 front=to.add(motion.normalize().scale(Math.min(1.5,Math.max(0,range(CHARGE)-s.chargeDistance))));for(var e:l.getEntitiesOfClass(LivingEntity.class,new net.minecraft.world.phys.AABB(from,front).inflate(SkillRange.CHARGE_WIDTH,SkillRange.GROUND_HEIGHT,SkillRange.CHARGE_WIDTH),q->motion.lengthSqr()>1e-8&&valid(g,q)&&SkillRange.sweep(from,front,q)&&g.hasLineOfSight(q)&&SkillRange.clear(g,from.add(0,.8,0),SkillRange.center(q)))){if(s.charged.size()>=Settings.MAX_TARGETS.get())break;if(s.charged.add(e.getUUID()))hit(g,e,CHARGE,40,0,1.1,0);}')
    swap('s.charged.contains(target.getUUID())||g.distanceToSqr(target)<sq(2)','s.charged.contains(target.getUUID())||s.chargeDistance>=range(CHARGE)')
    swap('s.chargeTarget=null;s.charged.clear();','s.chargeTarget=null;s.chargePrevious=null;s.chargeDistance=0;s.charged.clear();')
    swap('Vec3 start=g.getEyePosition(),end=target.getEyePosition(),d=end.subtract(start);double len=d.lengthSqr();for(var e:enemies(g,r)){Vec3 q=e.getEyePosition().subtract(start);double u=q.dot(d)/Math.max(.001,len);if(u>=0&&u<=1.08&&q.subtract(d.scale(u)).lengthSqr()<=sq(1.5))hit(g,e,k,80,1,0,0);}','Vec3 start=SkillRange.center(g),end=SkillRange.center(target);if(SkillRange.point(start,end,r)&&SkillRange.clear(g,start,end))for(var e:enemies(g,r)){if(SkillRange.segment(start,end,SkillRange.center(e),SkillRange.WAVE_WIDTH)&&SkillRange.clear(g,start,SkillRange.center(e)))hit(g,e,k,80,1,0,0);}')
    swap('Skill k=c.skill();if(!IronSettings.SKILLS.get(k).enabled().get())return;LivingEntity target=entity(l,c.target());double r=range(k);','Skill k=c.skill();if(!IronSettings.SKILLS.get(k).enabled().get())return;LivingEntity target=entity(l,c.target());double r=range(k);if((k==PUNCH||k==CHARGE||k==WAVE)&&!visible(g,target,r))return;if(k==WAVE&&(!SkillRange.point(SkillRange.center(g),SkillRange.center(target),r)||!SkillRange.clear(g,SkillRange.center(g),SkillRange.center(target))))return;')
    swap('ready(g,WAVE)&&visible(g,target,range(WAVE))','ready(g,WAVE)&&visible(g,target,range(WAVE))&&SkillRange.point(SkillRange.center(g),SkillRange.center(target),range(WAVE))&&SkillRange.clear(g,SkillRange.center(g),SkillRange.center(target))')
    swap('!valid(g,m)||l.getGameTime()>=a.end()','!valid(g,m)||!SkillRange.ground(g,m,range(TAUNT))||!g.hasLineOfSight(m)||l.getGameTime()>=a.end()')
    p.write_text(s)
    p=j/'SnowCombat.java'
    s=p.read_text()
    swap('private static State state(SnowGolem g)', 'private static List<LivingEntity> groundEnemies(SnowGolem g,double r){return g.level().getEntitiesOfClass(LivingEntity.class,g.getBoundingBox().inflate(r,SkillRange.GROUND_HEIGHT,r),t->valid(g,t)&&SkillRange.ground(g,t,r)&&g.hasLineOfSight(t)).stream().sorted(Comparator.comparingDouble(g::distanceToSqr)).limit(Settings.MAX_TARGETS.get()).toList();}\n    private static State state(SnowGolem g)')
    for k in ('FIELD','ZERO','BURST'):
        swap('enemies(g,range('+k+'))','groundEnemies(g,range('+k+'))')
    swap('<=.3&&near!=null&&ready(g,ZERO)','<=.3&&ready(g,ZERO)&&!groundEnemies(g,range(ZERO)).isEmpty()')
    swap('near!=null&&visible(g,near,range(BURST))&&ready(g,BURST)','ready(g,BURST)&&!groundEnemies(g,range(BURST)).isEmpty()')
    swap('near!=null&&g.distanceToSqr(near)<=sq(6)&&SnowSettings.MOVEMENT.get()','dodgeThreat!=null&&SnowSettings.MOVEMENT.get()')
    swap('Math.max(2,(int)range(DODGE))','(int)Math.floor(range(DODGE))')
    swap('Vec3 v=LandRandomPos.getPosAway(g,r,3,t.position());if(v==null||','if(r<1)return false;Vec3 v=LandRandomPos.getPosAway(g,r,3,t.position());if(v==null||!SkillRange.point(g.position(),v,r)||')
    swap('use(g,l,PRISON);freeze(g,t,30);','use(g,l,PRISON,t);freeze(g,t,30);')
    swap('if(time>=until(g,"global")&&s.shots==0&&Math.floorMod(time+g.getId(),5)==0){','if(time>=until(g,"global")&&s.shots==0&&Math.floorMod(time+g.getId(),5)==0){LivingEntity dodgeThreat=ready(g,DODGE)?groundEnemies(g,range(DODGE)).stream().findFirst().orElse(null):null;')
    swap('retreat(g,s,near,(int)Math.floor(range(DODGE)))','retreat(g,s,dodgeThreat,(int)Math.floor(range(DODGE)))')
    swap('use(g,l,DODGE);','use(g,l,DODGE,dodgeThreat);')
    swap('private static void use(SnowGolem g,ServerLevel l,Skill k){','private static void use(SnowGolem g,ServerLevel l,Skill k){use(g,l,k,g.getTarget());}\n    private static void use(SnowGolem g,ServerLevel l,Skill k,LivingEntity visualTarget){')
    swap('SkillVisuals.snowCast(l,g,k,g.getTarget(),range(k));','SkillVisuals.snowCast(l,g,k,visualTarget,range(k));if(k==DODGE&&state(g).retreat!=null)SkillVisuals.dodgePath(l,g,state(g).retreat);')
    swap('if(!g.hasLineOfSight(t))return;\n        Snowball b=new Snowball(l,g);n(b).putString(P+"shot",kind);','if(!g.hasLineOfSight(t))return;\n        Snowball b=new Snowball(l,g);double r=shotRange(kind);if(!SkillRange.point(b.position(),SkillRange.center(t),r)||!SkillRange.clear(g,b.position(),SkillRange.center(t)))return;n(b).putString(P+"shot",kind);n(b).putDouble(P+"originX",b.getX());n(b).putDouble(P+"originY",b.getY());n(b).putDouble(P+"originZ",b.getZ());n(b).putDouble(P+"shotRange",r);')
    swap('    private static void fire(SnowGolem','    private static double shotRange(String kind){return switch(kind){case "sniper"->range(SNIPER);case "volley"->range(VOLLEY);case "heal"->SnowSettings.HEAL_RANGE.get();default->SnowSettings.RANGE.get();};}\n    private static boolean shotWithin(Snowball b,Vec3 point){return !n(b).contains(P+"shotRange")||SkillRange.point(new Vec3(n(b).getDouble(P+"originX"),n(b).getDouble(P+"originY"),n(b).getDouble(P+"originZ")),point,Math.min(n(b).getDouble(P+"shotRange"),shotRange(n(b).getString(P+"shot"))));}\n    private static void fire(SnowGolem')
    swap('if(!Settings.PARTICLES.get()||ball.tickCount%3!=0||!(ball.getOwner() instanceof SnowGolem g)||!enabled(g))return;','if(!(ball.getOwner() instanceof SnowGolem g)||!enabled(g))return;if(!shotWithin(ball,ball.position())){ball.discard();return;}if(!Settings.PARTICLES.get()||ball.tickCount%3!=0)return;')
    swap('String kind=n(ball).getString(P+"shot");boolean special=','String kind=n(ball).getString(P+"shot");if(!kind.isEmpty()&&(!shotWithin(ball,event.getRayTraceResult().getLocation())||(!n(ball).contains(P+"shotRange")&&!SkillRange.point(g.position(),t.position(),shotRange(kind))))){consume(event,l,ball);return;}boolean special=')
    swap('if(enabled(g)&&SnowSettings.HEAL_ENABLED.get()&&!special&&t instanceof IronGolem','if(enabled(g)&&SnowSettings.HEAL_ENABLED.get()&&!special&&t instanceof IronGolem')
    p.write_text(s)
    p=j/'SkillVisuals.java'
    s=p.read_text()
    swap('Vec3 end=center(t),start=center(g);','Vec3 end=SkillRange.center(t),start=SkillRange.center(g);')
    swap('side.scale(i*.6)','side.scale(i*SkillRange.WAVE_WIDTH)')
    swap('arc(l,p,end,d,1.2);','ring(l,p,end,.3,8);')
    swap('Vec3 back=d.scale(-3);line(l,p,o,o.add(back),12);','')
    swap(' static void cage(ServerLevel',' static void dodgePath(ServerLevel l,Mob g,Vec3 end){if(Settings.PARTICLES.get())line(l,Combat.blockFx(Blocks.SNOW_BLOCK),g.position().add(0,.14,0),end.add(0,.14,0),12);}\n static void cage(ServerLevel')
    swap('r=Math.min(r,32);','r=Math.max(0,r);')
    swap('Math.min(r,2+i*1.5)','r*(i+1)/3')
    p.write_text(s)
    (root/'RANGE_REVIEW.md').write_text('Alpha.10: ground skill center-radius cylinder, vertical foot delta <=2 blocks, LOS; punch and cast target range 3D; wave finite segment half-width 1.5, no behind/end extension, block collision check; charge swept forward segment width 1.4, max travel configured range, no repeated target; snow projectile launch distance limits rechecked at impact and tick even with particles off; target-specific scans for burst/zero/field; taunt ends beyond range/LOS. Visual shapes remain approximations, in-game test required. No damage or cooldown changes.\\n')

    # Y-axis audit: per-skill foot bands; interpolate height along charge contact path.
    p=j/'RangeRules.java'
    s=p.read_text()
    swap(' static boolean withinBudget',''' static boolean slopedSweep(double x,double y,double z,double dx,double dy,double dz,double width,double height){
  double len=dx*dx+dz*dz;if(len<1e-8)return false;
  double u=(x*dx+z*dz)/len;if(u<0||u>1)return false;
  return Math.abs(y-dy*u)<=height&&sphere(x-dx*u,0,z-dz*u,width);
 }
 static boolean verticalOverlap(double minA,double maxA,double minB,double maxB,double reach){return reach>=0&&minA<=maxB+reach&&minB<=maxA+reach;}
 static boolean withinBudget''')
    p.write_text(s)
    p=j/'SkillRange.java'
    s=p.read_text()
    swap('static final double GROUND_HEIGHT=2, WAVE_WIDTH=1.5, CHARGE_WIDTH=1.4;','static final double GROUND_HEIGHT=2.5, WAVE_WIDTH=1.5, CHARGE_WIDTH=1.4, CHARGE_HEIGHT=1.0;')
    swap('static boolean ground(Entity origin,Entity target,double r){Vec3 d=target.position().subtract(origin.position());return RangeRules.ground(d.x,d.y,d.z,r,GROUND_HEIGHT);}','''static boolean ground(Entity origin,Entity target,double r,double height){Vec3 d=target.position().subtract(origin.position());return RangeRules.ground(d.x,d.y,d.z,r,height);}
 static double height(IronSettings.Skill k){return switch(k){case SLAM,LAST->1.25;case PULL,TAUNT,GUARD->2;default->2;};}
 static double height(SnowSettings.Skill k){return switch(k){case FIELD->1.25;case BURST->1.5;case ZERO->2.5;case DODGE->1.5;default->2;};}
 static boolean nearMelee(Entity a,Entity b,double r){
  Vec3 d=b.position().subtract(a.position());return RangeRules.ground(d.x,0,d.z,r,0)&&RangeRules.verticalOverlap(a.getBoundingBox().minY,a.getBoundingBox().maxY,b.getBoundingBox().minY,b.getBoundingBox().maxY,.25)&&Math.abs(d.y)<=1.5;
 }
 static boolean chargeTarget(Entity a,Entity b,double r){Vec3 d=b.position().subtract(a.position());return RangeRules.ground(d.x,d.y,d.z,r,2)&&point(a.position(),b.position(),r);}
 static boolean groundClear(Entity a,Entity b){return clear(a,a.position().add(0,.35,0),b.position().add(0,.35,0));}
''')
    swap('return RangeRules.sweep(p.x,p.y,p.z,d.x,d.z,CHARGE_WIDTH,GROUND_HEIGHT);','return RangeRules.slopedSweep(p.x,p.y,p.z,d.x,d.y,d.z,CHARGE_WIDTH,CHARGE_HEIGHT);')
    p.write_text(s)
    p=j/'IronCombat.java'
    s=p.read_text()
    swap('groundEnemies(IronGolem g,double r)','groundEnemies(IronGolem g,double r,Skill k)')
    swap('SkillRange.ground(g,t,r)&&g.hasLineOfSight(t)','SkillRange.ground(g,t,r,SkillRange.height(k))&&g.hasLineOfSight(t)&&((k!=SLAM&&k!=LAST)||SkillRange.groundClear(g,t))')
    for k in ('GUARD','TAUNT','SLAM'):
        swap('groundEnemies(g,range('+k+'))','groundEnemies(g,range('+k+'),'+k+')')
    swap('groundEnemies(g,r)','groundEnemies(g,r,k)')
    swap('SkillRange.ground(g,target,range(PULL))','SkillRange.ground(g,target,range(PULL),SkillRange.height(PULL))')
    swap('SkillRange.ground(g,m,range(TAUNT))','SkillRange.ground(g,m,range(TAUNT),SkillRange.height(TAUNT))')
    swap('ready(g,PUNCH)&&visible(g,target,range(PUNCH))','ready(g,PUNCH)&&visible(g,target,range(PUNCH))&&SkillRange.nearMelee(g,target,range(PUNCH))')
    swap('case PUNCH -> {if(visible(g,target,r))','case PUNCH -> {if(visible(g,target,r)&&SkillRange.nearMelee(g,target,r))')
    swap('ready(g,CHARGE)&&visible(g,target,range(CHARGE))','ready(g,CHARGE)&&visible(g,target,range(CHARGE))&&SkillRange.chargeTarget(g,target,range(CHARGE))')
    swap('case CHARGE -> {if(visible(g,target,r)&&','case CHARGE -> {if(visible(g,target,r)&&SkillRange.chargeTarget(g,target,r)&&')
    swap('!visible(g,target,range(CHARGE))||t>=s.chargeEnd','!visible(g,target,range(CHARGE))||!SkillRange.chargeTarget(g,target,range(CHARGE))||t>=s.chargeEnd')
    swap('Vec3 motion=to.subtract(from).multiply(1,0,1);Vec3 front=to.add(motion.normalize().scale(Math.min(1.5,Math.max(0,range(CHARGE)-s.chargeDistance))))','Vec3 motion=to.subtract(from).multiply(1,0,1);Vec3 front=to.add(motion.normalize().scale(Math.min(1.5,Math.max(0,range(CHARGE)-s.chargeDistance))))')
    # Keep contact height on actual slope, rather than interpolate to extended front at same height.
    swap('SkillRange.sweep(from,front,q)&&g.hasLineOfSight(q)','(SkillRange.sweep(from,to,q)||SkillRange.sweep(to,front,q))&&g.hasLineOfSight(q)')
    swap('SkillRange.CHARGE_WIDTH,SkillRange.GROUND_HEIGHT,SkillRange.CHARGE_WIDTH','SkillRange.CHARGE_WIDTH,SkillRange.CHARGE_HEIGHT,SkillRange.CHARGE_WIDTH')
    # Ground skills use actual feet line; wave remains 3D with its centerline.
    p.write_text(s)
    p=j/'SnowCombat.java'
    s=p.read_text()
    swap('groundEnemies(SnowGolem g,double r)','groundEnemies(SnowGolem g,double r,Skill k)')
    swap('SkillRange.ground(g,t,r)&&g.hasLineOfSight(t)','SkillRange.ground(g,t,r,SkillRange.height(k))&&g.hasLineOfSight(t)&&(k!=FIELD||SkillRange.groundClear(g,t))')
    for k in ('FIELD','ZERO','BURST','DODGE'):
        swap('groundEnemies(g,range('+k+'))','groundEnemies(g,range('+k+'),'+k+')')
    # Do not apply ground-skill height caps to ranged spells; dodge destination obeys actual 3D radius.
    swap('if(v==null||!SkillRange.point(g.position(),v,r)||','if(v==null||Math.abs(v.y-g.getY())>1.5||!SkillRange.point(g.position(),v,r)||')
    p.write_text(s)
    p=root/'tests/RangeRulesTest.java'
    s=p.read_text()
    swap(' System.out.println("RangeRules:', ''' check(RangeRules.ground(0,1.25,0,4,1.25));check(RangeRules.ground(0,-1.25,0,4,1.25));check(!RangeRules.ground(0,1.26,0,4,1.25));check(!RangeRules.ground(0,-1.26,0,4,1.25));
 check(RangeRules.slopedSweep(2,1,0,4,2,0,1.4,1));check(RangeRules.slopedSweep(2,-1,0,4,-2,0,1.4,1));check(!RangeRules.slopedSweep(2,2.01,0,4,2,0,1.4,1));check(!RangeRules.slopedSweep(2,-2.01,0,4,-2,0,1.4,1));
 check(RangeRules.slopedSweep(4,2,0,4,2,0,1.4,1));check(!RangeRules.slopedSweep(4,3.01,0,4,2,0,1.4,1));check(!RangeRules.slopedSweep(0,0,0,0,2,0,1.4,1));
 check(RangeRules.verticalOverlap(0,2.7,2.8,4,.25));check(!RangeRules.verticalOverlap(0,2.7,3,4,.25));check(RangeRules.verticalOverlap(-2,0,-.1,1,.25));
 check(RangeRules.segment(0,8,0,0,16,0,1.5));check(!RangeRules.segment(0,16.01,0,0,16,0,1.5));check(RangeRules.sphere(0,32,0,32));check(!RangeRules.sphere(0,32.01,0,32));
 System.out.println("RangeRules:''')
    p.write_text(s)
    (root/'Y_AXIS_REVIEW.md').write_text('Alpha.11: slam/last/field foot band +/-1.25; burst/dodge +/-1.5; pull/taunt/guard +/-2; zero +/-2.5. Ground ray for slam/last/field, melee vertical overlap and +/-1.5 foot band, charge follows actual slopes with +/-1 contact band, max target delta 2; dodge destination +/-1.5. Wave and snow projectiles retain 3D geometry; no flat ground cap for prison/sniper/volley. 39 pure geometry checks; actual terrain/AI integration not game tested.\\n')
    # World and local-region particle packet budget, no changes to skill execution.
    (j/'VisualBudget.java').write_text("package dev.tln.guardian;\nimport java.util.HashMap;\nimport java.util.Map;\nfinal class VisualBudget {\n private static final int WORLD_PACKETS=1024,WORLD_PARTICLES=4096,REGION_PACKETS=256,REGION_PARTICLES=1024;\n private static final class Counter {int packets,particles;}\n private final Map<Long,Counter> regions=new HashMap<>();\n private long tick=Long.MIN_VALUE;private int packets,particles;\n int admit(long now,double x,double z,int requested){\n  if(requested<=0||!Double.isFinite(x)||!Double.isFinite(z))return 0;\n  if(now!=tick){tick=now;packets=particles=0;regions.clear();}\n  if(packets>=WORLD_PACKETS||particles>=WORLD_PARTICLES)return 0;\n  long key=((long)(int)Math.floor(x/64)<<32)|((int)Math.floor(z/64)&0xffffffffL);\n  Counter r=regions.computeIfAbsent(key,k->new Counter());\n  if(r.packets>=REGION_PACKETS||r.particles>=REGION_PARTICLES)return 0;\n  int allowed=Math.min(64,Math.min(requested,Math.min(WORLD_PARTICLES-particles,REGION_PARTICLES-r.particles)));\n  if(allowed<=0)return 0;packets++;particles+=allowed;r.packets++;r.particles+=allowed;return allowed;\n }\n}")
    (root/'tests/VisualBudgetTest.java').write_text("package dev.tln.guardian;\npublic final class VisualBudgetTest {\n static int n;static void check(boolean b){n++;if(!b)throw new AssertionError(\"visual budget \"+n);}\n public static void main(String[] args){\n  VisualBudget b=new VisualBudget();check(b.admit(1,0,0,100)==64);for(int i=1;i<16;i++)check(b.admit(1,0,0,64)==64);\n  check(b.admit(1,0,0,1)==0);check(b.admit(1,64,0,1)==1);check(b.admit(2,0,0,1)==1);\n  for(int i=1;i<256;i++)check(b.admit(2,0,0,1)==1);check(b.admit(2,0,0,1)==0);\n  check(b.admit(2,-1,0,1)==1);check(b.admit(3,0,0,0)==0);\n  check(b.admit(3,Double.NaN,0,5)==0);\n  for(int r=0;r<4;r++)for(int j=0;j<16;j++)check(b.admit(4,r*64,0,64)==64);\n  check(b.admit(4,256,0,1)==0);check(b.admit(5,256,0,1)==1);\n  System.out.println(\"VisualBudget: \"+n+\" checks passed\");\n }\n}")
    p=j/'Combat.java'
    s=p.read_text()
    swap('    static void particle(ServerLevel','    private static final java.util.Map<ServerLevel,VisualBudget> VISUAL_BUDGETS=new java.util.WeakHashMap<>();\n    static void sendBudgeted(ServerLevel l,ParticleOptions p,double x,double y,double z,int count,double sx,double sy,double sz,double speed){if(!Settings.PARTICLES.get()||l.players().isEmpty())return;int allowed=VISUAL_BUDGETS.computeIfAbsent(l,k->new VisualBudget()).admit(l.getGameTime(),x,z,count);if(allowed>0)l.sendParticles(p,x,y,z,allowed,sx,sy,sz,speed);}\n    static void particle(ServerLevel')
    swap('l.sendParticles(p,e.getX(),e.getY()+e.getBbHeight()*.5,e.getZ(),','sendBudgeted(l,p,e.getX(),e.getY()+e.getBbHeight()*.5,e.getZ(),')
    swap('l.sendParticles(p,m.getX()+Math.cos(a)*radius,m.getY()+.35,m.getZ()+Math.sin(a)*radius,','sendBudgeted(l,p,m.getX()+Math.cos(a)*radius,m.getY()+.35,m.getZ()+Math.sin(a)*radius,')
    p.write_text(s)
    p=j/'SkillVisuals.java'
    s=p.read_text()
    swap('l.sendParticles(p,v.x,v.y,v.z,count,spread,spread,spread,.025);','Combat.sendBudgeted(l,p,v.x,v.y,v.z,count,spread,spread,spread,.025);')
    p.write_text(s)
    p=j/'IronCombat.java'
    s=p.read_text()
    swap('if(t%10==0&&t<until(g,"guardActive"))','if(Math.floorMod(t+g.getId(),10)==0&&t<until(g,"guardActive"))')
    p.write_text(s)
    p=j/'SnowCombat.java'
    s=p.read_text()
    swap('if(time%10==0&&time<until(g,"shieldEnd")','if(Math.floorMod(time+g.getId(),10)==0&&time<until(g,"shieldEnd")')
    swap('if(t.tickCount%10==0&&t.level() instanceof ServerLevel l)','if(Math.floorMod(t.tickCount+t.getId(),10)==0&&t.level() instanceof ServerLevel l)')
    p.write_text(s)
    (root/'VISUAL_REVIEW.md').write_text('Alpha.12: per-level tick budgets 1024 particle send calls and 4096 particles, per 64x64 region 256 calls and 1024 particles; clamp each call to 64; skip no-player worlds; stagger persistent guard, shield and cage pulses. Over-budget visual events may be abbreviated; no effect on combat mechanics. In-game FPS still unmeasured.\\n')
    for path in ('build.gradle','src/main/resources/META-INF/neoforge.mods.toml'):
        p=root/path
        s=p.read_text()
        assert '1.0.0-alpha.5' in s
        p.write_text(s.replace('1.0.0-alpha.5','1.0.0-alpha.12'))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('destination', type=Path, help='New directory for the extracted Guardian source')
    args = parser.parse_args()
    root = prepare_project(args.destination.resolve())
    gradle_file = root / 'build.gradle'
    for previous, version in ((3, 4), (4, 5)):
        if f"version = '1.0.0-alpha.{previous}'" in gradle_file.read_text(encoding='utf8'):
            subprocess.run([sys.executable, str(REPOSITORY / f'tools/alpha{version}_patch.py'), str(root)],
                           check=True, stdout=sys.stderr)
    apply_alpha12(root)
    if "version = '1.0.0-alpha.12'" not in gradle_file.read_text(encoding='utf8'):
        raise ValueError('Guardian alpha.12 source preparation failed.')
    print(root)


if __name__ == '__main__':
    main()
