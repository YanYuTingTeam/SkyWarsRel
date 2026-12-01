package com.walrusone.skywarsreloaded.database;

import java.io.IOException;
import java.net.URL;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;

import com.google.common.base.Charsets;
import com.google.common.io.Resources;
import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.managers.PlayerStat;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

public class Database {
	
	    private final String connectionUri;
	    private final String username;
	    private final String password;
	    private HikariDataSource dataSource;

	    public Database() throws ClassNotFoundException, SQLException {
	        final String hostname = SkyWarsReloaded.get().getConfig().getString("sqldatabase.hostname");
	        final int port = SkyWarsReloaded.get().getConfig().getInt("sqldatabase.port");
	        final String database = SkyWarsReloaded.get().getConfig().getString("sqldatabase.database");

	        if (hostname == null || hostname.isEmpty() || database == null || database.isEmpty() || port == 0) {
	            SkyWarsReloaded.get().getLogger().warning("sqldatabase config missing, check hostname/port/database");
	            throw new SQLException("sqldatabase config missing");
	        }

			connectionUri = String.format("jdbc:mysql://%s:%d/%s?useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=5000&socketTimeout=10000", hostname, port, database);
	        username = SkyWarsReloaded.get().getConfig().getString("sqldatabase.username");
	        password = SkyWarsReloaded.get().getConfig().getString("sqldatabase.password");

	        try {
	            Class.forName("com.mysql.cj.jdbc.Driver");
	            HikariConfig config = new HikariConfig();
	            config.setJdbcUrl(connectionUri);
	            config.setUsername(username);
	            config.setPassword(password);
	            config.setDriverClassName("com.mysql.cj.jdbc.Driver");
	            config.setMaximumPoolSize(16);
	            config.setMinimumIdle(5);
	            config.setConnectionTimeout(5000);
	            config.setMaxLifetime(1800000);
	            dataSource = new HikariDataSource(config);
	            checkConnection();

	        } catch (RuntimeException runtimeException) {
	            close();
	            throw runtimeException;
	        }
	    }

	    Connection getConnection() throws SQLException {
	        HikariDataSource ds = dataSource;
	        if (ds == null || ds.isClosed()) {
	            throw new SQLException("pool closed");
	        }
	        return ds.getConnection();
	    }

	    public void close() {
	        HikariDataSource ds = dataSource;
	        dataSource = null;
	        if (ds != null) {
	            try {
	                ds.close();
	            } catch (Exception ignored) {
	            }
	        }
	    }

	    boolean checkConnection() {
	        if (dataSource == null || dataSource.isClosed()) {
	            SkyWarsReloaded.get().getLogger().warning("Database connection failed, sqldatabase config may be invalid: pool closed");
	            return true;
	        }
	        try (Connection connection = dataSource.getConnection()) {
	            if (connection.isValid(2)) {
	                return false;
	            }
	        } catch (SQLException sqlException) {
	            sqlException.printStackTrace();
	            SkyWarsReloaded.get().getLogger().warning("Database connection failed, sqldatabase config may be invalid: " + sqlException.getMessage());
	            return true;
	        }
	        SkyWarsReloaded.get().getLogger().warning("Database connection failed, sqldatabase config may be invalid: connection invalid");
	        return true;
	    }

	    @SuppressWarnings("UnstableApiUsage")
		public void createTables() throws IOException, SQLException {
	        URL resource = Resources.getResource(SkyWarsReloaded.class, "/tables.sql");
	        String[] databaseStructure = Resources.toString(resource, Charsets.UTF_8).split(";");

	        if (databaseStructure.length == 0) {
	            return;
	        }

	        Statement statement = null;
	        Connection connection = null;

	        try {
	            connection = dataSource.getConnection();
	            connection.setAutoCommit(false);
	            statement = connection.createStatement();

	            for (String query : databaseStructure) {
	                query = query.trim();

	                if (query.isEmpty()) {
	                    continue;
	                }

	                statement.execute(query);
	            }

	            connection.commit();

	        } finally {
	            if (connection != null) {
	                try {
	                    connection.setAutoCommit(true);
	                } catch (SQLException ignored) {
	                }
	            }

	            if (statement != null && !statement.isClosed()) {
	                statement.close();
	            }

	            if (connection != null) {
	                connection.close();
	            }
	        }
	    }
	    
	    void createNewPlayer(Connection connection, String uuid, String name) throws SQLException {
	        String query = "INSERT INTO `sw_player` (`uuid`, `player_name`, `wins`, `losses`, `kills`, `deaths`, "
	                + "`elo`, `xp`, `runcount`, `pareffect`, `proeffect`, `glasscolor`, `killsound`, `winsound`, `taunt`) "
	                + "VALUES (?, ?, 0, 0, 0, 0, ?, 0, 0, 'none', 'none', 'none', 'none', 'none', 'none') "
	                + "ON DUPLICATE KEY UPDATE `uuid` = `uuid`;";
	        try (PreparedStatement statement = connection.prepareStatement(query)) {
	            statement.setString(1, uuid);
	            statement.setString(2, name);
	            statement.setInt(3, PlayerStat.STARTING_ELO);
	            statement.executeUpdate();
	        }
	    }
}
