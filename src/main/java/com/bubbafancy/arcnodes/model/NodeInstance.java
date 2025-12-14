package com.bubbafancy.arcnodes.model;

import org.bukkit.Location;

import java.util.Objects;
import java.util.UUID;

public class NodeInstance {
    private final Location location;
    private final NodeType nodeType;
    private long nextGenerationMillis;
    private final UUID owner;

    public NodeInstance(Location location, NodeType nodeType, long nextGenerationMillis, UUID owner) {
        this.location = location;
        this.nodeType = nodeType;
        this.nextGenerationMillis = nextGenerationMillis;
        this.owner = owner;
    }

    public Location getLocation() {
        return location;
    }

    public NodeType getNodeType() {
        return nodeType;
    }

    public long getNextGenerationMillis() {
        return nextGenerationMillis;
    }

    public void setNextGenerationMillis(long nextGenerationMillis) {
        this.nextGenerationMillis = nextGenerationMillis;
    }

    public UUID getOwner() {
        return owner;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        NodeInstance that = (NodeInstance) o;
        return Objects.equals(location.getWorld().getName(), that.location.getWorld().getName())
                && location.getBlockX() == that.location.getBlockX()
                && location.getBlockY() == that.location.getBlockY()
                && location.getBlockZ() == that.location.getBlockZ();
    }

    @Override
    public int hashCode() {
        return Objects.hash(location.getWorld().getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }
}