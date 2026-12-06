package dev.tln.villager.client;

import dev.tln.villager.Defense;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** In-world acceptance fixture. This class is copied into the isolated CI client only. */
@EventBusSubscriber(modid = Defense.ID, value = Dist.CLIENT)
public final class FletcherVisualProbe {
    private enum Stage { DRAW, RELEASE, IMPACT, RECOVERY }

    private record Scene(UUID fletcher, UUID target) {}
    private record Shot(UUID uuid, int entityId) {}
    private record Landing(UUID arrow, float damage) {}
    private record Pose(boolean drawing, boolean released, boolean carrying, float drawElbow, float drawArm) {}

    private static CompletableFuture<Scene> setup;
    private static CompletableFuture<Void> activation;
    private static volatile Scene scene;
    private static volatile Shot launched;
    private static volatile Landing landed;
    private static Stage stage = Stage.DRAW;
    private static Shot shotAtDraw;
    private static Shot shotInFrame;
    private static float drawnElbow;
    private static Pose pose;
    private static int hurtTime;
    private static int readyFrames;
    private static int drawAttempts;
    private static long deadline;
    private static boolean finished;
    private static boolean drawingLastFrame;

    private FletcherVisualProbe() {}

    static boolean active() {
        return setup != null;
    }

    static void start(Minecraft minecraft, Set<UUID> previousActors) {
        MinecraftServer server = minecraft.getSingleplayerServer();
        if (server == null || minecraft.player == null) {
            throw new IllegalStateException("Fletcher probe requires the existing integrated world");
        }
        UUID playerId = minecraft.player.getUUID();
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(50);
        setup = server.submit(() -> {
            var player = server.getPlayerList().getPlayer(playerId);
            if (player == null) {
                throw new IllegalStateException("Fletcher probe camera player disappeared");
            }
            ServerLevel level = player.serverLevel();
            for (UUID actor : previousActors) {
                var entity = level.getEntity(actor);
                if (entity != null) {
                    entity.discard();
                }
            }
            server.setDifficulty(Difficulty.NORMAL, true);
            Villager fletcher = create(level, EntityType.VILLAGER, -3.1, -90);
            fletcher.setVillagerData(fletcher.getVillagerData().setProfession(VillagerProfession.FLETCHER));
            // A villager with trading experience keeps its profession without a job site.
            fletcher.setVillagerXp(1);
            var target = create(level, EntityType.RAVAGER, 3.45, 45);
            if (!level.addFreshEntity(fletcher) || !level.addFreshEntity(target)) {
                throw new IllegalStateException("Fletcher probe fixture could not spawn");
            }
            player.teleportTo(level, 0, 72, 8.5, 180, 5);
            return new Scene(fletcher.getUUID(), target.getUUID());
        });
    }

    private static <T extends Mob> T create(ServerLevel level, EntityType<T> type, double x, float yaw) {
        T entity = type.create(level);
        if (entity == null) {
            throw new IllegalStateException("Could not create fixture " + type);
        }
        entity.setNoAi(true);
        entity.setPersistenceRequired();
        entity.moveTo(x, 72, 0, yaw, 0);
        entity.setYBodyRot(yaw);
        entity.setYHeadRot(yaw);
        return entity;
    }

    static void tick(Minecraft minecraft) {
        if (finished) {
            return;
        }
        if (scene == null && setup.isDone()) {
            scene = setup.join();
        }
        if (activation != null && activation.isDone()) {
            activation.join();
        }
        if (System.nanoTime() > deadline || drawAttempts > 10) {
            throw new IllegalStateException("Fletcher visual phase " + stage + " not observed after "
                    + drawAttempts + " draws. Pose=" + pose + ", shot=" + launched
                    + ", impact=" + landed + ", world=" + (minecraft.level != null));
        }
    }

    static void beforeFrame() {
        pose = null;
        hurtTime = -1;
    }

    static void afterEntity(RenderLivingEvent.Post<?, ?> event) {
        Scene subjects = scene;
        if (finished || subjects == null) {
            return;
        }
        if (subjects.target.equals(event.getEntity().getUUID())) {
            hurtTime = event.getEntity().hurtTime;
            return;
        }
        if (!subjects.fletcher.equals(event.getEntity().getUUID())
                || !(event.getEntity() instanceof Villager fletcher)
                || !(event.getRenderer() instanceof VillagerRenderer renderer)) {
            return;
        }
        var item = fletcher.getMainHandItem();
        if (!VillagerRig.usesIndependentArms(fletcher, renderer.getModel())) {
            throw new IllegalStateException("Fletcher did not render with the active adult rig");
        }
        var body = renderer.getModel().root().getChild("body");
        var drawArm = body.getChild(fletcher.getMainArm() == HumanoidArm.LEFT ? VillagerRig.RIGHT : VillagerRig.LEFT);
        boolean bow = item.is(Items.BOW);
        int action = Defense.visualAction(item);
        pose = new Pose(bow && action > 0 && fletcher.isUsingItem(),
                bow && Defense.bowReleased(item) && !fletcher.isUsingItem(),
                bow && action == 0 && !fletcher.isUsingItem(),
                drawArm.getChild(VillagerRig.FORE).xRot, drawArm.xRot);
    }

    static void afterFrame(Minecraft minecraft) {
        if (finished || pose == null || hurtTime < 0 || minecraft.screen != null || minecraft.getOverlay() != null) {
            return;
        }
        if (activation == null) {
            if (++readyFrames < 8) {
                return;
            }
            MinecraftServer server = minecraft.getSingleplayerServer();
            activation = server.submit(() -> {
                if (!(server.overworld().getEntity(scene.fletcher) instanceof Villager fletcher)) {
                    throw new IllegalStateException("Rendered fletcher disappeared before combat");
                }
                fletcher.setNoAi(false);
            });
            return;
        }
        Shot shot = launched;
        boolean draw = pose.drawing && pose.drawElbow < -.65f;
        // The integrated server can spawn the arrow before the client receives the release pose.
        // Only an observed new draw can replace the previous draw's projectile baseline.
        boolean freshDraw = draw && !drawingLastFrame;
        drawingLastFrame = draw;
        switch (stage) {
            case DRAW -> {
                if (draw) {
                    captureDraw(minecraft, shot);
                }
            }
            case RELEASE -> {
                if (pose.released && pose.drawElbow > drawnElbow + .2f && shot != null && shot != shotAtDraw
                        && minecraft.level.getEntity(shot.entityId) instanceof Arrow arrow
                        && arrow.getUUID().equals(shot.uuid)) {
                    ClientGameplayProbe.Gameplay.saveFrame(minecraft, "04-bow-release.png");
                    shotInFrame = shot;
                    stage = Stage.IMPACT;
                    System.out.println("VDA_BOW_RELEASE arrow=" + shot.uuid + " elbow=" + pose.drawElbow);
                } else if (freshDraw) {
                    captureDraw(minecraft, shot);
                }
            }
            case IMPACT -> {
                Landing impact = landed;
                if (hurtTime > 0 && impact != null && impact.arrow.equals(shotInFrame.uuid)) {
                    ClientGameplayProbe.Gameplay.saveFrame(minecraft, "05-arrow-impact.png");
                    stage = Stage.RECOVERY;
                    System.out.println("VDA_ARROW_IMPACT arrow=" + impact.arrow + " hpLoss=" + impact.damage);
                } else if (freshDraw) {
                    captureDraw(minecraft, shot);
                }
            }
            case RECOVERY -> {
                if (pose.carrying && pose.drawArm > -.4f && hurtTime == 0) {
                    ClientGameplayProbe.Gameplay.saveFrame(minecraft, "06-bow-recovery.png");
                    finished = true;
                    System.out.println("VDA_FLETCHER_VISUAL_PASS arrow=" + shotInFrame.uuid + " draws=" + drawAttempts);
                    minecraft.stop();
                }
            }
        }
    }

    private static void captureDraw(Minecraft minecraft, Shot previous) {
        ClientGameplayProbe.Gameplay.saveFrame(minecraft, "03-bow-draw.png");
        drawAttempts++;
        drawnElbow = pose.drawElbow;
        shotAtDraw = previous;
        stage = Stage.RELEASE;
        System.out.println("VDA_BOW_DRAW attempt=" + drawAttempts + " elbow=" + drawnElbow);
    }

    @SubscribeEvent
    public static void projectile(EntityJoinLevelEvent event) {
        Scene subjects = scene;
        if (subjects != null && event.getLevel() instanceof ServerLevel
                && event.getEntity() instanceof Arrow arrow
                && arrow.getOwner() instanceof Villager owner && owner.getUUID().equals(subjects.fletcher)) {
            launched = new Shot(arrow.getUUID(), arrow.getId());
        }
    }

    @SubscribeEvent
    public static void damage(LivingDamageEvent.Post event) {
        Scene subjects = scene;
        if (subjects != null && event.getEntity().level() instanceof ServerLevel
                && event.getEntity().getUUID().equals(subjects.target) && event.getNewDamage() > 0
                && event.getSource().getDirectEntity() instanceof Arrow arrow
                && arrow.getOwner() instanceof Villager owner && owner.getUUID().equals(subjects.fletcher)) {
            landed = new Landing(arrow.getUUID(), event.getNewDamage());
        }
    }
}
