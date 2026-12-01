package com.walrusone.skywarsreloaded.database;

import com.walrusone.skywarsreloaded.managers.PlayerStat;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class DataStorageEloTest {
    private static final String PLAYER_PATH = "player.";

    @Test
    public void legacyPendingZeroDoesNotOverwriteStoredElo() {
        YamlConfiguration pending = new YamlConfiguration();
        pending.set(PLAYER_PATH + "elo", 0);

        assertNull(DataStorage.readPendingElo(pending, PLAYER_PATH));
    }

    @Test
    public void deliberatelyChangedZeroCanBeReplayed() {
        YamlConfiguration pending = new YamlConfiguration();
        pending.set(PLAYER_PATH + "elo", 0);
        pending.set(PLAYER_PATH + "elo-changed", true);

        assertEquals(Integer.valueOf(0), DataStorage.readPendingElo(pending, PLAYER_PATH));
    }

    @Test
    public void absentAndMalformedPendingRatingsDoNotOverwriteStoredElo() {
        YamlConfiguration pending = new YamlConfiguration();
        assertNull(DataStorage.readPendingElo(pending, PLAYER_PATH));

        pending.set(PLAYER_PATH + "elo", "invalid");
        pending.set(PLAYER_PATH + "elo-changed", true);
        assertNull(DataStorage.readPendingElo(pending, PLAYER_PATH));
    }

    @Test
    public void validLegacyPendingRatingCanBeReplayed() {
        YamlConfiguration pending = new YamlConfiguration();
        pending.set(PLAYER_PATH + "elo", 1860);

        assertEquals(Integer.valueOf(1860), DataStorage.readPendingElo(pending, PLAYER_PATH));
    }

    @Test
    public void newAndLegacyYamlWithoutEloStartAtDefault() throws InvalidConfigurationException {
        YamlConfiguration player = new YamlConfiguration();
        player.set("wins", 13);

        assertEquals(PlayerStat.STARTING_ELO, DataStorage.readYamlElo(player));
    }

    @Test
    public void alreadyStoredZeroIsPreserved() throws InvalidConfigurationException {
        YamlConfiguration player = new YamlConfiguration();
        player.set("elo", 0);

        assertEquals(0, DataStorage.readYamlElo(player));
    }

    @Test(expected = InvalidConfigurationException.class)
    public void malformedYamlRatingDoesNotInitializeStatsWithZero() throws InvalidConfigurationException {
        YamlConfiguration player = new YamlConfiguration();
        player.set("elo", "broken");

        DataStorage.readYamlElo(player);
    }

    @Test
    public void failedSqlWriteKeepsRatingDirtyForRetry() throws SQLException {
        PreparedStatement firstAttempt = mock(PreparedStatement.class);
        when(firstAttempt.executeUpdate()).thenThrow(new SQLException("disconnected"));
        DataStorage.PendingWrite write = new DataStorage.PendingWrite();
        write.uuid = UUID.randomUUID();
        write.ratingWrite = new DataStorage.RatingWrite(1730);

        assertThrows(SQLException.class, () -> DataStorage.writeSqlStats(firstAttempt, write));
        assertEquals(Integer.valueOf(1730), write.pendingElo());

        PreparedStatement retry = mock(PreparedStatement.class);
        DataStorage.writeSqlStats(retry, write);
        verify(retry).setInt(7, 1730);
        verify(retry).setBoolean(16, true);
        assertNull(write.pendingElo());
    }

    @Test
    public void newerSnapshotDoesNotReapplyAlreadyCommittedRating() throws SQLException {
        DataStorage.PendingWrite earlier = new DataStorage.PendingWrite();
        earlier.uuid = UUID.randomUUID();
        earlier.ratingWrite = new DataStorage.RatingWrite(1730);
        DataStorage.PendingWrite later = new DataStorage.PendingWrite();
        later.uuid = earlier.uuid;
        later.kills = 5;
        later.ratingWrite = earlier.ratingWrite;
        DataStorage.writeSqlStats(mock(PreparedStatement.class), earlier);

        PreparedStatement statement = mock(PreparedStatement.class);
        DataStorage.writeSqlStats(statement, later);

        verify(statement).setInt(5, 5);
        verify(statement).setBoolean(16, false);
    }
}
