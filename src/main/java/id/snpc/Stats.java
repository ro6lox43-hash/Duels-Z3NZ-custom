package id.duel;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/** Wins and losses per player, saved in stats.yml. */
public class Stats {

    private final File file;
    private final YamlConfiguration y;

    public Stats(Duels pl) {
        file = new File(pl.getDataFolder(), "stats.yml");
        y = YamlConfiguration.loadConfiguration(file);
    }

    public int wins(UUID id) {
        return y.getInt(id + ".wins");
    }

    public int losses(UUID id) {
        return y.getInt(id + ".losses");
    }

    public void addWin(UUID id, String name) {
        y.set(id + ".name", name);
        y.set(id + ".wins", wins(id) + 1);
        save();
    }

    public void addLoss(UUID id, String name) {
        y.set(id + ".name", name);
        y.set(id + ".losses", losses(id) + 1);
        save();
    }

    private void save() {
        try {
            y.save(file);
        } catch (IOException ignored) {
        }
    }
}
