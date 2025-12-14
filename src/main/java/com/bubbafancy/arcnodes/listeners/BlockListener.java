package com.bubbafancy.arcnodes.listeners;

import com.bubbafancy.arcnodes.hook.WorldGuardHook;
import com.bubbafancy.arcnodes.manager.NodeManager;
import com.bubbafancy.arcnodes.model.NodeInstance;
import com.bubbafancy.arcnodes.model.NodeType;
import com.bubbafancy.arcnodes.util.ItemUtils;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

public class BlockListener implements Listener {

    private final NodeManager nodeManager;
    private final WorldGuardHook worldGuardHook;

    public BlockListener(NodeManager nodeManager, WorldGuardHook worldGuardHook) {
        this.nodeManager = nodeManager;
        this.worldGuardHook = worldGuardHook;
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (item == null) return;
        com.bubbafancy.arcnodes.model.NodeType type = ItemUtils.nodeTypeFromItem(item);
        if (type == null) return; // not an ArcNode item
        // permission check
        if (!event.getPlayer().hasPermission("arcnodes." + type.getKey()) && !event.getPlayer().hasPermission("arcnodes.admin")) {
            event.setCancelled(true);
            String msg = type.getMsgCannotPlace();
            if (msg == null || msg.isEmpty()) msg = com.bubbafancy.arcnodes.ArcNodesPlugin.getInstance().getConfigManager().getDefaultSneakToBreakMessage();
            event.getPlayer().sendMessage(ChatColor.translateAlternateColorCodes('&', msg));
            return;
        }
        // WorldGuard check
        if (!worldGuardHook.canBuild(event.getPlayer(), event.getBlockPlaced().getLocation())) {
            event.setCancelled(true);
            String msg = type.getMsgCannotPlace();
            if (msg == null || msg.isEmpty()) msg = com.bubbafancy.arcnodes.ArcNodesPlugin.getInstance().getConfigManager().getDefaultSneakToBreakMessage();
            event.getPlayer().sendMessage(ChatColor.translateAlternateColorCodes('&', msg));
            return;
        }
        // placement limit
        UUID uuid = event.getPlayer().getUniqueId();
        if (!nodeManager.canPlace(uuid, type)) {
            event.setCancelled(true);
            String msg = type.getMsgLimitReached();
            if (msg == null || msg.isEmpty()) {
                msg = com.bubbafancy.arcnodes.ArcNodesPlugin.getInstance().getConfigManager().getDefaultLimitReachedMessage();
                // replace {node} placeholder if present
                msg = msg.replace("{node}", type.getDisplayName());
            }
            event.getPlayer().sendMessage(ChatColor.translateAlternateColorCodes('&', msg));
            return;
        }
        // finalize placement
        Block b = event.getBlockPlaced();
        nodeManager.createNode(b.getLocation(), type, uuid);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!nodeManager.isNodeAt(block.getLocation())) return;
        NodeInstance inst = nodeManager.getNodeAt(block.getLocation());
        NodeType type = inst.getNodeType();

        // permission check - applies to both generated and base node blocks
        if (!event.getPlayer().hasPermission("arcnodes." + type.getKey()) && !event.getPlayer().hasPermission("arcnodes.admin")) {
            event.setCancelled(true);
            String msg = type.getMsgCannotBreak();
            if (msg == null || msg.isEmpty()) msg = com.bubbafancy.arcnodes.ArcNodesPlugin.getInstance().getConfigManager().getDefaultSneakToBreakMessage();
            event.getPlayer().sendMessage(ChatColor.translateAlternateColorCodes('&', msg));
            return;
        }

        Material current = block.getType();

        // If it's a generated block, allow normal mining (no sneak required).
        if (current == type.getGeneratedBlock()) {
            // Prevent default drops/behavior and let NodeManager handle drops & reset
            event.setCancelled(true);
            nodeManager.onNodeBrokenByPlayer(event.getPlayer(), inst);
            return;
        }

        // Otherwise it's the base/default block: require sneak to pick up / move the node
        if (!event.getPlayer().isSneaking()) {
            event.setCancelled(true);
            String msg = type.getMsgCannotBreak();
            if (msg == null || msg.isEmpty()) msg = com.bubbafancy.arcnodes.ArcNodesPlugin.getInstance().getConfigManager().getDefaultSneakToBreakMessage();
            event.getPlayer().sendMessage(ChatColor.translateAlternateColorCodes('&', msg));
            return;
        }

        // Sneak + base block: remove the node and return it to the player (or drop if full)
        event.setCancelled(true);
        nodeManager.handlePlayerRemoveNode(event.getPlayer(), inst);
    }
}