package dev.tln.villager.client;

import dev.tln.villager.Defense;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.entity.LlamaRenderer;
import net.minecraft.client.renderer.entity.VillagerRenderer;
import net.minecraft.client.renderer.entity.WanderingTraderRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/** Copied into the isolated CI client project. It is excluded from the distributable mod. */
@EventBusSubscriber(modid = Defense.ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ClientGameplayProbe {
    private enum Subject { ADULT, CHILD, TRADER, LLAMA }

    private static final String WORLD = "TLN render acceptance";
    private static boolean rigReady;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void layers(EntityRenderersEvent.AddLayers event) {
        if (!(event.getRenderer(EntityType.VILLAGER) instanceof VillagerRenderer renderer)
                || !VillagerRig.managedModel(renderer.getModel())) {
            throw new IllegalStateException("Native villager arm rig is missing");
        }
        var body = renderer.getModel().root().getChild("body");
        if (!body.getChild(VillagerRig.RIGHT).hasChild(VillagerRig.FORE)
                || !body.getChild(VillagerRig.LEFT).hasChild(VillagerRig.FORE)) {
            throw new IllegalStateException("Villager rig is missing an elbow joint");
        }
        rigReady = true;
        System.out.println("VDA_RIG_READY native arms and held layer registered");
    }

    @EventBusSubscriber(modid = Defense.ID, value = Dist.CLIENT)
    public static final class Gameplay {
        private static final Set<Subject> rendered = new HashSet<>();
        private static CompletableFuture<Map<UUID, Subject>> fixture;
        private static CompletableFuture<Void> growth;
        private static Map<UUID, Subject> subjects = Map.of();
        private static int readyTicks;
        private static int stableFrames;
        private static boolean opening;
        private static boolean captureFrame;
        private static boolean firstImage;
        private static boolean complete;
        private static long deadline;

        @SubscribeEvent
        public static void tick(ClientTickEvent.Post event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (FletcherVisualProbe.active()) {
                FletcherVisualProbe.tick(minecraft);
                return;
            }
            if (complete) {
                return;
            }
            if (!opening && rigReady && minecraft.getOverlay() == null && ++readyTicks >= 40) {
                System.out.println("VDA_CLIENT_SMOKE_PASS post-reload client ticks=" + readyTicks);
                opening = true;
                deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
                minecraft.options.hideGui = true;
                minecraft.options.pauseOnLostFocus = false;
                minecraft.options.setCameraType(CameraType.FIRST_PERSON);
                minecraft.options.fov().set(52);
                minecraft.options.renderDistance().set(5);
                minecraft.options.simulationDistance().set(5);
                LevelSettings settings = new LevelSettings(WORLD, GameType.CREATIVE, false,
                        Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
                minecraft.createWorldOpenFlows().createFreshLevel("tln-render-" + System.nanoTime(), settings,
                        new WorldOptions(2541L, false, false),
                        registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                        minecraft.screen);
            }
            if (opening && System.nanoTime() > deadline) {
                throw new IllegalStateException("Gameplay render timeout. world=" + (minecraft.level != null)
                        + ", fixture=" + subjects.size() + ", firstImage=" + firstImage + ", rendered=" + rendered);
            }
            var server = minecraft.getSingleplayerServer();
            if (fixture == null && minecraft.level != null && minecraft.player != null
                    && minecraft.screen == null && server != null) {
                UUID playerId = minecraft.player.getUUID();
                fixture = server.submit(() -> setup(server.getPlayerList().getPlayer(playerId)));
            }
            if (fixture != null && fixture.isDone() && subjects.isEmpty()) {
                subjects = fixture.join();
            }
            if (growth != null && growth.isDone()) {
                growth.join();
            }
        }

        @SubscribeEvent
        public static void beforeFrame(RenderFrameEvent.Pre event) {
            if (FletcherVisualProbe.active()) {
                FletcherVisualProbe.beforeFrame();
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            rendered.clear();
            captureFrame = !complete && !subjects.isEmpty() && minecraft.level != null
                    && minecraft.screen == null && minecraft.getOverlay() == null;
        }

        @SubscribeEvent
        public static void afterEntity(RenderLivingEvent.Post<?, ?> event) {
            if (FletcherVisualProbe.active()) {
                FletcherVisualProbe.afterEntity(event);
                return;
            }
            if (!captureFrame) {
                return;
            }
            Subject subject = subjects.get(event.getEntity().getUUID());
            if (subject == null || event.getEntity().isInvisible()) {
                return;
            }
            switch (subject) {
                case ADULT, CHILD -> {
                    boolean expectedBaby = subject == Subject.CHILD && !firstImage;
                    if (event.getEntity().isBaby() != expectedBaby) {
                        return;
                    }
                    if (!(event.getRenderer() instanceof VillagerRenderer renderer)) {
                        throw new IllegalStateException("Fixture villager did not use its world renderer");
                    }
                    var model = renderer.getModel();
                    var root = model.root();
                    var body = root.getChild("body");
                    boolean right = body.getChild(VillagerRig.RIGHT).visible;
                    boolean left = body.getChild(VillagerRig.LEFT).visible;
                    if (model.young != expectedBaby || right == expectedBaby || left == expectedBaby
                            || root.getChild("arms").visible != expectedBaby) {
                        throw new IllegalStateException("Incorrect rendered arm rig for " + subject
                                + " (baby=" + expectedBaby + ")");
                    }
                    if (subject == Subject.ADULT && !event.getEntity().getMainHandItem().is(Items.IRON_SWORD)) {
                        return;
                    }
                }
                case TRADER -> {
                    if (!(event.getRenderer() instanceof WanderingTraderRenderer)) {
                        throw new IllegalStateException("Fixture wandering trader did not use its world renderer");
                    }
                }
                case LLAMA -> {
                    if (!(event.getRenderer() instanceof LlamaRenderer)) {
                        throw new IllegalStateException("Fixture trader llama did not use its world renderer");
                    }
                    if (!(event.getEntity() instanceof Mob llama) || llama.getLeashHolder() == null
                            || subjects.get(llama.getLeashHolder().getUUID()) != Subject.TRADER) {
                        return;
                    }
                }
            }
            rendered.add(subject);
        }

        @SubscribeEvent
        public static void afterFrame(RenderFrameEvent.Post event) {
            if (FletcherVisualProbe.active()) {
                FletcherVisualProbe.afterFrame(Minecraft.getInstance());
                return;
            }
            if (!captureFrame || rendered.size() != Subject.values().length) {
                stableFrames = 0;
                return;
            }
            if (++stableFrames < 12) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            saveFrame(minecraft, firstImage ? "02-child-grown.png" : "01-caravan-and-villagers.png");
            if (firstImage) {
                complete = true;
                System.out.println("VDA_CLIENT_GAMEPLAY_PASS adult child trader llama same-frame renders and age change");
                FletcherVisualProbe.start(minecraft, subjects.keySet());
                return;
            }
            firstImage = true;
            stableFrames = 0;
            UUID childId = subjects.entrySet().stream()
                    .filter(entry -> entry.getValue() == Subject.CHILD).findFirst().orElseThrow().getKey();
            var server = Objects.requireNonNull(minecraft.getSingleplayerServer());
            growth = server.submit(() -> {
                if (!(server.overworld().getEntity(childId) instanceof Villager child) || !child.isBaby()) {
                    throw new IllegalStateException("Original fixture child is missing before growing up");
                }
                child.setBaby(false);
            });
        }

        private static Map<UUID, Subject> setup(ServerPlayer player) {
            Objects.requireNonNull(player, "Integrated server player");
            ServerLevel level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
            level.setDayTime(6000);
            int feetY = 72;
            for (int x = -8; x <= 8; x++) {
                for (int z = -5; z <= 9; z++) {
                    level.setBlockAndUpdate(new BlockPos(x, feetY - 1, z), Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }

            Villager adult = spawn(level, EntityType.VILLAGER, -1.2, feetY, -12);
            adult.setVillagerData(adult.getVillagerData().setProfession(VillagerProfession.WEAPONSMITH));
            adult.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            Villager child = spawn(level, EntityType.VILLAGER, 0.6, feetY, 10);
            child.setBaby(true);
            var trader = spawn(level, EntityType.WANDERING_TRADER, -3, feetY, -22);
            trader.setDespawnDelay(4000);
            trader.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.POTION));
            var llama = spawn(level, EntityType.TRADER_LLAMA, 2.6, feetY, 40);
            llama.setLeashedTo(trader, true);
            player.teleportTo(level, 0, feetY, 6.5, 180, 6);
            return Map.of(adult.getUUID(), Subject.ADULT, child.getUUID(), Subject.CHILD,
                    trader.getUUID(), Subject.TRADER, llama.getUUID(), Subject.LLAMA);
        }

        private static <T extends Mob> T spawn(ServerLevel level, EntityType<T> type, double x, double y, float yaw) {
            T entity = Objects.requireNonNull(type.create(level), type.toString());
            entity.setNoAi(true);
            entity.setPersistenceRequired();
            entity.moveTo(x, y, 0, yaw, 0);
            entity.setYBodyRot(yaw);
            entity.setYHeadRot(yaw);
            if (!level.addFreshEntity(entity)) {
                throw new IllegalStateException("Could not spawn render fixture " + type);
            }
            return entity;
        }

        static void saveFrame(Minecraft minecraft, String name) {
            Path directory = minecraft.gameDirectory.toPath().resolve("tln-render");
            try (var screenshot = Screenshot.takeScreenshot(minecraft.getMainRenderTarget())) {
                Set<Integer> colors = new HashSet<>();
                for (int x = 0; x < screenshot.getWidth(); x += 8) {
                    for (int y = 0; y < screenshot.getHeight(); y += 8) {
                        colors.add(screenshot.getPixelRGBA(x, y));
                    }
                }
                if (colors.size() < 16) {
                    throw new IllegalStateException("Gameplay framebuffer is blank: " + colors.size() + " colors");
                }
                Files.createDirectories(directory);
                screenshot.writeToFile(directory.resolve(name));
                System.out.println("VDA_GAMEPLAY_FRAME " + name + " " + screenshot.getWidth() + "x"
                        + screenshot.getHeight() + " colors=" + colors.size());
            } catch (IOException exception) {
                throw new IllegalStateException("Could not write gameplay evidence", exception);
            }
        }
    }
}
