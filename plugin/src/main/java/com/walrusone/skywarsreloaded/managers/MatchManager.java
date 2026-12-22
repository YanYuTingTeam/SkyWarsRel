package com.walrusone.skywarsreloaded.managers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import com.walrusone.skywarsreloaded.enums.GameType;
import com.walrusone.skywarsreloaded.enums.ScoreVar;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitRunnable;

import com.walrusone.skywarsreloaded.matchevents.MatchEvent;
import com.walrusone.skywarsreloaded.menus.gameoptions.objects.CoordLoc;
import com.walrusone.skywarsreloaded.menus.gameoptions.objects.GameKit;
import com.walrusone.skywarsreloaded.menus.playeroptions.KillSoundOption;
import com.walrusone.skywarsreloaded.menus.playeroptions.ParticleEffectOption;
import com.walrusone.skywarsreloaded.menus.playeroptions.WinSoundOption;
import com.walrusone.skywarsreloaded.SkyWarsReloaded;
import com.walrusone.skywarsreloaded.database.DataStorage;
import com.walrusone.skywarsreloaded.enums.MatchState;
import com.walrusone.skywarsreloaded.game.GameMap;
import com.walrusone.skywarsreloaded.game.PlayerCard;
import com.walrusone.skywarsreloaded.game.PlayerData;
import com.walrusone.skywarsreloaded.game.TeamCard;
import com.walrusone.skywarsreloaded.utilities.Messaging;
import com.walrusone.skywarsreloaded.utilities.Party;
import com.walrusone.skywarsreloaded.utilities.PatrolUtils;
import com.walrusone.skywarsreloaded.utilities.Tagged;
import com.walrusone.skywarsreloaded.utilities.Util;
import com.walrusone.skywarsreloaded.utilities.VaultUtils;

public class MatchManager
{
    private static MatchManager instance;
    private int waitTime;
    private int gameTime;
    private String debugName;
    private boolean debug;
    private final Map<GameMap, EliminationBatch> pendingEliminations = new HashMap<>();
    
    public static MatchManager get() {
        if (MatchManager.instance == null) {
            MatchManager.instance = new MatchManager();
        }
        return MatchManager.instance;
    }
       
    public boolean joinGame(Player player, GameType type) {
        ArrayList<GameMap> games;
                if (type == GameType.ALL) {
                        games = GameMap.getPlayableArenas(GameType.ALL);
                } else if (type == GameType.SINGLE) {
                        games = GameMap.getPlayableArenas(GameType.SINGLE);
                } else {
                        games = GameMap.getPlayableArenas(GameType.TEAM);
                }
                
                ArrayList<GameMap> playableMaps = new ArrayList<>();
                int highest = 0;
        for (final GameMap gameMap : games) {
            if (gameMap.canAddPlayer()) {
                int playerCount = gameMap.getPlayerCount();
                if (playerCount > highest) {
                        highest = playerCount;
                        playableMaps.clear();
                        playableMaps.add(gameMap);
                } else if (playerCount == highest) {
                        playableMaps.add(gameMap);
                }
            }
        }
        
        GameMap map = null;
        if (!playableMaps.isEmpty()) {
                map = playableMaps.get(new Random().nextInt(playableMaps.size()));
        }
        
        boolean joined = false;
                if (map != null) {
                        joined = map.addPlayers(null, player);
                }
                return joined;
    }
    
    public boolean joinGame(Party party, GameType type) {
        ArrayList<GameMap> games;
                if (type == GameType.ALL) {
                        games = GameMap.getPlayableArenas(GameType.ALL);
                } else if (type == GameType.SINGLE) {
                        games = GameMap.getPlayableArenas(GameType.SINGLE);
                } else {
                        games = GameMap.getPlayableArenas(GameType.TEAM);
                }

                ArrayList<GameMap> playableMaps = new ArrayList<>();
                int highest = 0;
        for (final GameMap gameMap : games) {
            if (gameMap.canAddParty(party)) {
                int playerCount = gameMap.getPlayerCount();
                if (playerCount > highest) {
                        highest = playerCount;
                        playableMaps.clear();
                        playableMaps.add(gameMap);
                } else if (playerCount == highest) {
                        playableMaps.add(gameMap);
                }
            }
        }
        
        GameMap map = null;
        if (!playableMaps.isEmpty()) {
                map = playableMaps.get(new Random().nextInt(playableMaps.size()));
        }
        
        boolean joined = false;
                if (map != null) {
                        joined = map.addPlayers(null, party);
                }
                return joined;
    }
    
    public void start(final GameMap gameMap) {
        debug = SkyWarsReloaded.getCfg().debugEnabled();
        if (debug) {
                debugName = ChatColor.RED + "SWR[" + gameMap.getName() + "] ";
        }
        if (gameMap == null) {
            return;
        }
        gameMap.removeDMSpawnBlocks();
        this.setWaitTime(SkyWarsReloaded.getCfg().getWaitTimer());
        this.setGameTime();
        gameMap.setMatchState(MatchState.WAITINGSTART);
        gameMap.update();
        gameMap.getGameBoard().updateScoreboard();
        this.waitStart(gameMap);
    }
    
    
    public void message(final GameMap gameMap, final String message) {
        for (final Player player : gameMap.getAlivePlayers()) {
                if (player != null) {
                        player.sendMessage(message);
                }
        }
        for (final UUID uuid : gameMap.getSpectators()) {
                Player player = SkyWarsReloaded.get().getServer().getPlayer(uuid);
                if (player != null) {
                        player.sendMessage(message);
                }
        }
    }
           
    public void teleportToArena(GameMap gameMap, PlayerCard card) {
        if (card == null || card.getUUID() == null || card.getTeamCard().getGameMap() != gameMap) {
            return;
        }
        UUID uuid = card.getUUID();
        Player player = card.getPlayer();
        CoordLoc spawn = card.getTeamCard().getSpawn();
        World world = gameMap.getCurrentWorld();
        if (player == null || !player.isOnline() || PatrolUtils.isPatrolling(player)
                || isInOtherGame(player, gameMap) || gameMap.getMatchState() != MatchState.WAITINGSTART
                || !gameMap.isMapReady() || world == null || spawn == null) {
            gameMap.removePlayer(uuid);
            return;
        }

        PlayerData captured = PlayerData.getPlayerData(uuid);
        if (captured != null && captured.getPlayer() != player) {
            PlayerData.getPlayerData().remove(captured);
            captured = null;
        }
        if (captured == null) {
            captured = new PlayerData(player);
            PlayerData.getPlayerData().add(captured);
        }
        long round = gameMap.getRound();
        Location destination = new Location(world, spawn.getX() + 0.5, spawn.getY() + 2, spawn.getZ() + 0.5);
        if (!player.teleport(destination, TeleportCause.END_PORTAL) || player.getWorld() != world) {
            if (gameMap.getRound() == round && gameMap.getPlayerCard(player) == card) {
                gameMap.removePlayer(uuid);
            }
            PlayerData.getPlayerData().remove(captured);
            return;
        }
        if (!isCurrentJoin(player, gameMap, card, captured, round)) {
            return;
        }

        player.setGameMode(GameMode.ADVENTURE);
        player.setAllowFlight(true);
        player.setFlying(true);
        preparePlayer(player, gameMap);
        final PlayerData joinData = captured;
        Bukkit.getScheduler().runTaskLater(SkyWarsReloaded.get(), () -> {
            if (isCurrentJoin(player, gameMap, card, joinData, round)) {
                player.setFlying(false);
                player.setAllowFlight(false);
            }
        }, 20L);

        PlayerStat stats = PlayerStat.getPlayerStats(uuid);
        if (stats != null) {
            ParticleEffectOption effect = (ParticleEffectOption) ParticleEffectOption.getPlayerOptionByKey(stats.getParticleEffect());
            if (effect != null) {
                SkyWarsReloaded.getOM().addPlayer(uuid, effect.getEffects());
            }
        }
        if (SkyWarsReloaded.getCfg().titlesEnabled()) {
            String joined = new Messaging.MessageFormatter().setVariable("player", player.getDisplayName())
                    .setVariable("players", "" + gameMap.getPlayerCount())
                    .setVariable("maxplayers", "" + gameMap.getMaxPlayers()).format("game.waitstart-joined-the-game");
            for (Player other : gameMap.getAlivePlayers()) {
                if (!other.equals(player)) {
                    Util.get().sendTitle(other, 2, 20, 2, "", joined);
                }
            }
            String designer = gameMap.getDesigner();
            String subtitle = designer == null || designer.isEmpty() ? ""
                    : new Messaging.MessageFormatter().setVariable("designer", designer).format("titles.start-subtitle");
            Util.get().sendTitle(player, 5, 60, 5,
                    new Messaging.MessageFormatter().setVariable("map", gameMap.getDisplayName()).format("titles.start-title"),
                    subtitle);
        }
        for (Player other : gameMap.getAlivePlayers()) {
            if (!other.equals(player)) {
                Util.get().playSound(other, other.getLocation(), SkyWarsReloaded.getCfg().getJoinSound(), 1, 1);
            }
        }
    }

    private boolean isCurrentJoin(Player player, GameMap gameMap, PlayerCard card, PlayerData joinData, long round) {
        UUID uuid = player.getUniqueId();
        return player.isOnline() && joinData.getPlayer() == player && gameMap.getRound() == round
                && uuid.equals(card.getUUID()) && !gameMap.mapContainsDead(uuid)
                && gameMap.getCurrentWorld() == player.getWorld() && PlayerData.getPlayerData(uuid) == joinData;
    }

    private void preparePlayer(Player player, GameMap gameMap) {
        if (debug) {
                Util.get().logToFile(debugName + ChatColor.YELLOW + "Preparing " + player.getName() + " for SkyWars");
        }
        player.setFoodLevel(20);
        player.setSaturation(20);
        player.setHealth(Math.min(20.0, player.getMaxHealth()));
        player.setExp(0.0f);
        player.setLevel(0);
                player.setScoreboard(SkyWarsReloaded.get().getServer().getScoreboardManager().getNewScoreboard());
                player.setScoreboard(gameMap.getGameBoard().getScoreboard());
                
        Util.get().clear(player);
        SkyWarsReloaded.getNMS().clearStuckArrows(player);
        player.getInventory().setBoots(new ItemStack(Material.AIR, 1));
        player.getInventory().setChestplate(new ItemStack(Material.AIR, 1));
        player.getInventory().setHelmet(new ItemStack(Material.AIR, 1));
        player.getInventory().setLeggings(new ItemStack(Material.AIR, 1));
        
        if (SkyWarsReloaded.getCfg().areKitsEnabled()) {
            ItemStack kitItem = SkyWarsReloaded.getIM().getItem("kitvote");
            player.getInventory().setItem(SkyWarsReloaded.getCfg().getKitVotePos(), kitItem);
        }

        if (SkyWarsReloaded.getCfg().votingEnabled()) {
            ItemStack timeItem = SkyWarsReloaded.getIM().getItem("votingItem");
            player.getInventory().setItem(SkyWarsReloaded.getCfg().getVotingPos(), timeItem);
        }
        
        ItemStack exitItem = SkyWarsReloaded.getIM().getItem("exitGameItem");
        player.getInventory().setItem(SkyWarsReloaded.getCfg().getExitPos(), exitItem);

        if (debug) {
                Util.get().logToFile(debugName + ChatColor.YELLOW + "Finished Preparing " + player.getName() + " for SkyWars on map " + gameMap.getName());
        }
    }
    
    private void waitStart(final GameMap gameMap) {
        gameMap.setTimer(this.getWaitTime());
        new BukkitRunnable() {
            public void run() {
                if (gameMap.getMatchState() != MatchState.WAITINGSTART) {
                        this.cancel();
                        return;
                }
                if (gameMap.getFullTeams() >= gameMap.getMinTeams() || gameMap.getForceStart()) {
                    if (gameMap.getTimer() <= 0) {
                        if (gameMap.hasPendingJoins()) {
                            return;
                        }
                        this.cancel();
                        if (gameMap.getMatchState() != MatchState.ENDING) {
                                for (final Player player : gameMap.getAlivePlayers()) {
                                        Util.get().playSound(player, player.getLocation(), SkyWarsReloaded.getCfg().getCountdownSound(), 1, 1F);
                                }
                            MatchManager.this.startMatch(gameMap);
                        }
                    } else {
                        if (gameMap.getTimer() <= 5 && gameMap.getMatchState() != MatchState.ENDING) {
                                for (final Player player : gameMap.getAlivePlayers()) {
                                        if (SkyWarsReloaded.getCfg().titlesEnabled()) {
                                    Util.get().sendTitle(player, 2, 20, 2, new Messaging.MessageFormatter().
                                                setVariable("time", "" + gameMap.getTimer()).format("titles.warmup-title"), 
                                                new Messaging.MessageFormatter().format("titles.warmup-subtitle"));
                                        }
                                if (gameMap.getTimer() == 5) {
                                        Util.get().playSound(player, player.getLocation(), SkyWarsReloaded.getCfg().getCountdownSound(), 1, 0.5F);
                                } else if (gameMap.getTimer() == 4) {
                                        Util.get().playSound(player, player.getLocation(), SkyWarsReloaded.getCfg().getCountdownSound(), 1, 0.6F);
                                } else if (gameMap.getTimer() == 3) {
                                        Util.get().playSound(player, player.getLocation(), SkyWarsReloaded.getCfg().getCountdownSound(), 1, 0.7F);
                                } else if (gameMap.getTimer() == 2) {
                                        Util.get().playSound(player, player.getLocation(), SkyWarsReloaded.getCfg().getCountdownSound(), 1, 0.8F);
                                } else if (gameMap.getTimer() == 1) {
                                        Util.get().playSound(player, player.getLocation(), SkyWarsReloaded.getCfg().getCountdownSound(), 1, 0.9F);
                                } 
                            }
                        }
                        if (gameMap.getTimer() % 5 == 0 || gameMap.getTimer() <= 5) {
                                MatchManager.this.announceTimer(gameMap);
                        }
                    }
                    gameMap.setTimer(gameMap.getTimer() - 1);
                } else {
                        gameMap.setTimer(waitTime);
                }
            }
        }.runTaskTimer(SkyWarsReloaded.get(), 0L, 20L);
    }
    
    public void forceStart(Player player) {
        GameMap gameMap = this.getPlayerMap(player);
        gameMap.setForceStart(true);
    }
    
        private void startMatch(final GameMap gameMap) {
        if (debug) {
                Util.get().logToFile(debugName + ChatColor.YELLOW + "Starting SkyWars Match");
        }
        for (Player player: gameMap.getAlivePlayers()) {
                player.closeInventory();
                player.setGameMode(GameMode.SURVIVAL);
                
                Util.get().clear(player);
                player.updateInventory();
                
                        if (SkyWarsReloaded.getCfg().titlesEnabled()) {
                                Util.get().sendTitle(player, 5, 60, 5, new Messaging.MessageFormatter().setVariable("map", gameMap.getDisplayName()).format("titles.start-title"),
                                                new Messaging.MessageFormatter().setVariable("map", gameMap.getDisplayName()).format("titles.start-subtitle"));
                        }
        }
        
        if (gameMap.getCage() != null) {
                gameMap.getCage().removeSpawnHousing(gameMap);
        }
        
        if (gameMap.getMatchState() != MatchState.ENDING) {
                this.matchCountdown(gameMap);
        }
        gameMap.getChestOption().completeOption();
        if (SkyWarsReloaded.getCfg().isTimeVoteEnabled()) {
                        gameMap.getTimeOption().completeOption();
                }
                if (SkyWarsReloaded.getCfg().isWeatherVoteEnabled()) {
                        gameMap.getWeatherOption().completeOption();
                }
                if (SkyWarsReloaded.getCfg().isModifierVoteEnabled()) {
                        gameMap.getModifierOption().completeOption();
                }
                if (SkyWarsReloaded.getCfg().isHealthVoteEnabled()) {
                        gameMap.getHealthOption().completeOption();
                }
                selectKit(gameMap);
    }
    
    private void selectKit(GameMap gameMap) {
        if (SkyWarsReloaded.getCfg().kitVotingEnabled()) {
                gameMap.getKitVoteOption().getVotedKit();
                for (final Player player : gameMap.getAlivePlayers()) {
                                try {
                                GameKit.giveKit(player, gameMap.getKit());
                                } catch (Exception e) {
                                        SkyWarsReloaded.get().getLogger().severe("Failed to give voted kit to " + player.getName());
                                        e.printStackTrace();
                                }
                }
        } else {
                for (final Player player : gameMap.getAlivePlayers()) {
                        GameKit selectedKit = gameMap.getSelectedKit(player);
                                try {
                                GameKit.giveKit(player, selectedKit);
                                } catch (Exception e) {
                                        SkyWarsReloaded.get().getLogger().severe("Failed to give selected kit to " + player.getName());
                                        e.printStackTrace();
                                }
                }
        }
    }
       
    private void matchCountdown(final GameMap gameMap) {
        if (gameMap.getMatchState() == MatchState.ENDING) {
            return;
        }
        gameMap.setMatchState(MatchState.PLAYING);
                gameMap.getGameBoard().updateScoreboard();
        gameMap.update();
        gameMap.setTimer(this.getGameTime());
        new BukkitRunnable() {
            public void run() {
                if (gameMap.getMatchState() != MatchState.PLAYING) {
                    this.cancel();
                    return;
                } else {
                        for (MatchEvent event: gameMap.getEvents()) {
                                if (gameMap.getMatchState() != MatchState.PLAYING) {
                                        this.cancel();
                                        return;
                                }
                                if (event.willFire() && !event.fired()) {
                                        if (event.getStartTime() <= gameMap.getTimer()) {
                                                event.doEvent();
                                        } else {
                                                if (event.announceEnabled()) {
                                                        event.announceTimer();
                                                }
                                        }
                                }
                                if (gameMap.getMatchState() != MatchState.PLAYING) {
                                        this.cancel();
                                        return;
                                }
                        }
                }
                                if (SkyWarsReloaded.getCfg().instantVoidDeath()) {
                                        for (final Player player : gameMap.getAlivePlayers()) {
                                                if (gameMap.getMatchState() != MatchState.PLAYING) {
                                                        break;
                                                }
                                                if (player != null && player.getLocation().getY() <= SkyWarsReloaded.getCfg().voidDeathY()) player.damage(100);
                                        }}
                if (gameMap.getMatchState() != MatchState.PLAYING) {
                    this.cancel();
                    return;
                }
                if (gameMap.isThunder()) {
                        if (gameMap.getStrikeCounter() == gameMap.getNextStrike()) {
                                        World mapWorld = gameMap.getCurrentWorld();
                                        int hitPlayer = new Random().nextInt(100);
                                        if (hitPlayer <= 10) {
                                                List<Player> alivePlayers = gameMap.getAlivePlayers();
                                                if (!alivePlayers.isEmpty()) {
                                                    Player player = alivePlayers.get(new Random().nextInt(alivePlayers.size()));
                                                    mapWorld.strikeLightning(player.getLocation());
                                                }
                                        } else {
                                                int x = Util.get().getRandomNum(-150, 150);
                                                int z = Util.get().getRandomNum(-150, 150);
                                                int y = Util.get().getRandomNum(20, 50);
                                                mapWorld.strikeLightningEffect(new Location(mapWorld, x, y, z));
                                        }
                                        gameMap.setNextStrike(Util.get().getRandomNum(3, 20));
                                        gameMap.setStrikeCounter(0);
                                } else {
                                        gameMap.setStrikeCounter(gameMap.getStrikeCounter() + 1);
                                }
                }                  
                if (gameMap.getMatchState() != MatchState.PLAYING) {
                    this.cancel();
                    return;
                }
                gameMap.setTimer(gameMap.getTimer() + 1);
                gameMap.getGameBoard().updateScoreboardVar(ScoreVar.TIME);
            }
        }.runTaskTimer(SkyWarsReloaded.get(), 0L, 20L);
    }
           
    private void finishMatch(final GameMap gameMap, final TeamCard winners) {
        if (winners != null) {
            if (debug) {
                Util.get().logToFile(debugName + ChatColor.YELLOW + winners.getTeamName() + "Won the Match");
            }
            for (PlayerCard pCard : winners.getPlayerCards()) {
                if (pCard.getUUID() != null) {
                    Player player = pCard.getPlayer();
                    if (player != null) { gameMap.addWinner(player.getName()); }
                }
            }
            String winnerDisplay = SkyWarsReloaded.getCfg().usePlayerNames() ? winners.getPlayerNames() : winners.getTeamName();
            SkyWarsReloaded.get().getServer().broadcastMessage(new Messaging.MessageFormatter()
                    .setVariable("player1", winnerDisplay).setVariable("map", gameMap.getDisplayName())
                    .format("game.broadcast-win"));

            for (PlayerCard pCard : winners.getPlayerCards()) {
                Player win = pCard.getPlayer();
                if (!isCurrentPlayer(win)) {
                    continue;
                }

                final PlayerStat winnerData = PlayerStat.getPlayerStats(win.getUniqueId().toString());
                if (winnerData != null && winnerData.isInitialized()) {
                    winnerData.setWins(winnerData.getWins() + 1);
                    final int multiplier = Util.get().getMultiplier(win);
                    winnerData.setXp(winnerData.getXp() + (multiplier * SkyWarsReloaded.getCfg().getWinnerXP()));
                    final int finalEloChange = applySoloElo(winnerData, pCard);
                    DataStorage.get().saveStats(winnerData);
                    if (SkyWarsReloaded.getCfg().economyEnabled()) {
                        VaultUtils.get().give(win, multiplier * SkyWarsReloaded.getCfg().getWinnerEco());
                    }
                    
                    WinSoundOption sound = (WinSoundOption) WinSoundOption.getPlayerOptionByKey(winnerData.getWinSound());
                    if (sound != null) {
                        sound.playSound(win.getLocation());
                    }

                    final long round = gameMap.getRound();
                    final World world = gameMap.getCurrentWorld();
                    final boolean survives = !gameMap.mapContainsDead(win.getUniqueId());
                    
                    new BukkitRunnable() {
                        @Override
                        public void run() {
                            if (!canUseArenaPlayer(win, gameMap, world, round) || gameMap.getPlayerCard(win) != pCard) {
                                return;
                            }

                            if (SkyWarsReloaded.getCfg().titlesEnabled()) {
                                Util.get().sendTitle(win, 5, 80, 5, new Messaging.MessageFormatter().format("titles.endgame-title-won"), new Messaging.MessageFormatter().format("titles.endgame-subtitle-won"));
                            }

                            if (survives && SkyWarsReloaded.getCfg().fireworksEnabled()) {
                                Util.get().fireworks(win, 5, SkyWarsReloaded.getCfg().getFireWorksPer5Tick());
                            }

                            if (survives && SkyWarsReloaded.getCfg().particlesEnabled()) {
                                List<String> particles = new ArrayList<>();
                                particles.add("FIREWORKS_SPARK");
                                Util.get().surroundParticles(win, 1, particles, 8, 0);
                            }

                            win.sendMessage(new Messaging.MessageFormatter()
                                    .setVariable("score", Util.get().formatScore(finalEloChange))
                                    .setVariable("map", gameMap.getName()).format("game.won"));

                            Util.get().sendActionBar(win, new Messaging.MessageFormatter().setVariable("xp", "" + multiplier * SkyWarsReloaded.getCfg().getWinnerXP()).format("game.win-actionbar"));
                            if (survives) {
                                win.setAllowFlight(true);
                                win.setFlying(true);
                            }
                            Util.get().doCommands(SkyWarsReloaded.getCfg().getWinCommands(), win);
                        }
                    }.runTaskLater(SkyWarsReloaded.get(), 20);

                    int specTime = SkyWarsReloaded.get().getConfig().getInt("game.specTime", 3000);
                    new BukkitRunnable() {
                        @Override
                        public void run() {
                            if (survives && canUseArenaPlayer(win, gameMap, world, round)
                                    && gameMap.getPlayerCard(win) == pCard && !win.isDead()) {
                                if (!gameMap.getSpectators().contains(win.getUniqueId())) {
                                    addSpectator(gameMap, win);
                                }
                            }
                        }
                    }.runTaskLater(SkyWarsReloaded.get(), Math.max(1, specTime / 50));
                }
            }
        }

        if (gameMap.getMatchState() != MatchState.OFFLINE) {
            gameMap.getGameBoard().updateScoreboard();
            for (MatchEvent mEvent : gameMap.getEvents()) {
                if (mEvent.hasFired()) {
                    mEvent.endEvent(true);
                }
            }
        }
        this.endGame(gameMap);
    }
  
    private void endGame(final GameMap gameMap) {
        if (!SkyWarsReloaded.get().isEnabled() || gameMap.getMatchState() != MatchState.ENDING) {
            return;
        }
        if (debug) {
            Util.get().logToFile(debugName + ChatColor.YELLOW + "SkyWars match ended. Waiting for teleport.");
        }
        gameMap.update();
        gameMap.setTimer(0);

        final long round = gameMap.getRound();
        final World world = gameMap.getCurrentWorld();
        final long delay = Math.max(4, SkyWarsReloaded.getCfg().getTimeAfterMatch() * 20L);
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!isCurrentRound(gameMap, world, round) || gameMap.getMatchState() != MatchState.ENDING) {
                    return;
                }
                Set<UUID> spectators = new HashSet<>(gameMap.getSpectators());
                for (UUID uuid : spectators) {
                    Player player = SkyWarsReloaded.get().getServer().getPlayer(uuid);
                    if (isCurrentPlayer(player) && !isInOtherGame(player, gameMap)) {
                        if (player.isDead()) {
                            restorePlayer(player, false, false);
                            continue;
                        }
                        removeSpectator(player);
                    }
                }
                gameMap.getSpectators().clear();
                for (Player player : gameMap.getAllPlayers()) {
                    UUID uuid = player.getUniqueId();
                    if (isInOtherGame(player, gameMap) || spectators.contains(uuid)) {
                        continue;
                    }
                    if (canUseArenaPlayer(player, gameMap, world, round)) {
                        if (gameMap.mapContainsDead(uuid)) {
                            restorePlayer(player, false, false);
                        } else {
                            playerLeave(player, DamageCause.CUSTOM, true, false, true);
                        }
                    }
                }
                new BukkitRunnable() {
                    @Override
                    public void run() {
                        if (!isCurrentRound(gameMap, world, round) || gameMap.getMatchState() != MatchState.ENDING) {
                            return;
                        }
                        if (SkyWarsReloaded.getCfg().bungeeMode()) {
                            Util.get().doCommands(SkyWarsReloaded.getCfg().getGameEndCommands(), null);
                        }
                        gameMap.refreshMap();
                        if (debug) {
                            Util.get().logToFile(debugName + ChatColor.YELLOW + "SkyWars arena refreshed.");
                        }
                    }
                }.runTaskLater(SkyWarsReloaded.get(), delay);
            }
        }.runTaskLater(SkyWarsReloaded.get(), delay);
    }

    public void removeSpectator(Player player) {
        removeSpectator(player, false);
    }

    public void removeSpectator(Player player, boolean skipBungee) {
        if (debug) {
                Util.get().logToFile(debugName + ChatColor.YELLOW + player.getName() + " has been removed from spectators");
        }
        detachSpectator(player);
        restorePlayer(player, false, skipBungee);
    }

    private void detachSpectator(Player player) {
        UUID uuid = player.getUniqueId();
        for (GameMap gMap : GameMap.getMaps()) {
            if (gMap.getSpectators().remove(uuid) && gMap.getMatchState() == MatchState.ENDING
                    && gMap.getPlayerCard(player) != null && !gMap.mapContainsDead(uuid)) {
                gMap.removePlayer(uuid);
            }
        }
    }
    
    public void playerLeave(Player player, DamageCause cause, boolean leftGame, boolean sendMessages, boolean playerQuit) {
        playerLeave(player, cause, leftGame, sendMessages, playerQuit, false);
    }

    public void playerLeave(Player player, DamageCause cause, boolean leftGame, boolean sendMessages,
                            boolean playerQuit, boolean skipBungee) {
        UUID playerId = player.getUniqueId();
        Player connected = SkyWarsReloaded.get().getServer().getPlayer(playerId);
        if (connected != null && connected != player) {
            return;
        }
        GameMap gameMap = getPlayerMap(player);
        if (gameMap == null) {
            return;
        }
        SkyWarsReloaded.getOM().removePlayer(playerId);
        PlayerStat stats = initializedStats(playerId);
        if (gameMap.getMatchState() == MatchState.PLAYING && SkyWarsReloaded.get().isEnabled()) {
            TeamCard team = gameMap.getTeamCard(player);
            if (team == null || team.getDead().contains(playerId)) {
                return;
            }
            team.getDead().add(playerId);
            if (team.isElmininated()) {
                queueElimination(gameMap, team, new EliminationBatch.Elimination(player, leftGame, sendMessages));
            }

            long round = gameMap.getRound();
            World world = gameMap.getCurrentWorld();
            PlayerData data = PlayerData.getPlayerData(playerId);
            Tagged tag = data == null ? null : data.getTaggedBy();
            Player killer = tag == null ? null : tag.getPlayer();
            boolean tagged = killer != null && !playerId.equals(killer.getUniqueId())
                    && gameMap.getPlayerCard(killer) != null && System.currentTimeMillis() - tag.getTime() < 10000;

            if (sendMessages) {
                if (!leftGame || tagged) {
                    if (stats != null) {
                        stats.setDeaths(stats.getDeaths() + 1);
                        if (leftGame) {
                            stats.incrementRunCount();
                        }
                        DataStorage.get().saveStats(stats);
                    }
                }
                if (tagged) {
                    recordKill(gameMap, player, killer, tag, cause, leftGame, round, world);
                } else if (leftGame) {
                    message(gameMap, new Messaging.MessageFormatter()
                            .setVariable("player", player.getName()).format("game.left-the-game"));
                } else {
                    message(gameMap, Util.get().getDeathMessage(cause, false, player, player));
                }
            }

            if (leftGame) {
                restorePlayer(player, playerQuit, skipBungee);
            } else {
                scheduleArenaRespawn(player, gameMap);
            }
            gameMap.getGameBoard().updateScoreboardVar(ScoreVar.PLAYERS);
            for (UUID uuid : new HashSet<>(gameMap.getSpectators())) {
                Player spectator = SkyWarsReloaded.get().getServer().getPlayer(uuid);
                if (canUseArenaPlayer(spectator, gameMap, world, round)) {
                    prepareSpectateInv(spectator, gameMap);
                }
            }
        } else {
            gameMap.removePlayer(playerId);
            if (sendMessages) {
                String notice = new Messaging.MessageFormatter()
                        .setVariable("player", player.getDisplayName())
                        .setVariable("players", Integer.toString(gameMap.getPlayerCount()))
                        .setVariable("maxplayers", Integer.toString(gameMap.getMaxPlayers()))
                        .format("game.left-the-game");
                message(gameMap, notice);
                for (Player remaining : gameMap.getAlivePlayers()) {
                    if (SkyWarsReloaded.getCfg().titlesEnabled()) {
                        Util.get().sendTitle(remaining, 2, 20, 2, "", notice);
                    }
                    Util.get().playSound(remaining, remaining.getLocation(), SkyWarsReloaded.getCfg().getLeaveSound(), 1, 1);
                }
            }
            if (!leftGame) {
                scheduleArenaRespawn(player, gameMap);
            }
            restorePlayer(player, playerQuit, skipBungee);
        }
    }

    private void queueElimination(GameMap gameMap, TeamCard team, EliminationBatch.Elimination elimination) {
        EliminationBatch existing = pendingEliminations.get(gameMap);
        if (existing != null && existing.round == gameMap.getRound()) {
            existing.teams.putIfAbsent(team, elimination);
            return;
        }

        final EliminationBatch batch = new EliminationBatch(gameMap);
        batch.teams.put(team, elimination);
        pendingEliminations.put(gameMap, batch);
        // Bukkit dispatches lethal damage serially. Keep the arena playable through this tick.
        new BukkitRunnable() {
            @Override
            public void run() {
                if (pendingEliminations.remove(gameMap, batch) && batch.placeTeams()) {
                    settleEliminations(batch);
                }
            }
        }.runTaskLater(SkyWarsReloaded.get(), 1L);
    }

    public boolean hasPendingRating(Player player) {
        for (EliminationBatch batch : pendingEliminations.values()) {
            if (batch.gameMap.getTeamSize() != 1 || batch.gameMap.getRound() != batch.round) {
                continue;
            }
            TeamCard team = batch.gameMap.getTeamCard(player);
            EliminationBatch.Elimination elimination = batch.teams.get(team);
            if (elimination != null && elimination.scored) {
                return true;
            }
        }
        return false;
    }

    private void settleEliminations(EliminationBatch batch) {
        GameMap gameMap = batch.gameMap;
        World world = gameMap.getCurrentWorld();
        if (batch.teamsLeft <= 1) {
            gameMap.setMatchState(MatchState.ENDING);
        }
        for (Map.Entry<TeamCard, EliminationBatch.Elimination> entry : batch.teams.entrySet()) {
            EliminationBatch.Elimination elimination = entry.getValue();
            if (!elimination.scored || batch.isDraw()) {
                continue;
            }
            int eloChange = 0;
            for (PlayerCard card : entry.getKey().getPlayerCards()) {
                PlayerStat stats = initializedStats(card.getUUID());
                if (stats == null) {
                    continue;
                }
                stats.setLosts(stats.getLosses() + 1);
                eloChange += applySoloElo(stats, card);
                DataStorage.get().saveStats(stats);
            }
            if (!elimination.leftGame && canUseArenaPlayer(elimination.player, gameMap, world, batch.round)) {
                elimination.player.sendMessage(new Messaging.MessageFormatter()
                        .setVariable("score", Util.get().formatScore(eloChange))
                        .setVariable("map", gameMap.getName()).format("game.lost"));
            }
        }
        if (batch.isDraw()) {
            String notice = new Messaging.MessageFormatter()
                    .setVariable("map", gameMap.getDisplayName()).format("game.draw");
            Set<UUID> notified = new HashSet<>();
            for (Player player : gameMap.getAllPlayers()) {
                if (canUseArenaPlayer(player, gameMap, world, batch.round) && notified.add(player.getUniqueId())) {
                    player.sendMessage(notice);
                }
            }
            for (UUID uuid : new HashSet<>(gameMap.getSpectators())) {
                Player spectator = SkyWarsReloaded.get().getServer().getPlayer(uuid);
                if (canUseArenaPlayer(spectator, gameMap, world, batch.round) && notified.add(uuid)) {
                    spectator.sendMessage(notice);
                }
            }
        }
        if (batch.teamsLeft <= 1) {
            finishMatch(gameMap, gameMap.getWinningTeam());
        }
    }

    static int updatedElo(int current, int change) {
        if (change == 0) {
            return current;
        }
        long floor = current > 0 ? 1 : Integer.MIN_VALUE;
        return (int) Math.max(floor, Math.min(Integer.MAX_VALUE, (long) current + change));
    }

    private int applySoloElo(PlayerStat stats, PlayerCard card) {
        if (card.getTeamCard().getGameMap().getTeamSize() != 1) {
            return 0;
        }
        int previous = stats.getElo();
        int updated = updatedElo(previous, card.calculateEloChange());
        if (updated != previous) {
            stats.setElo(updated);
        }
        return updated - previous;
    }

    private PlayerStat initializedStats(UUID uuid) {
        PlayerStat stats = uuid == null ? null : PlayerStat.getPlayerStats(uuid);
        return stats != null && stats.isInitialized() ? stats : null;
    }

    private void recordKill(GameMap gameMap, Player player, Player killer, Tagged tag, DamageCause cause,
                            boolean leftGame, long round, World world) {
        PlayerStat killerStats = initializedStats(killer.getUniqueId());
        int multiplier = Util.get().getMultiplier(killer);
        if (killerStats != null) {
            killerStats.setKills(killerStats.getKills() + 1);
            killerStats.setXp(killerStats.getXp() + multiplier * SkyWarsReloaded.getCfg().getKillerXP());
            DataStorage.get().saveStats(killerStats);
        }

        if (leftGame) {
            message(gameMap, new Messaging.MessageFormatter().withPrefix()
                    .setVariable("player", player.getName()).setVariable("killer", killer.getName())
                    .format("game.death.quit-while-tagged"));
        } else {
            message(gameMap, Util.get().getDeathMessage(cause, true, player, killer));
        }
        if (!canUseArenaPlayer(killer, gameMap, world, round)) {
            return;
        }
        if (killerStats != null) {
            KillSoundOption sound = (KillSoundOption) KillSoundOption.getPlayerOptionByKey(killerStats.getKillSound());
            if (sound != null) {
                sound.playSound(killer.getLocation());
            }
        }
        if (!leftGame && tag.isProjectile() && cause != DamageCause.VOID && player.getWorld() == killer.getWorld()) {
            double distance = killer.getLocation().distance(player.getLocation());
            String bowKill = SkyWarsReloaded.getExtConfig().getBowKill()
                    .replace("{target}", player.getName())
                    .replace("{player}", killer.getName())
                    .replace("{distance}", String.format("%.2f", distance));
            String notice = ChatColor.translateAlternateColorCodes('&', bowKill);
            Bukkit.broadcastMessage(notice);
        }
        if (SkyWarsReloaded.getCfg().economyEnabled()) {
            VaultUtils.get().give(killer, multiplier * SkyWarsReloaded.getCfg().getKillerEco());
        }
        Util.get().sendTitle(killer, SkyWarsReloaded.getExtConfig().getFadein(),
                SkyWarsReloaded.getExtConfig().getStay(), SkyWarsReloaded.getExtConfig().getFadeout(),
                "", ChatColor.translateAlternateColorCodes('&', SkyWarsReloaded.getExtConfig().getKillSubtitle()));
        Util.get().sendActionBar(killer, new Messaging.MessageFormatter()
                .setVariable("xp", Integer.toString(multiplier * SkyWarsReloaded.getCfg().getKillerXP()))
                .format("game.kill-actionbar"));
        Util.get().doCommands(SkyWarsReloaded.getCfg().getKillCommands(), killer);
    }

    public boolean isCurrentPlayer(Player player) {
        return player != null && player.isOnline()
                && SkyWarsReloaded.get().getServer().getPlayer(player.getUniqueId()) == player;
    }

    private boolean isCurrentRound(GameMap gameMap, World world, long round) {
        return world != null && gameMap.getRound() == round && gameMap.getCurrentWorld() == world;
    }

    public boolean canUseArenaPlayer(Player player, GameMap gameMap, World world, long round) {
        return isCurrentPlayer(player) && isCurrentRound(gameMap, world, round) && player.getWorld() == world
                && gameMap.getMatchState() != MatchState.OFFLINE && !isInOtherGame(player, gameMap);
    }

    public void scheduleArenaRespawn(final Player player, final GameMap gameMap) {
        if (!SkyWarsReloaded.get().isEnabled()) {
            return;
        }
        final long round = gameMap.getRound();
        final World world = gameMap.getCurrentWorld();
        final PlayerData data = PlayerData.getPlayerData(player.getUniqueId());
        new BukkitRunnable() {
            @Override
            public void run() {
                if (canUseArenaPlayer(player, gameMap, world, round) && player.isDead()
                        && (gameMap.getPlayerCard(player) != null
                                || gameMap.getSpectators().contains(player.getUniqueId())
                                || (data != null && data.isRestoreOnRespawn()
                                        && PlayerData.getPlayerData(player.getUniqueId()) == data))) {
                    Util.get().respawnPlayer(player);
                }
            }
        }.runTaskLater(SkyWarsReloaded.get(), 3L);
    }

    private void restorePlayer(Player player, boolean playerQuit, boolean skipBungee) {
        PlayerData data = PlayerData.getPlayerData(player.getUniqueId());
        if (data == null || data.getPlayer() != player) {
            return;
        }
        if (player.isDead() || player.getHealth() <= 0) {
            data.setRestoreOnRespawn(true);
            return;
        }
        data.restore(playerQuit, skipBungee);
        PlayerData.getPlayerData().remove(data);
    }

    public void onArenaDisconnect(Player player) {
        Player connected = SkyWarsReloaded.get().getServer().getPlayer(player.getUniqueId());
        if (connected != null && connected != player) {
            return;
        }
        detachSpectator(player);
        PlayerData data = PlayerData.getPlayerData(player.getUniqueId());
        if (data == null) {
            return;
        }
        if (player.isDead() || player.getHealth() <= 0) {
            data.setRestoreOnRespawn(true);
        } else {
            restorePlayer(player, true, true);
        }
    }

    public void restoreAfterReconnect(final Player player) {
        final PlayerData data = PlayerData.getPlayerData(player.getUniqueId());
        if (data == null || !data.isRestoreOnRespawn() || !data.reattachPlayer(player)) {
            return;
        }
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!isCurrentPlayer(player) || PlayerData.getPlayerData(player.getUniqueId()) != data) {
                    return;
                }
                if (player.isDead()) {
                    Util.get().respawnPlayer(player);
                } else {
                    restoreAfterRespawn(player, data);
                }
            }
        }.runTaskLater(SkyWarsReloaded.get(), 1L);
    }

    public void restoreAfterRespawn(Player player, PlayerData data) {
        if (isCurrentPlayer(player) && PlayerData.getPlayerData(player.getUniqueId()) == data
                && getPlayerMap(player) == null && !isSpectating(player)) {
            restorePlayer(player, true, false);
        }
    }

    public GameMap getPlayerMap(Player player) {
        if (player != null) {
            UUID uuid = player.getUniqueId();
            for (GameMap gameMap : GameMap.getMaps()) {
                if (gameMap.getPlayerCard(player) != null && !gameMap.mapContainsDead(uuid)) {
                    return gameMap;
                }
            }
        }
        return null;
    }

    public boolean isInOtherGame(Player player, GameMap excludeMap) {
        if (player == null) return false;
        for (GameMap gMap : GameMap.getMaps()) {
            if (gMap == excludeMap) continue;
            for (Player alive : gMap.getAlivePlayers()) {
                if (player.equals(alive)) return true;
            }
            for (UUID spec : gMap.getSpectators()) {
                if (player.getUniqueId().equals(spec)) return true;
            }
        }
        return false;
    }

        public GameMap getDeadPlayerMap(final Player v0) {
                if (v0 != null) {
            for (final GameMap gameMap : GameMap.getMaps()) {
                 if (gameMap.getCurrentWorld() == v0.getWorld() && gameMap.mapContainsDead(v0.getUniqueId())) {
                        return gameMap; 
                }
            }
        }
                return null;
        }
    
    public GameMap getSpectatorMap(final Player player) {
        UUID uuid = null;
        if (player != null) {
                uuid = player.getUniqueId();
        }

        if (uuid != null) {
            for (final GameMap gameMap : GameMap.getMaps()) {
                for (final UUID id : gameMap.getSpectators()) {
                        if (uuid.equals(id)) {
                                        return gameMap; 
                        }
                }
            }
        }
                return null;
    }
    
    public boolean isSpectating(final Player player) {
        return this.getSpectatorMap(player) != null;
    }
     
    private int getGameTime() {
        return gameTime;
    }

    private int getWaitTime() {
        return waitTime;
    }

    private void setGameTime() {
        this.gameTime = 0;
    }

    private void setWaitTime(int waitTime) {
        this.waitTime = waitTime;
    }
    
    public void addSpectator(GameMap gameMap, Player player) {
        tryAddSpectator(gameMap, player);
    }

    public boolean tryAddSpectator(GameMap gameMap, Player player) {
        long round = gameMap.getRound();
        World world = gameMap.getCurrentWorld();
        CoordLoc spawn = gameMap.getSpectateSpawn();
        MatchState state = gameMap.getMatchState();
        if (!isCurrentPlayer(player) || player.isDead() || player.getHealth() <= 0 || world == null || spawn == null
                || (state != MatchState.PLAYING && state != MatchState.ENDING)
                || PatrolUtils.isPatrolling(player) || isInOtherGame(player, gameMap)
                || (state == MatchState.PLAYING && getPlayerMap(player) == gameMap)) {
            return false;
        }
        UUID uuid = player.getUniqueId();
        if (gameMap.getSpectators().contains(uuid)) {
            return true;
        }
        PlayerData data = PlayerData.getPlayerData(uuid);
        if (data != null && (data.getPlayer() != player || data.isRestoreOnRespawn())) {
            return false;
        }
        Location location = new Location(world, spawn.getX(), spawn.getY(), spawn.getZ());
        boolean alreadyAtSpawn = player.getWorld() == world && player.getLocation().distanceSquared(location) < 1.0;
        if (!alreadyAtSpawn && !player.teleport(location, TeleportCause.END_PORTAL)) {
            return false;
        }
        if (!canUseArenaPlayer(player, gameMap, world, round)) {
            return false;
        }

        if (PlayerData.getPlayerData(uuid) != data) {
            return false;
        }
        if (data == null) {
            PlayerData.getPlayerData().add(new PlayerData(player));
        }
        gameMap.getSpectators().add(uuid);
        Util.get().clear(player);
        player.getInventory().setArmorContents(new ItemStack[4]);
        player.setGameMode(GameMode.SPECTATOR);
        player.setScoreboard(gameMap.getGameBoard().getScoreboard());

        ItemStack exitItem = new ItemStack(Material.IRON_DOOR, 1);
        ItemMeta exit = exitItem.getItemMeta();
        exit.setDisplayName(new Messaging.MessageFormatter().format("spectate.exititemname"));
        List<String> lore = new ArrayList<>();
        lore.add(new Messaging.MessageFormatter().format("spectate.exititemlore"));
        exit.setLore(lore);
        exitItem.setItemMeta(exit);
        player.getInventory().setItem(8, exitItem);

        ItemStack againItem = new ItemStack(Material.MINECART, 1);
        ItemMeta again = againItem.getItemMeta();
        again.setDisplayName(new Messaging.MessageFormatter().format("spectate.againitemname"));
        again.setLore(new Messaging.MessageFormatter().formatList("spectate.againitemlore"));
        againItem.setItemMeta(again);
        player.getInventory().setItem(7, againItem);
        prepareSpectateInv(player, gameMap);

        player.sendMessage(new Messaging.MessageFormatter().format("spectate.startmessage"));
        player.sendMessage(new Messaging.MessageFormatter().format("spectate.startmessage2"));
        if (debug) {
            Util.get().logToFile(debugName + ChatColor.YELLOW + player.getName() + " has been added to spectators");
        }
        return true;
    }

    private void prepareSpectateInv(Player player, GameMap gameMap) {
        for (int slot = 9; slot <= 35; slot++) {
            player.getInventory().clear(slot);
        }
        int slot = 9;
        for (Player contestant : gameMap.getAlivePlayers()) {
            if (slot > 35) {
                break;
            }
            if (contestant.equals(player) || gameMap.getSpectators().contains(contestant.getUniqueId())) {
                continue;
            }
            ItemStack playerHead = SkyWarsReloaded.getNMS().getBlankPlayerHead();
            SkullMeta meta = (SkullMeta) playerHead.getItemMeta();
            SkyWarsReloaded.getNMS().updateSkull(meta, contestant);
            meta.setDisplayName(ChatColor.YELLOW + contestant.getName());
            List<String> lore = new ArrayList<>();
            lore.add(new Messaging.MessageFormatter().setVariable("player", contestant.getName())
                    .format("spectate.playeritemlore"));
            meta.setLore(lore);
            playerHead.setItemMeta(meta);
            player.getInventory().setItem(slot++, playerHead);
        }
        player.updateInventory();
    }

        private void announceTimer(final GameMap gameMap) {
        final int v1 = gameMap.getTimer();
        String time;
        if (v1 % 60 == 0) {
            time = v1 / 60 + " " + ((v1 > 60) ? new Messaging.MessageFormatter().format("timer.minutes") :  new Messaging.MessageFormatter().format("timer.minute"));
        }
        else {
            if (v1 >= 60 || (v1 % 10 != 0 && v1 >= 10) || v1 <= 0) {
                return;
            }
            time = v1 + " " + ((v1 > 1) ? new Messaging.MessageFormatter().format("timer.seconds") :  new Messaging.MessageFormatter().format("timer.second"));
        }
        this.message(gameMap, new Messaging.MessageFormatter().setVariable("time", time).format("timer.wait-timer"));
    }
}
