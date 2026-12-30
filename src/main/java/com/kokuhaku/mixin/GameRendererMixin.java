package com.kokuhaku.mixin;

import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.FilmLook;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The camera has no roll of its own, so a cutscene's sideways tilt, and your own body's, go in here.
 * And the film look goes over the finished world here, where vanilla puts its own
 * post effects: after the hand, before the HUD and any screen.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "tiltViewWhenHurt", at = @At("HEAD"))
    private void kokuhaku$cutsceneRoll(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
        float roll = Cutscene.roll() + com.kokuhaku.client.BodyFeel.roll(client, tickDelta);
        if (roll != 0f) matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(roll));
        // Your own body turning the view a little: on the view, before the camera's own turn, so it's always relative to where you look.
        float[] turn = com.kokuhaku.client.BodyFeel.turn(client, tickDelta);
        if (turn[1] != 0f) matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(turn[1]));
        if (turn[0] != 0f) matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(turn[0]));
        // A scare's shake, and your head turned for you.
        com.kokuhaku.client.fx.ScreenFx.view(matrices, tickDelta);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/WorldRenderer;drawEntityOutlinesFramebuffer()V", shift = At.Shift.AFTER))
    private void kokuhaku$filmLook(float tickDelta, long startTime, boolean tick, CallbackInfo ci) {
        FilmLook.render(tickDelta);
        // Her photo of you asleep, if this was the frame for it: before anything else goes over the world.
        com.kokuhaku.client.insane.PhotoOfYou.worldDrawn();
        // Behind the menu, now and then, the picture breaks up for a second over her real wall.
        com.kokuhaku.client.HerWall.screen();
        // A scare breaking the picture up, draining it or turning it negative.
        com.kokuhaku.client.fx.ScreenFx.world(tickDelta);
    }
}