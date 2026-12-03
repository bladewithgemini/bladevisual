package ru.blade.visuals;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class BladeVisualsClient implements ClientModInitializer {

    private static int comboCount = 0;
    private static long lastHitTime = 0;

    // Состояния модулей
    public static boolean bladeHudEnabled = true;
    public static boolean targetHudEnabled = true;
    public static boolean fullBrightEnabled = true;
    public static boolean autoSprintEnabled = true;
    public static boolean noHurtCamEnabled = true;

    // Режимы настроек
    public static int killEffectMode = 2; // 0 = ВЫКЛ, 1 = Молния, 2 = Взрыв, 3 = Молния + Взрыв
    public static int opacityMode = 0;    // 0 = Стекло 45%, 1 = Ультра 20%, 2 = Средний 75%, 3 = Плотный 90%
    public static int targetHudStyle = 0; // 0 = Классика, 1 = Минимал, 2 = Анархия/ФТ, 3 = Дуэльный

    private static LivingEntity currentTarget = null;
    private static long lastTargetTime = 0;
    private static float animatedHealth = 0f;
    private static double savedGamma = 1.0;

    // Отслеживание жертвы для эффектов при убийстве
    private static LivingEntity lastAttackedEntity = null;
    private static long lastAttackedTime = 0;
    private static final Set<UUID> killedEntities = new HashSet<>();

    private static KeyBinding guiKey;

    @Override
    public void onInitializeClient() {
        guiKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.bladevisuals.gui",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_SHIFT,
                "category.bladevisuals"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (guiKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new BladeClickGui());
                }
            }

            if (client.options != null) {
                if (fullBrightEnabled) {
                    if (client.options.getGamma().getValue() < 15.0) {
                        savedGamma = client.options.getGamma().getValue();
                        client.options.getGamma().setValue(16.0);
                    }
                } else if (client.options.getGamma().getValue() > 1.0) {
                    client.options.getGamma().setValue(savedGamma);
                }
            }

            if (autoSprintEnabled && client.player != null && client.options != null) {
                boolean pressingForward = client.options.forwardKey.isPressed();
                boolean canSprint = !client.player.isSneaking()
                        && !client.player.isUsingItem()
                        && !client.player.horizontalCollision
                        && client.player.getHungerManager().getFoodLevel() > 6;

                if (pressingForward && canSprint) {
                    client.player.setSprinting(true);
                }
            }

            // Проверка убийства цели и запуск выбранного KillEffect
            if (killEffectMode > 0 && client.world != null && lastAttackedEntity != null) {
                boolean recentlyAttacked = System.currentTimeMillis() - lastAttackedTime < 5000;
                boolean isDead = lastAttackedEntity.isDead() || lastAttackedEntity.getHealth() <= 0.0f;

                if (recentlyAttacked && isDead && !killedEntities.contains(lastAttackedEntity.getUuid())) {
                    killedEntities.add(lastAttackedEntity.getUuid());
                    triggerKillEffect(client.world, lastAttackedEntity);
                    lastAttackedEntity = null;
                } else if (!recentlyAttacked) {
                    lastAttackedEntity = null;
                }
            }

            if (killedEntities.size() > 100) {
                killedEntities.clear();
            }
        });

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClient && player == MinecraftClient.getInstance().player) {
                comboCount++;
                lastHitTime = System.currentTimeMillis();

                if (entity instanceof LivingEntity living) {
                    currentTarget = living;
                    lastTargetTime = System.currentTimeMillis();

                    lastAttackedEntity = living;
                    lastAttackedTime = System.currentTimeMillis();
                }
            }
            return ActionResult.PASS;
        });

        HudRenderCallback.EVENT.register(this::renderAllHuds);
    }

    public static int getPanelBackgroundColor() {
        int alpha = switch (opacityMode) {
            case 0 -> 0x73; // Стекло (45%)
            case 1 -> 0x33; // Ультра (20%)
            case 2 -> 0xBF; // Средний (75%)
            default -> 0xE6; // Плотный (90%)
        };
        return (alpha << 24) | 0x101018;
    }

    private void triggerKillEffect(ClientWorld world, Entity target) {
        double x = target.getX();
        double y = target.getY() + (target.getHeight() * 0.5);
        double z = target.getZ();

        // Молния (режимы 1 и 3)
        if (killEffectMode == 1 || killEffectMode == 3) {
            LightningEntity lightning = new LightningEntity(EntityType.LIGHTNING_BOLT, world);
            lightning.refreshPositionAfterTeleport(x, target.getY(), z);
            lightning.setCosmetic(true);
            world.addEntity(lightning);

            world.playSound(x, y, z, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.WEATHER, 0.7f, 1.0f, false);
        }

        // Взрыв противника (режимы 2 и 3)
        if (killEffectMode == 2 || killEffectMode == 3) {
            world.addParticle(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 0.0, 0.0, 0.0);

            for (int i = 0; i < 28; i++) {
                double vx = (world.random.nextDouble() - 0.5) * 0.65;
                double vy = (world.random.nextDouble() * 0.45) + 0.1;
                double vz = (world.random.nextDouble() - 0.5) * 0.65;
                world.addParticle(ParticleTypes.FLAME, x, y, z, vx, vy, vz);
            }

            for (int i = 0; i < 14; i++) {
                double vx = (world.random.nextDouble() - 0.5) * 0.5;
                double vy = world.random.nextDouble() * 0.4;
                double vz = (world.random.nextDouble() - 0.5) * 0.5;
                world.addParticle(ParticleTypes.LAVA, x, y, z, vx, vy, vz);
            }

            world.playSound(x, y, z, SoundEvents.ENTITY_GENERIC_EXPLODE.value(), SoundCategory.PLAYERS, 0.85f, 1.05f, false);
        }
    }

    private void renderAllHuds(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden) return;

        if (bladeHudEnabled) {
            renderBladeHud(context, client);
        }

        if (targetHudEnabled) {
            updateTarget(client);
            renderTargetHud(context, client);
        }
    }

    private void updateTarget(MinecraftClient client) {
        if (client.crosshairTarget != null && client.crosshairTarget.getType() == HitResult.Type.ENTITY) {
            Entity hitEntity = ((EntityHitResult) client.crosshairTarget).getEntity();
            if (hitEntity instanceof PlayerEntity targetPlayer && targetPlayer != client.player) {
                currentTarget = targetPlayer;
                lastTargetTime = System.currentTimeMillis();
            }
        }

        if (currentTarget != null) {
            boolean expired = System.currentTimeMillis() - lastTargetTime > 4000;
            boolean tooFar = client.player.distanceTo(currentTarget) > 25.0f;
            if (!currentTarget.isAlive() || expired || tooFar) {
                currentTarget = null;
            }
        }
    }

    private void renderBladeHud(DrawContext context, MinecraftClient client) {
        if (System.currentTimeMillis() - lastHitTime > 3500) {
            comboCount = 0;
        }

        int fps = client.getCurrentFps();
        int ping = getPing(client);
        String sprintStatus = autoSprintEnabled ? "SPRINT: ON" : "SPRINT: OFF";

        String title = "BLADE VISUALS";
        String stats = "FPS: " + fps + "  |  PING: " + ping + "ms  |  COMBO: " + comboCount + "x  |  " + sprintStatus;

        int x = 10;
        int y = 10;
        int width = Math.max(client.textRenderer.getWidth(title), client.textRenderer.getWidth(stats)) + 16;
        int height = 28;

