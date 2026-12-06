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

    @Inject(method = "update", at = @At("TAIL"))
    private void kokuhaku$cutsceneCamera(BlockView area, Entity focused, boolean third, boolean inverse, float tickDelta, CallbackInfo ci) {
        if (focused == null) return;
        if (!Cutscene.active() && MenuScene.isActive()) {
            // Behind the main menu the camera's never quite still, as if someone's holding it.
            Camera self = (Camera) (Object) this;
            double[] d = MenuScene.drift();
            setRotation(self.getYaw() + (float) d[3], self.getPitch() + (float) d[4]);
            setPos(self.getPos().x + d[0], self.getPos().y + d[1], self.getPos().z + d[2]);
            return;
        }
        if (!Cutscene.active()) return;
        double[] c = Cutscene.camera(focused, tickDelta);
        setRotation((float) c[3], (float) c[4]);
        setPos(c[0], c[1], c[2]);
    }
}
