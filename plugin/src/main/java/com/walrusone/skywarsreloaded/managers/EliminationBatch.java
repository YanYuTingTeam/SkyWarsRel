package com.walrusone.skywarsreloaded.managers;

import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.game.TeamCard;
import org.bukkit.entity.Player;

import java.util.LinkedHashMap;
import java.util.Map;

final class EliminationBatch {
    final GameMap gameMap;
    final long round;
    final Map<TeamCard, Elimination> teams = new LinkedHashMap<>();
    int teamsLeft;

    EliminationBatch(GameMap gameMap) {
        this.gameMap = gameMap;
        this.round = gameMap.getRound();
    }

    boolean placeTeams() {
        if (gameMap.getRound() != round || gameMap.getMatchState() != MatchState.PLAYING) {
            return false;
        }
        teamsLeft = gameMap.getTeamsleft();
        for (TeamCard team : teams.keySet()) {
            team.setPlace(teamsLeft + 1);
        }
        return true;
    }

    boolean isDraw() {
        return teamsLeft == 0;
    }

    static final class Elimination {
        final Player player;
        final boolean leftGame;
        final boolean scored;

        Elimination(Player player, boolean leftGame, boolean scored) {
            this.player = player;
            this.leftGame = leftGame;
            this.scored = scored;
        }
    }
}
