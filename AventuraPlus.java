import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Team;
import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class AventuraPlus extends JavaPlugin implements Listener {
    private static final String[] TIPOS = {"mineria", "combate", "cosecha", "pesca"};
    private static final String[] TEXTO = {"Minar minerales", "Cazar monstruos", "Cosechar cultivos", "Pescar"};
    private static final int[] META = {20, 15, 40, 8};
    private static final String[] EVENTOS = {"mineria", "combate", "cosecha", "pesca", "doblexp", "jefe"};

    private File archivo;
    private YamlConfiguration datos;
    private final Set<String> colocados = new HashSet<>();
    private final Map<UUID, Integer> rachas = new HashMap<>(), marcador = new HashMap<>();
    private final Map<UUID, String> invitaciones = new HashMap<>();
    private final Map<String, Long> cobros = new HashMap<>();
    private String evento = null;
    private int segundos = 0, espera = 0;
    private UUID jefe = null;

    @Override public void onEnable() {
        saveDefaultConfig();
        archivo = new File(getDataFolder(), "datos.yml");
        datos = YamlConfiguration.loadConfiguration(archivo);
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::reloj, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, this::guardar, 6000L, 6000L);
        Bukkit.getOnlinePlayers().forEach(this::nombre);
    }

    @Override public void onDisable() { terminar(false); guardar(); }

    private void guardar() {
        try { datos.save(archivo); } catch (IOException e) { getLogger().warning("No se pudo guardar: " + e.getMessage()); }
    }

    private boolean activo(String m) { return getConfig().getBoolean("modulos." + m, true); }
    private String ruta(UUID u) { return "j." + u; }
    private int dato(UUID u, String k) { return datos.getInt(ruta(u) + "." + k); }
    private void suma(UUID u, String k, int n) { datos.set(ruta(u) + "." + k, dato(u, k) + n); }
    private int nivel(UUID u) { return 1 + (int) Math.sqrt(dato(u, "xp") / 50.0); }
    private int habilidad(UUID u, String t) { return (int) Math.sqrt(dato(u, "hab." + t) / 25.0); }
    private String clan(UUID u) { return datos.getString(ruta(u) + ".clan"); }

    private String rango(int n) {
        if (n >= 40) return "ʟᴇʏᴇɴᴅᴀ";
        if (n >= 25) return "éʟɪᴛᴇ";
        if (n >= 15) return "ɢᴜᴇʀʀᴇʀᴏ";
        if (n >= 5) return "ᴀᴠᴇɴᴛᴜʀᴇʀᴏ";
        return "ɴᴏᴠᴀᴛᴏ";
    }

    private Component txt(String s, NamedTextColor c) { return Component.text(s, c); }
    private void msg(CommandSender s, String m) { s.sendMessage(txt("✦ ", NamedTextColor.GOLD).append(txt(m, NamedTextColor.YELLOW))); }
    private void anuncio(String m) { Bukkit.getOnlinePlayers().forEach(p -> msg(p, m)); }

    private Component etiqueta(UUID u) {
        String c = clan(u);
        int n = nivel(u);
        return txt("[" + rango(n) + " " + n + "] ", NamedTextColor.AQUA)
                .append(txt(c == null ? "" : "‹" + c + "› ", NamedTextColor.LIGHT_PURPLE));
    }

    private void nombre(Player p) {
        datos.set(ruta(p.getUniqueId()) + ".nombre", p.getName());
        if (!activo("nombres")) return;
        var sb = Bukkit.getScoreboardManager().getMainScoreboard();
        String id = "av" + p.getUniqueId().toString().replace("-", "").substring(0, 14);
        Team t = sb.getTeam(id);
        if (t == null) t = sb.registerNewTeam(id);
        t.prefix(etiqueta(p.getUniqueId()));
        t.addEntry(p.getName());
        p.playerListName(etiqueta(p.getUniqueId()).append(txt(p.getName(), NamedTextColor.WHITE)));
    }

    private void xp(Player p, int n) {
        UUID u = p.getUniqueId();
        int antes = nivel(u);
        if ("doblexp".equals(evento)) n *= 2;
        suma(u, "xp", n);
        if (clan(u) != null) datos.set("c." + clan(u), datos.getInt("c." + clan(u)) + n);
        p.sendActionBar(txt("+" + n + " XP · Nivel " + nivel(u), NamedTextColor.GREEN));
        if (nivel(u) > antes) {
            nombre(p);
            anuncio(p.getName() + " subió al nivel " + nivel(u) + " (" + rango(nivel(u)) + ")");
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        }
    }

    private void premio(Player p, Material m, int n) {
        p.getInventory().addItem(new ItemStack(m, n)).values()
                .forEach(i -> p.getWorld().dropItemNaturally(p.getLocation(), i));
    }

    private void hoy(UUID u) {
        String dia = LocalDate.now(ZoneId.of(getConfig().getString("zona-horaria", "UTC"))).toString();
        if (dia.equals(datos.getString(ruta(u) + ".dia"))) return;
        datos.set(ruta(u) + ".dia", dia);
        datos.set(ruta(u) + ".mision", null);
    }

    private void accion(Player p, int i) {
        if (p.getGameMode() != GameMode.SURVIVAL) return;
        UUID u = p.getUniqueId();
        String t = TIPOS[i];
        xp(p, i == 3 ? 6 : i == 2 ? 1 : 3);
        if (activo("habilidades")) suma(u, "hab." + t, 1);
        if (t.equals(evento)) marcador.merge(u, 1, Integer::sum);
        if (!activo("contratos")) return;
        hoy(u);
        suma(u, "mision." + t, 1);
        if (dato(u, "mision." + t) == META[i]) {
            premio(p, Material.DIAMOND, 2);
            xp(p, 60);
            msg(p, "¡Contrato completado: " + TEXTO[i] + "! Ganaste 2 diamantes y 60 XP.");
        }
    }

    private String clave(org.bukkit.block.Block b) { return b.getWorld().getName() + b.getX() + "," + b.getY() + "," + b.getZ(); }

    @EventHandler(ignoreCancelled = true) public void alColocar(BlockPlaceEvent e) {
        if (e.getBlock().getType().name().endsWith("_ORE")) colocados.add(clave(e.getBlock()));
    }

    @EventHandler(ignoreCancelled = true) public void alRomper(BlockBreakEvent e) {
        Player p = e.getPlayer();
        var b = e.getBlock();
        if (b.getType().name().endsWith("_ORE")) {
            ItemStack h = p.getInventory().getItemInMainHand();
            if (colocados.remove(clave(b)) || h.containsEnchantment(Enchantment.SILK_TOUCH)) return;
            accion(p, 0);
            // Habilidad minera: probabilidad de botín extra (máximo 25 %)
            if (activo("habilidades") && ThreadLocalRandom.current().nextInt(100) < Math.min(25, habilidad(p.getUniqueId(), "mineria") * 2))
                b.getDrops(h, p).forEach(d -> b.getWorld().dropItemNaturally(b.getLocation(), d));
        } else if (b.getBlockData() instanceof Ageable a && a.getAge() == a.getMaximumAge()) {
            accion(p, 2);
            if (activo("habilidades") && ThreadLocalRandom.current().nextInt(100) < Math.min(30, habilidad(p.getUniqueId(), "cosecha") * 2))
                p.setFoodLevel(Math.min(20, p.getFoodLevel() + 1));
        }
    }

    @EventHandler(ignoreCancelled = true) public void alPescar(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        accion(e.getPlayer(), 3);
        if (activo("habilidades")) e.setExpToDrop(e.getExpToDrop() + habilidad(e.getPlayer().getUniqueId(), "pesca"));
    }

    @EventHandler public void alMorirMob(EntityDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (e.getEntity().getUniqueId().equals(jefe)) {
            jefe = null;
            if (k != null) { premio(k, Material.DIAMOND, 6); xp(k, 200); anuncio("¡" + k.getName() + " derrotó al jefe!"); }
            terminar(false);
        } else if (k != null && e.getEntity() instanceof Monster) {
            accion(k, 1);
            if (activo("habilidades"))
                k.setHealth(Math.min(k.getAttribute(Attribute.MAX_HEALTH).getValue(), k.getHealth() + Math.min(3, habilidad(k.getUniqueId(), "combate") * 0.25)));
        }
    }

    @EventHandler public void alMorirJugador(PlayerDeathEvent e) {
        if (!activo("cazarrecompensas")) return;
        Player v = e.getEntity(), k = v.getKiller();
        int racha = rachas.getOrDefault(v.getUniqueId(), 0);
        rachas.remove(v.getUniqueId());
        if (k == null || k.equals(v)) return;
        // Anti-abuso: la misma pareja solo cuenta cada 10 minutos
        String par = k.getUniqueId() + ":" + v.getUniqueId();
        if (System.currentTimeMillis() - cobros.getOrDefault(par, 0L) < 600_000) return;
        cobros.put(par, System.currentTimeMillis());
        if (racha >= 3) {
            premio(k, Material.DIAMOND, Math.min(10, racha));
            anuncio(k.getName() + " cobró la recompensa por " + v.getName());
        }
        int nueva = rachas.merge(k.getUniqueId(), 1, Integer::sum);
        if (nueva >= 3) anuncio("☠ SE BUSCA: " + k.getName() + " · vale " + Math.min(10, nueva) + " diamantes");
    }

    @EventHandler(ignoreCancelled = true) public void fuegoAmigo(EntityDamageByEntityEvent e) {
        if (!activo("clanes") || !(e.getEntity() instanceof Player v)) return;
        Entity d = e.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player s) d = s;
        if (d instanceof Player a && !a.equals(v) && clan(a.getUniqueId()) != null
                && clan(a.getUniqueId()).equals(clan(v.getUniqueId()))) e.setCancelled(true);
    }

    @EventHandler public void alEntrar(PlayerJoinEvent e) {
        nombre(e.getPlayer());
        msg(e.getPlayer(), "Escribe /aventura para ver los modos.");
    }

    @EventHandler(ignoreCancelled = true) public void chat(AsyncChatEvent e) {
        if (!activo("chat")) return;
        Component pre = etiqueta(e.getPlayer().getUniqueId());
        e.renderer((src, name, message, viewer) -> pre.append(name).append(txt(" » ", NamedTextColor.GRAY)).append(message));
    }

    private void iniciar(String tipo) {
        if (evento != null) return;
        evento = tipo;
        segundos = 300;
        marcador.clear();
        if (tipo.equals("jefe")) {
            var lista = new ArrayList<Player>(Bukkit.getOnlinePlayers());
            lista.removeIf(p -> p.getGameMode() != GameMode.SURVIVAL || p.getWorld().getDifficulty() == Difficulty.PEACEFUL);
            if (lista.isEmpty()) { evento = null; return; }
            Player p = lista.get(ThreadLocalRandom.current().nextInt(lista.size()));
            Zombie z = p.getWorld().spawn(p.getLocation().add(3, 0, 3), Zombie.class, x -> {
                x.setAdult();
                x.setShouldBurnInDay(false);
                x.getAttribute(Attribute.MAX_HEALTH).setBaseValue(150);
                x.setHealth(150);
                x.customName(txt("☠ Jefe Errante", NamedTextColor.RED));
                x.setCustomNameVisible(true);
                x.setPersistent(false);
                x.setGlowing(true);
            });
            jefe = z.getUniqueId();
            anuncio("¡Apareció un JEFE cerca de " + p.getName() + "! Tienen 5 minutos.");
        } else anuncio("¡Comienza el evento " + tipo.toUpperCase() + "! Dura 5 minutos.");
    }

    private void terminar(boolean premiar) {
        if (evento == null) return;
        if (jefe != null && Bukkit.getEntity(jefe) != null) Bukkit.getEntity(jefe).remove();
        if (premiar) marcador.entrySet().stream().max(Map.Entry.comparingByValue()).ifPresent(g -> {
            Player p = Bukkit.getPlayer(g.getKey());
            if (p != null) { premio(p, Material.DIAMOND, 4); xp(p, 100); anuncio("Ganador: " + p.getName() + " con " + g.getValue() + " puntos."); }
        });
        anuncio("El evento terminó.");
        evento = null;
        jefe = null;
        espera = 0;
    }

    private void reloj() {
        if (evento != null) { if (--segundos <= 0) terminar(true); return; }
        if (!activo("eventos") || Bukkit.getOnlinePlayers().size() < getConfig().getInt("jugadores-minimos-evento", 2)) return;
        if (++espera >= getConfig().getInt("minutos-entre-eventos", 20) * 60) {
            espera = 0;
            iniciar(EVENTOS[ThreadLocalRandom.current().nextInt(EVENTOS.length)]);
        }
    }

    @Override public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String c = cmd.getName();
        if (c.equals("evento")) {
            if (a.length == 2 && a[0].equalsIgnoreCase("iniciar") && s.isOp() && List.of(EVENTOS).contains(a[1])) iniciar(a[1]);
            else if (a.length == 1 && a[0].equalsIgnoreCase("parar") && s.isOp()) terminar(false);
            else msg(s, evento == null ? "No hay evento activo." : "Evento " + evento + ": quedan " + segundos + " s");
        } else if (c.equals("top")) top(s, a.length > 0 && a[0].equalsIgnoreCase("clanes"));
        else if (c.equals("cazar")) {
            msg(s, "Jugadores buscados:");
            rachas.forEach((u, r) -> { Player p = Bukkit.getPlayer(u); if (p != null && r >= 3) msg(s, p.getName() + " · " + Math.min(10, r) + " diamantes"); });
        } else if (c.equals("aventura")) {
            for (String l : new String[]{"/perfil [jugador] - nivel, rango y habilidades", "/contratos - misiones diarias",
                    "/top o /top clanes", "/clan crear|invitar|unir|salir|info", "/cazar - jugadores buscados", "/evento - evento actual"}) msg(s, l);
        } else if (!(s instanceof Player p)) msg(s, "Solo para jugadores.");
        else if (c.equals("perfil")) {
            Player o = a.length > 0 ? Bukkit.getPlayerExact(a[0]) : p;
            if (o == null) { msg(p, "Ese jugador no está conectado."); return true; }
            UUID u = o.getUniqueId();
            msg(p, o.getName() + " · " + rango(nivel(u)) + " · Nivel " + nivel(u) + " · " + dato(u, "xp") + " XP");
            if (activo("habilidades")) for (String t : TIPOS) msg(p, t + ": nivel " + habilidad(u, t));
        } else if (c.equals("contratos")) {
            if (!activo("contratos")) { msg(p, "Modo desactivado."); return true; }
            hoy(p.getUniqueId());
            for (int i = 0; i < 4; i++)
                msg(p, TEXTO[i] + ": " + Math.min(META[i], dato(p.getUniqueId(), "mision." + TIPOS[i])) + "/" + META[i]);
        } else if (c.equals("clan")) clanes(p, a);
        return true;
    }

    private void top(CommandSender s, boolean clanes) {
        var sec = datos.getConfigurationSection(clanes ? "c" : "j");
        if (sec == null) { msg(s, "Aún no hay datos."); return; }
        var lista = new ArrayList<Map.Entry<String, Integer>>();
        for (String k : sec.getKeys(false))
            lista.add(Map.entry(clanes ? k : sec.getString(k + ".nombre", "?"), clanes ? sec.getInt(k) : sec.getInt(k + ".xp")));
        lista.sort((x, y) -> y.getValue() - x.getValue());
        msg(s, clanes ? "Top clanes" : "Top jugadores");
        for (int i = 0; i < Math.min(10, lista.size()); i++)
            msg(s, (i + 1) + ". " + lista.get(i).getKey() + " · " + lista.get(i).getValue() + " XP");
    }

    private void clanes(Player p, String[] a) {
        if (!activo("clanes")) { msg(p, "Modo desactivado."); return; }
        UUID u = p.getUniqueId();
        String mio = clan(u), op = a.length > 0 ? a[0].toLowerCase() : "info";
        if (op.equals("crear") && a.length == 2 && mio == null) {
            String n = a[1];
            if (!n.matches("[A-Za-z0-9]{3,10}") || datos.contains("c." + n.toUpperCase())) { msg(p, "Nombre no válido u ocupado (3 a 10 letras o números)."); return; }
            datos.set("c." + n.toUpperCase(), 0);
            datos.set(ruta(u) + ".clan", n.toUpperCase());
            msg(p, "Clan creado.");
        } else if (op.equals("invitar") && a.length == 2 && mio != null) {
            Player o = Bukkit.getPlayerExact(a[1]);
            if (o == null || clan(o.getUniqueId()) != null) { msg(p, "No se puede invitar a ese jugador."); return; }
            invitaciones.put(o.getUniqueId(), mio);
            msg(o, "Te invitaron al clan " + mio + ". Usa /clan unir");
            msg(p, "Invitación enviada.");
        } else if (op.equals("unir") && mio == null && invitaciones.containsKey(u)) {
            datos.set(ruta(u) + ".clan", invitaciones.remove(u));
            msg(p, "Te uniste al clan " + clan(u));
        } else if (op.equals("salir") && mio != null) {
            datos.set(ruta(u) + ".clan", null);
            msg(p, "Saliste del clan.");
        } else msg(p, mio == null ? "No tienes clan. /clan crear <nombre>" : "Clan " + mio + " · " + datos.getInt("c." + mio) + " XP");
        nombre(p);
    }
}
