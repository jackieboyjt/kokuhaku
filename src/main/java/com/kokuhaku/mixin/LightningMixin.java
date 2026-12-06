package com.kokuhaku.mixin;

import net.minecraft.entity.LightningEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The only lightning in town is the storm's own, which only ever looks and
 * sounds like lightning. The bolts the game would throw down by itself in a
 * thunderstorm could land on someone, or set the school alight, so they never
 * happen: they're gone before they strike.
 */
@Mixin(LightningEntity.class)
public abstract class LightningMixin {
    @Shadow
    private boolean cosmetic;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void kokuhaku$onlyTheStorms(CallbackInfo ci) {
        LightningEntity self = (LightningEntity) (Object) this;
        if (cosmetic || self.getWorld().isClient()) return;
        self.discard();
        ci.cancel();
    }
}
