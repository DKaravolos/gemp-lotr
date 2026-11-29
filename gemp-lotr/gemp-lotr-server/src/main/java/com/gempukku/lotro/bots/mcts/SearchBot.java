package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.random.RandomDecisionBot;
import com.gempukku.lotro.common.Zone;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.*;
import java.util.concurrent.*;

/**
 * A bot that plays any format by trying its options out.  For each candidate answer to a decision it runs playouts
 * (the rest of the game with random moves for both players) and picks the answer that won most often: flat Monte
 * Carlo, the first step towards tree search.
 * <p>
 * A playout rebuilds the game from its {@link GameRecord} (GEMP can't copy a game in progress), hides what the bot
 * may not know ({@link HiddenInfo}), gives the candidate answer, then plays on with fresh randomness.
 * <p>
 * One instance plays one game: it holds that game's record.
 */
public class SearchBot implements BotPlayer {
    private static final Logger LOG = LogManager.getLogger(SearchBot.class);

    /** Candidates sampled for decisions whose answers can't be listed (card selections, assignments). */
    private static final int MAX_SAMPLED_CANDIDATES = 12;
    private static final int SAMPLE_ATTEMPTS = 60;
    /** A playout that hasn't ended after this many decisions counts as a draw. */
    private static final int MAX_PLAYOUT_DECISIONS = 3000;

    private final String name;
    private final GameRecord record;
    private final LotroCardBlueprintLibrary library;
    private final ExecutorService executor;
    private final int workers;
    private final long thinkMillis;
    private final HiddenInfo hiddenInfo;
    private final int playoutTurns;
    /** Playouts that failed or diverged; they count as draws, so they weaken the bot without stopping it. */
    final java.util.concurrent.atomic.AtomicInteger failedPlayouts = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * @param playoutTurns how many turns a playout runs before the position is scored ({@link PositionScore});
     *                     0 plays every playout to the end of the game
     */
    public SearchBot(String name, GameRecord record, LotroCardBlueprintLibrary library, ExecutorService executor,
                     int workers, long thinkMillis, HiddenInfo hiddenInfo, int playoutTurns) {
        this.name = name;
        this.record = record;
        this.library = library;
        this.executor = executor;
        this.workers = workers;
        this.thinkMillis = thinkMillis;
        this.hiddenInfo = hiddenInfo;
        this.playoutTurns = playoutTurns;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public String chooseAction(GameState gameState, AwaitingDecision decision) {
        return chooseAction(gameState, decision, AssignmentLegality.UNCHECKED);
    }

    @Override
    public String chooseAction(GameState gameState, AwaitingDecision decision, AssignmentLegality legality) {
        List<String> candidates = candidates(gameState, decision, legality);
        if (candidates.size() == 1)
            return candidates.get(0);

        List<GameRecord.Event> history = record.snapshot();
        List<String> stable = candidates.stream().map(c -> StableAnswers.toStable(decision, c)).toList();
        double[] score = new double[candidates.size()];
        int[] plays = new int[candidates.size()];
        long deadline = System.currentTimeMillis() + thinkMillis;

        List<Future<?>> running = new ArrayList<>();
        for (int w = 0; w < workers; w++) {
            running.add(executor.submit(() -> {
                Random seeds = new Random();
                while (System.currentTimeMillis() < deadline) {
                    int pick;
                    synchronized (plays) { // round robin: the candidate with fewest playouts so far
                        pick = 0;
                        for (int i = 1; i < plays.length; i++)
                            if (plays[i] < plays[pick]) pick = i;
                        plays[pick]++;
                    }
                    double result = playout(history, stable.get(pick), seeds.nextLong());
                    synchronized (plays) {
                        score[pick] += result;
                    }
                }
                return null;
            }));
        }
        for (Future<?> f : running) {
            try {
                f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (ExecutionException e) {
                LOG.error(name + ": playout worker failed", e.getCause());
            }
        }

        int best = 0;
        synchronized (plays) {
            for (int i = 1; i < candidates.size(); i++)
                if (rate(score[i], plays[i]) > rate(score[best], plays[best])) best = i;
            LOG.debug("{}: \"{}\" -> {} ({} playouts, win rate {})", name, decision.getText(), candidates.get(best),
                    Arrays.stream(plays).sum(), rate(score[best], plays[best]));
        }
        return candidates.get(best);
    }

    private static double rate(double score, int plays) {
        return plays == 0 ? -1 : score / plays;
    }

    /** One playout of {@code answer}: 1 if the bot wins, 0 if it loses, in between for a position scored early. */
    double playout(List<GameRecord.Event> history, String answer, long seed) {
        try {
            ReplayedGame game = ReplayedGame.replay(record, history, library);
            AwaitingDecision decision = game.getDecision(name);
            if (decision == null)
                throw new ReplayedGame.DivergedException("no decision pending for " + name + " after replay");

            game.getRandom().reseed(seed);
            hideUnknownCards(game.getGame());
            try {
                game.answer(name, StableAnswers.fromStable(decision, answer));
            } catch (DecisionResultInvalidException e) {
                return 0; // a candidate the engine rejects is never the best one
            }

            Map<String, RandomDecisionBot> random = new HashMap<>();
            for (String player : record.getDecks().keySet())
                random.put(player, new RandomDecisionBot(player)); // the name tells it which side it plays
            AssignmentLegality legality = new AssignmentLegality(game.getGame());
            DefaultLotroGame g = game.getGame();
            int lastTurn = g.getGameState().getTurnNumber() + playoutTurns;
            for (int i = 0; i < MAX_PLAYOUT_DECISIONS && !g.isFinished(); i++) {
                if (playoutTurns > 0 && g.getGameState().getTurnNumber() > lastTurn)
                    return PositionScore.winChance(g, name);
                String player = waitingPlayer(game);
                if (player == null)
                    return 0.5;
                AwaitingDecision d = game.getDecision(player);
                game.answerWithFallback(player, random.get(player).chooseAction(g.getGameState(), d, legality));
            }
            if (!g.isFinished())
                return 0.5;
            return name.equals(g.getWinnerPlayerId()) ? 1 : 0;
        } catch (ReplayedGame.DivergedException e) {
            failedPlayouts.incrementAndGet();
            LOG.error(name + ": rebuilt game diverged from the real one: " + e.getMessage());
            return 0.5;
        } catch (DecisionResultInvalidException | RuntimeException e) {
            failedPlayouts.incrementAndGet();
            LOG.warn(name + ": playout failed", e);
            return 0.5;
        }
    }

    private String waitingPlayer(ReplayedGame game) {
        for (String player : record.getDecks().keySet())
            if (game.getDecision(player) != null)
                return player;
        return null;
    }

    /** Puts the cards the bot can't see where it might think they are (see {@link HiddenInfo}). */
    private void hideUnknownCards(DefaultLotroGame game) {
        if (hiddenInfo == HiddenInfo.EVERYTHING)
            return;
        GameState state = game.getGameState();
        for (String player : record.getDecks().keySet()) {
            if (!hasDrawDeck(state, player))
                continue; // pre-game: nothing dealt yet, and the deal will use the playout's fresh randomness
            if (!player.equals(name)) {
                // The opponent's hand could be any of their unseen cards: deal it afresh, as a mulligan does.
                List<PhysicalCard> hand = new ArrayList<>(state.getHand(player));
                state.removeCardsFromZone(player, hand);
                for (PhysicalCard card : hand)
                    state.addCardToZone(game, card, Zone.DECK);
                state.shuffleDeck(player);
                for (int i = 0; i < hand.size(); i++)
                    state.playerDrawsCard(player);
            } else {
                state.shuffleDeck(player);
            }
        }
    }

    private static boolean hasDrawDeck(GameState state, String player) {
        try {
            state.getDeck(player);
            return true;
        } catch (NullPointerException e) {
            return false; // GameState creates the zones once the game is set up
        }
    }

    /** The answers worth trying: all of them where they can be listed, a sample of distinct ones otherwise. */
    List<String> candidates(GameState gameState, AwaitingDecision decision, AssignmentLegality legality) {
        Map<String, String[]> params = decision.getDecisionParameters();
        List<String> result = new ArrayList<>();
        switch (decision.getDecisionType()) {
            case MULTIPLE_CHOICE -> {
                for (int i = 0; i < params.get("results").length; i++) result.add(String.valueOf(i));
            }
            case ACTION_CHOICE -> {
                for (int i = 0; i < params.get("actionId").length; i++) result.add(String.valueOf(i));
            }
            case CARD_ACTION_CHOICE -> {
                result.add(""); // pass
                String[] actions = params.get("actionId");
                for (int i = 0; actions != null && i < actions.length; i++) result.add(String.valueOf(i));
            }
            case INTEGER -> {
                int min = params.containsKey("min") ? Integer.parseInt(params.get("min")[0]) : 0;
                int max = params.containsKey("max") ? Integer.parseInt(params.get("max")[0]) : min;
                for (int i = min; i <= Math.min(max, min + MAX_SAMPLED_CANDIDATES - 1); i++) result.add(String.valueOf(i));
            }
            default -> {
                Set<String> sampled = new LinkedHashSet<>();
                RandomDecisionBot random = new RandomDecisionBot(name);
                for (int i = 0; i < SAMPLE_ATTEMPTS && sampled.size() < MAX_SAMPLED_CANDIDATES; i++) {
                    try {
                        sampled.add(random.chooseAction(gameState, decision, legality));
                    } catch (RuntimeException ignored) {
                        // a decision the random bot can't answer; the fallback below still gives one
                    }
                }
                result.addAll(sampled);
            }
        }
        if (result.isEmpty())
            result.add("");
        return result;
    }
}
