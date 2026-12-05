package net.revonmc.login;

import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

public class Commands implements CommandExecutor {

    private final RevonLogin plugin;
    private final AuthManager auth;

    public Commands(RevonLogin plugin, AuthManager auth) {
        this.plugin = plugin;
        this.auth = auth;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        switch (cmd.getName().toLowerCase()) {
            case "register": return register(s, a);
            case "login": return login(s, a);
            case "rnlogin": return rnlogin(s, a);
            case "rnpremium": return rnpremium(s, a);
        }
        return false;
    }

    private boolean register(CommandSender s, String[] a) {
        if (!(s instanceof Player)) return true;
        Player p = (Player) s;
        if (auth.isPremium(p.getName())) { p.sendMessage(plugin.msg("premium")); return true; }
        if (auth.isRegistered(p.getName())) { p.sendMessage(plugin.msg(auth.isAuthed(p) ? "already-logged" : "already-registered")); return true; }
        if (a.length != 2) { p.sendMessage(plugin.msg("usage-register")); return true; }
        if (!a[0].equals(a[1])) { p.sendMessage(plugin.msg("mismatch")); return true; }
        int min = plugin.getConfig().getInt("min-password-length", 4);
        int max = plugin.getConfig().getInt("max-password-length", 32);
        if (a[0].length() < min) { p.sendMessage(plugin.msg("too-short").replace("%min%", "" + min)); return true; }
        if (a[0].length() > max) { p.sendMessage(plugin.msg("too-long").replace("%max%", "" + max)); return true; }
        auth.setPassword(p.getName(), a[0]);
        auth.markAuthed(p);
        p.sendMessage(plugin.msg("registered"));
        return true;
    }

    private boolean login(CommandSender s, String[] a) {
        if (!(s instanceof Player)) return true;
        Player p = (Player) s;
        if (auth.isPremium(p.getName())) { p.sendMessage(plugin.msg("premium")); return true; }
        if (auth.isAuthed(p)) { p.sendMessage(plugin.msg("already-logged")); return true; }
        if (!auth.isRegistered(p.getName())) { p.sendMessage(plugin.msg("not-registered")); return true; }
        if (a.length != 1) { p.sendMessage(plugin.msg("usage-login")); return true; }
        if (auth.checkPassword(p.getName(), a[0])) {
            auth.markAuthed(p);
            p.sendMessage(plugin.msg("logged-in"));
        } else {
            int left = auth.failAttempt(p);
            if (left <= 0) p.kickPlayer(plugin.msg("too-many-attempts"));
            else p.sendMessage(plugin.msg("wrong-password").replace("%left%", "" + left));
        }
        return true;
    }

    private boolean rnlogin(CommandSender s, String[] a) {
        if (!s.hasPermission("revonlogin.admin")) { s.sendMessage(plugin.msg("no-permission")); return true; }
        if (a.length == 2 && a[0].equalsIgnoreCase("unregister")) {
            String name = a[1];
            if (!auth.isValidName(name)) { s.sendMessage(plugin.msg("invalid-name")); return true; }
            if (!auth.isRegistered(name) && !auth.isPremium(name)) {
                s.sendMessage(plugin.msg("admin-not-found").replace("%name%", name)); return true;
            }
            auth.unregister(name);
            Player t = Bukkit.getPlayerExact(name);
            if (t != null) auth.beginAuth(t); // asks them to /register again
            s.sendMessage(plugin.msg("admin-unregistered").replace("%name%", name));
            return true;
        }
        if (a.length == 3 && a[0].equalsIgnoreCase("pass")) {
            String name = a[1];
            if (!auth.isValidName(name)) { s.sendMessage(plugin.msg("invalid-name")); return true; }
            if (!auth.isRegistered(name)) {
                s.sendMessage(plugin.msg("admin-not-found").replace("%name%", name)); return true;
            }
            auth.setPassword(name, a[2]);
            s.sendMessage(plugin.msg("admin-pass-changed").replace("%name%", name));
            return true;
        }
        s.sendMessage(plugin.msg("admin-usage"));
        return true;
    }

    private boolean rnpremium(CommandSender s, String[] a) {
        if (!s.hasPermission("revonlogin.admin")) { s.sendMessage(plugin.msg("no-permission")); return true; }
        if (a.length != 1) { s.sendMessage(plugin.msg("admin-usage-premium")); return true; }
        final String name = a[0];
        if (!auth.isValidName(name)) { s.sendMessage(plugin.msg("invalid-name")); return true; }
        auth.checkMojang(name, result -> {
            if (result == null) { s.sendMessage(plugin.msg("admin-premium-error")); return; }
            if (!result) { s.sendMessage(plugin.msg("admin-premium-fail").replace("%name%", name)); return; }
            auth.setPremium(name);
            Player t = Bukkit.getPlayerExact(name);
            if (t != null) auth.beginAuth(t);
            s.sendMessage(plugin.msg(auth.isVerifiedMode() ? "admin-premium-ok-verified" : "admin-premium-ok").replace("%name%", name));
        });
        return true;
    }
}
