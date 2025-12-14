package com.bubbafancy.arcnodes.listeners;

import com.bubbafancy.arcnodes.manager.NodeManager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.plugin.Plugin;

/**
 * Simple listener to notify NodeManager about chunk load/unload events.
 */
public class ChunkListener implements Listener {

    private final NodeManager nodeManager;
    private final Plugin plugin;

    public ChunkListener(NodeManager nodeManager, Plugin plugin) {
        this.nodeManager = nodeManager;
        this.plugin = plugin;
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        // load nodes for the chunk asynchronously
        nodeManager.loadChunkAsync(event.getChunk().getWorld().getName(), event.getChunk().getX(), event.getChunk().getZ());
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        nodeManager.unloadChunk(event.getChunk().getWorld().getName(), event.getChunk().getX(), event.getChunk().getZ());
    }
}