package com.kokuhaku.client;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.MachineBlocks;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.function.Supplier;

/**
 * Lights the machines up. Each machine's lit faces (the can windows, headers, screens) are painted on their own
 * sprite whose name ends in _lit; this wraps the machines' baked models so those faces draw full bright and
 * unshaded, the way a lit panel looks at night, whatever the light round them.
 */
public final class MachineModels {
    private MachineModels() {
    }

    public static void init() {
        ModelLoadingPlugin.register(ctx -> ctx.modifyModelAfterBake().register((model, context) -> {
            if (model == null || !(context.id() instanceof ModelIdentifier id) || !id.getNamespace().equals(Kokuhaku.MOD_ID)) return model;
            if (id.getVariant().equals("inventory") || !MachineBlocks.LIT_MODELS.contains(id.getPath()) && !com.kokuhaku.block.HouseBlocks.LIT_MODELS.contains(id.getPath())) return model;
            // Looked up here, not at start-up: the renderer (Indium, under Sodium) may register after this mod does.
            Renderer renderer = RendererAccess.INSTANCE.getRenderer();
            if (renderer == null) return model;
            RenderMaterial lit = renderer.materialFinder().emissive(true).disableDiffuse(true).ambientOcclusion(TriState.FALSE).find();
            // The lit sprite this model was baked with: every machine has its own.
            String path = id.getPath().equals("vending_machine") ? "drink_machine_white" : id.getPath();
            Sprite s = context.textureGetter().apply(new net.minecraft.client.util.SpriteIdentifier(
                    net.minecraft.screen.PlayerScreenHandler.BLOCK_ATLAS_TEXTURE, new Identifier(Kokuhaku.MOD_ID, "block/" + path + "_lit")));
            if (s == null || s.getContents().getId().getPath().equals("missingno")) return model;
            return new Lit(model, s, lit);
        }));
    }

    /** A machine's model with its lit sprite drawn full bright. */
    private static final class Lit extends ForwardingBakedModel {
        private final float u0, u1, v0, v1;
        private final RenderMaterial material;

        Lit(BakedModel model, Sprite sprite, RenderMaterial material) {
            this.wrapped = model;
            this.u0 = sprite.getMinU();
            this.u1 = sprite.getMaxU();
            this.v0 = sprite.getMinV();
            this.v1 = sprite.getMaxV();
            this.material = material;
        }

        @Override
        public boolean isVanillaAdapter() {
            return false;
        }

        @Override
        public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos, Supplier<Random> random, RenderContext ctx) {
            // With the power off, the windows and screens are as dark as everything else.
            if (state != null && state.contains(com.kokuhaku.block.MachineBlock.DARK) && state.get(com.kokuhaku.block.MachineBlock.DARK)) {
                super.emitBlockQuads(view, state, pos, random, ctx);
                return;
            }
            ctx.pushTransform(q -> {
                float u = (q.u(0) + q.u(1) + q.u(2) + q.u(3)) / 4, v = (q.v(0) + q.v(1) + q.v(2) + q.v(3)) / 4;
                if (u > u0 && u < u1 && v > v0 && v < v1) {
                    q.material(material);
                    // Full sky and block light on every corner, so nothing round it can dim it.
                    for (int i = 0; i < 4; i++) q.lightmap(i, 0xF000F0);
                }
                return true;
            });
            super.emitBlockQuads(view, state, pos, random, ctx);
            ctx.popTransform();
        }
    }
}
