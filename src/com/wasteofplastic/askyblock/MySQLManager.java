package com.wasteofplastic.askyblock;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.scheduler.BukkitRunnable;

import com.wasteofplastic.askyblock.events.IslandDeleteEvent;
import com.wasteofplastic.askyblock.events.IslandNewEvent;
import com.wasteofplastic.askyblock.events.IslandResetEvent;

public class MySQLManager implements Listener {

    private ASkyBlock plugin;
    private Connection connection;

    public MySQLManager(ASkyBlock plugin) {
        this.plugin = plugin;
        if (Settings.mysqlEnabled) {
            connect();
            createTable();
            plugin.getServer().getPluginManager().registerEvents(this, plugin);
        }
    }

    private synchronized void connect() {
        try {
            if (connection != null && !connection.isClosed()) {
                return;
            }
            Class.forName("com.mysql.jdbc.Driver");
            connection = DriverManager.getConnection(
                    "jdbc:mysql://" + Settings.mysqlHost + ":" + Settings.mysqlPort + "/" + Settings.mysqlDatabase + "?useSSL=false&autoReconnect=true",
                    Settings.mysqlUsername, Settings.mysqlPassword);
            plugin.getLogger().info("MySQL connected successfully!");
        } catch (Exception e) {
            plugin.getLogger().severe("Failed to connect to MySQL database!");
            e.printStackTrace();
        }
    }

    public synchronized Connection getConnection() {
        try {
            if (connection == null || connection.isClosed()) {
                connect();
            }
        } catch (SQLException e) {
            connect();
        }
        return connection;
    }

    private void createTable() {
        new BukkitRunnable() {
            @Override
            public void run() {
                try (Connection conn = getConnection();
                     PreparedStatement ps = conn.prepareStatement(
                             "CREATE TABLE IF NOT EXISTS askyblock_cross_server (" +
                                     "uuid VARCHAR(36) PRIMARY KEY, " +
                                     "server_name VARCHAR(50) NOT NULL)")) {
                    ps.executeUpdate();
                    plugin.getLogger().info("[MySQL] Table created/verified successfully");
                } catch (SQLException e) {
                    plugin.getLogger().severe("[MySQL] Failed to create MySQL table! Error: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }.runTaskAsynchronously(plugin);
    }

    /**
     * Get the server name where the player has an island.
     * @param uuid Player's UUID
     * @return Server name or null if none
     */
    public String getPlayerServer(UUID uuid) {
        if (!Settings.mysqlEnabled) return null;
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT server_name FROM askyblock_cross_server WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return rs.getString("server_name");
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Failed to query player server from MySQL!");
            e.printStackTrace();
        }
        return null;
    }

    /**
     * Add or update player's island server in DB.
     */
    public void addPlayerIsland(UUID uuid, String serverName) {
        if (!Settings.mysqlEnabled) return;
        plugin.getLogger().info("[MySQL] addPlayerIsland called for UUID: " + uuid + " on server: " + serverName);
        new BukkitRunnable() {
            @Override
            public void run() {
                plugin.getLogger().info("[MySQL] Starting async database write for UUID: " + uuid);
                try (Connection conn = getConnection()) {
                    // First, try to delete any existing record for this UUID
                    try (PreparedStatement deletePs = conn.prepareStatement("DELETE FROM askyblock_cross_server WHERE uuid = ?")) {
                        deletePs.setString(1, uuid.toString());
                        int deletedRows = deletePs.executeUpdate();
                        if (deletedRows > 0) {
                            plugin.getLogger().info("[MySQL] Deleted existing record for UUID: " + uuid);
                        }
                    }

                    // Then insert the new record
                    try (PreparedStatement insertPs = conn.prepareStatement(
                            "INSERT INTO askyblock_cross_server (uuid, server_name) VALUES (?, ?)")) {
                        insertPs.setString(1, uuid.toString());
                        insertPs.setString(2, serverName);
                        int rows = insertPs.executeUpdate();
                        plugin.getLogger().info("[MySQL] Database write completed for UUID: " + uuid + ", rows affected: " + rows);
                    }
                } catch (SQLException e) {
                    plugin.getLogger().severe("[MySQL] Failed to add player island to MySQL! Error: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }.runTaskAsynchronously(plugin);
    }

    /**
     * Remove player's island record from DB if it belongs to this server.
     */
    public void removePlayerIsland(UUID uuid) {
        if (!Settings.mysqlEnabled) return;
        new BukkitRunnable() {
            @Override
            public void run() {
                try (Connection conn = getConnection();
                     PreparedStatement ps = conn.prepareStatement(
                             "DELETE FROM askyblock_cross_server WHERE uuid = ? AND server_name = ?")) {
                    ps.setString(1, uuid.toString());
                    ps.setString(2, Settings.mysqlServerName);
                    ps.executeUpdate();
                } catch (SQLException e) {
                    plugin.getLogger().severe("Failed to remove player island from MySQL!");
                    e.printStackTrace();
                }
            }
        }.runTaskAsynchronously(plugin);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIslandNew(IslandNewEvent event) {
        plugin.getLogger().info("[MySQL] IslandNewEvent triggered for player: " + event.getPlayer().getName());
        if (Settings.mysqlEnabled) {
            plugin.getLogger().info("[MySQL] MySQL is enabled, proceeding to add player island");
            addPlayerIsland(event.getPlayer().getUniqueId(), Settings.mysqlServerName);
        } else {
            plugin.getLogger().warning("[MySQL] MySQL is disabled, skipping island save");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIslandDelete(IslandDeleteEvent event) {
        if (Settings.mysqlEnabled) {
            removePlayerIsland(event.getPlayerUUID());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIslandReset(IslandResetEvent event) {
        if (Settings.mysqlEnabled) {
            removePlayerIsland(event.getPlayer().getUniqueId());
        }
    }

    public void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                e.printStackTrace();
            }
        }
    }
}
