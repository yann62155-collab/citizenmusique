import java.io.File;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiFunction;

/** Essai du moteur audio hors du jeu, chargé exactement comme chez le joueur : java outils/Essai.java build/moteur/moteur */
public class Essai {
    @SuppressWarnings("unchecked")
    public static void main(String[] a) throws Exception {
        URL[] urls = Arrays.stream(new File(a[0]).listFiles((d, n) -> n.endsWith(".jar"))).map(f -> {
            try { return f.toURI().toURL(); } catch (Exception e) { throw new RuntimeException(e); }
        }).toArray(URL[]::new);
        var isole = new URLClassLoader("moteur", urls, ClassLoader.getPlatformClassLoader());
        var m = (BiFunction<String, Object[], Object>) isole.loadClass("fr.citizen.musique.moteur.Moteur").getConstructor().newInstance();
        System.out.println("Moteur chargé, " + urls.length + " bibliothèques");
        int echecs = 0;
        String id = "dQw4w9WgXcQ";
        for (String q : new String[]{"https://www.youtube.com/watch?v=dQw4w9WgXcQ", "https://www.deezer.com/fr/track/3135556",
                "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT", "greensleeves harpe celtique"}) {
            try {
                var l = (List<Object[]>) m.apply("resoudre", new Object[]{q, 3});
                System.out.println(q + " -> " + (l.isEmpty() ? "rien" : Arrays.toString(l.get(0))));
                if (l.isEmpty()) echecs++;
            } catch (Throwable e) {
                echecs++;
                System.out.println(q + " -> ÉCHEC " + e);
            }
        }
        try (InputStream in = (InputStream) m.apply("ouvrir", new Object[]{id, 30_000L})) {
            byte[] b = new byte[9600];
            long total = 0, somme = 0, t0 = System.currentTimeMillis();
            while (total < 5 * 96_000 && System.currentTimeMillis() - t0 < 30_000) {
                int n = in.read(b, 0, b.length);
                if (n < 0) break;
                if (n == 0) { Thread.sleep(20); continue; }
                for (int i = 0; i + 1 < n; i += 2) somme += Math.abs((short) ((b[i] & 0xFF) | (b[i + 1] << 8)));
                total += n;
            }
            System.out.println("Lecture : " + total / 96 + " ms décodées en " + (System.currentTimeMillis() - t0) + " ms, niveau moyen " + (total == 0 ? 0 : somme / (total / 2)));
            if (total == 0) echecs++;
        } catch (Throwable e) {
            echecs++;
            System.out.println("Lecture -> ÉCHEC " + e);
        }
        System.exit(echecs == 0 ? 0 : 1);
    }
}
