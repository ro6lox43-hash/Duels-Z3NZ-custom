package id.duel;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** One PvP kit: the items, the icon in the menu and the rewards. */
public class Kit {

    public static final int SLOTS = 41;   // 36 inventory + 4 armor + offhand

    public final String id;
    public String name;
    public Material icon = Material.IRON_SWORD;
    public ItemStack[] contents = new ItemStack[SLOTS];
    public List<String> winCommands = new ArrayList<>();
    public List<String> loseCommands = new ArrayList<>();

    public Kit(String id, String name) {
        this.id = id;
        this.name = name;
    }

    public ItemStack[] copyContents() {
        return copy(contents);
    }

    public static ItemStack[] copy(ItemStack[] src) {
        ItemStack[] out = new ItemStack[SLOTS];
        for (int i = 0; i < Math.min(SLOTS, src.length); i++)
            out[i] = src[i] == null ? null : src[i].clone();
        return out;
    }

    public void save(ConfigurationSection s) {
        s.set("name", name);
        s.set("icon", icon.name());
        s.set("items", Arrays.asList(contents));
        s.set("win-commands", winCommands);
        s.set("lose-commands", loseCommands);
    }

    public static Kit load(String id, ConfigurationSection s) {
        Kit k = new Kit(id, s.getString("name", "&f" + id));
        Material m = Material.matchMaterial(s.getString("icon", "IRON_SWORD"));
        if (m != null && !m.isAir()) k.icon = m;
        List<?> items = s.getList("items");
        if (items != null) {
            for (int i = 0; i < Math.min(SLOTS, items.size()); i++)
                if (items.get(i) instanceof ItemStack is) k.contents[i] = is;
        }
        k.winCommands = new ArrayList<>(s.getStringList("win-commands"));
        k.loseCommands = new ArrayList<>(s.getStringList("lose-commands"));
        return k;
    }
}
