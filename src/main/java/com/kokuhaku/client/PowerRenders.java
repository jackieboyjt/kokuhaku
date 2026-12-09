package com.kokuhaku.client;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.LightBlocks;
import com.kokuhaku.block.PowerBlocks;
import net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.client.util.SpriteIdentifier;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * How the substation and the switches are drawn: the see-through parts cut out, and the little lamps (the breakers'
 * indicators, the switchboard's, the floodlights' glass, the firefly in the switch) full bright, like the machines'
 * windows, from the sprites tools/power_art.py paints them on.
 */
public final class PowerRenders {
    /** Each block, and the lit sprites its models were painted with. */
    private static final Map<String, List<String>> LIT = Map.of(
            "breaker_cabinet", List.of("breaker_cabinet_lit", "breaker_cabinet_tripped_lit"),
            "breaker_panel", List.of("breaker_panel_lit", "breaker_panel_off_lit"),
            "floodlight", List.of("floodlight_lit"),
            "light_switch", List.of("light_switch_off_0_lit", "light_switch_off_1_lit", "light_switch_off_2_lit", "light_switch_off_3_lit"));

    private PowerRenders() {
    }

    public static void init() {
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderLayer.getCutout(), PowerBlocks.CUTOUT);
        BlockRenderLayerMap.INSTANCE.putBlocks(RenderLayer.getCutout(), LightBlocks.LANTERN, LightBlocks.LIGHT_SWITCH);
        ModelLoadingPlugin.register(ctx -> ctx.modifyModelAfterBake().register((model, context) -> {
            if (model == null || !(context.id() instanceof ModelIdentifier id) || !id.getNamespace().equals(Kokuhaku.MOD_ID) || id.getVariant().equals("inventory")) return model;
            List<String> names = LIT.get(id.getPath());
            if (names == null) return model;
            Renderer renderer = RendererAccess.INSTANCE.getRenderer();
            if (renderer == null) return model;
            List<float[]> boxes = new ArrayList<>();
            for (String name : names) {
                Sprite s = context.textureGetter().apply(new SpriteIdentifier(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE, new Identifier(Kokuhaku.MOD_ID, "block/" + name)));
                if (s == null || s.getContents().getId().getPath().equals("missingno")) continue;
                boxes.add(new float[]{s.getMinU(), s.getMaxU(), s.getMinV(), s.getMaxV()});
            }
            if (boxes.isEmpty()) return model;
            RenderMaterial lit = renderer.materialFinder().emissive(true).disableDiffuse(true).ambientOcclusion(TriState.FALSE).find();
            return new Lit(model, boxes, lit);
        }));
    }

    private static final class Lit extends ForwardingBakedModel {
        private final List<float[]> boxes;
        private final RenderMaterial material;

        Lit(BakedModel model, List<float[]> boxes, RenderMaterial material) {
            this.wrapped = model;
            this.boxes = boxes;
            this.material = material;
        }

        @Override
        public boolean isVanillaAdapter() {
            return false;
        }

        @Override
        public void emitBlockQuads(BlockRenderView view, BlockState state, BlockPos pos, Supplier<Random> random, RenderContext ctx) {
            ctx.pushTransform(q -> {
                float u = (q.u(0) + q.u(1) + q.u(2) + q.u(3)) / 4, v = (q.v(0) + q.v(1) + q.v(2) + q.v(3)) / 4;
                for (float[] b : boxes) {
                    if (u > b[0] && u < b[1] && v > b[2] && v < b[3]) {
                        q.material(material);
                        for (int i = 0; i < 4; i++) q.lightmap(i, 0xF000F0);
                        break;
                    }
                }
                return true;
            });
            super.emitBlockQuads(view, state, pos, random, ctx);
            ctx.popTransform();
        }
    }
}
