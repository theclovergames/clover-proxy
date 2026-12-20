package fr.clovergames.proxy;

import java.io.InputStream;
import java.util.Set;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import net.md_5.bungee.chat.ComponentSerializer;

final class CloverProxyCheck {
    public static void main(String[] args) throws Exception {
        check(CloverProxy.legacy("&a&lA").equals("§a§lA"), "codes &");
        check(CloverProxy.legacy("&#FF4D4D❤").equals("§x§F§F§4§D§4§D❤"), "couleur hexadécimale");
        String gradient = CloverProxy.legacy("%gradient#000000#FFFFFF%&lab%gradient%");
        check(gradient.equals("§x§0§0§0§0§0§0§la§x§f§f§f§f§f§f§lb"), "dégradé " + gradient);

        Configuration config;
        try (InputStream in = CloverProxy.class.getResourceAsStream("/config.yml")) {
            config = ConfigurationProvider.getProvider(YamlConfiguration.class).load(in);
        }
        CloverProxy.Motd motd = CloverProxy.parse(config);
        check(motd.hover().length == 4 && motd.hover()[1].getName().contains("dsc.clovergames.fr"), "survol");
        String json = ComponentSerializer.toString(CloverProxy.withSprites(motd.description().duplicate(), motd.sprites()));
        check(json.split("item/snowball", -1).length - 1 == 2, "deux sprites " + json);
        check(json.contains("Joyeuses") || json.contains("\"J\""), "texte conservé");
        check(!ComponentSerializer.toString(motd.description()).contains("snowball"), "description d'origine intacte");
        check(motd.displayName("bedwars").equals("Le BedWars") && motd.displayName("creatif").equals("Le Créatif")
                && motd.displayName("inconnu").equals("Inconnu"), "noms affichés");
        check(motd.fallback().equals("lobby") && motd.serverMessage().contains("{server}"), "réglages de maintenance");
        String kick = ComponentSerializer.toString(CloverProxy.withSprites(motd.kick().duplicate(), motd.sprites()));
        check(kick.contains("maintenance") && kick.split("warning_button", -1).length - 1 == 2, "message de déconnexion " + kick);

        Set<String> down = Set.of("bedwars");
        check(Maintenance.route("lobby", true, true, down, "lobby") instanceof Maintenance.Disconnect, "réseau fermé");
        check(Maintenance.route("practice", false, true, down, "lobby") instanceof Maintenance.Allow, "déjà connecté pendant la fermeture");
        check(Maintenance.route("practice", false, false, down, "lobby") instanceof Maintenance.Allow, "serveur ouvert");
        check(Maintenance.route("bedwars", false, false, down, "lobby") instanceof Maintenance.Refuse, "changement refusé");
        check(Maintenance.route("bedwars", true, false, down, "lobby").equals(new Maintenance.Redirect("lobby")), "arrivée redirigée");
        check(Maintenance.route("lobby", true, false, Set.of("lobby"), "lobby") instanceof Maintenance.Disconnect, "secours fermé");
        Set<String> all = Set.of("lobby", "bedwars", "survie");
        check(Maintenance.complete(new String[] {"o"}, all, down, Set.of(), Set.of()).equals(java.util.List.of("off", "on")), "sous-commandes");
        check(Maintenance.complete(new String[] {"on", ""}, all, down, Set.of(), Set.of()).equals(java.util.List.of("lobby", "survie")), "serveurs ouverts");
        check(Maintenance.complete(new String[] {"off", "b"}, all, down, Set.of(), Set.of()).equals(java.util.List.of("bedwars")), "serveurs fermés");
        check(new String(Maintenance.payload(Set.of("survie", "bedwars")), java.nio.charset.StandardCharsets.UTF_8).equals("bedwars,survie"), "liste envoyée aux menus");
        check(Maintenance.payload(Set.of()).length == 0, "aucun serveur fermé");
        check(Maintenance.complete(new String[] {"add", "k"}, all, down, Set.of("Kanname", "Kaysuto"), Set.of("Kaysuto"))
                .equals(java.util.List.of("Kanname")), "joueurs à ajouter");
        check(Maintenance.complete(new String[] {"remove", ""}, all, down, Set.of(), Set.of("Eiice")).equals(java.util.List.of("Eiice")), "joueurs à retirer");

        // FlameCord appelle les écouteurs par réflexion : une classe non publique bloque toutes les connexions.
        for (Class<?> listener : new Class<?>[] {CloverProxy.class, Maintenance.class}) {
            check(java.lang.reflect.Modifier.isPublic(listener.getModifiers()), listener.getSimpleName() + " doit être public");
        }
        System.out.println("OK");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }
}
