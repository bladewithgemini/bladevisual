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
            case 0 -> 0x73;
            case 1 -> 0x33;
            case 2 -> 0xBF;
            default -> 0xE6;
        };
        return (alpha << 24) | 0x101018;
    }

    private void triggerKillEffect(ClientWorld world, Entity target) {
        double x = target.getX();
        double y = target.getY() + (target.getHeight() * 0.5);
        double z = target.getZ();

        if (killEffectMode == 1 || killEffectMode == 3) {
            LightningEntity lightning = new LightningEntity(EntityType.LIGHTNING_BOLT, world);
            lightning.refreshPositionAfterTeleport(x, target.getY(), z);
            lightning.setCosmetic(true);
            world.addEntity(lightning);

            world.playSound(x, y, z, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.WEATHER, 0.7f, 1.0f, false);
        }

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

        context.fill(x, y, x + width, y + height, getPanelBackgroundColor());
        context.fill(x, y, x + 2, y + height, 0xFF00E5FF);

        context.drawTextWithShadow(client.textRenderer, title, x + 8, y + 5, 0xFF00E5FF);
        context.drawTextWithShadow(client.textRenderer, stats, x + 8, y + 16, 0xFFFFFFFF);
    }

        private void renderTargetHud(DrawContext context, MinecraftClient client) {
        if (currentTarget == null || client.player == null) return;

        int screenWidth = client.getWindow().getScaledWidth();
        int screenHeight = client.getWindow().getScaledHeight();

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

        context.fill(x, y, x + boxWidth, y + boxHeight, getPanelBackgroundColor());
        context.fill(x, y, x + 2, y + boxHeight, barColor);

        if (targetHudStyle == 1) {
            context.drawTextWithShadow(client.textRenderer, name, x + 5, y + 4, 0xFFFFFFFF);
            String hpStr = String.format("%.1f", hp);
            context.drawTextWithShadow(client.textRenderer, hpStr, x + boxWidth - client.textRenderer.getWidth(hpStr) - 5, y + 4, barColor);
            context.fill(x + 4, y + 15, x + boxWidth - 4, y + 18, 0xFF252535);
            context.fill(x + 4, y + 15, x + 4 + (int) ((boxWidth - 8) * healthPercent), y + 18, barColor);
            return;
        }

        if (currentTarget instanceof AbstractClientPlayerEntity targetPlayer) {
            PlayerSkinDrawer.draw(context, targetPlayer.getSkinTextures(), x + 6, y + 7, 28);
        } else {
            context.fill(x + 6, y + 7, x + 34, y + 35, 0xFF252535);
        }

        context.drawTextWithShadow(client.textRenderer, name, x + 39, y + 6, 0xFFFFFFFF);

        int barX = x + 39;
        int barY = y + 18;
        int barWidth = boxWidth - 65;
        context.fill(barX, barY, barX + barWidth, barY + 6, 0xFF252535);
        context.fill(barX, barY, barX + (int) (barWidth * healthPercent), barY + 6, barColor);

        if (targetHudStyle == 2) {
            float dist = client.player.distanceTo(currentTarget);
            float diff = client.player.getHealth() - hp;
            String diffText = diff >= 0 ? String.format("§a+%.1f", diff) : String.format("§c%.1f", diff);
            context.drawTextWithShadow(client.textRenderer, String.format("%.1f HP (%s§f) %.1fm", hp, diffText, dist), barX, y + 26, 0xFFFFFFFF);

            int itemX = x + 6;
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND}) {
                ItemStack stack = currentTarget.getEquippedStack(slot);
                if (!stack.isEmpty()) {
                    context.drawItem(stack, itemX, y + 35);
                    itemX += 18;
                }
            }
        } else if (targetHudStyle == 3) {
            String status = client.player.getHealth() >= hp ? "§aПобеждаешь" : "§cОсторожно";
            context.drawTextWithShadow(client.textRenderer, status + " §7(" + String.format("%.1f", hp) + ")", barX, y + 27, 0xFFFFFFFF);
            if (!currentTarget.getMainHandStack().isEmpty()) context.drawItem(currentTarget.getMainHandStack(), x + boxWidth - 22, y + 14);
        } else {
            context.drawTextWithShadow(client.textRenderer, String.format("%.1f HP", hp), barX, y + 27, 0xFFB0BEC5);
            if (!currentTarget.getMainHandStack().isEmpty()) context.drawItem(currentTarget.getMainHandStack(), x + boxWidth - 22, y + 14);
        }
    }
    private int getPing(MinecraftClient client) {
        if (client.getNetworkHandler() == null || client.player == null) return 0;
        PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(client.player.getUuid());
        return entry != null ? entry.getLatency() : 0;
    }

    public static class BladeClickGui extends Screen {
        protected BladeClickGui() { super(Text.literal("BladeVisuals Menu")); }

        @Override
        protected void init() {
            int cx = this.width / 2;
            int y = this.height / 2 - 96;

            this.addDrawableChild(ButtonWidget.builder(Text.literal("NoHurtCam: " + (noHurtCamEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                noHurtCamEnabled = !noHurtCamEnabled;
                b.setMessage(Text.literal("NoHurtCam: " + (noHurtCamEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).dimensions(cx - 85, y, 170, 20).build());

            this.addDrawableChild(ButtonWidget.builder(Text.literal("FullBright: " + (fullBrightEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                fullBrightEnabled = !fullBrightEnabled;
                b.setMessage(Text.literal("FullBright: " + (fullBrightEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).dimensions(cx - 85, y + 26, 170, 20).build());

            this.addDrawableChild(ButtonWidget.builder(Text.literal("AutoSprint: " + (autoSprintEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                autoSprintEnabled = !autoSprintEnabled;
                b.setMessage(Text.literal("AutoSprint: " + (autoSprintEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).dimensions(cx - 85, y + 52, 170, 20).build());

            this.addDrawableChild(ButtonWidget.builder(getKillText(), b -> {
                killEffectMode = (killEffectMode + 1) % 4;
                b.setMessage(getKillText());
            }).dimensions(cx - 85, y + 78, 170, 20).build());

            this.addDrawableChild(ButtonWidget.builder(Text.literal("TargetHUD: " + (targetHudEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                targetHudEnabled = !targetHudEnabled;
                b.setMessage(Text.literal("TargetHUD: " + (targetHudEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).dimensions(cx - 85, y + 104, 170, 20).build());

            this.addDrawableChild(ButtonWidget.builder(getStyleText(), b -> {
                targetHudStyle = (targetHudStyle + 1) % 4;
                b.setMessage(getStyleText());
            }).dimensions(cx - 85, y + 130, 170, 20).build());

            this.addDrawableChild(ButtonWidget.builder(Text.literal("Blade HUD: " + (bladeHudEnabled ? "§aВКЛ" : "§cВЫКЛ")), b -> {
                bladeHudEnabled = !bladeHudEnabled;
                b.setMessage(Text.literal("Blade HUD: " + (bladeHudEnabled ? "§aВКЛ" : "§cВЫКЛ")));
            }).dimensions(cx - 85, y + 156, 170, 20).build());

            this.addDrawableChild(ButtonWidget.builder(getOpacityText(), b -> {
                opacityMode = (opacityMode + 1) % 4;
                b.setMessage(getOpacityText());
            }).dimensions(cx - 85, y + 182, 170, 20).build());
        }

        private Text getKillText() {
            String[] m = {"§cВЫКЛ", "§bМолния", "§6Взрыв", "§eМолния + Взрыв"};
            return Text.literal("KillEffect: " + m[killEffectMode]);
        }

        private Text getStyleText() {
            String[] s = {"§bКлассика", "§bМинимал", "§bАнархия / ФТ", "§bДуэльный"};
            return Text.literal("Стиль Target: " + s[targetHudStyle]);
        }

        private Text getOpacityText() {
            String[] o = {"§bСтекло (45%)", "§bУльтра (20%)", "§bСредний (75%)", "§bПлотный (90%)"};
            return Text.literal("Фон: " + o[opacityMode]);
        }

        @Override
        public void render(DrawContext context, int mouseX, int mouseY, float delta) {
            int cx = this.width / 2;
            int topY = this.height / 2 - 120;
            context.fill(cx - 100, topY, cx + 100, topY + 292, getPanelBackgroundColor());
            context.fill(cx - 100, topY, cx + 100, topY + 2, 0xFF00E5FF);
            context.drawCenteredTextWithShadow(this.textRenderer, "§b§lBLADE VISUALS §7", cx, topY + 10, 0xFFFFFFFF);
            super.render(context, mouseX, mouseY, delta);
        }

        @Override
        public boolean shouldPause() { return false; }
    }
}


