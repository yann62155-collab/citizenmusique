package fr.citizen.musique.moteur;

import com.sedmelluq.discord.lavaplayer.format.StandardAudioDataFormats;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayer;
import com.sedmelluq.discord.lavaplayer.player.AudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.DefaultAudioPlayerManager;
import com.sedmelluq.discord.lavaplayer.player.event.AudioEventAdapter;
import com.sedmelluq.discord.lavaplayer.tools.FriendlyException;
import com.sedmelluq.discord.lavaplayer.track.AudioItem;
import com.sedmelluq.discord.lavaplayer.track.AudioPlaylist;
import com.sedmelluq.discord.lavaplayer.track.AudioReference;
import com.sedmelluq.discord.lavaplayer.track.AudioTrack;
import com.sedmelluq.discord.lavaplayer.track.AudioTrackEndReason;
import com.sedmelluq.discord.lavaplayer.track.playback.AudioFrame;
import com.sedmelluq.discord.lavaplayer.source.http.HttpAudioSourceManager;
import dev.lavalink.youtube.YoutubeAudioSourceManager;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Moteur audio, chargé à part du jeu. Deux opérations :
 * <ul>
 *   <li>« resoudre »(texte, max) → liste de {id, titre, auteur, duréeMs, source}</li>
 *   <li>« bibliotheque »(site) → liste de {id, titre, artiste, duréeMs, dossier} déposée sur le site du royaume</li>
 *   <li>« ouvrirSite »(adresse, débutMs) → même flux que « ouvrir », pour un MP3 du site</li>
 *   <li>« ouvrir »(id, débutMs) → flux PCM mono 48 kHz 16 bits petit-boutiste, non bloquant</li>
 * </ul>
 * Spotify et Deezer protègent leur son : on y lit seulement titre et artiste,
 * puis on joue le même morceau depuis YouTube.
 */
public final class Moteur implements BiFunction<String, Object[], Object> {

    private static final Pattern YT_VIDEO = Pattern.compile("(?:youtube\\.com/(?:watch\\?(?:[^#]*&)?v=|shorts/|live/|embed/)|youtu\\.be/)([\\w-]{11})");
    private static final Pattern YT_LISTE = Pattern.compile("youtube\\.com/playlist\\?(?:[^#]*&)?list=([\\w-]+)");
    private static final Pattern SPOTIFY = Pattern.compile("open\\.spotify\\.com/(?:intl-[\\w-]+/)?(?:embed/)?(track|album|playlist)/(\\w+)");
    private static final Pattern DEEZER = Pattern.compile("deezer\\.com/(?:[a-z]{2}(?:-[a-z]{2})?/)?(track|album|playlist)/(\\d+)");
    private static final Pattern COURT = Pattern.compile("^https://(?:spotify\\.link|spotify\\.app\\.link|link\\.deezer\\.com|deezer\\.page\\.link|dzr\\.page\\.link)/\\S+$");
    private static final Pattern DONNEES = Pattern.compile("<script id=\"__NEXT_DATA__\"[^>]*>(.*?)</script>", Pattern.DOTALL);
    private static final String NAVIGATEUR = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36";

    private record Fiche(String titre, String artiste, long dureeMs) {}

    private final AudioPlayerManager lecteurs = new DefaultAudioPlayerManager();
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
    private final ExecutorService recherches = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "CitizenMusique-recherche");
        t.setDaemon(true);
        t.setContextClassLoader(Moteur.class.getClassLoader());
        return t;
    });

    public Moteur() {
        lecteurs.getConfiguration().setOutputFormat(StandardAudioDataFormats.DISCORD_PCM_S16_LE);
        lecteurs.setFrameBufferDuration(8000);
        lecteurs.setPlayerCleanupThreshold(120_000);
        lecteurs.registerSourceManager(new YoutubeAudioSourceManager());
        lecteurs.registerSourceManager(new HttpAudioSourceManager());
    }

    @Override
    public Object apply(String operation, Object[] a) {
        Thread fil = Thread.currentThread();
        ClassLoader avant = fil.getContextClassLoader();
        fil.setContextClassLoader(Moteur.class.getClassLoader());
        try {
            return switch (operation) {
                case "resoudre" -> resoudre((String) a[0], (Integer) a[1]);
                case "bibliotheque" -> bibliotheque((String) a[0]);
                case "ouvrirSite" -> ouvrirSite((String) a[0], (Long) a[1]);
                case "ouvrir" -> ouvrir((String) a[0], (Long) a[1]);
                default -> throw new IllegalArgumentException(operation);
            };
        } catch (FriendlyException e) {
            throw new IllegalStateException(francais(e), e);
        } catch (IOException e) {
            throw new IllegalStateException("Le site de musique ne répond pas\n" + e, e);
        } catch (InterruptedException e) {
            fil.interrupt();
            throw new IllegalStateException("Recherche interrompue", e);
        } finally {
            fil.setContextClassLoader(avant);
        }
    }

    private static String francais(FriendlyException e) {
        StringBuilder d = new StringBuilder(String.valueOf(e.getMessage()));
        for (Throwable c = e.getCause(); c != null; c = c.getCause()) d.append("\n  cause : ").append(c);
        return court(d.toString()) + "\n" + d;
    }

    /** Première ligne lisible par le joueur ; le texte d'origine suit pour le journal. */
    private static String court(String m) {
        String b = m.toLowerCase();
        if (b.contains("sign in") || b.contains("requires login") || b.contains("not a bot")) return "YouTube refuse la lecture pour le moment";
        if (b.contains("age verification") || b.contains("age-restricted")) return "Morceau soumis à une limite d'âge";
        if (b.contains("unavailable") || b.contains("private") || b.contains("not available")) return "Morceau indisponible";
        return "Lecture impossible";
    }

    // ------------------------------------------------------------------ liens

    private List<Object[]> resoudre(String texte, int max) throws IOException, InterruptedException {
        texte = texte.strip();
        if (COURT.matcher(texte).matches()) texte = suivre(texte);

        Matcher m = YT_VIDEO.matcher(texte);
        if (m.find()) return pistes(charger(m.group(1)), "YouTube", max);
        m = YT_LISTE.matcher(texte);
        if (m.find()) return pistes(charger("https://www.youtube.com/playlist?list=" + m.group(1)), "YouTube", max);
        m = SPOTIFY.matcher(texte);
        if (m.find()) return equivalents(spotify(m.group(1), m.group(2)), "Spotify", max);
        m = DEEZER.matcher(texte);
        if (m.find()) return equivalents(deezer(m.group(1), m.group(2)), "Deezer", max);
        if (texte.matches("(?i)^(https?://|www\\.).*")) {
            throw new IllegalStateException("Lien non reconnu : YouTube, Spotify ou Deezer uniquement");
        }
        Object[] trouve = chercher(new Fiche(texte, "", 0), "YouTube");
        return trouve == null ? List.of() : java.util.Collections.singletonList(trouve);
    }

    private AudioItem charger(String identifiant) {
        return lecteurs.loadItemSync(new AudioReference(identifiant, null));
    }

    private static List<Object[]> pistes(AudioItem item, String source, int max) {
        List<Object[]> l = new ArrayList<>();
        List<AudioTrack> t = item instanceof AudioTrack un ? List.of(un) : item instanceof AudioPlaylist p ? p.getTracks() : List.of();
        for (AudioTrack p : t) {
            if (p.getInfo().isStream) {
                if (t.size() == 1) throw new IllegalStateException("Les directs ne sont pas pris en charge");
                continue;
            }
            if (l.size() < max) l.add(piste(p, source));
        }
        return l;
    }

    private static Object[] piste(AudioTrack p, String source) {
        var i = p.getInfo();
        return new Object[]{i.identifier, i.title, i.author, (int) Math.min(Integer.MAX_VALUE, i.length), source};
    }

    /** Cherche chaque morceau sur YouTube, en gardant l'ordre de la playlist. */
    private List<Object[]> equivalents(List<Fiche> fiches, String source, int max) throws InterruptedException {
        List<Future<Object[]>> taches = new ArrayList<>();
        for (Fiche f : fiches.subList(0, Math.min(max, fiches.size()))) taches.add(recherches.submit(() -> chercher(f, source)));
        List<Object[]> l = new ArrayList<>();
        for (Future<Object[]> t : taches) {
            try {
                Object[] r = t.get();
                if (r != null) l.add(r);
            } catch (java.util.concurrent.ExecutionException e) {
                if (taches.size() == 1 && e.getCause() instanceof FriendlyException f) throw f;
            }
        }
        return l;
    }

    private Object[] chercher(Fiche f, String source) {
        String q = (f.artiste + " " + f.titre).strip();
        AudioTrack mieux = null;
        for (String prefixe : new String[]{YoutubeAudioSourceManager.MUSIC_SEARCH_PREFIX, YoutubeAudioSourceManager.SEARCH_PREFIX}) {
            AudioItem item;
            try {
                item = charger(prefixe + q);
            } catch (FriendlyException e) {
                if (prefixe.equals(YoutubeAudioSourceManager.SEARCH_PREFIX) && mieux == null) throw e;
                continue;
            }
            if (!(item instanceof AudioPlaylist p)) continue;
            int rang = 0;
            for (AudioTrack t : p.getTracks()) {
                if (t.getInfo().isStream) continue;
                if (mieux == null) mieux = t;
                // Même durée que l'original : c'est la bonne version, pas un remix ou un concert.
                if (f.dureeMs == 0 || Math.abs(t.getInfo().length - f.dureeMs) < 5000) return fiche(t, f, source);
                if (++rang >= 6) break;
            }
        }
        return mieux == null ? null : fiche(mieux, f, source);
    }

    private static Object[] fiche(AudioTrack t, Fiche f, String source) {
        Object[] p = piste(t, source);
        if (!f.artiste.isEmpty()) { p[1] = f.titre; p[2] = f.artiste; }
        return p;
    }

    // ------------------------------------------------------------------ Spotify et Deezer (titres seulement)

    private HttpResponse<String> page(String url) throws IOException, InterruptedException {
        HttpRequest r = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                .header("User-Agent", NAVIGATEUR).header("Accept-Language", "fr,en;q=0.8").build();
        return http.send(r, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String suivre(String court) throws IOException, InterruptedException {
        HttpResponse<String> r = page(court);
        String fin = r.uri().toString();
        if (SPOTIFY.matcher(fin).find() || DEEZER.matcher(fin).find()) return fin;
        Matcher s = SPOTIFY.matcher(r.body());
        if (s.find()) return "https://" + s.group();
        Matcher d = DEEZER.matcher(r.body());
        return d.find() ? "https://www." + d.group() : fin;
    }

    private List<Fiche> deezer(String genre, String id) throws IOException, InterruptedException {
        JSONObject o = new JSONObject(page("https://api.deezer.com/" + genre + "/" + id).body());
        if (o.has("error")) throw new IllegalStateException("Introuvable sur Deezer (lien privé ou supprimé)");
        List<Fiche> l = new ArrayList<>();
        if (genre.equals("track")) {
            l.add(ficheDeezer(o));
        } else {
            JSONArray t = o.getJSONObject("tracks").getJSONArray("data");
            for (int i = 0; i < t.length(); i++) l.add(ficheDeezer(t.getJSONObject(i)));
        }
        return l;
    }

    private static Fiche ficheDeezer(JSONObject t) {
        JSONObject artiste = t.optJSONObject("artist");
        return new Fiche(t.getString("title"), artiste == null ? "" : artiste.optString("name"), t.optLong("duration") * 1000);
    }

    private List<Fiche> spotify(String genre, String id) throws IOException, InterruptedException {
        List<Fiche> l = new ArrayList<>();
        Matcher m = DONNEES.matcher(page("https://open.spotify.com/embed/" + genre + "/" + id).body());
        if (m.find()) {
            Object e = new JSONObject(m.group(1)).optQuery("/props/pageProps/state/data/entity");
            if (e instanceof JSONObject o) {
                JSONArray liste = o.optJSONArray("trackList");
                if (!genre.equals("track") && liste != null) {
                    for (int i = 0; i < liste.length(); i++) {
                        JSONObject t = liste.getJSONObject(i);
                        l.add(new Fiche(t.optString("title"), t.optString("subtitle").replace('\u00a0', ' '), t.optLong("duration")));
                    }
                } else {
                    JSONArray a = o.optJSONArray("artists");
                    String artiste = a == null || a.isEmpty() ? "" : a.getJSONObject(0).optString("name");
                    String titre = o.optString("title", o.optString("name"));
                    if (!titre.isEmpty()) l.add(new Fiche(titre, artiste, o.optLong("duration")));
                }
            }
        }
        if (l.isEmpty() && genre.equals("track")) { // secours : titre seul
            String url = URLEncoder.encode("https://open.spotify.com/track/" + id, StandardCharsets.UTF_8);
            HttpResponse<String> r = page("https://open.spotify.com/oembed?url=" + url);
            if (r.statusCode() == 200) l.add(new Fiche(new JSONObject(r.body()).getString("title"), "", 0));
        }
        if (l.isEmpty()) throw new IllegalStateException("Introuvable sur Spotify (lien privé ou supprimé)");
        return l;
    }

    // ------------------------------------------------------------------ site du royaume

    private List<Object[]> bibliotheque(String site) throws IOException, InterruptedException {
        HttpResponse<String> r = page(site + "/api/musiques.php");
        if (r.statusCode() != 200) throw new IllegalStateException("Le site du royaume ne répond pas\nHTTP " + r.statusCode());
        List<Object[]> l = new ArrayList<>();
        JSONArray t;
        try {
            t = new JSONObject(r.body()).getJSONArray("morceaux");
        } catch (org.json.JSONException e) {
            throw new IllegalStateException("La page des musiques n'est pas encore sur le site\n" + e.getMessage());
        }
        for (int i = 0; i < t.length(); i++) {
            JSONObject m = t.getJSONObject(i);
            l.add(new Object[]{m.getString("id"), m.getString("titre"), m.optString("artiste"), (int) m.optLong("duree"), m.optString("dossier", "Divers")});
        }
        return l;
    }

    private InputStream ouvrirSite(String adresse, long debutMs) {
        if (!(charger(adresse) instanceof AudioTrack piste)) throw new IllegalStateException("Musique introuvable sur le site\n" + adresse);
        return lancer(piste, debutMs);
    }

    // ------------------------------------------------------------------ lecture

    private InputStream ouvrir(String id, long debutMs) {
        if (!id.matches("[\\w-]{11}")) throw new IllegalStateException("Identifiant invalide");
        if (!(charger(id) instanceof AudioTrack piste)) throw new IllegalStateException("Morceau introuvable");
        return lancer(piste, debutMs);
    }

    private InputStream lancer(AudioTrack piste, long debutMs) {
        if (debutMs > 0) piste.setPosition(debutMs);
        AudioPlayer lecteur = lecteurs.createPlayer();
        Flux f = new Flux(lecteur);
        lecteur.addListener(f.ecoute);
        lecteur.playTrack(piste);
        return f;
    }

    /** read : -1 = fin du morceau, 0 = pas encore décodé, exception = lecture impossible. */
    private static final class Flux extends InputStream {
        private final AudioPlayer lecteur;
        private volatile boolean fini;
        private volatile String erreur;
        private byte[] reste = new byte[0];
        private int lu;

        final AudioEventAdapter ecoute = new AudioEventAdapter() {
            @Override
            public void onTrackEnd(AudioPlayer p, AudioTrack t, AudioTrackEndReason raison) {
                if (raison == AudioTrackEndReason.LOAD_FAILED && erreur == null) erreur = "Lecture refusée par YouTube";
                fini = true;
            }

            @Override
            public void onTrackException(AudioPlayer p, AudioTrack t, FriendlyException e) {
                erreur = francais(e);
            }

            @Override
            public void onTrackStuck(AudioPlayer p, AudioTrack t, long seuil) {
                erreur = "Le chargement du morceau est bloqué";
            }
        };

        Flux(AudioPlayer lecteur) { this.lecteur = lecteur; }

        @Override
        public int read() { throw new UnsupportedOperationException(); }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = 0;
            while (n < len) {
                if (lu == reste.length) {
                    AudioFrame t = lecteur.provide();
                    if (t == null) break;
                    reste = mono(t.getData());
                    lu = 0;
                }
                int k = Math.min(len - n, reste.length - lu);
                System.arraycopy(reste, lu, b, off + n, k);
                n += k;
                lu += k;
            }
            if (n > 0) return n;
            if (erreur != null) throw new IOException(erreur);
            return fini ? -1 : 0;
        }

        private static byte[] mono(byte[] s) {
            byte[] m = new byte[s.length / 2];
            for (int i = 0; i + 3 < s.length; i += 4) {
                int g = (short) ((s[i] & 0xFF) | (s[i + 1] << 8)), d = (short) ((s[i + 2] & 0xFF) | (s[i + 3] << 8));
                int v = (g + d) / 2;
                m[i / 2] = (byte) v;
                m[i / 2 + 1] = (byte) (v >> 8);
            }
            return m;
        }

        @Override
        public void close() { lecteur.destroy(); }
    }
}
