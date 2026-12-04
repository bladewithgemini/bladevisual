package ru.blade.visuals;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class BladeVisualsClient implements ClientModInitializer {

    private static int comboCount = 0;
    private static long lastHitTime = 0;

    public static boolean bladeHudEnabled = true;
    public static boolean targetHudEnabled = true;
    public static boolean fullBrightEnabled = true;
    public static boolean autoSprintEnabled = true;
    public static boolean noHurtCamEnabled = true;

    public static int killEffectMode = 2;
    public static int opacityMode = 0;
    public static int targetHudStyle = 0;

    private static LivingEntity currentTarget = null;
    private static long lastTargetTime = 0;
    private static float animatedHealth = 0f;
    private static double savedGamma = 1.0;

    private static LivingEntity lastAttackedEntity = null;
    private static long lastAttackedTime = 0;
    private static final Set<UUID> killedEntities = new HashSet<>();

    private static KeyMapping guiKey;

    @Override
    public void onInitializeClient() {
        guiKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.bladevisuals.gui",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_RIGHT_SHIFT,
                "category.bladevisuals"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (guiKey.consumeClick()) {
                if (client.screen == null) {
                    client.setScreen(new BladeClickGui());
                }
            }

            if (client.options != null) {
                if (fullBrightEnabled) {
                    if (client.options.gamma().get() < 15.0) {
                        savedGamma = client.options.gamma().get();
                        client.options.gamma().set(16.0);
                    }
                } else if (client.options.gamma().get() > 1.0) {
                    client.options.gamma().set(savedGamma);
                }
            }

            if (autoSprintEnabled && client.player != null && client.options != null) {
                boolean pressingForward = client.options.keyUp.isDown();
                boolean canSprint = !client.player.isShiftKeyDown()
                        && !client.player.isUsingItem()
                        && !client.player.horizontalCollision
                        && client.player.getFoodData().getFoodLevel() > 6;

                if (pressingForward && canSprint) {
                    client.player.setSprinting(true);
                }
            }

            if (killEffectMode > 0 && client.level != null && lastAttackedEntity != null) {
                boolean recentlyAttacked = System.currentTimeMillis() - lastAttackedTime < 5000;
                boolean isDead = lastAttackedEntity.isDeadOrDying() || lastAttackedEntity.getHealth() <= 0.0f;

                if (recentlyAttacked && isDead && !killedEntities.contains(lastAttackedEntity.getUUID())) {
                    killedEntities.add(lastAttackedEntity.getUUID());
                    triggerKillEffect(client.level, lastAttackedEntity);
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
            if (world.isClientSide && player == Minecraft.getInstance().player) {
                comboCount++;
                lastHitTime = System.currentTimeMillis();

                if (entity instanceof LivingEntity living) {
                    currentTarget = living;
                    lastTargetTime = System.currentTimeMillis();

                    lastAttackedEntity = living;
                    lastAttackedTime = System.currentTimeMillis();
                }
            }
            return InteractionResult.PASS;
        });

        HudRenderCallback.EVENT.register(this::renderAllHuds);
    }

    public static int getPanelBackgroundColor() {
        int alpha = switch (opacityMode) {
            case 0 -> 0x73;
            case 1 -> 0x33;
            case 2 -> 0xBF;
            default -> 0xE6;
        };
        return (alpha << 24) | 0x101018;
    }

    private void triggerKillEffect(ClientLevel level, Entity target) {
        double x = target.getX();
        double y = target.getY() + (target.getBbHeight() * 0.5);
        double z = target.getZ();

        if (killEffectMode == 1 || killEffectMode == 3) {
            LightningBolt lightning = new LightningBolt(EntityType.LIGHTNING_BOLT, level);
            lightning.moveTo(x, target.getY(), z);
            lightning.setVisualOnly(true);
            level.addEntity(lightning);
            level.playLocalSound(x, y, z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 0.7f, 1.0f, false);
        }

        if (killEffectMode == 2 || killEffectMode == 3) {
            level.addParticle(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 0.0, 0.0, 0.0);
            for (int i = 0; i < 28; i++) {
                double vx = (level.random.nextDouble() - 0.5) * 0.65;
                double vy = (level.random.nextDouble() * 0.45) + 0.1;
                double vz = (level.random.nextDouble() - 0.5) * 0.65;
                level.addParticle(ParticleTypes.FLAME, x, y, z, vx, vy, vz);
            }
            for (int i = 0; i < 14; i++) {
                double vx = (level.random.nextDouble() - 0.5) * 0.5;
                double vy = level.random.nextDouble() * 0.4;
                double vz = (level.random.nextDouble() - 0.5) * 0.5;
                level.addParticle(ParticleTypes.LAVA, x, y, z, vx, vy, vz);
            }
            level.playLocalSound(x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.85f, 1.05f, false);
        }
    }

    private void renderAllHuds(GuiGraphics gui, DeltaTracker deltaTracker) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.options.hideGui) return;

        if (bladeHudEnabled) renderBladeHud(gui, client);
        if (targetHudEnabled) {
            updateTarget(client);
            renderTargetHud(gui, client);
        }
    }

    private void updateTarget(MinecraftClient client) {
        if (client.hitResult != null && client.hitResult.getType() == HitResult.Type.ENTITY) {
            Entity hitEntity = ((EntityHitResult) client.hitResult).getEntity();
            if (hitEntity instanceof Player targetPlayer && targetPlayer != client.player) {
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

    private void renderBladeHud(GuiGraphics gui, Minecraft client) {
        if (System.currentTimeMillis() - lastHitTime > 3500) comboCount = 0;

        int fps = client.getFps();
        int ping = getPing(client);
        String sprintStatus = autoSprintEnabled ? "SPRINT: ON" : "SPRINT: OFF";

        String title = "BLADE VISUALS";
        String stats = "FPS: " + fps + "  |  PING: " + ping + "ms  |  COMBO: " + comboCount + "x  |  " + sprintStatus;

        int x = 10;
        int y = 10;
        int width = Math.max(client.font.width(title), client.font.width(stats)) + 16;
        int height = 28;

        gui.fill(x, y, x + width, y + height, getPanelBackgroundColor());
        gui.fill(x, y, x + 2, y + height, 0xFF00E5FF);

        gui.drawString(client.font, title, x + 8, y + 5, 0xFF00E5FF, true);
        gui.drawString(client.font, stats, x + 8, y + 16, 0xFFFFFFFF, true);
    }
    private void renderTargetHud(GuiGraphics gui, Minecraft client) {
        if (currentTarget == null || client.player == null) return;

        int screenWidth = client.getWindow().getGuiScaledWidth();
        int screenHeight = client.getWindow().getGuiScaledHeight();

        float hp = Math.max(0f, currentTarget.getHealth());
        float maxHp = Math.max(1f, currentTarget.getMaxHealth());
        animatedHealth += (hp - animatedHealth) * 0.15f;
        float healthPercent = Math.min(1.0f, animatedHealth / maxHp);
        int barColor = healthPercent > 0.5f ? 0xFF00E5FF : (healthPercent > 0.25f ? 0xFFFFB300 : 0xFFFF1744);

        String name = currentTarget.getName().getString();
        if (name.length() > 14) name = name.substring(0, 14) + "...";

        int boxWidth = (targetHudStyle == 1) ? 110 : (targetHudStyle == 2 ? 165 : 148);
        int boxHeight = (targetHudStyle == 1) ? 22 : (targetHudStyle == 2 ? 52 : 44);
        int x = (targetHudStyle == 1) ? (screenWidth / 2) - (boxWidth / 2) : (screenWidth / 2) + 18;
        int y = (targetHudStyle == 1) ? (screenHeight / 2) + 22 : (screenHeight / 2) + 12;

        gui.fill(x, y, x + boxWidth, y + boxHeight, getPanelBackgroundColor());
        gui.fill(x, y, x + 2, y + boxHeight, barColor);

        if (targetHudStyle == 1) {
            gui.drawString(client.font, name, x + 5, y + 4, 0xFFFFFFFF, true);
            String hpStr = String.format("%.1f", hp);
            gui.drawString(client.font, hpStr, x + boxWidth - client.font.width(hpStr) - 5, y + 4, barColor, true);
            gui.fill(x + 4, y + 15, x + boxWidth - 4, y + 18, 0xFF252535);
            gui.fill(x + 4, y + 15, x + 4 + (int) ((boxWidth - 8) * healthPercent), y + 18, barColor);
            return;
        }

        if (currentTarget instanceof AbstractClientPlayer targetPlayer) {
            PlayerFaceRenderer.draw(gui, targetPlayer.getSkin(), x + 6, y + 7, 28);
        } else {
            gui.fill(x + 6, y + 7, x + 34, y + 35, 0xFF252535);
        }

        gui.drawString(client.font, name, x + 39, y + 6, 0xFFFFFFFF, true);

        int barX = x + 39;
        int barY = y + 18;
        int barWidth = boxWidth - 65;
        gui.fill(barX, barY, barX + barWidth, barY + 6, 0xFF252535);
        gui.fill(barX, barY, barX + (int) (barWidth * healthPercent), barY + 6, barColor);

        if (targetHudStyle == 2) {
            float dist = client.player.distanceTo(currentTarget);
            float diff = client.player.getHealth() - hp;
            String diffText = diff >= 0 ? String.format("§a+%.1f", diff) : String.format("§c%.1f", diff);
            gui.drawString(client.font, String.format("%.1f HP (%s§f) %.1fm", hp, diffText, dist), barX, y + 26, 0xFFFFFFFF, true);

            int itemX = x + 6;
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
                ItemStack stack = currentTarget.getItemBySlot(slot);
                if (!stack.isEmpty()) {
                    gui.renderItem(stack, itemX, y + 35);
                    itemX += 18;
                }
            }
        } else if (targetHudStyle == 3) {
            String status = client.player.getHealth() >= hp ? "§aПобеждаешь" : "§cОсторожно";
            gui.drawString(client.font, status + " §7(" + String.format("%.1f", hp) + ")", barX, y + 27, 0xFFFFFFFF, true);
            if (!currentTarget.getMainHandItem().isEmpty()) gui.renderItem(currentTarget.getMainHandItem(), x + boxWidth - 22, y + 14);
        } else {
            gui.drawString(client.font, String.format("%.1f HP", hp), barX, y + 27, 0xFFB0BEC5, true);
            if (!currentTarget.getMainHandItem().isEmpty()) gui.renderItem(currentTarget.getMainHandItem(), x + boxWidth - 22, y + 14);
        }
    }

    private int getPing(Minecraft client) {
        if (client.getConnection() == null || client.player == null) return 0;
        PlayerInfo entry = client.getConnection().getPlayerInfo(client.player.getUUID());
        return entry != null ? entry.getLatency() : 0;
    }

    public static class BladeClickGui extends Screen {
        protected BladeClickGui() { super(Component.literal("BladeVisuals Menu")); }

        @Override
        protected void init() {
            int cx = this.width / 2;
            int y = this.height / 2 - 96;

            this.addRenderableWidget(Button.builder(Component.literal("NoHurtCam: " + (noHurtCamEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                noHurtCamEnabled = !noHurtCamEnabled;
                b.setMessage(Component.literal("NoHurtCam: " + (noHurtCamEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).bounds(cx - 85, y, 170, 20).build());

            this.addRenderableWidget(Button.builder(Component.literal("FullBright: " + (fullBrightEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                fullBrightEnabled = !fullBrightEnabled;
                b.setMessage(Component.literal("FullBright: " + (fullBrightEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).bounds(cx - 85, y + 26, 170, 20).build());

            this.addRenderableWidget(Button.builder(Component.literal("AutoSprint: " + (autoSprintEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                autoSprintEnabled = !autoSprintEnabled;
                b.setMessage(Component.literal("AutoSprint: " + (autoSprintEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).bounds(cx - 85, y + 52, 170, 20).build());

            this.addRenderableWidget(Button.builder(getKillText(), b -> {
                killEffectMode = (killEffectMode + 1) % 4;
                b.setMessage(getKillText());
            }).bounds(cx - 85, y + 78, 170, 20).build());

            this.addRenderableWidget(Button.builder(Component.literal("TargetHUD: " + (targetHudEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                targetHudEnabled = !targetHudEnabled;
                b.setMessage(Component.literal("TargetHUD: " + (targetHudEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).bounds(cx - 85, y + 104, 170, 20).build());

            this.addRenderableWidget(Button.builder(getStyleText(), b -> {
                targetHudStyle = (targetHudStyle + 1) % 4;
                b.setMessage(getStyleText());
            }).bounds(cx - 85, y + 130, 170, 20).build());

            this.addRenderableWidget(Button.builder(Component.literal("Blade HUD: " + (bladeHudEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                bladeHudEnabled = !bladeHudEnabled;
                b.setMessage(Component.literal("Blade HUD: " + (bladeHudEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).bounds(cx - 85, y + 156, 170, 20).build());

            this.addRenderableWidget(Button.builder(getOpacityText(), b -> {
                opacityMode = (opacityMode + 1) % 4;
                b.setMessage(getOpacityText());
            }).bounds(cx - 85, y + 182, 170, 20).build());
        }

        private Component getKillText() {
            String[] m = {"§cВЫКЛ", "§bМолния", "§6Взрыв", "§eМолния + Взрыв"};
            return Component.literal("KillEffect: " + m[killEffectMode]);
        }

        private Component getStyleText() {
            String[] s = {"§bКлассика", "§bМинимал", "§bАнархия / ФТ", "§bДуэльный"};
            return Component.literal("Стиль Target: " + s[targetHudStyle]);
        }

        private Component getOpacityText() {
            String[] o = {"§bСтекло (45%)", "§bУльтра (20%)", "§bСредний (75%)", "§bПлотный (90%)"};
            return Component.literal("Фон: " + o[opacityMode]);
        }

        @Override
        public void render(GuiGraphics gui, int mouseX, int mouseY, float delta) {
            int cx = this.width / 2;
            int topY = this.height / 2 - 120;
            gui.fill(cx - 100, topY, cx + 100, topY + 292, getPanelBackgroundColor());
            gui.fill(cx - 100, topY, cx + 100, topY + 2, 0xFF00E5FF);
            gui.drawCenteredString(this.font, "§b§lBLADE VISUALS §7", cx, topY + 10, 0xFFFFFFFF);
            super.render(gui, mouseX, mouseY, delta);
        }

        @Override
        public boolean isPauseScreen() { return false; }
    }
}
