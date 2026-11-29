package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.common.CardType;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;

/**
 * A rough win chance for a game that isn't over, so a playout can stop early.  It looks only at what decides every
 * format: how far each player's fellowship has got, how close each Ring-bearer is to corruption or death, and how
 * many companions each player has.  The weights are hand-picked, not tuned.
 */
public final class PositionScore {
    private static final double SITES = 9;
    private static final double MAX_COMPANIONS = 9;
    /** How sharply a lead in score turns into a win chance. */
    private static final double STEEPNESS = 4;

    private PositionScore() {
    }

    /** Between 0 (the player surely loses) and 1 (surely wins). */
    public static double winChance(DefaultLotroGame game, String player) {
        if (game.isFinished())
            return player.equals(game.getWinnerPlayerId()) ? 1 : 0;
        if (game.getGameState().getPlayerOrder() == null)
            return 0.5; // still in pre-game setup
        double lead = 0;
        for (String p : game.getGameState().getPlayerOrder().getAllPlayers())
            lead += p.equals(player) ? score(game, p) : -score(game, p);
        return 1 / (1 + Math.exp(-STEEPNESS * lead));
    }

    static double score(DefaultLotroGame game, String player) {
        GameState state = game.getGameState();
        double progress = state.getPlayerPosition(player) / SITES;

        double danger = 0;
        PhysicalCard ringBearer = state.getRingBearer(player);
        if (ringBearer != null) {
            int resistance = Math.max(1, ringBearer.getBlueprint().getResistance());
            double corruption = Math.min(1, state.getPlayerBurdens(player) / (double) resistance);
            int wounds = state.getWounds(ringBearer);
            int vitalityLeft = game.getModifiersQuerying().getVitality(game, ringBearer);
            double death = wounds / (double) Math.max(1, wounds + vitalityLeft);
            danger = Math.max(corruption, death);
        }

        long companions = state.getInPlay().stream()
                .filter(c -> player.equals(c.getOwner()) && c.getBlueprint().getCardType() == CardType.COMPANION)
                .count();
        return progress - danger + 0.3 * Math.min(1, companions / MAX_COMPANIONS);
    }
}
