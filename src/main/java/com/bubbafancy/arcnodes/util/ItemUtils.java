package com.bubbafancy.arcnodes.util;

import com.bubbafancy.arcnodes.ArcNodesPlugin;
import com.bubbafancy.arcnodes.model.DropDefinition;
import com.bubbafancy.arcnodes.model.NodeType;
import org.bukkit.ChatColor;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

public class ItemUtils {

    private static final NamespacedKey NODE_KEY = new NamespacedKey(ArcNodesPlugin.getInstance(), "node_key");

    public static ItemStack buildNodeItem(NodeType type, int amount) {
        ItemStack item = new ItemStack(type.getDefaultBlock(), amount);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', type.getDisplayName()));

        List<String> lore = new ArrayList<>();
        // Add configured per-node item lore (multiline)
        if (type.getItemLore() != null && !type.getItemLore().isEmpty()) {
            for (String line : type.getItemLore()) {
                lore.add(ChatColor.translateAlternateColorCodes('&', line));
            }
        }

        meta.setLore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);

        // Store node key in the item's persistent data container (hidden)
        meta.getPersistentDataContainer().set(NODE_KEY, PersistentDataType.STRING, type.getKey());

        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack buildCustomItem(DropDefinition drop) {
        ItemStack item = new ItemStack(drop.getMaterial(), drop.getAmount());
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        if (drop.getDisplayName() != null) {
            meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', drop.getDisplayName()));
        }
        List<String> colored = new ArrayList<>();
        for (String s : drop.getLore()) {
            colored.add(ChatColor.translateAlternateColorCodes('&', s));
        }
        if (!colored.isEmpty()) meta.setLore(colored);
        if (drop.isEnchanted()) {
            meta.addEnchant(org.bukkit.enchantments.Enchantment.DURABILITY, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack buildCustomItem(org.bukkit.Material material, String name, List<String> lore, boolean enchanted, int amount) {
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return item;
        if (name != null) meta.setDisplayName(ChatColor.translateAlternateColorCodes('&', name));
        List<String> colored = new ArrayList<>();
        if (lore != null) {
            for (String s : lore) colored.add(ChatColor.translateAlternateColorCodes('&', s));
            if (!colored.isEmpty()) meta.setLore(colored);
        }
        if (enchanted) {
            meta.addEnchant(org.bukkit.enchantments.Enchantment.DURABILITY, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        }
        item.setItemMeta(meta);
        return item;
    }

    /**
     * Returns the NodeType associated with the given node item, or null if it isn't a node item.
     * Checks the persistent data container (hidden) first; falls back to legacy visible-lore check.
     */
    public static NodeType nodeTypeFromItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return null;

        // Preferred: hidden PDC key
        if (meta.getPersistentDataContainer().has(NODE_KEY, PersistentDataType.STRING)) {
            String key = meta.getPersistentDataContainer().get(NODE_KEY, PersistentDataType.STRING);
            if (key != null) {
                NodeType nt = NodeType.getByKey(key);
                if (nt != null) return nt;
            }
        }

        // Backwards-compatibility: fallback to visible lore identifier (older items)
        if (meta.getLore() != null) {
            List<String> lore = meta.getLore();
            for (NodeType nt : NodeType.getAll().values()) {
                if (item.getType() == nt.getDefaultBlock()) {
                    for (String line : lore) {
                        if (line != null && line.toLowerCase().contains(nt.getKey().toLowerCase())) {
                            return nt;
                        }
                    }
                }
            }
        }

        return null;
    }
}