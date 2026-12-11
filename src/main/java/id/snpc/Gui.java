package id.duel;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.ArrayList;
import java.util.List;

/** Marks one of our menus so clicks can be recognised. */
public class Gui implements InventoryHolder {

    public enum Type { PLAY, EDIT_KITS, EDIT_KIT, PREVIEW }

    public final Type type;
    public final String kit;                                   // kit id (EDIT_KIT / PREVIEW)
    public final List<String> ids = new ArrayList<>();         // kit ids in slot order (PLAY / EDIT_KITS)
    public Inventory inv;

    public Gui(Type type, String kit) {
        this.type = type;
        this.kit = kit;
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }
}
