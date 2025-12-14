package com.bubbafancy.arcnodes.model;

import org.bukkit.Material;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NodeType {

    private static Map<String, NodeType> nodes = new HashMap<>();

    private final String key;
    private final String displayName;
    private final Material defaultBlock;
    private final Material generatedBlock;
    private final long generationSeconds;
    private final List<DropDefinition> drops; // multiple drops supported

    // Per-node customizable item lore (multiline)
    private final List<String> itemLore;

    // Per-node customizable messages (may be empty -> fall back to global messages)
    private final String msgCannotPlace;
    private final String msgCannotBreak;
    private final String msgRemoved;
    private final String msgLimitReached;

    private final int limitDefault;

    public NodeType(String key, String displayName, Material defaultBlock, Material generatedBlock, long generationSeconds,
                    List<DropDefinition> drops, List<String> itemLore,
                    String msgCannotPlace, String msgCannotBreak, String msgRemoved, String msgLimitReached, int limitDefault) {
        this.key = key;
        this.displayName = displayName;
        this.defaultBlock = defaultBlock;
        this.generatedBlock = generatedBlock;
        this.generationSeconds = generationSeconds;
        this.drops = drops == null ? Collections.emptyList() : drops;
        this.itemLore = itemLore == null ? Collections.emptyList() : itemLore;
        this.msgCannotPlace = msgCannotPlace == null ? "" : msgCannotPlace;
        this.msgCannotBreak = msgCannotBreak == null ? "" : msgCannotBreak;
        this.msgRemoved = msgRemoved == null ? "" : msgRemoved;
        this.msgLimitReached = msgLimitReached == null ? "" : msgLimitReached;
        this.limitDefault = limitDefault;
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Material getDefaultBlock() {
        return defaultBlock;
    }

    public Material getGeneratedBlock() {
        return generatedBlock;
    }

    public long getGenerationSeconds() {
        return generationSeconds;
    }

    public List<DropDefinition> getDrops() {
        return drops;
    }

    public List<String> getItemLore() {
        return itemLore;
    }

    public String getMsgCannotPlace() {
        return msgCannotPlace;
    }

    public String getMsgCannotBreak() {
        return msgCannotBreak;
    }

    public String getMsgRemoved() {
        return msgRemoved;
    }

    public String getMsgLimitReached() {
        return msgLimitReached;
    }

    public int getLimitDefault() {
        return limitDefault;
    }

    public static void setNodes(Map<String, NodeType> map) {
        nodes = new HashMap<>(map);
    }

    public static NodeType getByKey(String key) {
        if (key == null) return null;
        return nodes.get(key.toLowerCase());
    }

    public static Map<String, NodeType> getAll() {
        return Collections.unmodifiableMap(nodes);
    }
}