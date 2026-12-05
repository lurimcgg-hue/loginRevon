# RevonLogin (by RevonMC) - free login/register, Spigot/Paper 1.21 - 1.21.11, Java 21

Build: `mvn clean package` -> `target/RevonLogin.jar` -> `plugins/`

## Real premium vs cracked detection (server.properties: online-mode=false)
RevonLogin hooks itself INTO FastLogin (automatically, no extra setup). FastLogin does the real Mojang
verification; RevonLogin only receives its "this player is verified premium" call.

1. Install ProtocolLib (build supporting your exact version) + FastLogin.
2. FastLogin config.yml:  `autoRegister: true`   (`autoLogin: true` is default)
   `premiumUuid: false` is recommended -> players keep their current UUID, so inventory/data stay the same.
3. RevonLogin config: `premium.mode: VERIFIED` (default).

Result: verified premium -> no password, message "Your premium account does not require login."
Premium names become protected: a cracked player using that name is kicked.
Cracked names that don't exist on Mojang -> /register + /login as usual.

FastLogin policy to know: if a cracked player already registered a name BEFORE its real owner ever joined,
FastLogin treats it as a cracked account (real owner must type /premium once).

Commands: /register, /login | OP: /rnlogin unregister <name>, /rnlogin pass <name> <newpass>, /rnpremium <name>
