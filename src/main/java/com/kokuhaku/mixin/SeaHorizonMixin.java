package com.kokuhaku.mixin;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.HeightLimitView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The game darkens the sky below the horizon whenever you're under the height it expects the sea to be at, sixty-odd
 * blocks up. Here the sea's a long way below that, so from anywhere along the shore the far edge of the sea stood
 * against a band of near-black. The darkness is only for when you're down at the bottom of the world now, as it is on
 * a flat one, and the sea runs out into the haze and the sky.
 */
@Mixin(ClientWorld.Properties.class)
public class SeaHorizonMixin {
    @Inject(method = "getSkyDarknessHeight", at = @At("HEAD"), cancellable = true)
    private void kokuhaku$lowHorizon(HeightLimitView world, CallbackInfoReturnable<Double> cir) {
        cir.setReturnValue((double) world.getBottomY());
    }
}
