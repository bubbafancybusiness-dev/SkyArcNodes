package com.bubbafancy.arcnodes;

import com.bubbafancy.arcnodes.commands.ArcNodesCommand;
import com.bubbafancy.arcnodes.hook.WorldGuardHook;
import com.bubbafancy.arcnodes.listeners.BlockListener;
import com.bubbafancy.arcnodes.listeners.ChunkListener;
import com.bubbafancy.arcnodes.manager.ConfigManager;
import com.bubbafancy.arcnodes.manager.DataManager;
import com.bubbafancy.arcnodes.manager.NodeManager;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

public final class ArcNodesPlugin extends JavaPlugin {

    private static ArcNodesPlugin instance;
    private ConfigManager configManager;
    private NodeManager nodeManager;
    private DataManager dataManager;
    private WorldGuardHook worldGuardHook;

    @Override
    public void onEnable() {
        instance = this;

        saveDefaultConfig();
        configManager = new ConfigManager(this);
        configManager.load();

        dataManager = new DataManager(this);
        dataManager.load();

        // Create NodeManager
        nodeManager = new NodeManager(this);

        // Load persisted player limits into NodeManager so commands/listeners see correct counts
        try {
            dataManager.loadLimitsInto(nodeManager);
        } catch (Exception ex) {
            getLogger().log(java.util.logging.Level.WARNING, "Failed to load saved limits into NodeManager", ex);
        }

        // Load nodes for already-loaded chunks (async requests)
        for (org.bukkit.World world : Bukkit.getWorlds()) {
            for (org.bukkit.Chunk chunk : world.getLoadedChunks()) {
                nodeManager.loadChunkAsync(world.getName(), chunk.getX(), chunk.getZ());
            }
        }

        // Initialize optional WorldGuard hook
        worldGuardHook = new WorldGuardHook(this);

        // Register commands
        getCommand("arcnodes").setExecutor(new ArcNodesCommand(this));

        // Register listeners (pass worldguard hook)
        getServer().getPluginManager().registerEvents(new BlockListener(nodeManager, worldGuardHook), this);
        getServer().getPluginManager().registerEvents(new ChunkListener(nodeManager, this), this);

        // Start node manager scheduler and autosave
        nodeManager.startScheduler();
        nodeManager.startAutosave();

        getLogger().info("ArcNodes enabled.");
    }

    @Override
    public void onDisable() {
        getLogger().info("Saving ArcNodes data...");
        nodeManager.shutdown();
        dataManager.save(nodeManager);
        dataManager.close();
        getLogger().info("ArcNodes disabled.");
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public NodeManager getNodeManager() {
        return nodeManager;
    }

    public DataManager getDataManager() {
        return dataManager;
    }

    public WorldGuardHook getWorldGuardHook() {
        return worldGuardHook;
    }

    public static ArcNodesPlugin getInstance() {
        return instance;
    }
}