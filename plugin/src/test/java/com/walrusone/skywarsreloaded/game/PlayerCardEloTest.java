package com.walrusone.skywarsreloaded.game;

import org.bukkit.entity.Player;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class PlayerCardEloTest {
    @Test
    public void soloRatingMatchesBothModesAndIsStableAcrossRepeatedReads() {
        GameMap gameMap = mock(GameMap.class);
        TeamCard winner = new TeamCard(1, null, gameMap, "", "red", 1);
        TeamCard runnerUp = new TeamCard(1, null, gameMap, "", "blue", 2);
        PlayerCard won = occupy(winner, 0);
        PlayerCard lost = occupy(runnerUp, 0);
        runnerUp.setPlace(2);
        when(gameMap.getTeamSize()).thenReturn(1);
        when(gameMap.getPlayerCount()).thenReturn(2);
        when(gameMap.getTeamCards()).thenReturn(new ArrayList<>(Arrays.asList(winner, runnerUp)));

        assertEquals(16, won.calculateEloChange(false));
        assertEquals(-16, lost.calculateEloChange(false));
        assertEquals(16, won.calculateEloChange(false));
        assertEquals(22, won.calculateEloChange(true));
        assertEquals(-8, lost.calculateEloChange(true));
    }

    @Test
    public void simultaneouslyEliminatedSoloPlayersAreRatedAsTied() {
        GameMap gameMap = mock(GameMap.class);
        TeamCard winner = new TeamCard(1, null, gameMap, "", "red", 1);
        TeamCard firstLost = new TeamCard(1, null, gameMap, "", "blue", 2);
        TeamCard secondLost = new TeamCard(1, null, gameMap, "", "lime", 3);
        occupy(winner, 0);
        PlayerCard first = occupy(firstLost, 0);
        PlayerCard second = occupy(secondLost, 0);
        firstLost.setPlace(2);
        secondLost.setPlace(2);
        when(gameMap.getTeamSize()).thenReturn(1);
        when(gameMap.getPlayerCount()).thenReturn(3);
        when(gameMap.getTeamCards()).thenReturn(new ArrayList<>(Arrays.asList(winner, firstLost, secondLost)));

        assertEquals(-8, first.calculateEloChange(false));
        assertEquals(-8, second.calculateEloChange(false));
        assertEquals(-3, first.calculateEloChange(true));
        assertEquals(-3, second.calculateEloChange(true));
    }

    @Test
    public void teamRatingDoesNotApplyAndStaleDeadIdsDoNotHideALivingTeammate() {
        GameMap gameMap = mock(GameMap.class);
        TeamCard team = new TeamCard(2, null, gameMap, "", "red", 1);
        PlayerCard first = occupy(team, 0);
        PlayerCard second = occupy(team, 1);
        when(gameMap.getTeamSize()).thenReturn(2);
        when(gameMap.getPlayerCount()).thenReturn(4);

        assertEquals(0, first.calculateEloChange(false));
        assertEquals(0, second.calculateEloChange(true));
        team.getDead().add(first.getUUID());
        first.reset();
        assertFalse(team.isElmininated());
        team.getDead().add(second.getUUID());
        assertTrue(team.isElmininated());
    }

    private PlayerCard occupy(TeamCard team, int slot) {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        PlayerCard card = team.getPlayerCards().get(slot);
        card.setPlayer(player);
        card.setPreElo(1500);
        return card;
    }
}
