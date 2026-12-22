package fr.citizen.musique.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import fr.citizen.musique.CitizenMusique;
import fr.citizen.musique.HarpeBlock;
import fr.citizen.musique.HarpeBlockEntity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;

/** Cordes vibrantes, dessinées uniquement pendant la lecture (au repos elles font partie du modèle). */
public class HarpeRenderer implements BlockEntityRenderer<HarpeBlockEntity> {

    private static final ResourceLocation TEXTURE = CitizenMusique.id("textures/block/harpe_cordes.png");
    private static final int SEGMENTS = 6;

    public HarpeRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(HarpeBlockEntity harpe, float partialTick, PoseStack pose, MultiBufferSource buffers, int lumiere, int overlay) {
        if (harpe.getLevel() == null || !harpe.getBlockState().getValue(HarpeBlock.JOUE)) return;
        float t = (Math.floorMod(harpe.getLevel().getGameTime(), 24000L) + partialTick) / 20F;

        pose.pushPose();
        pose.translate(0.5F, 0F, 0.5F);
        pose.mulPose(Axis.YP.rotationDegrees(-90F * HarpeBlock.quarts(harpe.getBlockState())));
        pose.scale(1F / 16F, 1F / 16F, 1F / 16F);
        pose.translate(-8F, 0F, -8F);

        PoseStack.Pose p = pose.last();
        VertexConsumer vc = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        for (int i = 0; i < Cordes.LISTE.length; i++) corde(vc, p, Cordes.LISTE[i], i, t, lumiere);
        pose.popPose();
    }

    private static void corde(VertexConsumer vc, PoseStack.Pose p, float[] c, int i, float t, int lumiere) {
        // Chaque corde est pincée à son propre rythme, puis s'amortit.
        float periode = 0.7F + (i * 7 % 11) * 0.13F;
        float depuis = (t + i * 0.37F) % periode;
        float ampleur = 0.42F * (float) Math.exp(-3.2F * depuis) * Mth.sin((t * 9F + i) * 6.2832F);
        float x = c[0], bas = c[1], h = c[2] - c[1], r = c[4];
        float u0 = 0.04F + c[3] / 3F, u1 = u0 + 0.25F;
        float z0 = 8F;
        for (int s = 0; s < SEGMENTS; s++) {
            float a = (float) s / SEGMENTS, b = (float) (s + 1) / SEGMENTS;
            float ya = bas + h * a, yb = bas + h * b;
            float za = z0 + ampleur * Mth.sin((float) Math.PI * a), zb = z0 + ampleur * Mth.sin((float) Math.PI * b);
            float va = 1F - a, vb = 1F - b;
            // Deux rubans croisés : la corde reste visible sous tous les angles.
            sommet(vc, p, x - r, ya, za, u0, va, lumiere, 0F, 1F);
            sommet(vc, p, x + r, ya, za, u1, va, lumiere, 0F, 1F);
            sommet(vc, p, x + r, yb, zb, u1, vb, lumiere, 0F, 1F);
            sommet(vc, p, x - r, yb, zb, u0, vb, lumiere, 0F, 1F);
            sommet(vc, p, x, ya, za - r, u0, va, lumiere, 1F, 0F);
            sommet(vc, p, x, ya, za + r, u1, va, lumiere, 1F, 0F);
            sommet(vc, p, x, yb, zb + r, u1, vb, lumiere, 1F, 0F);
            sommet(vc, p, x, yb, zb - r, u0, vb, lumiere, 1F, 0F);
        }
    }

    private static void sommet(VertexConsumer vc, PoseStack.Pose p, float x, float y, float z, float u, float v, int lumiere, float nx, float nz) {
        vc.addVertex(p, x, y, z).setColor(255, 255, 255, 255).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(lumiere).setNormal(p, nx, 0F, nz);
    }

    /** Le modèle dépasse de son bloc : évite que les cordes disparaissent au bord de l'écran. */
    @Override
    public AABB getRenderBoundingBox(HarpeBlockEntity harpe) {
        BlockPos b = harpe.getBlockPos();
        return new AABB(b.getX() - 1, b.getY(), b.getZ() - 1, b.getX() + 2, b.getY() + 3, b.getZ() + 2);
    }
}
