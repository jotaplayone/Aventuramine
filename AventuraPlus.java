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
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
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
    private static final String[] EVENTOS = {"mineria", "combate", "cosecha", "pesca", "doblexp", "jefe", "mensajero"};

    private File archivo;
    private YamlConfiguration datos;
    private final Set<String> colocados = new HashSet<>();
    private final Map<UUID, Integer> rachas = new HashMap<>(), marcador = new HashMap<>();
    private final Map<UUID, String> invitaciones = new HashMap<>();
    private final Map<String, Long> cobros = new HashMap<>();
    private String evento = null;
    private int segundos = 0, espera = 0;
    private UUID jefe = null, portador = null;
    private Location destino = null;
    private long ultimoRobo = 0;
    private String tituloJefe = "Jefe";
    private boolean luna = false, nocheVista = false;
    private final Set<UUID> caidos = new HashSet<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        archivo = new File(getDataFolder(), "datos.yml");
        datos = YamlConfiguration.loadConfiguration(archivo);
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::reloj, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, this::guardar, 6000L, 6000L);
        Bukkit.getOnlinePlayers().forEach(this::nombre);
        Bukkit.getWorlds().forEach(w -> w.getLivingEntities().forEach(this::nombrar));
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
            botin(p, 4);
            material(p);
            xp(p, 60);
            msg(p, "¡Contrato completado: " + TEXTO[i] + "! Ganaste hierro, comida, botellas y 60 XP.");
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
            if (k != null) { premio(k, Material.DIAMOND, 3); herramienta(k); xp(k, 200);
                if (ThreadLocalRandom.current().nextBoolean()) pocion(k); anuncio("¡" + k.getName() + " derrotó al jefe!"); }
            terminar(false);
        } else if (k != null && e.getEntity() instanceof Monster) {
            accion(k, 1);
            if (luna) xp(k, 3);
            if (e.getEntity().getScoreboardTags().contains("av_elite")) { botin(k, 3); if (ThreadLocalRandom.current().nextInt(100) < 30) material(k); xp(k, 20); msg(k, "¡Derrotaste una criatura élite!"); }
            bestiario(k, e.getEntity().getType());
            meta(k);
            if (activo("habilidades"))
                k.setHealth(Math.min(k.getAttribute(Attribute.MAX_HEALTH).getValue(), k.getHealth() + Math.min(3, habilidad(k.getUniqueId(), "combate") * 0.25)));
        }
    }

    @EventHandler public void alMorirJugador(PlayerDeathEvent e) {
        caidos.add(e.getEntity().getUniqueId());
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
            premio(k, Material.IRON_INGOT, Math.min(20, racha * 2));
            anuncio(k.getName() + " cobró la recompensa por " + v.getName());
        }
        int nueva = rachas.merge(k.getUniqueId(), 1, Integer::sum);
        if (nueva >= 3) anuncio("☠ SE BUSCA: " + k.getName() + " · vale " + Math.min(20, nueva * 2) + " de hierro");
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
        e.getPlayer().setGlowing(false);
        List<String> pendientes = datos.getStringList("meta.pendientes");
        if (pendientes.remove(e.getPlayer().getUniqueId().toString())) {
            botin(e.getPlayer(), 8);
            datos.set("meta.pendientes", pendientes);
            msg(e.getPlayer(), "Recibiste tu premio de la meta del servidor.");
        }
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
            EntityType[] tipos = {EntityType.ZOMBIE, EntityType.SKELETON, EntityType.SPIDER, EntityType.DROWNED};
            EntityType elegido = tipos[ThreadLocalRandom.current().nextInt(tipos.length)];
            String titulo = switch (elegido) { case SKELETON -> "Arquero Maldito"; case SPIDER -> "Reina Venenosa";
                case DROWNED -> "Señor de la Tormenta"; default -> "Jefe Errante"; };
            LivingEntity z = (LivingEntity) p.getWorld().spawnEntity(p.getLocation().add(3, 0, 3), elegido);
            z.getAttribute(Attribute.MAX_HEALTH).setBaseValue(150);
            z.setHealth(150);
            z.customName(txt("☠ " + titulo, NamedTextColor.RED));
            z.setCustomNameVisible(true);
            z.setPersistent(false);
            z.setGlowing(true);
            if (z instanceof Zombie x) { x.setAdult(); x.setShouldBurnInDay(false); }
            if (z instanceof AbstractSkeleton x) x.setShouldBurnInDay(false);
            z.addScoreboardTag("av_jefe");
            tituloJefe = titulo;
            jefe = z.getUniqueId();
            nombrar(z);
            anuncio("¡Apareció un JEFE cerca de " + p.getName() + "! Tienen 5 minutos.");
        } else if (tipo.equals("mensajero")) {
            var lista = new ArrayList<Player>(Bukkit.getOnlinePlayers());
            lista.removeIf(x -> x.getGameMode() != GameMode.SURVIVAL || x.getWorld().getEnvironment() != World.Environment.NORMAL);
            if (lista.isEmpty()) { evento = null; return; }
            Player p = lista.get(ThreadLocalRandom.current().nextInt(lista.size()));
            double angulo = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
            destino = p.getLocation().add(Math.cos(angulo) * 180, 0, Math.sin(angulo) * 180);
            portador = p.getUniqueId();
            p.setGlowing(true);
            anuncio("✉ " + p.getName() + " lleva un paquete a X " + destino.getBlockX() + " Z " + destino.getBlockZ() + ". ¡Golpéalo para quitárselo!");
        } else anuncio("¡Comienza el evento " + tipo.toUpperCase() + "! Dura 5 minutos.");
    }

    private void terminar(boolean premiar) {
        if (evento == null) return;
        if (jefe != null && Bukkit.getEntity(jefe) != null) Bukkit.getEntity(jefe).remove();
        if (premiar) marcador.entrySet().stream().max(Map.Entry.comparingByValue()).ifPresent(g -> {
            Player p = Bukkit.getPlayer(g.getKey());
            if (p != null) { botin(p, 6); herramienta(p); xp(p, 100); anuncio("Ganador: " + p.getName() + " con " + g.getValue() + " puntos."); }
        });
        if (portador != null && Bukkit.getPlayer(portador) != null) Bukkit.getPlayer(portador).setGlowing(false);
        portador = null;
        anuncio("El evento terminó.");
        evento = null;
        jefe = null;
        espera = 0;
    }

    private void reloj() {
        lunaSangrienta();
        if (evento != null) {
            if (portador != null) mensajero();
            else if (jefe != null && segundos % 6 == 0) poder();
            if (evento != null && --segundos <= 0) terminar(true);
            return;
        }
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
            rachas.forEach((u, r) -> { Player p = Bukkit.getPlayer(u); if (p != null && r >= 3) msg(s, p.getName() + " · " + Math.min(20, r * 2) + " de hierro"); });
        } else if (c.equals("aventura") && a.length > 0 && a[0].equalsIgnoreCase("meta")) {
            semana();
            msg(s, "Meta semanal: " + datos.getInt("meta.total") + "/" + getConfig().getInt("meta-semanal", 500) + " monstruos");
        } else if (c.equals("aventura") && a.length > 0 && a[0].equalsIgnoreCase("bestiario") && s instanceof Player j) {
            var sec = datos.getConfigurationSection(ruta(j.getUniqueId()) + ".best");
            msg(j, sec == null ? "Aún no has derrotado monstruos." : "Tu bestiario:");
            if (sec != null) for (String k : sec.getKeys(false)) msg(j, especie(EntityType.valueOf(k)) + ": " + sec.getInt(k) + " · " + titulo(sec.getInt(k)));
        } else if (c.equals("aventura")) {
            for (String l : new String[]{"/perfil [jugador] - nivel, rango y habilidades", "/contratos - misiones diarias",
                    "/top o /top clanes", "/clan crear|invitar|unir|salir|info", "/cazar - jugadores buscados", "/evento - evento actual", "/aventura bestiario", "/aventura meta"}) msg(s, l);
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

    private void botin(Player p, int n) {
        premio(p, Material.IRON_INGOT, n);
        premio(p, Material.COOKED_BEEF, n);
        premio(p, Material.EXPERIENCE_BOTTLE, n);
    }

    private String especie(EntityType t) {
        return switch (t) {
            case ZOMBIE -> "Zombi"; case SKELETON -> "Esqueleto"; case SPIDER -> "Araña"; case CREEPER -> "Creeper";
            case ENDERMAN -> "Enderman"; case DROWNED -> "Ahogado"; case WITCH -> "Bruja"; case HUSK -> "Zombi momificado";
            case STRAY -> "Esqueleto errante"; case CAVE_SPIDER -> "Araña de cueva"; case PHANTOM -> "Fantasma";
            case BLAZE -> "Blaze"; case ZOMBIE_VILLAGER -> "Aldeano zombi"; case WITHER_SKELETON -> "Esqueleto del Wither";
            default -> t.name().toLowerCase().replace('_', ' ');
        };
    }

    private String titulo(int n) { return n >= 100 ? "Leyenda cazadora" : n >= 50 ? "Experto" : n >= 10 ? "Cazador" : "Novato"; }

    private void bestiario(Player p, EntityType t) {
        String k = "best." + t.name();
        suma(p.getUniqueId(), k, 1);
        int n = dato(p.getUniqueId(), k);
        if (n == 10 || n == 50 || n == 100) {
            premio(p, Material.EXPERIENCE_BOTTLE, n / 5);
            anuncio(p.getName() + " ahora es " + titulo(n) + " de " + especie(t));
        }
    }

    private void semana() {
        var hoy = LocalDate.now(ZoneId.of(getConfig().getString("zona-horaria", "UTC")));
        String s = hoy.get(java.time.temporal.IsoFields.WEEK_BASED_YEAR) + "-" + hoy.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR);
        if (s.equals(datos.getString("meta.semana"))) return;
        datos.set("meta.semana", s);
        datos.set("meta.total", 0);
        datos.set("meta.participantes", null);
    }

    private void meta(Player p) {
        semana();
        int objetivo = getConfig().getInt("meta-semanal", 500), total = datos.getInt("meta.total");
        if (total >= objetivo) return;
        List<String> gente = datos.getStringList("meta.participantes");
        if (!gente.contains(p.getUniqueId().toString())) gente.add(p.getUniqueId().toString());
        datos.set("meta.participantes", gente);
        datos.set("meta.total", ++total);
        if (total < objetivo) return;
        anuncio("¡META DEL SERVIDOR CUMPLIDA! Premio para todos los que participaron.");
        Set<String> pendientes = new HashSet<>(datos.getStringList("meta.pendientes"));
        for (String id : gente) {
            Player j = Bukkit.getPlayer(UUID.fromString(id));
            if (j != null) botin(j, 8); else pendientes.add(id);
        }
        datos.set("meta.pendientes", new ArrayList<>(pendientes));
    }

    private void lunaSangrienta() {
        long hora = Bukkit.getWorlds().get(0).getTime();
        boolean noche = hora >= 13000 && hora < 23000;
        if (noche && !nocheVista && !Bukkit.getOnlinePlayers().isEmpty() && ThreadLocalRandom.current().nextInt(100) < 15) {
            luna = true;
            caidos.clear();
            anuncio("☾ ¡LUNA SANGRIENTA! Los monstruos son más fuertes. Sobrevive hasta el amanecer.");
        }
        if (!noche && luna) {
            luna = false;
            for (Player p : Bukkit.getOnlinePlayers())
                if (p.getGameMode() == GameMode.SURVIVAL && !caidos.contains(p.getUniqueId())) { botin(p, 4); xp(p, 50); }
            anuncio("Amaneció. Los sobrevivientes recibieron su premio.");
        }
        nocheVista = noche;
    }

    @EventHandler(ignoreCancelled = true) public void alAparecer(CreatureSpawnEvent e) {
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL || !(e.getEntity() instanceof Monster m)) return;
        if (luna) {
            m.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 12000, 0));
            m.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 12000, 0));
        }
        if (ThreadLocalRandom.current().nextInt(100) < getConfig().getInt("porcentaje-elite", 12)) {
            var vida = m.getAttribute(Attribute.MAX_HEALTH);
            vida.setBaseValue(vida.getValue() * 2);
            m.setHealth(vida.getValue());
            m.addScoreboardTag("av_elite");
        }
    }

    private void poder() {
        if (!(Bukkit.getEntity(jefe) instanceof LivingEntity j)) return;
        for (Entity x : j.getNearbyEntities(8, 4, 8)) {
            if (!(x instanceof Player p) || p.getGameMode() != GameMode.SURVIVAL) continue;
            switch (j.getType()) {
                case SKELETON -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                case SPIDER -> p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 60, 0));
                case DROWNED -> { p.getWorld().strikeLightningEffect(p.getLocation()); p.damage(3, j); }
                default -> { j.setHealth(Math.min(150, j.getHealth() + 8)); nombrar(j); }
            }
        }
    }

    private void mensajero() {
        Player p = Bukkit.getPlayer(portador);
        if (p == null) { terminar(false); return; }
        if (!p.getWorld().equals(destino.getWorld())) return;
        double d = Math.hypot(p.getX() - destino.getX(), p.getZ() - destino.getZ());
        p.sendActionBar(txt("✉ Entrega en X " + destino.getBlockX() + " Z " + destino.getBlockZ() + " · " + (int) d + " bloques · " + segundos + " s", NamedTextColor.GOLD));
        if (d <= 8) {
            botin(p, 10);
            xp(p, 120);
            anuncio("✉ ¡" + p.getName() + " entregó el paquete!");
            terminar(false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void robar(EntityDamageByEntityEvent e) {
        if (portador == null || !e.getEntity().getUniqueId().equals(portador)) return;
        Entity d = e.getDamager();
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player s) d = s;
        if (!(d instanceof Player ladron) || ladron.getUniqueId().equals(portador) || System.currentTimeMillis() - ultimoRobo < 10_000) return;
        ultimoRobo = System.currentTimeMillis();
        e.getEntity().setGlowing(false);
        portador = ladron.getUniqueId();
        ladron.setGlowing(true);
        anuncio("✉ ¡" + ladron.getName() + " robó el paquete!");
    }

    @EventHandler public void alSalir(PlayerQuitEvent e) { e.getPlayer().setGlowing(false); }

    // Nombre y vida sobre cada criatura
    private void nombrar(LivingEntity m) {
        if (!(m instanceof Mob) || m.isDead()) return;
        var tags = m.getScoreboardTags();
        boolean jefazo = tags.contains("av_jefe"), elite = tags.contains("av_elite");
        // No tocar mascotas ni animales que un jugador bautizó con etiqueta
        if (m.customName() != null && !tags.contains("av_nombre") && !jefazo && !elite) return;
        Component base = Component.translatable(m.getType().translationKey());
        if (jefazo) base = txt("☠ JEFE: " + tituloJefe, NamedTextColor.DARK_RED);
        else if (elite) base = txt("★ ÉLITE ", NamedTextColor.RED).append(base.color(NamedTextColor.RED));
        else base = base.color(NamedTextColor.WHITE);
        double max = m.getAttribute(Attribute.MAX_HEALTH).getValue();
        m.customName(base.append(txt(" ❤ " + (int) Math.ceil(m.getHealth()) + "/" + (int) Math.ceil(max),
                m.getHealth() > max / 2 ? NamedTextColor.GREEN : NamedTextColor.GOLD)));
        m.setCustomNameVisible(jefazo || elite || getConfig().getBoolean("vida-siempre-visible", true));
        m.addScoreboardTag("av_nombre");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void nombreAlAparecer(CreatureSpawnEvent e) {
        LivingEntity m = e.getEntity();
        Bukkit.getScheduler().runTask(this, () -> nombrar(m));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void vidaAlDaño(EntityDamageEvent e) {
        if (e.getEntity() instanceof Mob m) Bukkit.getScheduler().runTask(this, () -> nombrar(m));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void vidaAlCurar(EntityRegainHealthEvent e) {
        if (e.getEntity() instanceof Mob m) Bukkit.getScheduler().runTask(this, () -> nombrar(m));
    }

    private void material(Player p) {
        Material[] tipos = {Material.GOLD_INGOT, Material.COAL, Material.OAK_LOG, Material.REDSTONE, Material.EMERALD};
        int[] cantidad = {4, 12, 16, 12, 2};
        int i = ThreadLocalRandom.current().nextInt(tipos.length);
        premio(p, tipos[i], cantidad[i]);
    }

    private void herramienta(Player p) {
        Material[] tipos = {Material.IRON_SWORD, Material.IRON_PICKAXE, Material.BOW, Material.IRON_AXE};
        Enchantment[] magia = {Enchantment.SHARPNESS, Enchantment.EFFICIENCY, Enchantment.POWER, Enchantment.EFFICIENCY};
        int[] nivel = {2, 3, 2, 2};
        int i = ThreadLocalRandom.current().nextInt(tipos.length);
        ItemStack it = new ItemStack(tipos[i]);
        it.addEnchantment(magia[i], nivel[i]);
        p.getInventory().addItem(it).values().forEach(x -> p.getWorld().dropItemNaturally(p.getLocation(), x));
        msg(p, "¡Recibiste una herramienta encantada!");
    }

    private void pocion(Player p) {
        PotionEffectType[] tipos = {PotionEffectType.WATER_BREATHING, PotionEffectType.HASTE, PotionEffectType.NIGHT_VISION,
                PotionEffectType.FIRE_RESISTANCE, PotionEffectType.SPEED, PotionEffectType.JUMP_BOOST};
        String[] nombres = {"Respiración acuática", "Prisa minera", "Visión nocturna", "Resistencia al fuego", "Velocidad", "Salto"};
        int i = ThreadLocalRandom.current().nextInt(tipos.length);
        ItemStack it = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) it.getItemMeta();
        meta.addCustomEffect(new PotionEffect(tipos[i], 20 * 180, 0), true);
        meta.setColor(Color.AQUA);
        meta.displayName(txt("Poción de " + nombres[i] + " (3 min)", NamedTextColor.AQUA));
        it.setItemMeta(meta);
        p.getInventory().addItem(it).values().forEach(x -> p.getWorld().dropItemNaturally(p.getLocation(), x));
        msg(p, "El jefe soltó una poción de " + nombres[i] + ".");
    }
}
