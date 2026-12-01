package com.walrusone.skywarsreloaded.managers;

import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.game.TeamCard;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class EliminationBatchTest {
    @Test
    public void assignsSamePlaceToTeamsEliminatedWithinSameTick() {
        GameMap gameMap = playingArena();
        TeamCard first = mock(TeamCard.class);
        TeamCard second = mock(TeamCard.class);
        EliminationBatch batch = batch(gameMap, first, second);

        when(gameMap.getTeamsleft()).thenReturn(2);

        assertTrue(batch.placeTeams());
        assertFalse(batch.isDraw());
        verify(first).setPlace(3);
        verify(second).setPlace(3);
    }

    @Test
    public void finalTwoEliminatedTeamsTieForFirstWithoutASurvivor() {
        GameMap gameMap = playingArena();
        TeamCard first = mock(TeamCard.class);
        TeamCard second = mock(TeamCard.class);
        EliminationBatch batch = batch(gameMap, first, second);
        when(gameMap.getTeamsleft()).thenReturn(0);

        assertTrue(batch.placeTeams());
        assertTrue(batch.isDraw());
        verify(first).setPlace(1);
        verify(second).setPlace(1);
    }

    @Test
    public void oldRoundCannotSettleAfterMapIsReused() {
        GameMap gameMap = playingArena();
        TeamCard team = mock(TeamCard.class);
        EliminationBatch batch = batch(gameMap, team);

        when(gameMap.getRound()).thenReturn(2L);

        assertFalse(batch.placeTeams());
        verifyNoInteractions(team);
    }

    @Test
    public void rankedChangesCannotResetAPositiveRatingOrOverflow() {
        assertEquals(1, MatchManager.updatedElo(16, -16));
        assertEquals(1, MatchManager.updatedElo(1, -32));
        assertEquals(1484, MatchManager.updatedElo(1500, -16));
        assertEquals(0, MatchManager.updatedElo(0, 0));
        assertEquals(Integer.MAX_VALUE, MatchManager.updatedElo(Integer.MAX_VALUE, 22));
    }

    private GameMap playingArena() {
        GameMap gameMap = mock(GameMap.class);
        when(gameMap.getMatchState()).thenReturn(MatchState.PLAYING);
        when(gameMap.getRound()).thenReturn(1L);
        return gameMap;
    }

    private EliminationBatch batch(GameMap gameMap, TeamCard... teams) {
        EliminationBatch batch = new EliminationBatch(gameMap);
        for (TeamCard team : teams) {
            batch.teams.put(team, new EliminationBatch.Elimination(null, false, true));
        }
        return batch;
    }
}
