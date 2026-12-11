package id.duel;

import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Queues, matchmaking and the life of a duel. */
public class DuelManager {

    public enum Phase { COUNTDOWN, FIGHT, ENDING }

    public static class Duel {
        public final Kit kit;
        public final Arenas.Arena arena;
        public final UUID a, b;
        public Phase phase = Phase.COUNTDOWN;
        public int seconds;
        public BukkitTask task;

        Duel(Kit kit, Arenas.Arena arena, UUID a, UUID b) {
            this.kit = kit;
            this.arena = arena;
            this.a = a;
            this.b = b;
        }

        public UUID other(UUID id) {
            return id.equals(a) ? b : a;
        }
    }

    /** What a player had before the duel, so we can give it back. */
    private record State(ItemStack[] contents, Location loc, GameMode mode, int level, float exp, boolean flight) {}

    private record Pending(String kitId, UUID a, UUID b) {}

    private final Duels pl;
    private final File stateFile;
    private final Map<String, Deque<UUID>> queues = new HashMap<>();
    private final Map<UUID, String> queued = new HashMap<>();
    private final Map<UUID, Duel> inDuel = new HashMap<>();
    private final Deque<Pending> waiting = new ArrayDeque<>();
    private final Map<UUID, State> states = new HashMap<>();

    public DuelManager(Duels pl) {
        this.pl = pl;
        this.stateFile = new File(pl.getDataFolder(), "states.yml");
    }

    public Duel duelOf(UUID id) {
        return inDuel.get(id);
    }

    public boolean isQueued(Player p) {
        return queued.containsKey(p.getUniqueId());
    }

    public int waitingCount(String kitId) {
        Deque<UUID> q = queues.get(kitId);
        return q == null ? 0 : q.size();
    }

    private String name(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) return p.getName();
        String n = Bukkit.getOfflinePlayer(id).getName();
        return n == null ? "Player" : n;
    }

    // ------------------------------------------------------------ queue

    public void queue(Player p, Kit kit) {
        if (!pl.ready()) {
            p.sendMessage("§cDuels are not set up yet.");
            return;
        }
        UUID id = p.getUniqueId();
        if (inDuel.containsKey(id)) {
            p.sendMessage("§cYou are already in a duel.");
            return;
        }
        leaveQueue(p, false);

        Deque<UUID> q = queues.computeIfAbsent(kit.id, k -> new ArrayDeque<>());
        Player opponent = null;
        while (!q.isEmpty()) {
            UUID u = q.poll();
            queued.remove(u);
            Player op = Bukkit.getPlayer(u);
            if (op != null && op.isOnline() && !inDuel.containsKey(u)) {
                opponent = op;
                break;
            }
        }
        if (opponent == null) {
            q.add(id);
            queued.put(id, kit.id);
            p.sendMessage("§aSearching for an opponent with the §r" + pl.col(kit.name) + " §akit... §7(/pvp leave to cancel)");
            return;
        }
        match(kit, opponent, p);
    }

    public void leave(Player p) {
        if (inDuel.containsKey(p.getUniqueId())) {
            forfeit(p);
            p.sendMessage("§eYou forfeited the duel.");
            return;
        }
        leaveQueue(p, true);
    }

    public void leaveQueue(Player p, boolean message) {
        UUID id = p.getUniqueId();
        boolean was = false;
        String kitId = queued.remove(id);
        if (kitId != null) {
            Deque<UUID> q = queues.get(kitId);
            if (q != null) q.remove(id);
            was = true;
        }
        Pending found = null;
        for (Pending pd : waiting)
            if (pd.a().equals(id) || pd.b().equals(id)) found = pd;
        if (found != null) {
            waiting.remove(found);
            was = true;
            UUID otherId = found.a().equals(id) ? found.b() : found.a();
            Player op = Bukkit.getPlayer(otherId);
            Kit k = pl.kits.get(found.kitId());
            if (op != null && k != null) {
                op.sendMessage("§eYour opponent left. Searching again...");
                queue(op, k);
            }
        }
        if (message) p.sendMessage(was ? "§eYou left the queue." : "§7You are not in a queue.");
    }

    private void match(Kit kit, Player p1, Player p2) {
        Arenas.Arena arena = pl.arenas.take();
        if (arena == null) {
            waiting.add(new Pending(kit.id, p1.getUniqueId(), p2.getUniqueId()));
            String msg = "§eOpponent found! All arenas are busy, your duel starts as soon as one is free.";
            p1.sendMessage(msg);
            p2.sendMessage(msg);
            return;
        }
        begin(kit, arena, p1, p2);
    }

    /** Called whenever an arena becomes free. */
    public void startWaiting() {
        Pending pd;
        while ((pd = waiting.peek()) != null) {
            Kit kit = pl.kits.get(pd.kitId());
            Player p1 = Bukkit.getPlayer(pd.a());
            Player p2 = Bukkit.getPlayer(pd.b());
            if (kit == null || p1 == null || p2 == null) {
                waiting.poll();
                if (kit != null) {
                    if (p1 != null) queue(p1, kit);
                    if (p2 != null) queue(p2, kit);
                }
                continue;
            }
            Arenas.Arena arena = pl.arenas.take();
            if (arena == null) return;
            waiting.poll();
            begin(kit, arena, p1, p2);
        }
    }

    // ------------------------------------------------------------ duel

    private void begin(Kit kit, Arenas.Arena arena, Player p1, Player p2) {
        Duel d = new Duel(kit, arena, p1.getUniqueId(), p2.getUniqueId());
        inDuel.put(d.a, d);
        inDuel.put(d.b, d);
        int r = pl.arenas.radius();
        prepare(p1, kit, arena.spawn(0, r));
        prepare(p2, kit, arena.spawn(1, r));
        d.seconds = pl.getConfig().getInt("countdown", 5);

        String msg = "§6Duel: §e" + p1.getName() + " §7vs §e" + p2.getName() + " §7(" + pl.col(kit.name) + "§7)";
        p1.sendMessage(msg);
        p2.sendMessage(msg);

        // Some inventory plugins swap items when the world changes, so give the kit once more shortly after
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (d.phase != Phase.COUNTDOWN) return;
            for (UUID id : new UUID[]{d.a, d.b}) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.getInventory().setContents(kit.copyContents());
            }
        }, 4L);

        d.task = new BukkitRunnable() {
            @Override
            public void run() {
                tick(d);
            }
        }.runTaskTimer(pl, 20L, 20L);
    }

    private void prepare(Player p, Kit kit, Location spawn) {
        saveState(p);
        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.setGameMode(GameMode.SURVIVAL);
        p.setFlying(false);
        p.setAllowFlight(false);
        p.teleport(spawn);
        p.getInventory().setContents(kit.copyContents());
        p.setHealth(p.getMaxHealth());
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setFireTicks(0);
        p.setFallDistance(0f);
        p.setLevel(0);
        p.setExp(0f);
    }

    private void tick(Duel d) {
        if (d.phase == Phase.COUNTDOWN) {
            if (d.seconds > 0) {
                title(d, "§e" + d.seconds, "§7Get ready!");
                d.seconds--;
            } else {
                d.phase = Phase.FIGHT;
                d.seconds = pl.getConfig().getInt("time-limit", 300);
                title(d, "§c§lFIGHT!", "");
            }
        } else if (d.phase == Phase.FIGHT) {
            d.seconds--;
            if (d.seconds <= 0) finish(d, null, "time limit reached");
        }
    }

    private void title(Duel d, String main, String sub) {
        Title t = Title.title(pl.sec(main), pl.sec(sub),
                Title.Times.times(Duration.ofMillis(0), Duration.ofMillis(900), Duration.ofMillis(100)));
        for (UUID id : new UUID[]{d.a, d.b}) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.showTitle(t);
        }
    }

    private void tell(Duel d, String msg) {
        for (UUID id : new UUID[]{d.a, d.b}) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.sendMessage(msg);
        }
    }

    /** winner == null means a draw. */
    public void finish(Duel d, UUID winner, String reason) {
        if (d.phase == Phase.ENDING) return;
        d.phase = Phase.ENDING;
        if (d.task != null) d.task.cancel();

        String kn = pl.col(d.kit.name);
        if (winner != null) {
            UUID loser = d.other(winner);
            String wn = name(winner);
            String ln = name(loser);
            tell(d, "§6" + wn + " §ewon the §r" + kn + " §educl against §6" + ln + "§e! §7(" + reason + ")");
            pl.stats.addWin(winner, wn);
            pl.stats.addLoss(loser, ln);
            runCommands(d.kit.winCommands, wn, ln, d.kit);
            runCommands(d.kit.loseCommands, ln, wn, d.kit);
            Player l = Bukkit.getPlayer(loser);
            if (l != null && l.isOnline() && !l.isDead()) l.setGameMode(GameMode.SPECTATOR);
        } else {
            tell(d, "§eThe duel ended in a draw. §7(" + reason + ")");
        }
        if (pl.isEnabled())
            Bukkit.getScheduler().runTaskLater(pl, () -> release(d), pl.getConfig().getInt("end-delay", 3) * 20L);
    }

    /** %player% = the player the reward is for, %opponent% = the other one, %kit% = kit id. */
    private void runCommands(List<String> cmds, String player, String opponent, Kit kit) {
        for (String c : cmds) {
            String cmd = c.replace("%player%", player).replace("%opponent%", opponent).replace("%kit%", kit.id);
            if (cmd.startsWith("/")) cmd = cmd.substring(1);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
        }
    }

    /** Sends the players home and rebuilds the arena. */
    private void release(Duel d) {
        for (UUID id : new UUID[]{d.a, d.b}) {
            inDuel.remove(id, d);
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;
            if (!p.isDead()) restore(p);   // dead players are restored when they respawn
        }
        pl.arenas.reset(d.arena, () -> startWaiting());
    }

    /** A player quits or types /pvp leave during a duel: the other one wins. */
    public void forfeit(Player p) {
        UUID id = p.getUniqueId();
        Duel d = inDuel.get(id);
        if (d == null) return;
        inDuel.remove(id, d);
        restore(p);
        if (d.phase != Phase.ENDING) finish(d, d.other(id), "opponent left");
    }

    public void onRespawn(PlayerRespawnEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        Duel d = inDuel.get(id);
        if (d != null) {
            e.setRespawnLocation(d.arena.spawn(0, pl.arenas.radius()).add(0, 3, 0));
            return;
        }
        State s = states.get(id);
        if (s != null) {
            if (s.loc() != null && s.loc().getWorld() != null) e.setRespawnLocation(s.loc());
            Player p = e.getPlayer();
            if (pl.isEnabled()) Bukkit.getScheduler().runTaskLater(pl, () -> restore(p), 2L);
        }
    }

    public void shutdown() {
        for (Duel d : new HashSet<>(inDuel.values())) {
            if (d.task != null) d.task.cancel();
            for (UUID id : new UUID[]{d.a, d.b}) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) restore(p);
            }
        }
        inDuel.clear();
    }

    // ------------------------------------------------------------ saving what the player had

    private void saveState(Player p) {
        State s = new State(Kit.copy(p.getInventory().getContents()), p.getLocation(), p.getGameMode(),
                p.getLevel(), p.getExp(), p.getAllowFlight());
        states.put(p.getUniqueId(), s);
        persist(p.getUniqueId(), s);
    }

    private void restore(Player p) {
        UUID id = p.getUniqueId();
        State s = states.remove(id);
        if (s == null) return;
        deleteState(id);

        p.getInventory().clear();
        p.getActivePotionEffects().forEach(e -> p.removePotionEffect(e.getType()));
        p.setFireTicks(0);
        p.setFallDistance(0f);
        p.setHealth(p.getMaxHealth());
        p.setFoodLevel(20);
        Location dest = s.loc() != null ? s.loc() : Bukkit.getWorlds().get(0).getSpawnLocation();
        p.teleport(dest);
        applyState(p, s);
        if (pl.isEnabled()) {
            Bukkit.getScheduler().runTaskLater(pl, () -> {
                if (p.isOnline() && !inDuel.containsKey(id)) applyState(p, s);
            }, 4L);
        }
    }

    private void applyState(Player p, State s) {
        p.setGameMode(s.mode());
        p.setAllowFlight(s.flight());
        p.getInventory().setContents(Kit.copy(s.contents()));
        p.setLevel(s.level());
        p.setExp(s.exp());
    }

    /** Saved on disk too, so items come back even if the server crashes during a duel. */
    private void persist(UUID id, State s) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile);
        String b = "states." + id;
        y.set(b + ".items", Arrays.asList(s.contents()));
        y.set(b + ".world", s.loc().getWorld().getName());
        y.set(b + ".x", s.loc().getX());
        y.set(b + ".y", s.loc().getY());
        y.set(b + ".z", s.loc().getZ());
        y.set(b + ".yaw", (double) s.loc().getYaw());
        y.set(b + ".pitch", (double) s.loc().getPitch());
        y.set(b + ".mode", s.mode().name());
        y.set(b + ".level", s.level());
        y.set(b + ".exp", (double) s.exp());
        y.set(b + ".flight", s.flight());
        write(y);
    }

    private void deleteState(UUID id) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile);
        y.set("states." + id, null);
        write(y);
    }

    private void write(YamlConfiguration y) {
        try {
            y.save(stateFile);
        } catch (IOException e) {
            pl.getLogger().warning("Could not save states.yml: " + e.getMessage());
        }
    }

    /** When a player joins and there are leftover items from a duel (server crash), give them back. */
    public void recover(Player p) {
        UUID id = p.getUniqueId();
        if (!p.isOnline() || inDuel.containsKey(id) || states.containsKey(id)) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(stateFile);
        ConfigurationSection s = y.getConfigurationSection("states." + id);
        if (s == null) return;

        ItemStack[] items = new ItemStack[Kit.SLOTS];
        List<?> l = s.getList("items");
        if (l != null) {
            for (int i = 0; i < Math.min(items.length, l.size()); i++)
                if (l.get(i) instanceof ItemStack is) items[i] = is;
        }
        World w = Bukkit.getWorld(s.getString("world", ""));
        Location loc = w == null ? null : new Location(w, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"),
                (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
        GameMode mode;
        try {
            mode = GameMode.valueOf(s.getString("mode", "SURVIVAL"));
        } catch (IllegalArgumentException e) {
            mode = GameMode.SURVIVAL;
        }
        states.put(id, new State(items, loc, mode, s.getInt("level"), (float) s.getDouble("exp"), s.getBoolean("flight")));
        restore(p);
        p.sendMessage("§eYour items from before the duel were restored.");
    }
}
