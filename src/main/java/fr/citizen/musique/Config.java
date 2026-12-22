package fr.citizen.musique;

import net.neoforged.neoforge.common.ModConfigSpec;

public final class Config {

    private Config() {}

    public static final ModConfigSpec SERVEUR_SPEC;
    public static final ModConfigSpec.IntValue RAYON;
    public static final ModConfigSpec.IntValue FILE_MAX;
    public static final ModConfigSpec.IntValue DUREE_MAX;
    public static final ModConfigSpec.BooleanValue RESERVE_STAFF;
    public static final ModConfigSpec.ConfigValue<String> SITE;

    public static final ModConfigSpec CLIENT_SPEC;
    public static final ModConfigSpec.IntValue MON_VOLUME;

    static {
        ModConfigSpec.Builder s = new ModConfigSpec.Builder();
        RAYON = s.comment("Distance (en blocs) à laquelle on entend une harpe.").defineInRange("rayon", 32, 4, 128);
        FILE_MAX = s.comment("Nombre maximum de morceaux en attente par harpe.").defineInRange("file_max", 30, 1, 100);
        DUREE_MAX = s.comment("Durée maximum d'un morceau, en minutes.").defineInRange("duree_max_minutes", 15, 1, 180);
        RESERVE_STAFF = s.comment("Si vrai, seul le staff (niveau 2) peut piloter les harpes.").define("reserve_staff", false);
        SITE = s.comment("Site où sont déposées les musiques du royaume (page /staff/musique/). Vide = désactivé.").define("site", "https://citizenrp.fr");
        SERVEUR_SPEC = s.build();

        ModConfigSpec.Builder c = new ModConfigSpec.Builder();
        MON_VOLUME = c.comment("Volume personnel des harpes (0 = rien n'est joué ni téléchargé).").defineInRange("mon_volume", 100, 0, 100);
        CLIENT_SPEC = c.build();
    }
}
