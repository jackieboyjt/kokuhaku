package com.kokuhaku.mixin;

import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.MenuScene;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.world.BlockView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * During a cutscene the camera goes wherever the scene says. It stays in
 * first-person mode, so your body is never drawn. Behind the main menu it
 * drifts a little instead (see MenuScene.drift).
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow
    protected abstract void setPos(double x, double y, double z);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    public abstract net.minecraft.util.math.Vec3d getPos();

    /** Your own body: a bad leg, an empty stomach, the cold, a fright. Nothing during a scene, which has its own camera. */
    @Inject(method = "update", at = @At("TAIL"))
    private void kokuhaku$bodyFeel(BlockView area, Entity focused, boolean third, boolean inverse, float tickDelta, CallbackInfo ci) {
        if (third || focused == null || com.kokuhaku.client.Cutscene.active() || com.kokuhaku.client.TrailScene.active()) return;
        net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
        if (focused != client.player) return;
        // Only the height here. The turn and tilt go on the view itself (GameRendererMixin), like the game's own bobbing,
        // so the camera that culling, sound and aiming go by stays where you're really looking.
        float dip = com.kokuhaku.client.BodyFeel.dip(client, tickDelta);
        net.minecraft.util.math.Vec3d at = getPos();
        // Onto a seat or up off it, your eyes go there over a moment and not in a frame.
        net.minecraft.util.math.Vec3d settle = com.kokuhaku.client.Settle.offset(client, at).add(com.kokuhaku.client.DeskPosture.offset(client));
        if (dip != 0f || settle != net.minecraft.util.math.Vec3d.ZERO) setPos(at.x + settle.x, at.y - dip + settle.y, at.z + settle.z);
    }

    @Inject(method = "update", at = @At("TAIL"))
    private void kokuhaku$cutsceneCamera(BlockView area, Entity focused, boolean third, boolean inverse, float tickDelta, CallbackInfo ci) {
        if (focused == null) return;
        if (com.kokuhaku.client.TrailScene.active()) {
            // Out along the prints: over your shoulder, and back.
            double[] c = com.kokuhaku.client.TrailScene.camera(focused, tickDelta);
            setRotation((float) c[3], (float) c[4]);
            setPos(c[0], c[1], c[2]);
            return;
        }
        if (!Cutscene.active() && MenuScene.isActive()) {
            // Behind the main menu the camera's never quite still, as if someone's holding it.
            Camera self = (Camera) (Object) this;
            double[] d = MenuScene.drift();
            // Choosing how hard it'll be, the head turns to the posters on the wall.
            double[] w = com.kokuhaku.client.PosterWall.camera(self.getPos(), self.getYaw(), self.getPitch());
            if (w == null) w = new double[] {self.getPos().x, self.getPos().y, self.getPos().z, self.getYaw(), self.getPitch()};
            setRotation((float) w[3] + (float) d[3], (float) w[4] + (float) d[4]);
            setPos(w[0] + d[0], w[1] + d[1], w[2] + d[2]);
            return;
        }
        if (!Cutscene.active()) return;
        // Her photo of you asleep takes this one frame (client.insane.PhotoOfYou).
        double[] c = com.kokuhaku.client.insane.PhotoOfYou.camera();
        if (c == null) c = Cutscene.camera(focused, tickDelta);
        setRotation((float) c[3], (float) c[4]);
        setPos(c[0], c[1], c[2]);
    }
}
