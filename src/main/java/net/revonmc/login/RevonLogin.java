package net.revonmc.login;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/** RevonLogin - free login/register plugin. Copyright RevonMC. */
public class RevonLogin extends JavaPlugin {

    private AuthManager auth;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        auth = new AuthManager(this);
        getServer().getPluginManager().registerEvents(new AuthListener(this, auth), this);

        Commands cmds = new Commands(this, auth);
        for (String c : new String[]{"login", "register", "rnlogin", "rnpremium"}) {
            getCommand(c).setExecutor(cmds);
        }
        if (auth.isVerifiedMode() && !getServer().getOnlineMode()) {
            // Run after every plugin finished loading, so RevonAPI/FastLogin are ready.
            getServer().getScheduler().runTaskLater(this, this::checkPremiumProvider, 40L);
        }
        // Players already online (after /reload)
        getServer().getOnlinePlayers().forEach(auth::beginAuth);
        getLogger().info("RevonLogin enabled - by RevonMC");
    }

    @Override
    public void onDisable() {
        if (auth != null) auth.save();
    }

    private void checkPremiumProvider() {
        Plugin provider = getServer().getPluginManager().getPlugin("RevonAPI");
        if (provider == null) provider = getServer().getPluginManager().getPlugin("FastLogin");
        if (provider == null) {
            getLogger().warning("premium.mode=VERIFIED but neither RevonAPI nor FastLogin is installed (offline-mode): "
                    + "nobody can be verified as premium. Install RevonAPI + ProtocolLib.");
        } else if ("RevonAPI".equals(provider.getName())) {
            getLogger().info("Premium verification provided by RevonAPI.");
        } else {
            FastLoginBridge.install(this, auth); // original FastLogin: hook ourselves in via reflection
        }
    }

    // ---- Public API used by RevonAPI (do not rename) ----

    /** Called by RevonAPI/FastLogin (any thread) when Mojang verified this player. */
    public void apiVerifiedPremium(Player p) {
        Bukkit.getScheduler().runTask(this, () -> auth.onVerifiedPremium(p));
    }

    /** Called by RevonAPI/FastLogin (any thread): does a password account with this name exist? */
    public boolean apiIsRegistered(String name) {
        return auth.isRegistered(name);
    }

    public String msg(String key) {
        String s = getConfig().getString("messages." + key, key);
        return ChatColor.translateAlternateColorCodes('&', s);
    }
}
