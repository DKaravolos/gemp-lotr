package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.bots.BotDecisionFallback;
import com.gempukku.lotro.game.DefaultUserFeedback;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;

import java.util.List;

/**
 * A private copy of a recorded game, rebuilt from its start: same decks, same seed, same answers.  GEMP cannot copy
 * a game in progress, so this is how a bot gets one to play out.  It is answered the same way the live game's
 * mediator answers (participantDecided, decisionMade, decisionAccepted, carry on), so the two stay in step.
 */
public class ReplayedGame {
    /** The rebuilt game did not take the recorded answers the way the real one did. */
    public static class DivergedException extends Exception {
        public DivergedException(String message) {
            super(message);
        }
    }

    private final DefaultLotroGame game;
    private final DefaultUserFeedback feedback;
    private final SeededGameRandom random;

    private ReplayedGame(DefaultLotroGame game, DefaultUserFeedback feedback, SeededGameRandom random) {
        this.game = game;
        this.feedback = feedback;
        this.random = random;
    }

    /** Rebuilds the game and applies every event in {@code events}. */
    public static ReplayedGame replay(GameRecord record, List<GameRecord.Event> events, LotroCardBlueprintLibrary library)
            throws DivergedException {
        DefaultUserFeedback feedback = new DefaultUserFeedback();
        DefaultLotroGame game = new DefaultLotroGame(record.getFormat(), record.getDecks(), feedback, library);
        feedback.setGame(game);
        SeededGameRandom random = new SeededGameRandom(record.getSeed());
        game.getGameState().setRandom(random);
        ReplayedGame replayed = new ReplayedGame(game, feedback, random);

        // Settings made before the first answer are in place before the game starts; the first decisions (bids,
        // seating, starting fellowships) don't look at auto-pass settings, so this matches the live game.
        int i = 0;
        while (i < events.size() && events.get(i) instanceof GameRecord.AutoPass autoPass) {
            game.setPlayerAutoPassSettings(autoPass.playerId(), autoPass.phases());
            i++;
        }
        game.startGame();

        for (; i < events.size(); i++) {
            switch (events.get(i)) {
                case GameRecord.AutoPass autoPass -> game.setPlayerAutoPassSettings(autoPass.playerId(), autoPass.phases());
                case GameRecord.Answer answer -> {
                    AwaitingDecision decision = feedback.getAwaitingDecision(answer.playerId());
                    if (decision == null)
                        throw new DivergedException("event " + i + ": " + answer.playerId() + " has no decision pending");
                    try {
                        replayed.answer(answer.playerId(), StableAnswers.fromStable(decision, answer.answer()));
                    } catch (DecisionResultInvalidException e) {
                        throw new DivergedException("event " + i + ": answer \"" + answer.answer() + "\" rejected for \"" + decision.getText()
                                + "\" " + describe(decision));
                    }
                }
            }
        }
        return replayed;
    }

    private static String describe(AwaitingDecision decision) {
        StringBuilder sb = new StringBuilder();
        decision.getDecisionParameters().forEach((k, v) -> sb.append(k).append('=').append(java.util.Arrays.toString(v)).append(' '));
        if (decision instanceof com.gempukku.lotro.logic.decisions.ArbitraryCardsSelectionDecision cards)
            sb.append("offered=").append(cards.getOfferedCards().stream().map(c -> c.getCardId() + ":" + c.getBlueprintId()).toList());
        return sb.toString();
    }

    public DefaultLotroGame getGame() {
        return game;
    }

    public SeededGameRandom getRandom() {
        return random;
    }

    public AwaitingDecision getDecision(String playerId) {
        return feedback.getAwaitingDecision(playerId);
    }

    /** Gives a pending decision this answer; the decision is still pending if the engine rejects it. */
    public void answer(String playerId, String answer) throws DecisionResultInvalidException {
        AwaitingDecision decision = feedback.getAwaitingDecision(playerId);
        feedback.participantDecided(playerId);
        try {
            decision.decisionMade(answer);
        } catch (DecisionResultInvalidException e) {
            feedback.sendAwaitingDecision(playerId, decision);
            throw e;
        }
        feedback.decisionAccepted(playerId, decision, answer);
        game.carryOutPendingActionsUntilDecisionNeeded();
    }

    /** As {@link #answer}, but a rejected answer falls back to a valid default, as live bot answers do. */
    public void answerWithFallback(String playerId, String answer) throws DecisionResultInvalidException {
        AwaitingDecision decision = feedback.getAwaitingDecision(playerId);
        feedback.participantDecided(playerId);
        String accepted = BotDecisionFallback.decide(game, playerId, decision, answer);
        feedback.decisionAccepted(playerId, decision, accepted);
        game.carryOutPendingActionsUntilDecisionNeeded();
    }
}
