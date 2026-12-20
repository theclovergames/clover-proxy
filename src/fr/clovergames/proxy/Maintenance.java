package fr.clovergames.proxy;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.logging.Level;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.ServerSwitchEvent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.TabExecutor;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;

/** Maintenance de tout le réseau ou d'un serveur, enregistrée dans maintenance.yml. */
public final class Maintenance extends Command implements Listener, TabExecutor {

    static final String BYPASS = "clover.maintenance.bypass";
    /** Les menus des serveurs de jeu y lisent la liste des serveurs fermés pour griser leur icône. */
    static final String CHANNEL = "clover:maintenance";

    /** Destination d'un joueur qui n'a pas accès : le serveur visé, le secours, refus simple ou déconnexion. */
    sealed interface Route permits Allow, Redirect, Refuse, Disconnect {
    }

    record Allow() implements Route {
    }

    record Redirect(String server) implements Route {
    }

    record Refuse() implements Route {
    }

    record Disconnect() implements Route {
    }

    private final CloverProxy plugin;
    private final Supplier<CloverProxy.Motd> settings;
    private final File file;
    private volatile boolean global;
    private final Set<String> servers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, String> whitelist = new ConcurrentHashMap<>();

    Maintenance(CloverProxy plugin, Supplier<CloverProxy.Motd> settings) {
        super("maintenance", "clover.maintenance");
        this.plugin = plugin;
        this.settings = settings;
        this.file = new File(plugin.getDataFolder(), "maintenance.yml");
        load();
    }

    boolean global() {
        return global;
    }

    static Route route(String target, boolean joining, boolean global, Set<String> down, String fallback) {
        if (global && joining) {
            return new Disconnect();
        }
        if (!down.contains(target)) {
            return new Allow();
        }
        if (!joining) {
            return new Refuse();
        }
        return down.contains(fallback) || target.equals(fallback) ? new Disconnect() : new Redirect(fallback);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onConnect(ServerConnectEvent event) {
        ProxiedPlayer player = event.getPlayer();
        if (event.isCancelled() || allowed(player)) {
            return;
        }
        CloverProxy.Motd motd = settings.get();
        String target = event.getTarget().getName();
        boolean joining = player.getServer() == null;
        switch (route(target, joining, global, servers, motd.fallback())) {
            case Allow allow -> {
            }
            case Redirect redirect -> {
                ServerInfo fallback = plugin.getProxy().getServerInfo(redirect.server());
                if (fallback == null) {
                    event.setCancelled(true);
                    player.disconnect(serverMessage(motd, target));
                } else {
                    event.setTarget(fallback);
                }
            }
            case Refuse refuse -> {
                event.setCancelled(true);
                player.sendMessage(serverMessage(motd, target));
            }
            case Disconnect disconnect -> {
                event.setCancelled(true);
                player.disconnect(global && joining ? kick(player, motd) : serverMessage(motd, target));
            }
        }
    }

    @EventHandler
    public void onSwitch(ServerSwitchEvent event) {
        event.getPlayer().getServer().sendData(CHANNEL, payload(servers));
    }

    static byte[] payload(Collection<String> down) {
        return String.join(",", new TreeSet<>(down)).getBytes(StandardCharsets.UTF_8);
    }

    /** Un serveur sans joueur ne peut rien recevoir : il aura la liste à l'arrivée du prochain. */
    private void broadcast() {
        byte[] data = payload(servers);
        plugin.getProxy().getServersCopy().values().forEach(info -> info.sendData(CHANNEL, data, false));
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "status" : args[0].toLowerCase();
        switch (action) {
            case "on", "off" -> toggle(sender, action.equals("on"), args.length > 1 ? args[1].toLowerCase() : null);
            case "add" -> add(sender, args);
            case "remove" -> remove(sender, args);
            case "list" -> reply(sender, "&7Liste blanche (" + whitelist.size() + ") : &f"
                    + String.join("&7, &f", new TreeSet<>(whitelist.values())));
            case "status" -> reply(sender, "&7Réseau : " + (global ? "&cen maintenance" : "&aouvert")
                    + "&7. Serveurs en maintenance : &f" + (servers.isEmpty() ? "aucun" : String.join(", ", new TreeSet<>(servers))));
            default -> reply(sender, "&7/maintenance [status|on|off [serveur]|add <pseudo>|remove <pseudo>|list]");
        }
    }

    @Override
    public Iterable<String> onTabComplete(CommandSender sender, String[] args) {
        return complete(args, plugin.getProxy().getServersCopy().keySet(), servers,
                plugin.getProxy().getPlayers().stream().map(ProxiedPlayer::getName).toList(), whitelist.values());
    }

    static List<String> complete(String[] args, Collection<String> all, Collection<String> down,
            Collection<String> online, Collection<String> whitelisted) {
        Collection<String> choices = switch (args.length) {
            case 1 -> List.of("status", "on", "off", "add", "remove", "list");
            case 2 -> switch (args[0].toLowerCase()) {
                case "on" -> all.stream().filter(server -> !down.contains(server)).toList();
                case "off" -> down;
                case "add" -> online.stream().filter(name -> !whitelisted.contains(name)).toList();
                case "remove" -> whitelisted;
                default -> List.of();
            };
            default -> List.of();
        };
        String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase();
        return choices.stream().filter(choice -> choice.toLowerCase().startsWith(typed)).sorted().distinct().toList();
    }

    private void toggle(CommandSender sender, boolean on, String server) {
        if (server == null) {
            global = on;
            save();
            reply(sender, on ? "&cMaintenance activée sur tout le réseau. Les joueurs déjà connectés restent en ligne."
                    : "&aMaintenance du réseau terminée.");
            return;
        }
        if (plugin.getProxy().getServerInfo(server) == null) {
            reply(sender, "&cServeur inconnu : " + server);
            return;
        }
        if (on ? !servers.add(server) : !servers.remove(server)) {
            reply(sender, "&7" + server + (on ? " est déjà en maintenance." : " n'est pas en maintenance."));
            return;
        }
        save();
        broadcast();
        int moved = on ? evacuate(server) : 0;
        reply(sender, on ? "&cMaintenance activée sur " + server + (moved > 0 ? ", " + moved + " joueur(s) déplacé(s)." : ".")
                : "&aMaintenance terminée sur " + server + ".");
    }

    private int evacuate(String server) {
        CloverProxy.Motd motd = settings.get();
        ServerInfo fallback = plugin.getProxy().getServerInfo(motd.fallback());
        int moved = 0;
        for (ProxiedPlayer player : plugin.getProxy().getServerInfo(server).getPlayers()) {
            if (allowed(player)) {
                continue;
            }
            if (fallback == null || servers.contains(fallback.getName()) || fallback.getName().equals(server)) {
                player.disconnect(serverMessage(motd, server));
            } else {
                player.connect(fallback);
                player.sendMessage(serverMessage(motd, server));
            }
            moved++;
        }
        return moved;
    }

    private void add(CommandSender sender, String[] args) {
        ProxiedPlayer player = args.length > 1 ? plugin.getProxy().getPlayer(args[1]) : null;
        if (player == null) {
            reply(sender, "&cLe joueur doit être connecté. Sinon, donne-lui la permission " + BYPASS + ".");
            return;
        }
        whitelist.put(player.getUniqueId(), player.getName());
        save();
        reply(sender, "&a" + player.getName() + " ajouté à la liste blanche.");
    }

    private void remove(CommandSender sender, String[] args) {
        if (args.length < 2 || !whitelist.values().removeIf(name -> name.equalsIgnoreCase(args[1]))) {
            reply(sender, "&cAbsent de la liste blanche : " + (args.length > 1 ? args[1] : "?"));
            return;
        }
        save();
        reply(sender, "&a" + args[1] + " retiré de la liste blanche.");
    }

    private boolean allowed(ProxiedPlayer player) {
        return player.hasPermission(BYPASS) || whitelist.containsKey(player.getUniqueId());
    }

    private static BaseComponent kick(ProxiedPlayer player, CloverProxy.Motd motd) {
        BaseComponent kick = motd.kick().duplicate();
        return player.getPendingConnection().getVersion() < CloverProxy.FIRST_SPRITE_PROTOCOL
                ? kick : CloverProxy.withSprites(kick, motd.sprites());
    }

    private static TextComponent serverMessage(CloverProxy.Motd motd, String server) {
        return new TextComponent(TextComponent.fromLegacy(CloverProxy.legacy(motd.serverMessage().replace("{server}", motd.displayName(server)))));
    }

    private static void reply(CommandSender sender, String message) {
        sender.sendMessage(TextComponent.fromLegacy(CloverProxy.legacy(message)));
    }

    private void load() {
        if (!file.exists()) {
            return;
        }
        try {
            Configuration state = ConfigurationProvider.getProvider(YamlConfiguration.class).load(file);
            global = state.getBoolean("enabled");
            servers.addAll(state.getStringList("servers"));
            Configuration list = state.getSection("whitelist");
            for (String uuid : list.getKeys()) {
                whitelist.put(UUID.fromString(uuid), list.getString(uuid));
            }
        } catch (IOException | RuntimeException e) {
            // Mieux vaut fermer que d'ouvrir à tous sur un fichier abîmé.
            global = true;
            plugin.getLogger().log(Level.SEVERE, "maintenance.yml illisible : maintenance activée par précaution", e);
        }
    }

    private synchronized void save() {
        Configuration state = new Configuration();
        state.set("enabled", global);
        state.set("servers", List.copyOf(new TreeSet<>(servers)));
        new TreeMap<>(whitelist).forEach((uuid, name) -> state.set("whitelist." + uuid, name));
        try {
            ConfigurationProvider.getProvider(YamlConfiguration.class).save(state, file);
        } catch (IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Impossible d'enregistrer maintenance.yml", e);
        }
    }
}
