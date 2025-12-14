package com.bubbafancy.arcnodes.manager;

import com.bubbafancy.arcnodes.ArcNodesPlugin;
import com.bubbafancy.arcnodes.model.NodeInstance;
import com.bubbafancy.arcnodes.model.NodeType;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.logging.Level;

/**
 * DatabaseManager with support for SQLite and MySQL using HikariCP.
 * Provides load/save methods used by DataManager.
 */
public class DatabaseManager {

    private final ArcNodesPlugin plugin;
    private final String dbType;
    private final HikariDataSource ds;
    private final boolean isMysql;

    public DatabaseManager(ArcNodesPlugin plugin) throws SQLException {
        this.plugin = plugin;
        this.dbType = plugin.getConfig().getString("database.type", "sqlite").toLowerCase();
        this.isMysql = "mysql".equalsIgnoreCase(dbType);

        HikariConfig cfg = new HikariConfig();
        cfg.setMaximumPoolSize(plugin.getConfig().getInt("database.pool.maximumPoolSize", 5));
        cfg.setMinimumIdle(plugin.getConfig().getInt("database.pool.minimumIdle", 1));
        cfg.setConnectionTimeout(plugin.getConfig().getLong("database.pool.connectionTimeoutMs", 30000));
        if (isMysql) {
            String host = plugin.getConfig().getString("database.mysql.host", "localhost");
            int port = plugin.getConfig().getInt("database.mysql.port", 3306);
            String database = plugin.getConfig().getString("database.mysql.database", "arcnodes");
            String user = plugin.getConfig().getString("database.mysql.user", "root");
            String pass = plugin.getConfig().getString("database.mysql.password", "");

            String jdbc = "jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true";
            cfg.setJdbcUrl(jdbc);
            cfg.setUsername(user);
            cfg.setPassword(pass);
            cfg.setDriverClassName("com.mysql.cj.jdbc.Driver");
        } else {
            String filePath = plugin.getConfig().getString("database.sqlite.file", "data/arcnodes.db");
            File f = new File(plugin.getDataFolder(), filePath);
            if (!f.getParentFile().exists()) f.getParentFile().mkdirs();
            String jdbc = "jdbc:sqlite:" + f.getAbsolutePath();
            cfg.setJdbcUrl(jdbc);
        }

        ds = new HikariDataSource(cfg);
        createTablesIfNeeded();
    }

    private void createTablesIfNeeded() throws SQLException {
        String nodesDDL;
        String limitsDDL;
        if (isMysql) {
            nodesDDL = "CREATE TABLE IF NOT EXISTS nodes (" +
                    "id BIGINT AUTO_INCREMENT PRIMARY KEY," +
                    "world VARCHAR(255) NOT NULL," +
                    "x INT NOT NULL," +
                    "y INT NOT NULL," +
                    "z INT NOT NULL," +
                    "nodetype VARCHAR(100) NOT NULL," +
                    "nextgen BIGINT NOT NULL," +
                    "owner VARCHAR(36) NULL," +
                    "UNIQUE KEY uq_node_coord (world,x,y,z)" +
                    ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;";
            limitsDDL = "CREATE TABLE IF NOT EXISTS limits (" +
                    "uuid VARCHAR(36) NOT NULL," +
                    "nodekey VARCHAR(100) NOT NULL," +
                    "count INT NOT NULL," +
                    "PRIMARY KEY (uuid, nodekey)" +
                    ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;";
        } else {
            nodesDDL = "CREATE TABLE IF NOT EXISTS nodes (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                    "world TEXT NOT NULL," +
                    "x INTEGER NOT NULL," +
                    "y INTEGER NOT NULL," +
                    "z INTEGER NOT NULL," +
                    "nodetype TEXT NOT NULL," +
                    "nextgen INTEGER NOT NULL," +
                    "owner TEXT NULL," +
                    "UNIQUE (world,x,y,z)" +
                    ");";
            limitsDDL = "CREATE TABLE IF NOT EXISTS limits (" +
                    "uuid TEXT NOT NULL," +
                    "nodekey TEXT NOT NULL," +
                    "count INTEGER NOT NULL," +
                    "PRIMARY KEY (uuid, nodekey)" +
                    ");";
        }

        try (Connection conn = ds.getConnection();
             Statement st = conn.createStatement()) {
            st.execute(nodesDDL);
            st.execute(limitsDDL);
        }
    }

    public List<NodeInstance> loadNodesForChunk(String worldName, int chunkX, int chunkZ) {
        List<NodeInstance> out = new ArrayList<>();
        int startX = chunkX * 16;
        int endX = startX + 15;
        int startZ = chunkZ * 16;
        int endZ = startZ + 15;

        String sql = "SELECT world,x,y,z,nodetype,nextgen,owner FROM nodes WHERE world = ? AND x BETWEEN ? AND ? AND z BETWEEN ? AND ?";
        try (Connection conn = ds.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, worldName);
            ps.setInt(2, startX);
            ps.setInt(3, endX);
            ps.setInt(4, startZ);
            ps.setInt(5, endZ);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String world = rs.getString("world");
                    int x = rs.getInt("x");
                    int y = rs.getInt("y");
                    int z = rs.getInt("z");
                    String nodetype = rs.getString("nodetype");
                    long nextgen = rs.getLong("nextgen");
                    String ownerStr = rs.getString("owner");
                    UUID owner = (ownerStr == null || ownerStr.isEmpty()) ? null : UUID.fromString(ownerStr);
                    World w = Bukkit.getWorld(world);
                    if (w == null) continue;
                    NodeType nt = NodeType.getByKey(nodetype);
                    if (nt == null) continue;
                    NodeInstance inst = new NodeInstance(new Location(w, x, y, z), nt, nextgen, owner);
                    out.add(inst);
                }
            }
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Error loading nodes for chunk from DB " + worldName + ":" + chunkX + "," + chunkZ, ex);
        }
        return out;
    }

    /**
     * Upsert only the changed nodes and delete removed nodes.
     */
    public void saveNodes(Collection<NodeInstance> changed, Collection<String> removedKeys) {
        if ((changed == null || changed.isEmpty()) && (removedKeys == null || removedKeys.isEmpty())) return;

        try (Connection conn = ds.getConnection()) {
            conn.setAutoCommit(false);
            if (removedKeys != null && !removedKeys.isEmpty()) {
                String delSql = "DELETE FROM nodes WHERE world = ? AND x = ? AND y = ? AND z = ?";
                try (PreparedStatement del = conn.prepareStatement(delSql)) {
                    for (String key : removedKeys) {
                        String[] parts = key.split(":");
                        if (parts.length != 4) continue;
                        del.setString(1, parts[0]);
                        del.setInt(2, Integer.parseInt(parts[1]));
                        del.setInt(3, Integer.parseInt(parts[2]));
                        del.setInt(4, Integer.parseInt(parts[3]));
                        del.addBatch();
                    }
                    del.executeBatch();
                }
            }

            if (changed != null && !changed.isEmpty()) {
                if (isMysql) {
                    String upsert = "INSERT INTO nodes (world,x,y,z,nodetype,nextgen,owner) VALUES (?,?,?,?,?,?,?) " +
                            "ON DUPLICATE KEY UPDATE nodetype=VALUES(nodetype), nextgen=VALUES(nextgen), owner=VALUES(owner)";
                    try (PreparedStatement ps = conn.prepareStatement(upsert)) {
                        for (NodeInstance inst : changed) {
                            Location loc = inst.getLocation();
                            ps.setString(1, loc.getWorld().getName());
                            ps.setInt(2, loc.getBlockX());
                            ps.setInt(3, loc.getBlockY());
                            ps.setInt(4, loc.getBlockZ());
                            ps.setString(5, inst.getNodeType().getKey());
                            ps.setLong(6, inst.getNextGenerationMillis());
                            ps.setString(7, inst.getOwner() == null ? null : inst.getOwner().toString());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                } else {
                    String upsert = "INSERT OR REPLACE INTO nodes (id,world,x,y,z,nodetype,nextgen,owner) " +
                            "VALUES ((SELECT id FROM nodes WHERE world=? AND x=? AND y=? AND z=?),?,?,?,?,?,?)";
                    try (PreparedStatement ps = conn.prepareStatement(upsert)) {
                        for (NodeInstance inst : changed) {
                            Location loc = inst.getLocation();
                            ps.setString(1, loc.getWorld().getName());
                            ps.setInt(2, loc.getBlockX());
                            ps.setInt(3, loc.getBlockY());
                            ps.setInt(4, loc.getBlockZ());
                            ps.setString(5, loc.getWorld().getName());
                            ps.setInt(6, loc.getBlockX());
                            ps.setInt(7, loc.getBlockY());
                            ps.setInt(8, loc.getBlockZ());
                            ps.setString(9, inst.getNodeType().getKey());
                            ps.setLong(10, inst.getNextGenerationMillis());
                            ps.setString(11, inst.getOwner() == null ? null : inst.getOwner().toString());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                }
            }

            conn.commit();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Error saving changed nodes to DB", ex);
        }
    }

    public void saveLimits(Map<UUID, Map<String, Integer>> dirtyLimits) {
        if (dirtyLimits == null || dirtyLimits.isEmpty()) return;

        try (Connection conn = ds.getConnection()) {
            conn.setAutoCommit(false);
            if (isMysql) {
                String upsert = "INSERT INTO limits (uuid,nodekey,count) VALUES (?,?,?) ON DUPLICATE KEY UPDATE count=VALUES(count)";
                String delete = "DELETE FROM limits WHERE uuid = ? AND nodekey = ?";
                try (PreparedStatement psUp = conn.prepareStatement(upsert);
                     PreparedStatement psDel = conn.prepareStatement(delete)) {
                    for (Map.Entry<UUID, Map<String, Integer>> e : dirtyLimits.entrySet()) {
                        String uuid = e.getKey().toString();
                        for (Map.Entry<String, Integer> kv : e.getValue().entrySet()) {
                            String nodekey = kv.getKey();
                            int count = kv.getValue();
                            if (count <= 0) {
                                psDel.setString(1, uuid);
                                psDel.setString(2, nodekey);
                                psDel.addBatch();
                            } else {
                                psUp.setString(1, uuid);
                                psUp.setString(2, nodekey);
                                psUp.setInt(3, count);
                                psUp.addBatch();
                            }
                        }
                    }
                    psUp.executeBatch();
                    psDel.executeBatch();
                }
            } else {
                String upsert = "INSERT OR REPLACE INTO limits (uuid,nodekey,count) VALUES (?,?,?)";
                String delete = "DELETE FROM limits WHERE uuid = ? AND nodekey = ?";
                try (PreparedStatement psUp = conn.prepareStatement(upsert);
                     PreparedStatement psDel = conn.prepareStatement(delete)) {
                    for (Map.Entry<UUID, Map<String, Integer>> e : dirtyLimits.entrySet()) {
                        String uuid = e.getKey().toString();
                        for (Map.Entry<String, Integer> kv : e.getValue().entrySet()) {
                            String nodekey = kv.getKey();
                            int count = kv.getValue();
                            if (count <= 0) {
                                psDel.setString(1, uuid);
                                psDel.setString(2, nodekey);
                                psDel.addBatch();
                            } else {
                                psUp.setString(1, uuid);
                                psUp.setString(2, nodekey);
                                psUp.setInt(3, count);
                                psUp.addBatch();
                            }
                        }
                    }
                    psUp.executeBatch();
                    psDel.executeBatch();
                }
            }
            conn.commit();
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Error saving changed limits to DB", ex);
        }
    }

    /**
     * Load all limits into a map for loadLimitsInto usage.
     */
    public Map<UUID, Map<String, Integer>> loadAllLimits() {
        Map<UUID, Map<String, Integer>> out = new HashMap<>();
        String sql = "SELECT uuid,nodekey,count FROM limits";
        try (Connection conn = ds.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String uuid = rs.getString("uuid");
                String nodekey = rs.getString("nodekey");
                int count = rs.getInt("count");
                if (uuid == null || nodekey == null) continue;
                UUID id = UUID.fromString(uuid);
                out.computeIfAbsent(id, k -> new HashMap<>()).put(nodekey, count);
            }
        } catch (Exception ex) {
            plugin.getLogger().log(Level.SEVERE, "Error loading limits from DB", ex);
        }
        return out;
    }

    /**
     * Backwards-compatible alias for placed-counts (keeps DataManager calls simple).
     */
    public Map<UUID, Map<String, Integer>> loadAllPlacedCounts() {
        return loadAllLimits();
    }

    /**
     * Save extras - alias to saveLimits for the same DB schema.
     */
    public void saveExtraLimits(Map<UUID, Map<String, Integer>> dirtyExtra) {
        // Reuse existing saveLimits implementation
        saveLimits(dirtyExtra);
    }

    public void close() {
        if (ds != null) ds.close();
    }
}