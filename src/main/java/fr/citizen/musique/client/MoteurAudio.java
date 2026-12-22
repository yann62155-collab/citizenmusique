package fr.citizen.musique.client;

import fr.citizen.musique.CitizenMusique;
import fr.citizen.musique.Morceau;
import net.neoforged.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;

/**
 * Charge le moteur audio dans un espace de classes isolé : ses bibliothèques (http, json, décodeurs)
 * ne se mélangent jamais à celles de Minecraft ou des autres mods.
 */
final class MoteurAudio {

    private MoteurAudio() {}

    private static final ExecutorService TRAVAIL = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "CitizenMusique");
        t.setDaemon(true);
        return t;
    });

    private static CompletableFuture<BiFunction<String, Object[], Object>> moteur;

    /** Démarre le moteur en arrière-plan ; réessaie au prochain appel en cas d'échec. */
    static synchronized CompletableFuture<BiFunction<String, Object[], Object>> preparer() {
        if (moteur == null || moteur.isCompletedExceptionally()) {
            moteur = CompletableFuture.supplyAsync(MoteurAudio::charger, TRAVAIL);
        }
        return moteur;
    }

    static CompletableFuture<List<Morceau>> resoudre(String texte, int max) {
        return preparer().thenApplyAsync(m -> {
            List<Morceau> l = new ArrayList<>();
            for (Object o : (List<?>) m.apply("resoudre", new Object[]{texte, max})) {
                Object[] c = (Object[]) o;
                l.add(Morceau.de((String) c[0], (String) c[1], (String) c[2], (Integer) c[3], (String) c[4]));
            }
            return l;
        }, TRAVAIL);
    }

    /** Musiques déposées sur le site : {id, titre, artiste, durée, dossier}. */
    static CompletableFuture<List<Piste>> bibliotheque(String site) {
        return preparer().thenApplyAsync(m -> {
            List<Piste> l = new ArrayList<>();
            for (Object o : (List<?>) m.apply("bibliotheque", new Object[]{site})) {
                Object[] c = (Object[]) o;
                l.add(new Piste((String) c[4], Morceau.de((String) c[0], (String) c[1], (String) c[2], (Integer) c[3], Morceau.ROYAUME)));
            }
            return l;
        }, TRAVAIL);
    }

    record Piste(String dossier, Morceau morceau) {}

    /** Ouvre un morceau : flux PCM mono 48 kHz 16 bits, non bloquant (0 octet = pas encore prêt). */
    static CompletableFuture<InputStream> ouvrir(Morceau morceau, String site, long debutMs) {
        String cible = morceau.duRoyaume() ? site + "/musiques/" + morceau.id() + ".mp3" : morceau.id();
        return preparer().thenApplyAsync(m -> (InputStream) m.apply(morceau.duRoyaume() ? "ouvrirSite" : "ouvrir", new Object[]{cible, debutMs}), TRAVAIL);
    }

    static void enFond(Runnable r) {
        TRAVAIL.execute(r);
    }

    /** Message court pour le joueur (première ligne) ; le détail complet part dans le journal. */
    static String message(Throwable e) {
        return detail(e).lines().findFirst().orElse("Erreur inconnue");
    }

    static String detail(Throwable e) {
        Throwable c = e;
        while (c.getCause() != null && (c instanceof java.util.concurrent.CompletionException || c.getMessage() == null)) c = c.getCause();
        return c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage();
    }

    @SuppressWarnings("unchecked")
    private static BiFunction<String, Object[], Object> charger() {
        try {
            Path dossier = FMLPaths.GAMEDIR.get().resolve("citizenmusique").resolve("moteur");
            Files.createDirectories(dossier);
            List<URL> urls = new ArrayList<>();
            String index;
            try (InputStream in = ressource("index.txt")) {
                index = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
            for (String ligne : index.split("\n")) {
                if (ligne.isBlank()) continue;
                int e = ligne.indexOf(' ');
                long taille = Long.parseLong(ligne.substring(0, e));
                String nom = ligne.substring(e + 1).strip();
                // La taille fait partie du nom : une mise à jour n'écrase jamais un fichier déjà ouvert.
                Path cible = dossier.resolve(taille + "-" + nom);
                if (!Files.exists(cible) || Files.size(cible) != taille) {
                    Path tmp = Files.createTempFile(dossier, "tmp", ".jar");
                    try (InputStream in = ressource(nom)) {
                        Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                    }
                    Files.move(tmp, cible, StandardCopyOption.REPLACE_EXISTING);
                }
                urls.add(cible.toUri().toURL());
            }
            URLClassLoader isole = new URLClassLoader("citizenmusique-moteur", urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
            Object m = isole.loadClass("fr.citizen.musique.moteur.Moteur").getConstructor().newInstance();
            CitizenMusique.LOG.info("Moteur audio prêt ({} bibliothèques).", urls.size());
            return (BiFunction<String, Object[], Object>) m;
        } catch (Throwable e) {
            CitizenMusique.LOG.error("Moteur audio indisponible", e);
            throw new IllegalStateException("Moteur audio indisponible (voir les logs)", e);
        }
    }

    private static InputStream ressource(String nom) throws IOException {
        InputStream in = MoteurAudio.class.getResourceAsStream("/moteur/" + nom);
        if (in == null) throw new IOException("Fichier absent du mod : " + nom);
        return in;
    }
}
