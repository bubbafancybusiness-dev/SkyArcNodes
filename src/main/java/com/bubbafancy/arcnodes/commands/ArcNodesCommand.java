package com.bubbafancy.arcnodes.commands;

import com.bubbafancy.arcnodes.ArcNodesPlugin;
import com.bubbafancy.arcnodes.manager.NodeManager;
import com.bubbafancy.arcnodes.model.NodeType;
import com.bubbafancy.arcnodes.util.ItemUtils;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class ArcNodesCommand implements CommandExecutor {

    private final ArcNodesPlugin plugin;
    private final NodeManager nodeManager;

    public ArcNodesCommand(ArcNodesPlugin plugin) {
        this.plugin = plugin;
        this.nodeManager = plugin.getNodeManager();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(ChatColor.YELLOW + "ArcNodes commands: give | addlimit | reload");
            return true;
        }
        String sub = args[0].toLowerCase();
        switch (sub) {
            case "give":
                return handleGive(sender, args);
            case "addlimit":
                return handleAddLimit(sender, args);
            case "reload":
                return handleReload(sender);
            default:
                sender.sendMessage(ChatColor.RED + "Unknown subcommand.");
                return true;
        }
    }

    private boolean handleGive(CommandSender sender, String[] args) {
        if (!sender.hasPermission("arcnodes.give") && !sender.hasPermission("arcnodes.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        if (args.length < 3) {
            sender.sendMessage(ChatColor.RED + "Usage: /arcnodes give [player] [node] [amount]");
            return true;
        }
        Player target = Bukkit.getPlayer(args[1]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "Player not found.");
            return true;
        }
        String nodeKey = args[2].toLowerCase();
        NodeType nt = NodeType.getByKey(nodeKey);
        if (nt == null) {
            sender.sendMessage(ChatColor.RED + "Unknown node: " + nodeKey);
            return true;
        }
        int amount = 1;
        if (args.length >= 4) {
            try { amount = Integer.parseInt(args[3]); } catch (NumberFormatException ignored) {}
        }
        ItemStack item = ItemUtils.buildNodeItem(nt, amount);
        target.getInventory().addItem(item);

        boolean showGiveMessages = plugin.getConfig().getBoolean("commands.messages.give", false);
        if (showGiveMessages) {
            sender.sendMessage(ChatColor.GREEN + "Gave " + amount + " " + nt.getDisplayName() + " to " + target.getName());
        }
        return true;
    }

    private boolean handleAddLimit(CommandSender sender, String[] args) {
        if (!sender.hasPermission("arcnodes.addlimit") && !sender.hasPermission("arcnodes.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        if (args.length < 4) {
            sender.sendMessage(ChatColor.RED + "Usage: /arcnodes addlimit [player] [node] [amount]");
            return true;
        }

        Player target = Bukkit.getPlayer(args[1]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "Player not found.");
            return true;
        }

        String nodeKey = args[2].toLowerCase();
        NodeType nt = NodeType.getByKey(nodeKey);
        if (nt == null) {
            sender.sendMessage(ChatColor.RED + "Unknown node: " + nodeKey);
            return true;
        }

        int amount;
        try {
            amount = Integer.parseInt(args[3]);
        } catch (NumberFormatException ex) {
            sender.sendMessage(ChatColor.RED + "Invalid amount.");
            return true;
        }

        // Grant extra allowed placements (immediately effective)
        nodeManager.adjustAllowedLimit(target.getUniqueId(), nodeKey, amount);

        // Persist asynchronously
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                plugin.getDataManager().save(nodeManager);
            } catch (Exception ex) {
                plugin.getLogger().warning("Failed to persist limits after addlimit: " + ex.getMessage());
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Full exception", ex);
            }
        });

        boolean showAddLimitMessages = plugin.getConfig().getBoolean("commands.messages.addlimit", false);
        if (showAddLimitMessages) {
            sender.sendMessage(ChatColor.GREEN + "Adjusted limit for " + target.getName() + " for node " + nodeKey + " by " + amount);
            try {
                target.sendMessage(ChatColor.GREEN + "Your placement allowance for " + nt.getDisplayName() + " has been adjusted by " + amount + " by " + sender.getName());
            } catch (Exception ignored) {}
        }

        return true;
    }

    private boolean handleReload(CommandSender sender) {
        if (!sender.hasPermission("arcnodes.reload") && !sender.hasPermission("arcnodes.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        plugin.reloadConfig();
        plugin.getConfigManager().load();
        sender.sendMessage(ChatColor.GREEN + "ArcNodes config reloaded.");
        return true;
    }
}