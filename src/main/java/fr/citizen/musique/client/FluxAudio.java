package fr.citizen.musique.client;

import net.minecraft.client.sounds.AudioStream;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/** Tampon entre le moteur audio et le moteur sonore de Minecraft. Mono : le son vient bien de la harpe. */
final class FluxAudio implements AudioStream {

    static final int OCTETS_PAR_MS = 48 * 2;
    /** Minecraft garde 4 morceaux de cette durée en attente. */
    static final int BLOC_MS = 500;
    private static final AudioFormat FORMAT = new AudioFormat(48000F, 16, 1, true, false);

    private final InputStream source;
    private final byte[] anneau = new byte[6000 * OCTETS_PAR_MS];
    private final byte[] lot = new byte[1920 * 5];
    private int tete;
    private int rempli;
    private long positionOctets;
    private boolean fin;
    private boolean ferme;
    private String erreur;

    FluxAudio(InputStream source, long debutMs) {
        this.source = source;
        this.positionOctets = debutMs * OCTETS_PAR_MS;
    }

    /** Récupère sans attendre ce que le moteur a déjà décodé. */
    synchronized void remplir() {
        if (fin || ferme) return;
        try {
            while (anneau.length - rempli >= lot.length) {
                int n = source.read(lot, 0, lot.length);
                if (n < 0) { fin = true; return; }
                if (n == 0) return;
                int queue = (tete + rempli) % anneau.length;
                int un = Math.min(n, anneau.length - queue);
                System.arraycopy(lot, 0, anneau, queue, un);
                System.arraycopy(lot, un, anneau, 0, n - un);
                rempli += n;
            }
        } catch (IOException e) {
            erreur = e.getMessage();
            fin = true;
        }
    }

    synchronized int disponibleMs() { return rempli / OCTETS_PAR_MS; }
    synchronized long positionMs() { return positionOctets / OCTETS_PAR_MS; }
    synchronized boolean termine() { return fin && rempli == 0; }
    synchronized boolean finRecue() { return fin; }
    synchronized String erreur() { return erreur; }

    /** Avance dans le morceau pour rattraper l'horloge de la harpe. */
    synchronized void sauter(long ms) {
        int n = (int) Math.min(rempli, ms * OCTETS_PAR_MS);
        tete = (tete + n) % anneau.length;
        rempli -= n;
        positionOctets += n;
    }

    @Override
    public AudioFormat getFormat() { return FORMAT; }

    /** Appelé par le fil sonore de Minecraft. Un trou de réseau donne un court silence, pas un arrêt. */
    @Override
    public synchronized ByteBuffer read(int taille) {
        remplir();
        if (ferme || (fin && rempli == 0)) return null;
        if (rempli == 0) return BufferUtils.createByteBuffer(200 * OCTETS_PAR_MS);
        int n = Math.min(rempli, BLOC_MS * OCTETS_PAR_MS) & ~1;
        ByteBuffer b = BufferUtils.createByteBuffer(n);
        int un = Math.min(n, anneau.length - tete);
        b.put(anneau, tete, un).put(anneau, 0, n - un).flip();
        tete = (tete + n) % anneau.length;
        rempli -= n;
        positionOctets += n;
        return b;
    }

    @Override
    public void close() {
        synchronized (this) {
            if (ferme) return;
            ferme = true;
        }
        MoteurAudio.enFond(() -> {
            try {
                source.close();
            } catch (IOException ignored) {
            }
        });
    }
}
