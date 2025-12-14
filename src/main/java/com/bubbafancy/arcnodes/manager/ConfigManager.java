package com.bubbafancy.arcnodes.manager;

import com.bubbafancy.arcnodes.ArcNodesPlugin;
import com.bubbafancy.arcnodes.model.DropDefinition;
import com.bubbafancy.arcnodes.model.NodeType;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public class ConfigManager {

    private final ArcNodesPlugin plugin;
    private final FileConfiguration cfg;

    public ConfigManager(ArcNodesPlugin plugin) {
        this.plugin = plugin;
        this.cfg = plugin.getConfig();
    }

    public void load() {
        Map<String, NodeType> nodes = new HashMap<>();
        ConfigurationSection section = cfg.getConfigurationSection("nodes");
        if (section == null) {
            plugin.getLogger().warning("No nodes configured in config.yml");
            return;
        }
        for (String key : section.getKeys(false)) {
            try {
                ConfigurationSection n = section.getConfigurationSection(key);
                if (n == null) {
                    plugin.getLogger().warning("Node section is null for key: " + key);
                    continue;
                }
                String display = n.getString("display-name", key);
                Material defaultBlock = Material.valueOf(n.getString("default-block", "STONE"));
                Material generatedBlock = Material.valueOf(n.getString("generated-block", defaultBlock.name()));
                long genSeconds = n.getLong("generation-time-seconds", 300);

                // tolerant item-lore parsing: allow either List<String> or single String
                List<String> itemLore = new ArrayList<>();
                Object rawItemLore = n.get("item-lore");
                if (rawItemLore instanceof List) {
                    @SuppressWarnings("unchecked")
                    List<Object> rawList = (List<Object>) rawItemLore;
                    for (Object o : rawList) {
                        if (o != null) itemLore.add(String.valueOf(o));
                    }
                } else if (rawItemLore instanceof String) {
                    itemLore.add((String) rawItemLore);
                } else if (rawItemLore != null) {
                    plugin.getLogger().warning("Node " + key + " has item-lore of unexpected type: " + rawItemLore.getClass().getName());
                }

                // Parse drops: support new "drops" list or legacy single "drop" section
                List<DropDefinition> drops = new ArrayList<>();
                if (n.isConfigurationSection("drop")) {
                    ConfigurationSection d = n.getConfigurationSection("drop");
                    DropDefinition def = parseDropSection(d);
                    if (def != null) drops.add(def);
                } else if (n.isList("drops")) {
                    List<?> raw = n.getList("drops");
                    for (Object entry : raw) {
                        if (entry instanceof java.util.Map) {
                            @SuppressWarnings("unchecked")
                            java.util.Map<String, Object> map = (java.util.Map<String, Object>) entry;
                            try {
                                Material mat = Material.valueOf(map.getOrDefault("material", "COBBLESTONE").toString());
                                int amount = map.containsKey("amount") ? Integer.parseInt(String.valueOf(map.get("amount"))) : 1;
                                String name = map.containsKey("name") ? map.get("name").toString() : mat.name();

                                // drop lore tolerant parsing
                                List<String> lore = new ArrayList<>();
                                Object rawLore = map.get("lore");
                                if (rawLore instanceof List) {
                                    @SuppressWarnings("unchecked")
                                    List<Object> rawL = (List<Object>) rawLore;
                                    for (Object o : rawL) if (o != null) lore.add(String.valueOf(o));
                                } else if (rawLore instanceof String) {
                                    lore.add((String) rawLore);
                                }

                                boolean ench = map.containsKey("enchanted") && Boolean.parseBoolean(String.valueOf(map.get("enchanted")));
                                double chance = map.containsKey("chance") ? Double.parseDouble(String.valueOf(map.get("chance"))) : 100.0;

                                // commands tolerant parsing
                                List<String> cmds = new ArrayList<>();
                                Object rawCmds = map.get("commands");
                                if (rawCmds instanceof List) {
                                    @SuppressWarnings("unchecked")
                                    List<Object> rc = (List<Object>) rawCmds;
                                    for (Object o : rc) if (o != null) cmds.add(String.valueOf(o));
                                } else if (rawCmds instanceof String) {
                                    // allow empty string or single command
                                    String s = (String) rawCmds;
                                    if (!s.isEmpty()) cmds.add(s);
                                }

                                drops.add(new DropDefinition(mat, amount, name, lore, ench, chance, cmds));
                            } catch (Exception ex) {
                                plugin.getLogger().log(Level.WARNING, "Failed to parse a drop entry for node " + key + " - skipping entry", ex);
                            }
                        } else {
                            plugin.getLogger().warning("Unexpected drop entry type for node " + key + ": " + (entry == null ? "null" : entry.getClass().getName()));
                        }
                    }
                }

                ConfigurationSection msgs = n.getConfigurationSection("messages");
                String cannotPlace = (msgs != null) ? msgs.getString("cannot-place", "") : "";
                String cannotBreak = (msgs != null) ? msgs.getString("cannot-break", "") : "";
                String removedMessage = (msgs != null) ? msgs.getString("removed-message", "") : "";
                String limitReached = (msgs != null) ? msgs.getString("limit-reached", "") : "";
                int limitDefault = n.getInt("limit-default", 8);

                NodeType nodeType = new NodeType(key.toLowerCase(), display, defaultBlock, generatedBlock, genSeconds,
                        drops, itemLore, cannotPlace, cannotBreak, removedMessage, limitReached, limitDefault);
                nodes.put(nodeType.getKey(), nodeType);
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to load node config: " + key, ex);
            }
        }
        NodeType.setNodes(nodes);
        plugin.getLogger().info("Loaded " + nodes.size() + " node types.");
    }

    private DropDefinition parseDropSection(ConfigurationSection d) {
        try {
            Material dropMat = Material.valueOf(d.getString("material", "COBBLESTONE"));
            int amount = d.getInt("amount", 1);
            String dropName = d.getString("name", dropMat.name());

            // tolerant lore parsing (list or single string)
            List<String> lore = new ArrayList<>();
            Object rawLore = d.get("lore");
            if (rawLore instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> rawL = (List<Object>) rawLore;
                for (Object o : rawL) if (o != null) lore.add(String.valueOf(o));
            } else if (rawLore instanceof String) {
                lore.add((String) rawLore);
            }

            boolean enchanted = d.getBoolean("enchanted", false);
            double chance = d.contains("chance") ? d.getDouble("chance") : 100.0;

            // commands tolerant parsing
            List<String> commands = new ArrayList<>();
            Object rawCmds = d.get("commands");
            if (rawCmds instanceof List) {
                @SuppressWarnings("unchecked")
                List<Object> rc = (List<Object>) rawCmds;
                for (Object o : rc) if (o != null) commands.add(String.valueOf(o));
            } else if (rawCmds instanceof String) {
                String s = (String) rawCmds;
                if (!s.isEmpty()) commands.add(s);
            }

            return new DropDefinition(dropMat, amount, dropName, lore, enchanted, chance, commands);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Failed to parse drop section", ex);
            return null;
        }
    }

    public int getAutosaveIntervalSeconds() {
        return cfg.getInt("autosave-interval-seconds", 60);
    }

    public int getGenerationCheckIntervalTicks() {
        return cfg.getInt("generation-check-interval-ticks", 20);
    }

    public int getChunkLoadStaggerPerTick() {
        return cfg.getInt("performance.chunk-load-stagger-per-tick", 20);
    }

    // Global/default messages (fallbacks if a node does not specify its own)
    public String getDefaultSneakToBreakMessage() {
        return cfg.getString("messages.sneak-to-break", "&cYou may not break this node. Sneak to pick it up.");
    }

    public String getDefaultRemovedMessage() {
        return cfg.getString("messages.removed-node", "&aRemoved node and returned it to your inventory.");
    }

    public String getDefaultLimitReachedMessage() {
        return cfg.getString("messages.limit-reached", "&cYou have reached the placement limit for {node}.");
    }
}