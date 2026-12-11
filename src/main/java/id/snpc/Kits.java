package id.duel;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** All kits, saved in kits.yml. */
public class Kits {

    private final Duels pl;
    private final File file;
    private final Map<String, Kit> kits = new LinkedHashMap<>();

    public Kits(Duels pl) {
        this.pl = pl;
        this.file = new File(pl.getDataFolder(), "kits.yml");
        load();
    }

    public void load() {
        kits.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection s = y.getConfigurationSection("kits");
        if (s == null) return;
        for (String id : s.getKeys(false)) {
            ConfigurationSection ks = s.getConfigurationSection(id);
            if (ks != null) kits.put(id, Kit.load(id, ks));
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Kit k : kits.values()) k.save(y.createSection("kits." + k.id));
        try {
            y.save(file);
        } catch (IOException e) {
            pl.getLogger().warning("Could not save kits.yml: " + e.getMessage());
        }
    }

    public Kit get(String id) {
        return kits.get(id);
    }

    public Collection<Kit> all() {
        return kits.values();
    }

    public Kit create(String id, String name) {
        Kit k = new Kit(id, name);
        kits.put(id, k);
        save();
        return k;
    }

    public void delete(String id) {
        kits.remove(id);
        save();
    }

    /** Two starter kits so the menu isn't empty after /pvp setup. Edit them with /pvp edit. */
    public void createDefaults() {
        Kit mace = create("mace", "&6Mace PvP");
        mace.icon = Material.MACE;
        starter(mace, Material.MACE, Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
                Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS);
        mace.contents[2] = new ItemStack(Material.WIND_CHARGE, 64);

        Kit sword = create("sword", "&bSword PvP");
        sword.icon = Material.DIAMOND_SWORD;
        starter(sword, Material.DIAMOND_SWORD, Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE,
                Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS);
        save();
    }

    private void starter(Kit k, Material weapon, Material helmet, Material chest, Material legs, Material boots) {
        k.contents[0] = new ItemStack(weapon);
        k.contents[1] = new ItemStack(Material.GOLDEN_APPLE, 16);
        k.contents[36] = new ItemStack(boots);
        k.contents[37] = new ItemStack(legs);
        k.contents[38] = new ItemStack(chest);
        k.contents[39] = new ItemStack(helmet);
        k.contents[40] = new ItemStack(Material.SHIELD);
    }
}
