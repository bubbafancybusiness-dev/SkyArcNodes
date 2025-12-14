package com.bubbafancy.arcnodes.model;

import org.bukkit.Material;

import java.util.Collections;
import java.util.List;

public class DropDefinition {
    private final Material material;
    private final int amount;
    private final String displayName;
    private final List<String> lore;
    private final boolean enchanted;
    private final double chance; // percentage 0.0 - 100.0
    private final List<String> commands;

    public DropDefinition(Material material, int amount, String displayName, List<String> lore, boolean enchanted, double chance, List<String> commands) {
        this.material = material;
        this.amount = Math.max(1, amount);
        this.displayName = displayName;
        this.lore = lore == null ? Collections.emptyList() : lore;
        this.enchanted = enchanted;
        this.chance = chance;
        this.commands = commands == null ? Collections.emptyList() : commands;
    }

    public Material getMaterial() {
        return material;
    }

    public int getAmount() {
        return amount;
    }

    public String getDisplayName() {
        return displayName;
    }

    public List<String> getLore() {
        return lore;
    }

    public boolean isEnchanted() {
        return enchanted;
    }

    public double getChance() {
        return chance;
    }

    public List<String> getCommands() {
        return commands;
    }
}