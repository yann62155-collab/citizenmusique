package fr.citizen.musique;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.regex.Pattern;

/**
 * Un morceau de la file. Seul un identifiant de 11 caractères circule (YouTube ou site du royaume) :
 * une harpe ne peut donc jamais faire ouvrir une adresse quelconque aux autres joueurs.
 */
public record Morceau(String id, String titre, String auteur, int dureeMs, String source) {

    /** Source des morceaux déposés sur le site du royaume. */
    public static final String ROYAUME = "Royaume";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{11}");

    public static final StreamCodec<ByteBuf, Morceau> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(11), Morceau::id,
            ByteBufCodecs.stringUtf8(120), Morceau::titre,
            ByteBufCodecs.stringUtf8(80), Morceau::auteur,
            ByteBufCodecs.VAR_INT, Morceau::dureeMs,
            ByteBufCodecs.stringUtf8(12), Morceau::source,
            Morceau::new);

    public static Morceau de(String id, String titre, String auteur, int dureeMs, String source) {
        return new Morceau(id, propre(titre, 120), propre(auteur, 80), dureeMs, propre(source, 12));
    }

    private static String propre(String s, int max) {
        String p = s == null ? "" : s.replaceAll("[\\p{Cntrl}§]", " ").strip();
        return p.length() > max ? p.substring(0, max) : p;
    }

    /** Copie nettoyée, ou null si le morceau envoyé par le joueur n'est pas acceptable. */
    public Morceau verifie(int dureeMaxMs) {
        if (!ID.matcher(id).matches() || dureeMs < 1000 || dureeMs > dureeMaxMs) return null;
        return de(id, titre, auteur, dureeMs, source);
    }

    public CompoundTag versTag() {
        CompoundTag t = new CompoundTag();
        t.putString("id", id);
        t.putString("titre", titre);
        t.putString("auteur", auteur);
        t.putInt("duree", dureeMs);
        t.putString("source", source);
        return t;
    }

    public static Morceau depuisTag(CompoundTag t) {
        return new Morceau(t.getString("id"), t.getString("titre"), t.getString("auteur"), t.getInt("duree"), t.getString("source"));
    }

    public boolean duRoyaume() { return ROYAUME.equals(source); }

    public String nom() {
        return auteur.isEmpty() ? titre : titre + " — " + auteur;
    }
}
