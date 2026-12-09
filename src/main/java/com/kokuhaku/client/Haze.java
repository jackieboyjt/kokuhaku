package com.kokuhaku.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.render.CameraSubmersionType;
import net.minecraft.client.render.BackgroundRenderer;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.LivingEntity;

/**
 * Distance haze. The game's own fog only starts a few blocks short of the edge of what's loaded, so out in the open
 * the land ends in a hard line against the sky, and further out still there'd be nothing at all. This starts it a
 * long way in and lets it thicken all the way out, so the far hills, and the sea, go grey-blue and then into the
 * sky, the way they do on a damp summer's day.
 *
 * Only ever over the game's ordinary daytime fog: under water, in lava, in snow, in thick fog, or blinded, the
 * game's own stays as it is.
 */
public final class Haze {
    /** How far out, as a part of the view distance, the haze starts, and the nearest it ever starts. */
    private static final float START = 0.6f, NEAREST = 28f;
    /** Where, as a part of the view distance, it's thick: short of the edge, which is drawn chunk by square chunk. */
    private static final float END = 0.93f;

    private Haze() {
    }

    public static void apply(Camera camera, BackgroundRenderer.FogType type, float viewDistance, boolean thick) {
        if (thick || camera.getSubmersionType() != CameraSubmersionType.NONE) return;
        if (camera.getFocusedEntity() instanceof LivingEntity e && (e.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.BLINDNESS)
                || e.hasStatusEffect(net.minecraft.entity.effect.StatusEffects.DARKNESS))) return;
        if (type == BackgroundRenderer.FogType.FOG_SKY) return;
        // Something's already drawn the fog in closer than the game's own: leave it.
        float ordinary = viewDistance - Math.min(Math.max(viewDistance / 10f, 4f), 64f);
        if (RenderSystem.getShaderFogStart() < ordinary - 0.5f || RenderSystem.getShaderFogEnd() < viewDistance - 0.5f) return;
        RenderSystem.setShaderFogStart(Math.max(NEAREST, viewDistance * START));
        // Thick all the way out a little short of the last of what's drawn, so the square ends of it never show.
        RenderSystem.setShaderFogEnd(viewDistance * END);
    }
}
