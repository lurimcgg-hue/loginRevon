package net.revonmc.login;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Registers RevonLogin as the "auth plugin" of FastLogin (no compile-time dependency, via reflection).
 * FastLogin calls forceLogin/forceRegister ONLY for players it verified with Mojang (real encryption
 * handshake, session verified), so that call is our proof that the account is a genuine premium one.
 */
public class FastLoginBridge implements InvocationHandler {

    private static final String IFACE = "com.github.games647.fastlogin.core.hooks.AuthPlugin";

    private final RevonLogin plugin;
    private final AuthManager auth;

    private FastLoginBridge(RevonLogin plugin, AuthManager auth) {
        this.plugin = plugin;
        this.auth = auth;
    }

    /** @return true if hooked */
    public static boolean install(RevonLogin plugin, AuthManager auth) {
        Plugin fl = Bukkit.getPluginManager().getPlugin("FastLogin");
        if (fl == null) return false;
        try {
            ClassLoader cl = fl.getClass().getClassLoader();
            Class<?> iface = Class.forName(IFACE, true, cl);
            Object core = fl.getClass().getMethod("getCore").invoke(fl);
            Object existing = core.getClass().getMethod("getAuthPluginHook").invoke(core);
            if (existing != null && existing.getClass().getSimpleName().equals("RevonLoginHook")) {
                return true; // RevonAPI already hooked us natively
            }
            if (existing != null && !Proxy.isProxyClass(existing.getClass())) {
                plugin.getLogger().warning("FastLogin is already hooked to another auth plugin ("
                        + existing.getClass().getSimpleName() + "). RevonLogin will not replace it.");
                return false;
            }
            Object proxy = Proxy.newProxyInstance(cl, new Class<?>[]{iface}, new FastLoginBridge(plugin, auth));
            core.getClass().getMethod("setAuthPluginHook", iface).invoke(core, proxy);
            plugin.getLogger().info("Hooked into FastLogin: premium accounts are now verified by Mojang.");
            return true;
        } catch (Throwable t) {
            plugin.getLogger().warning("Could not hook into FastLogin: " + t);
            return false;
        }
    }

    @Override
    public Object invoke(Object proxy, Method m, Object[] args) {
        switch (m.getName()) {
            case "forceLogin":
            case "forceRegister": // FastLogin calls these on its own async thread
                final Player p = (Player) args[0];
                Bukkit.getScheduler().runTask(plugin, () -> auth.onVerifiedPremium(p));
                return true;
            case "isRegistered": // does a cracked (password) account with this name already exist?
                return auth.isRegistered((String) args[0]);
            case "toString": return "RevonLoginHook";
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            default: return null;
        }
    }
}
