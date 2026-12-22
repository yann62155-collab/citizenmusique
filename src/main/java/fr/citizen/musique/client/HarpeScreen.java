package fr.citizen.musique.client;

import fr.citizen.musique.CitizenMusique;
import fr.citizen.musique.Config;
import fr.citizen.musique.HarpeBlockEntity;
import fr.citizen.musique.Morceau;
import fr.citizen.musique.Reseau;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pupitre de la harpe : coller un lien, gérer la file, régler le volume. */
public class HarpeScreen extends Screen {

    private static final int NOIR = 0xFF15110D, OR = 0xFFB8933F, OR_CLAIR = 0xFFE3C27A, ROUGE = 0xFF6E1A1A;
    private static final int PARCHEMIN = 0xFFE6D5AC, PARCHEMIN_SOMBRE = 0xFFC9B27E, ENCRE = 0xFF3B2A1A, ERREUR = 0xFFE07060;
    private static final int L = 320, H = 236, LIGNES = 5, HAUT_LIGNE = 11;

    private final BlockPos pos;
    private int x0, y0;
    private EditBox champ;
    private Button ajouter, pause, suivant, arreter, boucle, verrou;
    private String saisie = "";
    private String etat = "Colle un lien : site du royaume, YouTube, Spotify, Deezer";
    private boolean etatErreur;
    private boolean recherche;
    private int defilement;
    /** Musiques du site, gardées d'une ouverture à l'autre. */
    private static List<MoteurAudio.Piste> royaume = List.of();
    private static boolean voirRoyaume = true;
    private Button onglet;

    public HarpeScreen(BlockPos pos) {
        super(Component.literal("Harpe royale"));
        this.pos = pos;
    }

    private HarpeBlockEntity harpe() {
        return minecraft != null && minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof HarpeBlockEntity h ? h : null;
    }

    @Override
    protected void init() {
        x0 = (width - L) / 2;
        y0 = (height - H) / 2;
        champ = new EditBox(font, x0 + 10, y0 + 24, L - 96, 18, Component.literal("Lien"));
        champ.setMaxLength(300);
        champ.setValue(saisie);
        champ.setResponder(v -> { saisie = v; defilement = 0; });
        addRenderableWidget(champ);
        setInitialFocus(champ);
        ajouter = bouton("Ajouter", x0 + L - 82, y0 + 23, 72, this::ajouter);

        int by = y0 + 98;
        pause = bouton("Pause", x0 + 10, by, 58, () -> action(Reseau.PAUSE, 0));
        suivant = bouton("Suivant", x0 + 70, by, 58, () -> action(Reseau.SUIVANT, 0));
        arreter = bouton("Arrêter", x0 + 130, by, 58, () -> action(Reseau.ARRETER, 0));
        boucle = bouton("Boucle", x0 + 190, by, 58, () -> action(Reseau.BOUCLE, 0));
        verrou = bouton("Verrou", x0 + 250, by, 60, () -> action(Reseau.VERROU, 0));

        onglet = bouton("", x0 + L - 130, y0 + 120, 120, () -> { voirRoyaume = !voirRoyaume; defilement = 0; });
        chargerRoyaume();

        HarpeBlockEntity h = harpe();
        addRenderableWidget(new Reglage(x0 + 10, y0 + H - 28, 148, "Harpe", h == null ? 80 : h.volume(), v -> { }, v -> action(Reseau.VOLUME, v)));
        addRenderableWidget(new Reglage(x0 + 162, y0 + H - 28, 148, "Mon volume", Config.MON_VOLUME.get(), Config.MON_VOLUME::set, v -> Config.CLIENT_SPEC.save()));
        tick();
    }

    private Button bouton(String texte, int x, int y, int l, Runnable r) {
        return addRenderableWidget(Button.builder(Component.literal(texte), b -> r.run()).bounds(x, y, l, 20).build());
    }

    private void action(int a, int v) {
        PacketDistributor.sendToServer(new Reseau.Action(pos, a, v));
    }

    private boolean demande;

    private void chargerRoyaume() {
        String site = Config.SITE.get();
        if (demande || site.isBlank()) return;
        demande = true;
        MoteurAudio.bibliotheque(site).whenComplete((l, e) -> minecraft.execute(() -> {
            if (e != null) {
                CitizenMusique.LOG.warn("Musiques du royaume indisponibles : {}", MoteurAudio.detail(e));
                if (royaume.isEmpty()) voirRoyaume = false;
            } else {
                royaume = trier(l);
            }
        }));
    }

    private static String simple(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase();
    }

    /** Musiques du site qui correspondent au texte tapé (tout, si c'est vide ou si c'est un lien). */
    private List<MoteurAudio.Piste> pistes() {
        String q = simple(saisie.strip());
        if (q.isEmpty() || q.startsWith("http")) return royaume;
        return royaume.stream().filter(p -> simple(p.dossier() + " " + p.morceau().nom()).contains(q)).toList();
    }

    private int lignes(HarpeBlockEntity h) {
        return voirRoyaume ? pistes().size() : h.file().size();
    }

    /** Identifiant du morceau si le texte est un lien « Copier le lien » du site du royaume, sinon null. */
    private static String lienDuSite(String texte) {
        String hote = Config.SITE.get().replaceFirst("(?i)^https?://(www\\.)?", "").replaceAll("/+$", "");
        if (hote.isBlank()) return null;
        Matcher m = Pattern.compile("(?i)^(?:https?://)?(?:www\\.)?" + Pattern.quote(hote) + "/musiques/([\\w-]{11})(?:\\.mp3)?/?$").matcher(texte);
        return m.matches() ? m.group(1) : null;
    }

    /** La liste est relue à chaque fois : un morceau déposé à l'instant marche tout de suite. */
    private void ajouterLienDuSite(String id) {
        if (recherche) return;
        recherche = true;
        dire("Recherche sur le site du royaume…", false);
        MoteurAudio.bibliotheque(Config.SITE.get()).whenComplete((l, e) -> minecraft.execute(() -> {
            recherche = false;
            if (e != null) {
                dire(MoteurAudio.message(e), true);
                return;
            }
            royaume = trier(l);
            royaume.stream().filter(p -> p.morceau().id().equals(id)).findFirst().ifPresentOrElse(p -> {
                ajouterPiste(p);
                champ.setValue("");
            }, () -> dire("Ce morceau n'est plus sur le site.", true));
        }));
    }

    private static List<MoteurAudio.Piste> trier(List<MoteurAudio.Piste> l) {
        return l.stream().sorted(Comparator.comparing((MoteurAudio.Piste p) -> p.dossier().toLowerCase())
                .thenComparing(p -> p.morceau().titre().toLowerCase())).toList();
    }

    private void ajouterPiste(MoteurAudio.Piste p) {
        HarpeBlockEntity h = harpe();
        if (h == null || !h.peutPiloter(minecraft.player)) return;
        PacketDistributor.sendToServer(new Reseau.Ajouter(pos, List.of(p.morceau())));
        dire("Ajouté : " + p.morceau().nom(), false);
    }

    private void ajouter() {
        String texte = saisie.strip();
        String idSite = lienDuSite(texte);
        if (idSite != null) {
            ajouterLienDuSite(idSite);
            return;
        }
        if (!texte.isEmpty() && !texte.startsWith("http") && !pistes().isEmpty()) { // d'abord les musiques du royaume
            ajouterPiste(pistes().get(0));
            champ.setValue("");
            return;
        }
        HarpeBlockEntity h = harpe();
        if (texte.isEmpty() || recherche || h == null) return;
        recherche = true;
        dire("Recherche du morceau…", false);
        MoteurAudio.resoudre(texte, Reseau.LOT_MAX).whenComplete((l, e) -> minecraft.execute(() -> {
            recherche = false;
            if (e != null) {
                dire(MoteurAudio.message(e), true);
            } else if (l.isEmpty()) {
                dire("Aucun morceau trouvé.", true);
            } else {
                PacketDistributor.sendToServer(new Reseau.Ajouter(pos, l));
                dire(l.size() == 1 ? "Trouvé : " + l.get(0).nom() : l.size() + " morceaux trouvés", false);
                saisie = "";
                champ.setValue("");
            }
        }));
    }

    private void dire(String texte, boolean erreur) {
        etat = texte;
        etatErreur = erreur;
    }

    @Override
    public void tick() {
        HarpeBlockEntity h = harpe();
        if (h == null || minecraft.player == null || minecraft.player.distanceToSqr(pos.getCenter()) > 100) {
            onClose();
            return;
        }
        boolean ok = h.peutPiloter(minecraft.player);
        boolean joue = h.courant() != null;
        ajouter.active = ok && !recherche;
        pause.active = suivant.active = arreter.active = ok && joue;
        boucle.active = ok;
        verrou.active = h.gere(minecraft.player);
        pause.setMessage(Component.literal(h.enPause() ? "Reprendre" : "Pause"));
        boucle.setMessage(Component.literal(h.boucle() ? "Boucle ✔" : "Boucle"));
        verrou.setMessage(Component.literal(h.verrou() ? "Verrou ✔" : "Verrou"));
        onglet.setMessage(Component.literal(voirRoyaume ? "Voir la file (" + h.file().size() + ")" : "Musiques du royaume"));
        defilement = Math.max(0, Math.min(defilement, lignes(h) - LIGNES));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt);
        g.fill(x0, y0, x0 + L, y0 + H, OR);
        g.fill(x0 + 1, y0 + 1, x0 + L - 1, y0 + H - 1, NOIR);
        g.fill(x0 + 3, y0 + 3, x0 + L - 3, y0 + H - 3, OR);
        g.fill(x0 + 4, y0 + 4, x0 + L - 4, y0 + H - 4, NOIR);
        g.fill(x0 + 4, y0 + 4, x0 + L - 4, y0 + 18, ROUGE);
        g.fill(x0 + 4, y0 + 18, x0 + L - 4, y0 + 19, OR);
        parchemin(g, x0 + 10, y0 + 58, L - 20, 36);
        parchemin(g, x0 + 10, y0 + 143, L - 20, LIGNES * HAUT_LIGNE + 6);
    }

    private static void parchemin(GuiGraphics g, int x, int y, int l, int h) {
        g.fill(x - 1, y - 1, x + l + 1, y + h + 1, OR);
        g.fill(x, y, x + l, y + h, PARCHEMIN);
        g.fill(x, y + h - 2, x + l, y + h, PARCHEMIN_SOMBRE);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        g.drawCenteredString(font, title, x0 + L / 2, y0 + 7, OR_CLAIR);
        g.drawString(font, couper(etat, L - 20), x0 + 10, y0 + 46, etatErreur ? ERREUR : OR_CLAIR, false);
        HarpeBlockEntity h = harpe();
        if (h == null) return;

        Morceau m = h.courant();
        if (m == null) {
            g.drawString(font, "La harpe est silencieuse.", x0 + 16, y0 + 71, ENCRE, false);
        } else {
            long t = Math.max(0, Math.min(m.dureeMs(), h.positionEstimee()));
            g.drawString(font, couper(m.titre(), L - 32), x0 + 16, y0 + 62, ENCRE, false);
            g.drawString(font, couper(m.auteur() + "  [" + m.source() + "]", L - 120), x0 + 16, y0 + 73, 0xFF7A5A33, false);
            String temps = duree(t) + " / " + duree(m.dureeMs());
            g.drawString(font, temps, x0 + L - 16 - font.width(temps), y0 + 73, ENCRE, false);
            int bl = L - 32;
            g.fill(x0 + 16, y0 + 85, x0 + 16 + bl, y0 + 88, PARCHEMIN_SOMBRE);
            g.fill(x0 + 16, y0 + 85, x0 + 16 + (int) (bl * t / m.dureeMs()), y0 + 88, ROUGE);
        }

        g.drawString(font, voirRoyaume ? "Musiques du royaume" : "File d'attente", x0 + 10, y0 + 126, OR_CLAIR, false);
        if (voirRoyaume) {
            rendreRoyaume(g, mx, my);
            return;
        }
        List<Morceau> file = h.file();
        if (file.isEmpty()) g.drawString(font, "Aucun morceau en attente.", x0 + 16, y0 + 148, 0xFF7A5A33, false);
        for (int i = 0; i < LIGNES && i + defilement < file.size(); i++) {
            Morceau q = file.get(i + defilement);
            int y = y0 + 147 + i * HAUT_LIGNE;
            boolean survol = mx >= x0 + 10 && mx < x0 + L - 10 && my >= y - 2 && my < y - 2 + HAUT_LIGNE;
            if (survol) g.fill(x0 + 10, y - 2, x0 + L - 10, y - 2 + HAUT_LIGNE, PARCHEMIN_SOMBRE);
            g.drawString(font, couper((i + defilement + 1) + ". " + q.nom(), L - 86), x0 + 16, y, ENCRE, false);
            String d = duree(q.dureeMs());
            g.drawString(font, d, x0 + L - 34 - font.width(d), y, ENCRE, false);
            g.drawString(font, "✕", x0 + L - 24, y, ROUGE, false);
        }
    }

    private void rendreRoyaume(GuiGraphics g, int mx, int my) {
        List<MoteurAudio.Piste> l = pistes();
        if (l.isEmpty()) {
            g.drawString(font, royaume.isEmpty() ? "Aucune musique sur le site pour le moment." : "Rien dans le royaume : « Ajouter » cherche sur YouTube.",
                    x0 + 16, y0 + 148, 0xFF7A5A33, false);
        }
        for (int i = 0; i < LIGNES && i + defilement < l.size(); i++) {
            MoteurAudio.Piste p = l.get(i + defilement);
            int y = y0 + 147 + i * HAUT_LIGNE;
            if (surLigne(mx, my, i)) g.fill(x0 + 10, y - 2, x0 + L - 10, y - 2 + HAUT_LIGNE, PARCHEMIN_SOMBRE);
            String d = duree(p.morceau().dureeMs());
            String dossier = couper(p.dossier(), 70);
            g.drawString(font, dossier, x0 + 16, y, ROUGE, false);
            g.drawString(font, couper(p.morceau().nom(), L - 150), x0 + 92, y, ENCRE, false);
            g.drawString(font, d, x0 + L - 16 - font.width(d), y, ENCRE, false);
        }
    }

    private boolean surLigne(double mx, double my, int i) {
        int y = y0 + 145 + i * HAUT_LIGNE;
        return mx >= x0 + 10 && mx < x0 + L - 10 && my >= y && my < y + HAUT_LIGNE;
    }

    private String couper(String s, int l) {
        return font.width(s) <= l ? s : font.plainSubstrByWidth(s, l - font.width("…")) + "…";
    }

    private static String duree(long ms) {
        long s = ms / 1000;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int b) {
        HarpeBlockEntity h = harpe();
        if (b == 0 && h != null && voirRoyaume) {
            List<MoteurAudio.Piste> l = pistes();
            for (int i = 0; i < LIGNES && i + defilement < l.size(); i++) {
                if (surLigne(mx, my, i)) {
                    ajouterPiste(l.get(i + defilement));
                    return true;
                }
            }
        }
        if (b == 0 && h != null && !voirRoyaume && mx >= x0 + L - 30 && mx < x0 + L - 10 && my >= y0 + 145 && my < y0 + 145 + LIGNES * HAUT_LIGNE) {
            int i = (int) ((my - y0 - 145) / HAUT_LIGNE) + defilement;
            if (i < h.file().size()) {
                action(Reseau.RETIRER, i);
                return true;
            }
        }
        return super.mouseClicked(mx, my, b);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        HarpeBlockEntity h = harpe();
        if (h != null && lignes(h) > LIGNES) {
            defilement = Math.max(0, Math.min(lignes(h) - LIGNES, defilement - (int) Math.signum(dy)));
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean keyPressed(int touche, int scan, int mods) {
        if (champ.isFocused() && ajouter.active && (touche == GLFW.GLFW_KEY_ENTER || touche == GLFW.GLFW_KEY_KP_ENTER)) {
            ajouter();
            return true;
        }
        return super.keyPressed(touche, scan, mods);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** Curseur 0-100 %, qui n'envoie la valeur qu'au relâchement. */
    private static final class Reglage extends AbstractSliderButton {
        private final String nom;
        private final IntConsumer direct, fin;

        Reglage(int x, int y, int l, String nom, int valeur, IntConsumer direct, IntConsumer fin) {
            super(x, y, l, 20, Component.empty(), valeur / 100.0);
            this.nom = nom;
            this.direct = direct;
            this.fin = fin;
            updateMessage();
        }

        private int pourcent() { return (int) Math.round(value * 100); }

        @Override
        protected void updateMessage() { setMessage(Component.literal(nom + " : " + pourcent() + " %")); }

        @Override
        protected void applyValue() { direct.accept(pourcent()); }

        @Override
        public void onRelease(double mx, double my) {
            super.onRelease(mx, my);
            fin.accept(pourcent());
        }
    }
}
