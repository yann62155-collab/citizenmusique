package fr.citizen.musique.client;

import fr.citizen.musique.CitizenMusique;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.concurrent.CompletableFuture;

/** Son placé sur la harpe, réglé par la catégorie « Blocs musicaux » de Minecraft. */
final class SonHarpe extends AbstractTickableSoundInstance {

    private final FluxAudio flux;

    SonHarpe(FluxAudio flux, BlockPos pos, float gain) {
        super(SoundEvent.createVariableRangeEvent(CitizenMusique.id("flux")), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.flux = flux;
        this.x = pos.getX() + 0.5;
        this.y = pos.getY() + 1.2;
        this.z = pos.getZ() + 0.5;
        this.volume = gain;
        this.attenuation = Attenuation.NONE; // la distance est gérée par LecteurClient, selon le rayon du serveur
    }

    void gain(float g) { this.volume = g; }

    void couper() { stop(); }

    @Override
    public void tick() {}

    @Override
    public boolean canStartSilent() { return true; }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary sons, Sound son, boolean boucle) {
        return CompletableFuture.completedFuture(flux);
    }
}
