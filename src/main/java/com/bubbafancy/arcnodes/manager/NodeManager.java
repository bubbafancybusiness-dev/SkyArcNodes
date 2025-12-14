package com.bubbafancy.arcnodes.manager;

import com.bubbafancy.arcnodes.ArcNodesPlugin;
import com.bubbafancy.arcnodes.model.DropDefinition;
import com.bubbafancy.arcnodes.model.NodeInstance;
import com.bubbafancy.arcnodes.model.NodeType;
import com.bubbafancy.arcnodes.util.ItemUtils;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.logging.Level;

/**
 * NodeManager - runtime manager for SkyArcNodes.
 *
 * Responsibilities:
 * - Track loaded NodeInstance objects
 * - Track per-player placed counts and extra allowances
 * - Schedule generation ticks and apply generated/default blocks
 * - Provide dirty drains used by DataManager for incremental persistence
 *
 * This implementation:
 * - Persists (async) on create/remove/break to avoid losing data across quick restarts
 * - Restores nodes to proper generated/default state on chunk load, treating Long.MAX_VALUE as "already generated"
 */
public class NodeManager {

    private final ArcNodesPlugin plugin;

    // Loaded nodes keyed by "world:x:y:z"
    private final Map<String, NodeInstance> nodes = new ConcurrentHashMap<>();

    // Priority queue for scheduled generation times
    private final PriorityQueue<NodeInstance> pq = new PriorityQueue<>(Comparator.comparingLong(NodeInstance::getNextGenerationMillis));

    // per-player placed counts (how many nodes currently placed)
    private final Map<UUID, Map<String, Integer>> playerLimits = new ConcurrentHashMap<>();

    // per-player extra allowances granted via addlimit (does not represent placed count)
    private final Map<UUID, Map<String, Integer>> playerExtraLimits = new ConcurrentHashMap<>();

    // Dirty tracking
    private final Set<String> dirtyNodes = ConcurrentHashMap.newKeySet();
    private final Set<String> removedNodes = ConcurrentHashMap.newKeySet();
    private final Set<UUID> dirtyPlacedPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> dirtyExtraPlayers = ConcurrentHashMap.newKeySet();

    // Generation queue for nodes that are ready while chunk was unloaded
    private final ConcurrentLinkedQueue<NodeInstance> generationQueue = new ConcurrentLinkedQueue<>();
    private BukkitTask generationTask = null;

    private BukkitTask schedulerTask;
    private BukkitTask autosaveTask;
    private boolean running = false;

    public NodeManager(ArcNodesPlugin plugin) {
        this.plugin = plugin;
    }

    // --- Accessors ---

    public Collection<NodeInstance> getAllNodes() {
        return nodes.values();
    }

    public Map<UUID, Map<String, Integer>> getPlayerLimits() {
        return playerLimits;
    }

    public Map<UUID, Map<String, Integer>> getPlayerExtraLimits() {
        return playerExtraLimits;
    }

    private String locKey(Location loc) {
        return loc.getWorld().getName() + ":" + loc.getBlockX() + ":" + loc.getBlockY() + ":" + loc.getBlockZ();
    }

    public synchronized boolean isNodeAt(Location loc) {
        return nodes.containsKey(locKey(loc));
    }

    public synchronized NodeInstance getNodeAt(Location loc) {
        return nodes.get(locKey(loc));
    }

    // --- Node lifecycle operations ---

    private synchronized void addNode(NodeInstance inst) {
        String key = locKey(inst.getLocation());
        nodes.put(key, inst);
        pq.remove(inst);
        pq.offer(inst);
        dirtyNodes.add(key);
        removedNodes.remove(key);
    }

    public synchronized void removeNode(Location loc) {
        String key = locKey(loc);
        NodeInstance inst = nodes.remove(key);
        if (inst != null) {
            pq.remove(inst);
            removedNodes.add(key);
            dirtyNodes.remove(key);
            if (inst.getOwner() != null) {
                UUID owner = inst.getOwner();
                Map<String, Integer> map = playerLimits.get(owner);
                if (map != null) {
                    map.put(inst.getNodeType().getKey(), Math.max(0, map.getOrDefault(inst.getNodeType().getKey(), 1) - 1));
                    dirtyPlacedPlayers.add(owner);
                }
            }
        }
    }

    // --- Scheduler & autosave control ---

    public synchronized void startScheduler() {
        if (running) return;
        running = true;
        int ticks = plugin.getConfigManager().getGenerationCheckIntervalTicks();
        schedulerTask = Bukkit.getScheduler().runTaskTimer(plugin, this::processDueNodes, ticks, ticks);
    }

    public synchronized void startAutosave() {
        int secs = plugin.getConfigManager().getAutosaveIntervalSeconds();
        autosaveTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            try {
                plugin.getDataManager().save(this);
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "Error during autosave", ex);
            }
        }, secs * 20L, secs * 20L);
    }

    public synchronized void shutdown() {
        running = false;
        if (autosaveTask != null) autosaveTask.cancel();
        if (schedulerTask != null) schedulerTask.cancel();
        if (generationTask != null) generationTask.cancel();
        try {
            plugin.getDataManager().save(this);
            plugin.getDataManager().close();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Error saving data on shutdown", ex);
        }
    }

    // --- Generation processing ---

    private void processDueNodes() {
        long now = System.currentTimeMillis();
        while (true) {
            NodeInstance head;
            synchronized (this) {
                head = pq.peek();
                if (head == null || head.getNextGenerationMillis() > now) return;
                pq.poll();
            }
            try {
                Location loc = head.getLocation();
                Block block = loc.getBlock();
                block.setType(head.getNodeType().getGeneratedBlock());
                head.setNextGenerationMillis(Long.MAX_VALUE); // mark as generated
                dirtyNodes.add(locKey(loc));
            } catch (Exception ex) {
                plugin.getLogger().log(Level.WARNING, "Failed to generate node at " + head.getLocation(), ex);
            }
        }
    }

    public synchronized void scheduleGeneration(NodeInstance inst, long delaySeconds) {
        inst.setNextGenerationMillis(System.currentTimeMillis() + delaySeconds * 1000L);
        pq.remove(inst);
        pq.offer(inst);
        dirtyNodes.add(locKey(inst.getLocation()));
    }

    public synchronized void setReadyNow(NodeInstance inst) {
        inst.setNextGenerationMillis(System.currentTimeMillis());
        pq.remove(inst);
        pq.offer(inst);
        dirtyNodes.add(locKey(inst.getLocation()));
    }

    // --- Public API used by listeners/commands ---

    public synchronized boolean canPlace(UUID player, NodeType type) {
        Map<String, Integer> placed = playerLimits.getOrDefault(player, Collections.emptyMap());
        int cnt = placed.getOrDefault(type.getKey(), 0);
        Map<String, Integer> extra = playerExtraLimits.getOrDefault(player, Collections.emptyMap());
        int allowExtra = extra.getOrDefault(type.getKey(), 0);
        return cnt < (type.getLimitDefault() + allowExtra);
    }

    public synchronized void adjustPlacedCount(UUID player, String nodeKey, int delta) {
        playerLimits.computeIfAbsent(player, k -> new HashMap<>());
        Map<String, Integer> map = playerLimits.get(player);
        map.put(nodeKey, Math.max(0, map.getOrDefault(nodeKey, 0) + delta));
        dirtyPlacedPlayers.add(player);
    }

    public synchronized void adjustAllowedLimit(UUID player, String nodeKey, int delta) {
        playerExtraLimits.computeIfAbsent(player, k -> new HashMap<>());
        Map<String, Integer> map = playerExtraLimits.get(player);
        map.put(nodeKey, Math.max(0, map.getOrDefault(nodeKey, 0) + delta));
        dirtyExtraPlayers.add(player);
    }

    public synchronized void adjustLimit(UUID player, String nodeKey, int delta) {
        // Legacy alias that adjusts placed-count
        adjustPlacedCount(player, nodeKey, delta);
    }

    public synchronized NodeInstance createNode(Location loc, NodeType type, UUID owner) {
        long next = System.currentTimeMillis() + type.getGenerationSeconds() * 1000L;
        NodeInstance inst = new NodeInstance(loc, type, next, owner);
        addNode(inst);
        // set block to default immediately
        loc.getBlock().setType(type.getDefaultBlock());
        scheduleGeneration(inst, type.getGenerationSeconds());
        if (owner != null) {
            playerLimits.computeIfAbsent(owner, k -> new HashMap<>());
            Map<String, Integer> map = playerLimits.get(owner);
            map.put(type.getKey(), map.getOrDefault(type.getKey(), 0) + 1);
            dirtyPlacedPlayers.add(owner);
        }

        // Persist asynchronously so new node isn't lost on quick restart
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                plugin.getDataManager().save(this);
            } catch (Exception ex) {
                plugin.getLogger().warning("Failed to persist nodes after createNode: " + ex.getMessage());
                plugin.getLogger().log(Level.WARNING, "Full exception", ex);
            }
        });

        return inst;
    }

    public void onNodeBrokenByPlayer(Player player, NodeInstance inst) {
        try {
            NodeType type = inst.getNodeType();
            Location loc = inst.getLocation();

            // Handle configured drops and commands (only these should be given on mining)
            List<DropDefinition> drops = type.getDrops();
            if (drops != null && !drops.isEmpty()) {
                for (DropDefinition drop : drops) {
                    double chance = drop.getChance();
                    boolean dropOccurred = true;
                    if (chance < 100.0) {
                        double roll = Math.random() * 100.0;
                        dropOccurred = roll < chance;
                    }
                    if (dropOccurred) {
                        ItemStack item = ItemUtils.buildCustomItem(drop);
                        loc.getWorld().dropItemNaturally(loc.clone().add(0.5, 0.5, 0.5), item);

                        List<String> cmds = drop.getCommands();
                        if (cmds != null && !cmds.isEmpty()) {
                            for (String raw : cmds) {
                                if (raw == null || raw.trim().isEmpty()) continue;
                                String cmd = raw
                                        .replace("{player}", player.getName())
                                        .replace("{uuid}", player.getUniqueId().toString())
                                        .replace("{node}", type.getKey())
                                        .replace("{world}", loc.getWorld().getName())
                                        .replace("{x}", String.valueOf(loc.getBlockX()))
                                        .replace("{y}", String.valueOf(loc.getBlockY()))
                                        .replace("{z}", String.valueOf(loc.getBlockZ()));
                                final String dispatch = cmd;
                                Bukkit.getScheduler().runTask(plugin, () -> {
                                    try {
                                        plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), dispatch);
                                    } catch (Exception ex) {
                                        plugin.getLogger().log(Level.WARNING, "Failed to execute node drop command: " + dispatch, ex);
                                    }
                                });
                            }
                        }
                    }
                }
            }

            // Reset block to default and schedule next generation
            Block block = loc.getBlock();
            block.setType(type.getDefaultBlock());
            scheduleGeneration(inst, type.getGenerationSeconds());
            dirtyNodes.add(locKey(loc));

            // Persist asynchronously so state is saved promptly
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    plugin.getDataManager().save(this);
                } catch (Exception ex) {
                    plugin.getLogger().warning("Failed to persist nodes after onNodeBrokenByPlayer: " + ex.getMessage());
                    plugin.getLogger().log(Level.WARNING, "Full exception", ex);
                }
            });
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Error handling node break at " + inst.getLocation(), ex);
        }
    }

    public void handlePlayerRemoveNode(Player player, NodeInstance inst) {
        try {
            NodeType type = inst.getNodeType();
            Location loc = inst.getLocation();

            // Give the node item back, drop leftovers
            try {
                ItemStack nodeItem = ItemUtils.buildNodeItem(type, 1);
                Map<Integer, ItemStack> leftover = player.getInventory().addItem(nodeItem);
                if (leftover != null && !leftover.isEmpty()) {
                    for (ItemStack rem : leftover.values()) {
                        if (rem == null) continue;
                        loc.getWorld().dropItemNaturally(loc.clone().add(0.5, 0.5, 0.5), rem);
                    }
                }
            } catch (Exception ex) {
                try {
                    ItemStack nodeItem = ItemUtils.buildNodeItem(type, 1);
                    loc.getWorld().dropItemNaturally(loc.clone().add(0.5, 0.5, 0.5), nodeItem);
                } catch (Exception ignored) {}
            }

            // Remove node block and instance
            Block block = loc.getBlock();
            block.setType(org.bukkit.Material.AIR);

            removeNode(loc);

            // Notify player
            String removedMsg = type.getMsgRemoved();
            if (removedMsg == null || removedMsg.isEmpty()) {
                removedMsg = plugin.getConfigManager().getDefaultRemovedMessage();
            }
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', removedMsg));

            // Persist change asynchronously
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    plugin.getDataManager().save(this);
                } catch (Exception ex) {
                    plugin.getLogger().warning("Failed to persist nodes after handlePlayerRemoveNode: " + ex.getMessage());
                    plugin.getLogger().log(Level.WARNING, "Full exception", ex);
                }
            });
        } catch (Exception ex) {
            plugin.getLogger().log(Level.WARNING, "Error removing node at " + inst.getLocation(), ex);
            player.sendMessage(ChatColor.RED + "An error occurred while removing the node.");
        }
    }

    // --- Dirty drains used by DataManager ---

    public synchronized List<NodeInstance> drainDirtyNodes() {
        if (dirtyNodes.isEmpty()) return Collections.emptyList();
        List<NodeInstance> out = new ArrayList<>();
        for (String key : dirtyNodes) {
            NodeInstance inst = nodes.get(key);
            if (inst != null) out.add(inst);
        }
        dirtyNodes.clear();
        return out;
    }

    public synchronized Set<String> drainRemovedNodeKeys() {
        if (removedNodes.isEmpty()) return Collections.emptySet();
        Set<String> out = new HashSet<>(removedNodes);
        removedNodes.clear();
        return out;
    }

    public synchronized Map<UUID, Map<String, Integer>> drainDirtyPlacedLimits() {
        Map<UUID, Map<String, Integer>> out = new HashMap<>();
        if (dirtyPlacedPlayers.isEmpty()) return out;
        for (UUID uuid : new HashSet<>(dirtyPlacedPlayers)) {
            Map<String, Integer> map = playerLimits.get(uuid);
            if (map != null) out.put(uuid, new HashMap<>(map));
            dirtyPlacedPlayers.remove(uuid);
        }
        return out;
    }

    public synchronized Map<UUID, Map<String, Integer>> drainDirtyExtraLimits() {
        Map<UUID, Map<String, Integer>> out = new HashMap<>();
        if (dirtyExtraPlayers.isEmpty()) return out;
        for (UUID uuid : new HashSet<>(dirtyExtraPlayers)) {
            Map<String, Integer> map = playerExtraLimits.get(uuid);
            if (map != null) out.put(uuid, new HashMap<>(map));
            dirtyExtraPlayers.remove(uuid);
        }
        return out;
    }

    // --- Chunk-scoped loading/unloading ---

    public void loadChunkAsync(String worldName, int chunkX, int chunkZ) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                List<NodeInstance> loaded = plugin.getDataManager().loadNodesForChunk(worldName, chunkX, chunkZ);
                if (loaded == null || loaded.isEmpty()) return;
                long now = System.currentTimeMillis();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    int enqueued = 0;
                    for (NodeInstance inst : loaded) {
                        String key = locKey(inst.getLocation());
                        synchronized (this) {
                            if (nodes.containsKey(key)) continue;
                            nodes.put(key, inst);

                            // Ensure world block reflects stored node state immediately.
                            try {
                                Block block = inst.getLocation().getBlock();
                                long nextGen = inst.getNextGenerationMillis();
                                // Treat Long.MAX_VALUE as already-generated sentinel
                                if (nextGen == Long.MAX_VALUE || nextGen <= now) {
                                    block.setType(inst.getNodeType().getGeneratedBlock());
                                    inst.setNextGenerationMillis(Long.MAX_VALUE);
                                } else {
                                    block.setType(inst.getNodeType().getDefaultBlock());
                                    pq.offer(inst);
                                }
                            } catch (Exception ex) {
                                plugin.getLogger().log(Level.WARNING, "Failed to apply loaded node block at " + inst.getLocation(), ex);
                            }

                            if (inst.getNextGenerationMillis() <= now) {
                                generationQueue.offer(inst);
                                enqueued++;
                            }
                        }
                    }
                    if (enqueued > 0) ensureGenerationTaskRunning();
                    plugin.getLogger().info("Loaded " + loaded.size() + " SkyArcNodes into memory for chunk " + worldName + ":" + chunkX + "," + chunkZ + " (" + enqueued + " ready enqueued)");
                });
            } catch (Exception ex) {
                plugin.getLogger().log(Level.WARNING, "Failed to load nodes for chunk " + worldName + ":" + chunkX + "," + chunkZ, ex);
            }
        });
    }

    private synchronized void ensureGenerationTaskRunning() {
        if (generationTask != null && !generationTask.isCancelled()) return;
        int perTick = plugin.getConfigManager().getChunkLoadStaggerPerTick();
        generationTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            try {
                int processed = 0;
                while (processed < perTick) {
                    NodeInstance inst = generationQueue.poll();
                    if (inst == null) break;
                    String key = locKey(inst.getLocation());
                    synchronized (this) {
                        if (!nodes.containsKey(key)) continue;
                        try {
                            Block block = inst.getLocation().getBlock();
                            block.setType(inst.getNodeType().getGeneratedBlock());
                            inst.setNextGenerationMillis(Long.MAX_VALUE);
                            dirtyNodes.add(key);
                        } catch (Exception ex) {
                            plugin.getLogger().log(Level.WARNING, "Failed to apply generated block for node at " + inst.getLocation(), ex);
                        }
                    }
                    processed++;
                }
                if (generationQueue.isEmpty()) {
                    synchronized (this) {
                        if (generationQueue.isEmpty() && generationTask != null) {
                            generationTask.cancel();
                            generationTask = null;
                        }
                    }
                }
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "Error processing generation queue", ex);
            }
        }, 1L, 1L);
    }

    public void unloadChunk(String worldName, int chunkX, int chunkZ) {
        List<NodeInstance> toSave = new ArrayList<>();
        Set<String> removedForChunk = new HashSet<>();
        synchronized (this) {
            Iterator<Map.Entry<String, NodeInstance>> it = nodes.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, NodeInstance> e = it.next();
                NodeInstance inst = e.getValue();
                Location loc = inst.getLocation();
                if (!loc.getWorld().getName().equals(worldName)) continue;
                int cx = loc.getBlockX() >> 4;
                int cz = loc.getBlockZ() >> 4;
                if (cx == chunkX && cz == chunkZ) {
                    toSave.add(inst);
                    pq.remove(inst);
                    it.remove();
                    generationQueue.remove(inst);
                    String key = locKey(loc);
                    dirtyNodes.remove(key);
                    if (removedNodes.contains(key)) {
                        removedForChunk.add(key);
                        removedNodes.remove(key);
                    }
                }
            }
        }

        if (toSave.isEmpty() && removedForChunk.isEmpty()) return;

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                plugin.getDataManager().saveNodesForChunk(toSave, removedForChunk);
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "Failed to persist nodes for unloaded chunk " + worldName + ":" + chunkX + "," + chunkZ, ex);
            }
        });
    }
}