package com.bubbafancy.arcnodes.manager;

import com.bubbafancy.arcnodes.ArcNodesPlugin;
import com.bubbafancy.arcnodes.model.NodeInstance;
import com.bubbafancy.arcnodes.model.NodeType;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.*;
import java.util.logging.Level;

/**
 * DataManager - YAML + optional DB persistence.
 *
 * This is a single, complete, self-contained implementation. Replace your existing
 * DataManager.java with this file (ensure there are no characters before the 'package' line).
 */
public class DataManager {

    private final ArcNodesPlugin plugin;
    private final File nodesFile;
    private final File limitsFile;
    private FileConfiguration nodesCfg;
    private FileConfiguration limitsCfg;

    private DatabaseManager dbManager;
    private boolean useDatabase = false;

    public DataManager(ArcNodesPlugin plugin) {
        this.plugin = plugin;
        File dataDir = new File(plugin.getDataFolder(), "data");
        if (!dataDir.exists()) dataDir.mkdirs();
        this.nodesFile = new File(dataDir, "nodes.yml");
        this.limitsFile = new File(dataDir, "limits.yml");
    }

    /**
     * Initialize data backend (YAML files or DB) and ensure config files exist.
     * Safe to call multiple times and synchronized by callers where needed.
     */
    public synchronized void load() {
        try {
            boolean dbEnabled = plugin.getConfig().getBoolean("database.enabled", false);
            if (dbEnabled) {
                try {
                    this.dbManager = new DatabaseManager(plugin);
                    useDatabase = true;
                    plugin.getLogger().info("Database backend enabled for SkyArcNodes.");
                } catch (Exception ex) {
                    plugin.getLogger().log(Level.SEVERE, "Failed to initialize database backend; falling back to YAML files.", ex);
                    useDatabase = false;
                    this.dbManager = null;
                }
            } else {
                useDatabase = false;
            }

            if (!nodesFile.getParentFile().exists()) nodesFile.getParentFile().mkdirs();
            if (!limitsFile.getParentFile().exists()) limitsFile.getParentFile().mkdirs();

            if (!nodesFile.exists()) nodesFile.createNewFile();
            if (!limitsFile.exists()) limitsFile.createNewFile();

            this.nodesCfg = YamlConfiguration.loadConfiguration(nodesFile);
            this.limitsCfg = YamlConfiguration.loadConfiguration(limitsFile);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to load data files", ex);
            // ensure non-null configs to avoid NPEs
            if (this.nodesCfg == null) this.nodesCfg = new YamlConfiguration();
            if (this.limitsCfg == null) this.limitsCfg = new YamlConfiguration();
        }
    }

    /**
     * Ensure the DataManager is initialized. Safe to call from any thread.
     */
    private synchronized void ensureLoaded() {
        if (nodesCfg == null || limitsCfg == null) {
            load();
        }
    }

    /**
     * Load saved placement counts and extra allowances from disk (or DB) and populate NodeManager.
     */
    public void loadLimitsInto(NodeManager nodeManager) {
        try {
            ensureLoaded();

            if (useDatabase && dbManager != null) {
                Map<java.util.UUID, Map<String, Integer>> placed = dbManager.loadAllPlacedCounts();
                Map<java.util.UUID, Map<String, Integer>> extras = dbManager.loadAllLimits();
                if (placed != null) {
                    nodeManager.getPlayerLimits().clear();
                    nodeManager.getPlayerLimits().putAll(placed);
                }
                if (extras != null) {
                    nodeManager.getPlayerExtraLimits().clear();
                    nodeManager.getPlayerExtraLimits().putAll(extras);
                }
                plugin.getLogger().info("Loaded placement and extra-limit data from database: placed=" +
                        (placed == null ? 0 : placed.size()) + ", extras=" + (extras == null ? 0 : extras.size()));
                return;
            }

            limitsCfg = YamlConfiguration.loadConfiguration(limitsFile);

            // Backwards-compatible: load placed-counts from "limits" list
            List<?> rawPlaced = limitsCfg.getList("limits");
            if (rawPlaced != null) {
                Map<java.util.UUID, Map<String, Integer>> placed = new HashMap<>();
                for (Object o : rawPlaced) {
                    if (!(o instanceof java.util.Map)) continue;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) o;
                    String uuidStr = (String) m.get("uuid");
                    if (uuidStr == null || uuidStr.isEmpty()) continue;
                    java.util.UUID uid;
                    try {
                        uid = java.util.UUID.fromString(uuidStr);
                    } catch (Exception ex) {
                        plugin.getLogger().warning("Invalid UUID in limits file: " + uuidStr);
                        continue;
                    }
                    @SuppressWarnings("unchecked")
                    Map<String, Object> counts = (Map<String, Object>) m.get("counts");
                    if (counts == null) continue;
                    Map<String, Integer> map = new HashMap<>();
                    for (Map.Entry<String, Object> e : counts.entrySet()) {
                        try {
                            int v = Integer.parseInt(String.valueOf(e.getValue()));
                            if (v != 0) map.put(e.getKey(), v);
                        } catch (Exception ex) {
                            plugin.getLogger().warning("Invalid limit value for " + e.getKey() + ": " + e.getValue());
                        }
                    }
                    placed.put(uid, map);
                }
                nodeManager.getPlayerLimits().clear();
                nodeManager.getPlayerLimits().putAll(placed);
                plugin.getLogger().info("Loaded " + placed.size() + " placed-count entries from disk.");
            }

            // Newer format: extra allowances under "extra-limits"
            List<?> rawExtra = limitsCfg.getList("extra-limits");
            if (rawExtra != null) {
                Map<java.util.UUID, Map<String, Integer>> extras = new HashMap<>();
                for (Object o : rawExtra) {
                    if (!(o instanceof java.util.Map)) continue;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) o;
                    String uuidStr = (String) m.get("uuid");
                    if (uuidStr == null || uuidStr.isEmpty()) continue;
                    java.util.UUID uid;
                    try {
                        uid = java.util.UUID.fromString(uuidStr);
                    } catch (Exception ex) {
                        plugin.getLogger().warning("Invalid UUID in extra-limits file: " + uuidStr);
                        continue;
                    }
                    @SuppressWarnings("unchecked")
                    Map<String, Object> counts = (Map<String, Object>) m.get("counts");
                    if (counts == null) continue;
                    Map<String, Integer> map = new HashMap<>();
                    for (Map.Entry<String, Object> e : counts.entrySet()) {
                        try {
                            int v = Integer.parseInt(String.valueOf(e.getValue()));
                            if (v != 0) map.put(e.getKey(), v);
                        } catch (Exception ex) {
                            plugin.getLogger().warning("Invalid extra limit value for " + e.getKey() + ": " + e.getValue());
                        }
                    }
                    extras.put(uid, map);
                }
                nodeManager.getPlayerExtraLimits().clear();
                nodeManager.getPlayerExtraLimits().putAll(extras);
                plugin.getLogger().info("Loaded " + extras.size() + " extra-limit entries from disk.");
            }
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Failed to load player limits", ex);
        }
    }

    /**
     * Save nodes and limits. YAML backend: merge changed/removed node entries into on-disk list.
     */
    public void save(NodeManager nodeManager) {
        try {
            ensureLoaded();

            if (useDatabase && dbManager != null) {
                List<NodeInstance> changedNodes = nodeManager.drainDirtyNodes();
                Set<String> removedKeys = nodeManager.drainRemovedNodeKeys();
                Map<java.util.UUID, Map<String, Integer>> dirtyPlaced = nodeManager.drainDirtyPlacedLimits();
                Map<java.util.UUID, Map<String, Integer>> dirtyExtra = nodeManager.drainDirtyExtraLimits();

                dbManager.saveNodes(changedNodes, removedKeys);
                dbManager.saveLimits(dirtyPlaced);
                dbManager.saveExtraLimits(dirtyExtra);
                return;
            }

            // Read existing on-disk nodes and build a merged map keyed by "world:x:y:z"
            nodesCfg = YamlConfiguration.loadConfiguration(nodesFile);
            List<?> rawOnDisk = nodesCfg.getList("nodes");
            Map<String, Map<String, Object>> merged = new LinkedHashMap<>();

            if (rawOnDisk != null) {
                for (Object o : rawOnDisk) {
                    if (!(o instanceof Map)) continue;
                    @SuppressWarnings("unchecked")
                    Map<String, Object> entry = (Map<String, Object>) o;
                    try {
                        String world = String.valueOf(entry.getOrDefault("world", ""));
                        int x = toInt(entry.get("x"));
                        int y = toInt(entry.get("y"));
                        int z = toInt(entry.get("z"));
                        String key = world + ":" + x + ":" + y + ":" + z;

                        Map<String, Object> clean = new LinkedHashMap<>();
                        clean.put("world", world);
                        clean.put("x", x);
                        clean.put("y", y);
                        clean.put("z", z);
                        clean.put("nodetype", String.valueOf(entry.getOrDefault("nodetype", "")));
                        clean.put("nextgen", toLong(entry.get("nextgen")));
                        Object ownerRaw = entry.get("owner");
                        clean.put("owner", ownerRaw == null ? "" : String.valueOf(ownerRaw));

                        merged.put(key, clean);
                    } catch (Exception ex) {
                        plugin.getLogger().log(Level.WARNING, "Skipping malformed node entry on disk during save merge: " + entry, ex);
                    }
                }
            }

            // Drain dirty info
            List<NodeInstance> changed = nodeManager.drainDirtyNodes();
            Set<String> removed = nodeManager.drainRemovedNodeKeys();

            // Remove deleted keys
            if (removed != null && !removed.isEmpty()) {
                for (String k : removed) merged.remove(k);
            }

            // Overwrite/merge changed nodes (build fresh clean maps from NodeInstance)
            if (changed != null && !changed.isEmpty()) {
                for (NodeInstance inst : changed) {
                    try {
                        org.bukkit.Location l = inst.getLocation();
                        String key = l.getWorld().getName() + ":" + l.getBlockX() + ":" + l.getBlockY() + ":" + l.getBlockZ();
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("world", l.getWorld().getName());
                        m.put("x", l.getBlockX());
                        m.put("y", l.getBlockY());
                        m.put("z", l.getBlockZ());
                        m.put("nodetype", inst.getNodeType().getKey());
                        m.put("nextgen", inst.getNextGenerationMillis());
                        m.put("owner", inst.getOwner() == null ? "" : inst.getOwner().toString());
                        merged.put(key, m);
                    } catch (Exception ex) {
                        plugin.getLogger().log(Level.WARNING, "Failed to serialize changed node for saving: " + inst, ex);
                    }
                }
            }

            // Convert merged map into a clean List<Map<String,Object>> (only primitives)
            List<Map<String, Object>> outList = new ArrayList<>();
            for (Map<String, Object> mm : merged.values()) {
                Map<String, Object> clean = new LinkedHashMap<>();
                clean.put("world", String.valueOf(mm.getOrDefault("world", "")));
                clean.put("x", toInt(mm.get("x")));
                clean.put("y", toInt(mm.get("y")));
                clean.put("z", toInt(mm.get("z")));
                clean.put("nodetype", String.valueOf(mm.getOrDefault("nodetype", "")));
                clean.put("nextgen", toLong(mm.get("nextgen")));
                Object ownerRaw = mm.get("owner");
                clean.put("owner", ownerRaw == null ? "" : String.valueOf(ownerRaw));
                outList.add(clean);
            }

            // Write to YAML
            try {
                nodesCfg.set("nodes", outList);
                nodesCfg.save(nodesFile);
            } catch (org.yaml.snakeyaml.error.YAMLException ye) {
                plugin.getLogger().log(Level.SEVERE, "YAML serialization failed when saving merged nodes; attempting fallback. Full exception: ", ye);
                // Fallback: write only changed nodes if possible to avoid wiping everything
                List<Map<String, Object>> fallback = new ArrayList<>();
                if (changed != null && !changed.isEmpty()) {
                    for (NodeInstance inst : changed) {
                        org.bukkit.Location l = inst.getLocation();
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("world", l.getWorld().getName());
                        m.put("x", l.getBlockX());
                        m.put("y", l.getBlockY());
                        m.put("z", l.getBlockZ());
                        m.put("nodetype", inst.getNodeType().getKey());
                        m.put("nextgen", inst.getNextGenerationMillis());
                        m.put("owner", inst.getOwner() == null ? "" : inst.getOwner().toString());
                        fallback.add(m);
                    }
                }
                nodesCfg.set("nodes", fallback);
                try {
                    nodesCfg.save(nodesFile);
                } catch (Exception ex2) {
                    plugin.getLogger().log(Level.SEVERE, "Fallback save also failed — aborting save", ex2);
                }
            }

            // --- Save limits (placed + extra) ---
            limitsCfg = YamlConfiguration.loadConfiguration(limitsFile);
            limitsCfg.set("limits", null);
            Map<java.util.UUID, Map<String, Integer>> placed = nodeManager.getPlayerLimits();
            int p = 0;
            for (Map.Entry<java.util.UUID, Map<String, Integer>> e : placed.entrySet()) {
                String base = "limits." + p;
                limitsCfg.set(base + ".uuid", e.getKey().toString());
                limitsCfg.set(base + ".counts", e.getValue());
                p++;
            }

            limitsCfg.set("extra-limits", null);
            Map<java.util.UUID, Map<String, Integer>> extras = nodeManager.getPlayerExtraLimits();
            int q = 0;
            for (Map.Entry<java.util.UUID, Map<String, Integer>> e : extras.entrySet()) {
                String base = "extra-limits." + q;
                limitsCfg.set(base + ".uuid", e.getKey().toString());
                limitsCfg.set(base + ".counts", e.getValue());
                q++;
            }
            limitsCfg.save(limitsFile);

        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save data", ex);
        }
    }

    /**
     * Load nodes for a chunk (YAML or DB). Safe to call from an async thread.
     */
    public List<NodeInstance> loadNodesForChunk(String worldName, int chunkX, int chunkZ) {
        try {
            ensureLoaded();

            if (useDatabase && dbManager != null) {
                return dbManager.loadNodesForChunk(worldName, chunkX, chunkZ);
            }

            List<NodeInstance> out = new ArrayList<>();
            nodesCfg = YamlConfiguration.loadConfiguration(nodesFile);
            List<?> raw = nodesCfg.getList("nodes");
            if (raw == null) return out;
            int startX = chunkX * 16;
            int endX = startX + 15;
            int startZ = chunkZ * 16;
            int endZ = startZ + 15;
            for (Object o : raw) {
                if (!(o instanceof Map)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> m = (Map<String, Object>) o;
                String world = (String) m.get("world");
                if (world == null || !world.equals(worldName)) continue;
                int x = ((Number) m.get("x")).intValue();
                int z = ((Number) m.get("z")).intValue();
                if (x < startX || x > endX || z < startZ || z > endZ) continue;
                int y = ((Number) m.get("y")).intValue();
                String nodetype = (String) m.get("nodetype");
                long nextGen = m.get("nextgen") instanceof Long ? (Long) m.get("nextgen") : ((Number) m.get("nextgen")).longValue();
                String ownerStr = (String) m.get("owner");
                java.util.UUID owner = (ownerStr == null || ownerStr.isEmpty()) ? null : java.util.UUID.fromString(ownerStr);
                NodeType nt = NodeType.getByKey(nodetype);
                if (nt == null) continue;
                World w = plugin.getServer().getWorld(worldName);
                if (w == null) continue;
                NodeInstance inst = new NodeInstance(new org.bukkit.Location(w, x, y, z), nt, nextGen, owner);
                out.add(inst);
            }
            return out;
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Failed to load nodes for chunk " + worldName + ":" + chunkX + "," + chunkZ, ex);
            return Collections.emptyList();
        }
    }

    /**
     * Save a chunk's nodes (used by unloadChunk).
     */
    public void saveNodesForChunk(Collection<NodeInstance> nodesToSave, Set<String> removedKeysForChunk) {
        try {
            ensureLoaded();

            if (useDatabase && dbManager != null) {
                dbManager.saveNodes(nodesToSave, removedKeysForChunk);
                return;
            }

            nodesCfg = YamlConfiguration.loadConfiguration(nodesFile);
            List<Map<String, Object>> raw = (List<Map<String, Object>>) nodesCfg.getList("nodes");
            if (raw == null) raw = new ArrayList<>();
            Set<String> toRemove = new HashSet<>();
            if (removedKeysForChunk != null) toRemove.addAll(removedKeysForChunk);
            for (NodeInstance inst : nodesToSave) {
                org.bukkit.Location l = inst.getLocation();
                toRemove.add(l.getWorld().getName() + ":" + l.getBlockX() + ":" + l.getBlockY() + ":" + l.getBlockZ());
            }
            List<Map<String, Object>> newList = new ArrayList<>();
            for (Map<String, Object> entry : raw) {
                String world = (String) entry.get("world");
                int x = ((Number) entry.get("x")).intValue();
                int y = ((Number) entry.get("y")).intValue();
                int z = ((Number) entry.get("z")).intValue();
                String key = world + ":" + x + ":" + y + ":" + z;
                if (!toRemove.contains(key)) {
                    // copy into a clean map to avoid YAML alias issues
                    Map<String, Object> copy = new LinkedHashMap<>();
                    copy.put("world", world);
                    copy.put("x", x);
                    copy.put("y", y);
                    copy.put("z", z);
                    copy.put("nodetype", String.valueOf(entry.getOrDefault("nodetype", "")));
                    copy.put("nextgen", toLong(entry.get("nextgen")));
                    copy.put("owner", entry.getOrDefault("owner", ""));
                    newList.add(copy);
                }
            }
            for (NodeInstance inst : nodesToSave) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("world", inst.getLocation().getWorld().getName());
                m.put("x", inst.getLocation().getBlockX());
                m.put("y", inst.getLocation().getBlockY());
                m.put("z", inst.getLocation().getBlockZ());
                m.put("nodetype", inst.getNodeType().getKey());
                m.put("nextgen", inst.getNextGenerationMillis());
                m.put("owner", inst.getOwner() == null ? "" : inst.getOwner().toString());
                newList.add(m);
            }
            nodesCfg.set("nodes", newList);
            nodesCfg.save(nodesFile);
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save nodes for chunk", ex);
        }
    }

    public void close() {
        if (dbManager != null) dbManager.close();
    }

    public DatabaseManager getDbManager() {
        return dbManager;
    }

    public boolean isUsingDatabase() {
        return useDatabase;
    }

    // --- helper converters ---
    private static int toInt(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).intValue();
        try { return Integer.parseInt(String.valueOf(o)); } catch (Exception ignored) { return 0; }
    }

    private static long toLong(Object o) {
        if (o == null) return 0L;
        if (o instanceof Number) return ((Number) o).longValue();
        try { return Long.parseLong(String.valueOf(o)); } catch (Exception ignored) { return 0L; }
    }
}