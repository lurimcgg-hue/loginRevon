package net.revonmc.login;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.File;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

public class AuthManager {

    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9_]{1,16}$");
    private static final int ITER = 20000;

    private final RevonLogin plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Set<UUID> authed = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Integer> attempts = new HashMap<>();
    private final Map<UUID, List<BukkitTask>> tasks = new HashMap<>();

    public AuthManager(RevonLogin plugin) {
        this.plugin = plugin;
        plugin.getDataFolder().mkdirs();
        this.file = new File(plugin.getDataFolder(), "accounts.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    // ---------- storage ----------
    private String key(String name) {
        return "players." + name.toLowerCase(Locale.ROOT).replace('.', '_');
    }

    public synchronized void save() {
        try { data.save(file); } catch (IOException e) { plugin.getLogger().severe("Save failed: " + e.getMessage()); }
    }

    public boolean isValidName(String n) { return NAME.matcher(n).matches(); }
    public synchronized boolean isPremium(String name) { return data.getBoolean(key(name) + ".premium", false); }
    public synchronized boolean isRegistered(String name) { return data.getString(key(name) + ".hash") != null; }

    public synchronized void setPremium(String name) {
        data.set(key(name) + ".premium", true);
        save();
    }

    public synchronized void unregister(String name) {
        data.set(key(name), null); // only login data; inventory/world data is never touched
        save();
    }

    public synchronized void setPassword(String name, String pass) {
        data.set(key(name) + ".hash", hash(pass));
        save();
    }

    public boolean checkPassword(String name, String pass) {
        String stored;
        synchronized (this) { stored = data.getString(key(name) + ".hash"); }
        if (stored == null) return false;
        String[] p = stored.split("\\$");
        if (p.length != 4) return false;
        try {
            byte[] salt = Base64.getDecoder().decode(p[2]);
            byte[] expected = Base64.getDecoder().decode(p[3]);
            return MessageDigest.isEqual(expected, pbkdf2(pass, salt, Integer.parseInt(p[1])));
        } catch (Exception e) { return false; }
    }

    private String hash(String pass) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return "pbkdf2$" + ITER + "$" + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(pbkdf2(pass, salt, ITER));
    }

    private byte[] pbkdf2(String pass, byte[] salt, int iter) {
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(new PBEKeySpec(pass.toCharArray(), salt, iter, 256)).getEncoded();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public boolean isVerifiedMode() {
        return !"FLAG".equalsIgnoreCase(plugin.getConfig().getString("premium.mode", "VERIFIED"));
    }

    // ---------- state ----------
    public boolean isAuthed(Player p) { return authed.contains(p.getUniqueId()); }

    public void markAuthed(Player p) {
        authed.add(p.getUniqueId());
        attempts.remove(p.getUniqueId());
        cancelTasks(p.getUniqueId());
        p.resetTitle();
    }

    /** Called (main thread) when FastLogin / the proxy proved this player owns the premium account. */
    public void onVerifiedPremium(Player p) {
        if (!p.isOnline()) return;
        boolean was = authed.contains(p.getUniqueId());
        cancelTasks(p.getUniqueId());
        attempts.remove(p.getUniqueId());
        authed.add(p.getUniqueId());
        if (!isPremium(p.getName())) setPremium(p.getName()); // protect this name from cracked impersonators
        p.resetTitle();
        if (!was) p.sendMessage(plugin.msg("premium"));
    }

    public int failAttempt(Player p) {
        int n = attempts.merge(p.getUniqueId(), 1, Integer::sum);
        return plugin.getConfig().getInt("max-attempts", 5) - n;
    }

    public void quit(Player p) {
        authed.remove(p.getUniqueId());
        attempts.remove(p.getUniqueId());
        cancelTasks(p.getUniqueId());
    }

    private void cancelTasks(UUID id) {
        List<BukkitTask> l = tasks.remove(id);
        if (l != null) l.forEach(BukkitTask::cancel);
    }

    /** Called on join / after unregister. Premium = pass through, otherwise prompt. */
    public void beginAuth(Player p) {
        cancelTasks(p.getUniqueId());
        if (isVerifiedMode()) {
            // Online (v4) UUID = verified by an online-mode proxy / FastLogin premiumUuid.
            if (p.getUniqueId().version() == 4) {
                onVerifiedPremium(p);
                return;
            }
            if (isPremium(p.getName())) {
                // Protected premium name. The real owner is confirmed by FastLogin a moment after join
                // (-> onVerifiedPremium). Anyone not confirmed in time is an impersonator.
                authed.remove(p.getUniqueId());
                p.sendMessage(plugin.msg("premium-verifying"));
                int wait = plugin.getConfig().getInt("premium.verify-wait-ticks", 100);
                tasks.put(p.getUniqueId(), new ArrayList<>(Collections.singletonList(
                        Bukkit.getScheduler().runTaskLater(plugin, () -> {
                            if (p.isOnline() && !isAuthed(p)) p.kickPlayer(plugin.msg("premium-name-protected"));
                        }, wait))));
                return;
            }
        } else if (isPremium(p.getName())) {
            authed.add(p.getUniqueId());
            p.sendMessage(plugin.msg("premium"));
            return;
        }
        authed.remove(p.getUniqueId());
        attempts.remove(p.getUniqueId());

        List<BukkitTask> list = new ArrayList<>();
        int interval = plugin.getConfig().getInt("prompt-interval-ticks", 60);
        list.add(Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!p.isOnline() || isAuthed(p)) return;
            boolean reg = isRegistered(p.getName());
            String k = reg ? "login" : "register";
            p.sendTitle(plugin.msg("title-" + k), plugin.msg("subtitle-" + k), 0, interval + 20, 10);
            p.sendMessage(plugin.msg("chat-" + k));
        }, 0L, interval));

        int timeout = plugin.getConfig().getInt("login-timeout-seconds", 60);
        list.add(Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !isAuthed(p)) p.kickPlayer(plugin.msg("timeout"));
        }, timeout * 20L));
        tasks.put(p.getUniqueId(), list);
    }

    // ---------- Mojang premium check ----------
    /** Callback runs on the main thread: TRUE premium, FALSE not premium, null = error. */
    public void checkMojang(String name, Consumer<Boolean> cb) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Boolean result = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "https://api.mojang.com/users/profiles/minecraft/" + name).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                int code = c.getResponseCode();
                if (code == 200) result = true;
                else if (code == 204 || code == 404) result = false;
            } catch (Exception ignored) { }
            final Boolean r = result;
            Bukkit.getScheduler().runTask(plugin, () -> cb.accept(r));
        });
    }
}
