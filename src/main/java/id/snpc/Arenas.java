package id.duel;

import org.bukkit.Bukkit;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;

/** The void world with the duel arenas. Every arena is rebuilt from scratch after each duel. */
public class Arenas {

    public static class Arena {
        public final int index;
        public final Location center;   // block in the middle of the floor
        public boolean busy;

        Arena(int index, Location center) {
            this.index = index;
            this.center = center;
        }

        /** side 0 = west edge (looks east), side 1 = east edge (looks west). */
        public Location spawn(int side, int radius) {
            double off = radius - 3;
            Location l = center.clone().add(0.5 + (side == 0 ? -off : off), 1, 0.5);
            l.setYaw(side == 0 ? -90f : 90f);
            l.setPitch(0f);
            return l;
        }
    }

    private final Duels pl;
    public World world;
    private final List<Arena> list = new ArrayList<>();

    public Arenas(Duels pl) {
        this.pl = pl;
    }

    public int radius() {
        return Math.max(6, pl.getConfig().getInt("arena-radius", 14));
    }

    private Material mat(String key, Material def) {
        Material m = Material.matchMaterial(pl.getConfig().getString(key, def.name()));
        return m == null || m.isAir() ? def : m;
    }

    /** Creates (or loads) the void world and the arena list. With build=true the floors are built too. */
    public boolean init(boolean build) {
        String name = pl.getConfig().getString("world", "pvp_duels");
        World w = Bukkit.getWorld(name);
        if (w == null) {
            w = new WorldCreator(name)
                    .generator(new VoidGenerator())
                    .environment(World.Environment.NORMAL)
                    .createWorld();
        }
        if (w == null) return false;
        world = w;

        int floorY = pl.getConfig().getInt("floor-y", 64);
        w.setSpawnLocation(0, floorY + 1, 0);
        w.setTime(6000);
        w.setStorm(false);
        w.setDifficulty(Difficulty.NORMAL);

        list.clear();
        int count = Math.max(1, pl.getConfig().getInt("arenas", 4));
        for (int i = 0; i < count; i++) {
            Arena a = new Arena(i, new Location(w, i * 300, floorY, 0));
            list.add(a);
            if (build) buildFloor(a);
        }
        return true;
    }

    public Arena take() {
        for (Arena a : list) {
            if (!a.busy) {
                a.busy = true;
                return a;
            }
        }
        return null;
    }

    /** Wipes and rebuilds every arena (used on startup, in case the server stopped mid-duel). */
    public void resetAll() {
        for (Arena a : list) {
            a.busy = true;
            reset(a, () -> pl.duels.startWaiting());
        }
    }

    public void buildFloor(Arena a) {
        int r = radius();
        Material floor = mat("floor-material", Material.SMOOTH_STONE);
        Material edge = mat("edge-material", Material.POLISHED_BLACKSTONE_BRICKS);
        World w = a.center.getWorld();
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int d = dx * dx + dz * dz;
                if (d > r * r) continue;
                Material m = d >= (r - 1) * (r - 1) ? edge : floor;
                w.getBlockAt(a.center.getBlockX() + dx, a.center.getBlockY(), a.center.getBlockZ() + dz).setType(m, false);
            }
        }
    }

    /** Removes entities, clears everything above and below the floor, then rebuilds the floor. */
    public void reset(Arena a, Runnable done) {
        final World w = a.center.getWorld();
        final int cx = a.center.getBlockX();
        final int cy = a.center.getBlockY();
        final int cz = a.center.getBlockZ();
        final int r = radius() + 8;
        final int h = Math.max(20, pl.getConfig().getInt("arena-height", 40));

        for (Entity e : w.getNearbyEntities(a.center, r, h, r))
            if (!(e instanceof Player)) e.remove();

        new BukkitRunnable() {
            int layer = -3;

            @Override
            public void run() {
                // A few layers per tick so the server doesn't lag
                for (int i = 0; i < 6 && layer <= h; i++, layer++) {
                    for (int x = -r; x <= r; x++)
                        for (int z = -r; z <= r; z++)
                            w.getBlockAt(cx + x, cy + layer, cz + z).setType(Material.AIR, false);
                }
                if (layer > h) {
                    cancel();
                    buildFloor(a);
                    a.busy = false;
                    if (done != null) done.run();
                }
            }
        }.runTaskTimer(pl, 1L, 1L);
    }
}
