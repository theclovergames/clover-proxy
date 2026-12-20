package fr.clovergames.proxy;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.ServerPing;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ObjectComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.objects.SpriteObject;
import net.md_5.bungee.api.event.ProxyPingEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;

public final class CloverProxy extends Plugin implements Listener {

    static final int FIRST_SPRITE_PROTOCOL = 773; // 1.21.9
    private static final Pattern GRADIENT =
            Pattern.compile("%gradient#([0-9a-fA-F]{6})#([0-9a-fA-F]{6})%(.*?)%gradient%");
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern CODE = Pattern.compile("&([0-9a-fk-orA-FK-OR])");
    private static final UUID NO_UUID = new UUID(0, 0);

    record Motd(BaseComponent description, ServerPing.PlayerInfo[] hover, Map<String, SpriteObject> sprites,
            BaseComponent maintenanceDescription, ServerPing.PlayerInfo[] maintenanceHover, BaseComponent kick,
            String serverMessage, String fallback, Map<String, String> names) {

        /** Nom affiché aux joueurs : celui de maintenance.names, sinon l'identifiant avec une majuscule. */
        String displayName(String server) {
            String name = names.get(server);
            return name != null ? name : server.isEmpty() ? server : Character.toUpperCase(server.charAt(0)) + server.substring(1);
        }
    }

    private Path file;
    private Configuration defaults;
    private long loadedAt = Long.MIN_VALUE;
    private volatile Motd motd;
    private Maintenance maintenance;

    @Override
    public void onEnable() {
        file = getDataFolder().toPath().resolve("config.yml");
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.getParent());
                try (InputStream in = getResourceAsStream("config.yml")) {
                    Files.copy(in, file);
                }
            }
        } catch (IOException e) {
            getLogger().log(Level.SEVERE, "Impossible de créer config.yml", e);
        }
        try (InputStream in = getResourceAsStream("config.yml")) {
            defaults = ConfigurationProvider.getProvider(YamlConfiguration.class).load(in);
        } catch (IOException e) {
            throw new IllegalStateException("config.yml absent du jar", e);
        }
        current();
        maintenance = new Maintenance(this, this::current);
        getProxy().getPluginManager().registerListener(this, this);
        getProxy().getPluginManager().registerListener(this, maintenance);
        getProxy().getPluginManager().registerCommand(this, maintenance);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onPing(ProxyPingEvent event) {
        Motd current = current();
        ServerPing ping = event.getResponse();
        if (ping == null) {
            return;
        }
        boolean closed = maintenance.global();
        ping.setDescriptionComponent((closed ? current.maintenanceDescription() : current.description()).duplicate());
        if (ping.getPlayers() != null) {
            ping.getPlayers().setSample(closed ? current.maintenanceHover() : current.hover());
        }
    }

    @EventHandler(priority = Byte.MAX_VALUE)
    public void onPingSprites(ProxyPingEvent event) {
        Motd current = motd;
        ServerPing ping = event.getResponse();
        if (ping == null || ping.getDescriptionComponent() == null
                || current.sprites().isEmpty() || event.getConnection().getVersion() < FIRST_SPRITE_PROTOCOL) {
            return;
        }
        ping.setDescriptionComponent(withSprites(ping.getDescriptionComponent(), current.sprites()));
    }

    private synchronized Motd current() {
        try {
            long modified = Files.getLastModifiedTime(file).toMillis();
            if (modified != loadedAt) {
                motd = parse(ConfigurationProvider.getProvider(YamlConfiguration.class).load(file.toFile(), defaults));
                loadedAt = modified;
                getLogger().info("Description chargée depuis config.yml");
            }
        } catch (IOException | RuntimeException e) {
            loadedAt = Long.MIN_VALUE;
            getLogger().log(Level.WARNING, "config.yml illisible, l'ancienne description reste affichée", e);
            if (motd == null) {
                motd = parse(defaults);
            }
        }
        return motd;
    }

    static Motd parse(Configuration config) {
        Map<String, SpriteObject> sprites = new LinkedHashMap<>();
        Configuration section = config.getSection("sprites");
        for (String symbol : section.getKeys()) {
            sprites.put(symbol, new SpriteObject(
                    section.getString(symbol + ".atlas"), section.getString(symbol + ".sprite")));
        }
        return new Motd(lines(config.getStringList("description")), hover(config.getStringList("hover")), sprites,
                lines(config.getStringList("maintenance.description")), hover(config.getStringList("maintenance.hover")),
                lines(config.getStringList("maintenance.kick")), config.getString("maintenance.server"),
                config.getString("maintenance.fallback"), names(config.getSection("maintenance.names")));
    }

    private static Map<String, String> names(Configuration section) {
        Map<String, String> names = new LinkedHashMap<>();
        for (String server : section.getKeys()) {
            names.put(server, section.getString(server));
        }
        return names;
    }

    private static BaseComponent lines(List<String> lines) {
        return TextComponent.fromLegacy(legacy(String.join("\n", lines)));
    }

    private static ServerPing.PlayerInfo[] hover(List<String> lines) {
        return lines.stream().map(line -> new ServerPing.PlayerInfo(legacy(line), NO_UUID))
                .toArray(ServerPing.PlayerInfo[]::new);
    }

    static String legacy(String text) {
        Matcher gradient = GRADIENT.matcher(text);
        StringBuilder out = new StringBuilder();
        while (gradient.find()) {
            gradient.appendReplacement(out, Matcher.quoteReplacement(
                    gradient(gradient.group(3), Color.decode("#" + gradient.group(1)), Color.decode("#" + gradient.group(2)))));
        }
        gradient.appendTail(out);
        String hex = HEX.matcher(out).replaceAll(match -> {
            StringBuilder codes = new StringBuilder("&x");
            for (char c : match.group(1).toCharArray()) {
                codes.append('&').append(c);
            }
            return codes.toString();
        });
        return CODE.matcher(hex.replace("&x", "§x")).replaceAll("§$1").replaceAll("&(?=[0-9a-fA-F])", "§");
    }

    private static String gradient(String text, Color from, Color to) {
        StringBuilder formats = new StringBuilder();
        List<String> visible = new ArrayList<>();
        List<String> prefixes = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length() && "klmnoKLMNO".indexOf(text.charAt(i + 1)) >= 0) {
                formats.append('&').append(text.charAt(++i));
                continue;
            }
            int end = Character.isHighSurrogate(c) && i + 1 < text.length() ? i + 2 : i + 1;
            visible.add(text.substring(i, end));
            prefixes.add(formats.toString());
            i = end - 1;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < visible.size(); i++) {
            double t = visible.size() == 1 ? 0 : (double) i / (visible.size() - 1);
            int rgb = (mix(from.getRed(), to.getRed(), t) << 16) | (mix(from.getGreen(), to.getGreen(), t) << 8)
                    | mix(from.getBlue(), to.getBlue(), t);
            out.append(String.format("&#%06x", rgb)).append(prefixes.get(i)).append(visible.get(i));
        }
        return out.toString();
    }

    private static int mix(int from, int to, double t) {
        return (int) Math.round(from + (to - from) * t);
    }

    static BaseComponent withSprites(BaseComponent component, Map<String, SpriteObject> sprites) {
        if (component.getExtra() != null) {
            List<BaseComponent> extra = new ArrayList<>();
            for (BaseComponent child : component.getExtra()) {
                extra.add(withSprites(child, sprites));
            }
            component.setExtra(extra);
        }
        if (!(component instanceof TextComponent text)) {
            return component;
        }
        Matcher symbol = Pattern.compile(sprites.keySet().stream().map(Pattern::quote).collect(Collectors.joining("|")))
                .matcher(text.getText());
        if (!symbol.find()) {
            return component;
        }
        TextComponent result = new TextComponent("");
        result.copyFormatting(text);
        int start = 0;
        do {
            if (symbol.start() > start) {
                result.addExtra(new TextComponent(text.getText().substring(start, symbol.start())));
            }
            result.addExtra(sprite(symbol.group(), sprites.get(symbol.group())));
            start = symbol.end();
        } while (symbol.find());
        if (start < text.getText().length()) {
            result.addExtra(new TextComponent(text.getText().substring(start)));
        }
        if (text.getExtra() != null) {
            text.getExtra().forEach(result::addExtra);
        }
        return result;
    }

    private static BaseComponent sprite(String symbol, SpriteObject object) {
        ObjectComponent sprite = new ObjectComponent(
                new SpriteObject(object.getAtlas(), object.getSprite()), new TextComponent(symbol));
        sprite.setColor(ChatColor.WHITE); // sinon le sprite prend la couleur du texte
        sprite.setShadowColor(new Color(0, 0, 0, 0));
        return sprite;
    }
}
