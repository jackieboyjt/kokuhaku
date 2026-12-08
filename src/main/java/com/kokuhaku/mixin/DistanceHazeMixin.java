package com.kokuhaku.mixin;

import com.kokuhaku.client.Haze;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The haze that the far land dissolves into, so the edge of what's loaded is never seen as an edge. */
@Mixin(BackgroundRenderer.class)
public class DistanceHazeMixin {
    @Inject(method = "applyFog", at = @At("TAIL"))
    private static void kokuhaku$haze(Camera camera, BackgroundRenderer.FogType type, float viewDistance, boolean thick, float tickDelta, CallbackInfo ci) {
        Haze.apply(camera, type, viewDistance, thick);
    }
}
