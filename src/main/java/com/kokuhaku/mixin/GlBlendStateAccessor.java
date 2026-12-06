package com.kokuhaku.mixin;

import net.minecraft.client.gl.GlBlendState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Minecraft remembers the last blend a shader asked for and skips setting it again. The film
 * look's passes change that memory, so it's put back afterwards: otherwise the next HUD draw
 * re-applies plain alpha blending over the vignette's own, and the vignette blacks out the screen.
 */
@Mixin(GlBlendState.class)
public interface GlBlendStateAccessor {
    @Accessor("activeBlendState")
    static GlBlendState kokuhaku$getActive() {
        throw new AssertionError();
    }

    @Accessor("activeBlendState")
    static void kokuhaku$setActive(GlBlendState state) {
        throw new AssertionError();
    }
}
