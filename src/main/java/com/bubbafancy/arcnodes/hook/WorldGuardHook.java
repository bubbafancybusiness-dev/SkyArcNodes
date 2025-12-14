package com.bubbafancy.arcnodes.hook;

import com.bubbafancy.arcnodes.ArcNodesPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.logging.Level;

/**
 * Optional WorldGuard integration implemented with reflection so compilation
 * does not depend on a particular WorldGuard/WorldEdit API version.
 *
 * If anything goes wrong the hook returns "true" (allow) to avoid blocking servers.
 */
public class WorldGuardHook {

    private final boolean enabled;

    public WorldGuardHook(ArcNodesPlugin plugin) {
        Plugin wg = Bukkit.getServer().getPluginManager().getPlugin("WorldGuard");
        if (wg == null) {
            plugin.getLogger().info("WorldGuard not found: skipping region protection checks.");
            enabled = false;
            return;
        }

        // Check we have the basic classes available
        boolean ok = true;
        try {
            Class.forName("com.sk89q.worldguard.WorldGuard");
            Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin");
        } catch (Throwable t) {
            plugin.getLogger().log(Level.WARNING, "WorldGuard found but required classes missing; region checks disabled.", t);
            ok = false;
        }
        enabled = ok;
        if (enabled) plugin.getLogger().info("WorldGuard detected: enabling region protection checks (reflection).");
    }

    /**
     * Returns whether the given player is allowed to build/place at the given location.
     * Uses reflection so different WG/WE versions are tolerated at compile time.
     * On any error the method returns true (allow) to avoid breaking servers.
     */
    public boolean canBuild(Player player, Location loc) {
        if (!enabled) return true;

        try {
            // WorldGuardPlugin.inst() -> instance (various WG versions)
            Class<?> wgPluginClass = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin");
            Method instMethod = null;
            try {
                instMethod = wgPluginClass.getMethod("inst");
            } catch (NoSuchMethodException nsme) {
                try {
                    instMethod = wgPluginClass.getMethod("getPlugin", Plugin.class);
                } catch (NoSuchMethodException ignored) {
                    instMethod = null;
                }
            }

            Object wgPluginInstance = null;
            if (instMethod != null) {
                if (instMethod.getParameterCount() == 0) {
                    wgPluginInstance = instMethod.invoke(null);
                } else {
                    wgPluginInstance = instMethod.invoke(null, Bukkit.getServer().getPluginManager().getPlugin("WorldGuard"));
                }
            } else {
                wgPluginInstance = Bukkit.getServer().getPluginManager().getPlugin("WorldGuard");
            }

            if (wgPluginInstance == null) return true;

            // Wrap the Bukkit player into a WorldGuard LocalPlayer using wrapPlayer(Player) via reflection.
            Object wgLocalPlayer = null;
            try {
                Method wrap = wgPluginClass.getMethod("wrapPlayer", org.bukkit.entity.Player.class);
                wgLocalPlayer = wrap.invoke(wgPluginInstance, player);
            } catch (Throwable ignored) {
                // ignore, fallback later
            }

            // Adapt Bukkit Location -> WorldEdit/WorldGuard location object via BukkitAdapter.adapt(loc)
            Class<?> bukkitAdapter = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter");
            Method adaptMethod = null;
            Object weLocation = null;
            try {
                adaptMethod = bukkitAdapter.getMethod("adapt", Location.class);
                weLocation = adaptMethod.invoke(null, loc);
            } catch (NoSuchMethodException ex) {
                try {
                    Method adaptWorld = bukkitAdapter.getMethod("adapt", org.bukkit.World.class);
                    weLocation = adaptWorld.invoke(null, loc.getWorld());
                } catch (Throwable ignored) {
                    weLocation = null;
                }
            }

            if (weLocation == null) return true;

            // Acquire RegionQuery: WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery()
            Class<?> worldguardClass = Class.forName("com.sk89q.worldguard.WorldGuard");
            Method getInstance = worldguardClass.getMethod("getInstance");
            Object wgInstance = getInstance.invoke(null);
            Method getPlatform = wgInstance.getClass().getMethod("getPlatform");
            Object platform = getPlatform.invoke(wgInstance);
            Method getRegionContainer = platform.getClass().getMethod("getRegionContainer");
            Object regionContainer = getRegionContainer.invoke(platform);
            Method createQuery = regionContainer.getClass().getMethod("createQuery");
            Object regionQuery = createQuery.invoke(regionContainer);

            // Obtain Flags.BUILD via reflection
            Class<?> flagsClass = Class.forName("com.sk89q.worldguard.protection.flags.Flags");
            Field buildField = flagsClass.getField("BUILD");
            Object buildFlag = buildField.get(null);

            // Find an appropriate testState method on RegionQuery and invoke it.
            Method chosen = null;
            for (Method m : regionQuery.getClass().getMethods()) {
                if (!m.getName().equals("testState")) continue;
                Class<?>[] params = m.getParameterTypes();
                if (params.length >= 2) {
                    chosen = m;
                    break;
                }
            }
            if (chosen == null) {
                return true;
            }

            Object allowedObj = null;
            try {
                allowedObj = chosen.invoke(regionQuery, weLocation, wgLocalPlayer, buildFlag);
            } catch (IllegalArgumentException iae) {
                try {
                    Object[] args = new Object[]{weLocation, wgLocalPlayer, new Object[]{buildFlag}};
                    allowedObj = chosen.invoke(regionQuery, args);
                } catch (Throwable t2) {
                    try {
                        allowedObj = chosen.invoke(regionQuery, weLocation, buildFlag);
                    } catch (Throwable t3) {
                        return true;
                    }
                }
            }

            if (allowedObj instanceof Boolean) {
                return (Boolean) allowedObj;
            } else {
                return true;
            }
        } catch (Throwable t) {
            ArcNodesPlugin.getInstance().getLogger().log(Level.WARNING, "WorldGuard reflection check failed; allowing placement by default.", t);
            return true;
        }
    }
}