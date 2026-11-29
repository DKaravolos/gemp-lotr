package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.bots.random.RandomDecisionBot;
import com.gempukku.lotro.common.Zone;
import com.gempukku.lotro.db.DeckSerialization;
import com.gempukku.lotro.game.DefaultAdventureLibrary;
import com.gempukku.lotro.game.DefaultUserFeedback;
import com.gempukku.lotro.game.GameRandom;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.ArbitraryCardsSelectionDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;
import com.gempukku.lotro.logic.vo.LotroDeck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Spike, not a test of behaviour: answers whether MCTS by "replay from the start" is fast enough.
 * <p>
 * GEMP cannot copy a game in progress, so an MCTS bot would rebuild the game from the start with the same
 * shuffles (a seeded {@link GameRandom}), feed it every answer given so far, then branch.  This measures:
 * 1. how long a whole random-vs-random game takes, and how many decisions it has;
 * 2. whether replaying the recorded answers with the same seed reaches the very same state (determinism);
 * 3. how long that replay takes.
 * <p>
 * Run by hand: mvn -pl gemp-lotr-server test -Dtest=MctsFeasibilitySpikeTest -Dspike=true
 */
public class MctsFeasibilitySpikeTest {
    private static final String P1 = "~p1";
    private static final String P2 = "~p2";
    private static final int MAX_DECISIONS = 20_000;

    private static final String FOTR_ARAGORN = "1_290|1_2|1_320,1_327,1_340,1_346,1_349,1_351,1_355,1_358,1_361|1_365,1_365,1_92,1_94,1_94,1_97,1_97,1_101,1_104,1_104,1_106,1_107,1_107,1_296,1_296,1_299,1_299,1_51,1_108,1_108,1_110,1_110,1_309,1_311,1_116,1_116,1_116,1_117,1_117,1_117,1_121,1_121,1_121,1_133,1_133,1_141,1_141,1_145,1_150,1_150,1_150,1_150,1_151,1_151,1_151,1_152,1_152,1_152,1_152,1_153,1_153,1_153,1_153,1_154,1_154,1_154,1_157,1_157,1_158,1_158";
    private static final String FOTR_GANDALF = "1_290|1_2|1_326,1_331,1_337,1_345,1_349,1_350,1_353,1_359,1_360|1_70,1_97,1_286,1_286,1_286,1_37,1_37,1_364,1_364,1_12,1_12,1_296,1_296,1_299,1_76,1_76,1_76,1_51,1_51,1_78,1_78,1_78,1_78,1_304,1_304,1_84,1_312,1_26,1_26,1_86,1_168,1_168,1_168,1_176,1_176,1_176,1_176,1_177,1_178,1_178,1_178,1_178,1_179,1_179,1_179,1_180,1_180,1_180,1_180,1_181,1_181,1_181,1_187,1_187,1_187,1_191,1_191,1_191,1_196,1_196";
    // Black Rider starters (sets 11-12, Shadows-era site rules), from product/12-BR-Starters.hjson.
    private static final String BR_MOUTH = "11_164|11_2|11_241,12_187,11_253,11_254,12_190,11_245,11_240,11_259,11_243|11_153,11_153,11_153,11_153,11_145,12_114,12_114,12_125,12_125,11_160,11_160,11_160,11_160,12_113,12_113,12_113,12_113,11_156,11_156,11_156,11_166,11_166,11_168,11_159,11_150,11_150,11_150,11_150,11_148,12_117,12_73,12_73,11_73,11_73,11_73,11_95,11_95,11_95,11_95,11_97,11_97,11_97,11_89,11_89,12_61,12_61,12_55,12_55,12_55,12_65,12_65,12_65,11_92,11_92,11_92,12_78,12_78,12_78,12_60,12_60";
    private static final String BR_SARUMAN = "11_164|11_2|11_241,11_258,12_188,11_245,11_231,12_189,11_242,11_256,11_260|12_123,12_123,12_123,12_123,12_126,12_126,12_126,12_126,11_166,11_166,11_166,11_166,11_65,11_65,12_133,11_174,11_174,11_174,11_174,11_168,11_172,11_172,11_169,11_169,11_163,11_162,11_162,11_162,11_167,11_167,12_144,12_144,12_151,12_151,12_151,11_196,11_196,11_196,12_159,12_159,12_159,11_198,11_198,11_198,11_202,11_202,11_202,11_202,11_189,11_189,12_152,12_152,12_152,11_187,11_187,12_153,12_153,12_153,12_146,12_146";

    private static LotroCardBlueprintLibrary library;
    private static LotroFormatLibrary formatLibrary;

    /** Every shuffle and random pick decided by one seed, so a rebuilt game repeats them. */
    static class SeededRandom implements GameRandom {
        private final Random random;

        SeededRandom(long seed) {
            random = new Random(seed);
        }

        @Override
        public void shuffleDeck(String playerId, List<? extends PhysicalCard> deck) {
            // The engine hands cards over in an order that varies between runs; card ids don't.
            deck.sort(Comparator.comparingInt(PhysicalCard::getCardId));
            Collections.shuffle(deck, random);
        }

        @Override
        public List<PhysicalCard> pickCards(String playerId, Zone zone, Collection<? extends PhysicalCard> cards, int count) {
            List<PhysicalCard> list = new ArrayList<>(cards);
            list.sort(Comparator.comparingInt(PhysicalCard::getCardId));
            Collections.shuffle(list, random);
            return new ArrayList<>(list.subList(0, Math.min(count, list.size())));
        }

        @Override
        public void shufflePlayers(List<String> players) {
            Collections.shuffle(players, random);
        }
    }

    /** One game plus the feedback object it reports decisions through. */
    record Match(DefaultLotroGame game, DefaultUserFeedback feedback) {
    }

    private Match newMatch(String format, String deck1, String deck2, long seed) {
        Map<String, LotroDeck> decks = new HashMap<>();
        decks.put(P1, DeckSerialization.buildDeckFromContents("d1", deck1, format, ""));
        decks.put(P2, DeckSerialization.buildDeckFromContents("d2", deck2, format, ""));
        DefaultUserFeedback feedback = new DefaultUserFeedback();
        DefaultLotroGame game = new DefaultLotroGame(formatLibrary.getFormat(format), decks, feedback, library);
        feedback.setGame(game);
        game.getGameState().setRandom(new SeededRandom(seed));
        game.startGame();
        return new Match(game, feedback);
    }

    private static String waitingPlayer(Match m) {
        if (m.feedback().getAwaitingDecision(P1) != null) return P1;
        if (m.feedback().getAwaitingDecision(P2) != null) return P2;
        return null;
    }

    /** Gives one answer; returns false if the engine rejected it (the same decision is then asked again). */
    private static boolean answer(Match m, String player, String answer) {
        AwaitingDecision decision = m.feedback().getAwaitingDecision(player);
        try {
            m.feedback().participantDecided(player);
            decision.decisionMade(answer);
            m.game().carryOutPendingActionsUntilDecisionNeeded();
            return true;
        } catch (DecisionResultInvalidException e) {
            m.feedback().sendAwaitingDecision(player, decision);
            return false;
        }
    }

    /**
     * ARBITRARY_CARDS answers name cards by their position in the offered list ("temp3"), and that order varies
     * between runs.  Record them by the real card id instead, which is the same in a replay.
     * (Spike: reads the decision's card list by reflection; a real bot would get a public accessor in the engine.)
     */
    static String toStable(AwaitingDecision d, String answer) {
        if (!(d instanceof ArbitraryCardsSelectionDecision) || answer.isEmpty()) return answer;
        List<PhysicalCard> cards = offeredCards(d);
        return Arrays.stream(answer.split(","))
                .map(t -> String.valueOf(cards.get(Integer.parseInt(t.substring("temp".length()))).getCardId()))
                .collect(Collectors.joining(","));
    }

    static String fromStable(AwaitingDecision d, String stable) {
        if (!(d instanceof ArbitraryCardsSelectionDecision) || stable.isEmpty()) return stable;
        List<PhysicalCard> cards = offeredCards(d);
        List<String> out = new ArrayList<>();
        for (String id : stable.split(",")) {
            for (int i = 0; i < cards.size(); i++) {
                if (String.valueOf(cards.get(i).getCardId()).equals(id)) out.add("temp" + i);
            }
        }
        return String.join(",", out);
    }

    @SuppressWarnings("unchecked")
    private static List<PhysicalCard> offeredCards(AwaitingDecision d) {
        try {
            var f = ArbitraryCardsSelectionDecision.class.getDeclaredField("_physicalCards");
            f.setAccessible(true);
            return new ArrayList<>((Collection<PhysicalCard>) f.get(d));
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Everything visible about the state, as text, to compare two games. */
    private static String fingerprint(Match m) {
        GameState s = m.game().getGameState();
        StringBuilder sb = new StringBuilder();
        sb.append(s.getCurrentPhase()).append('|').append(s.getCurrentPlayerId())
                .append("|tw=").append(s.getTwilightPool()).append("|bu=").append(s.getBurdens());
        for (String p : List.of(P1, P2)) {
            sb.append('|').append(p).append("@").append(s.getPlayerPosition(p))
                    .append(" hand=").append(zone(() -> s.getHand(p)))
                    .append(" deck=").append(zone(() -> s.getDeck(p)));
        }
        sb.append("|play=").append(s.getInPlay().stream()
                .map(c -> c.getCardId() + ":" + c.getBlueprintId() + "w" + s.getWounds(c))
                .sorted().collect(Collectors.joining(",")));
        AwaitingDecision d = waitingPlayer(m) == null ? null : m.feedback().getAwaitingDecision(waitingPlayer(m));
        sb.append("|waiting=").append(waitingPlayer(m)).append(':').append(d == null ? "-" : d.getText());
        if (d != null) {
            new TreeMap<>(d.getDecisionParameters()).forEach((k, v) -> {
                String[] sorted = v.clone();
                Arrays.sort(sorted);
                sb.append(" ").append(k).append("=").append(Arrays.toString(sorted));
            });
        }
        return sb.toString();
    }

    /** A zone's cards, or "-" while it doesn't exist yet (pre-game setup, where the getter throws). */
    private static String zone(java.util.function.Supplier<List<? extends PhysicalCard>> getter) {
        try {
            return ids(getter.get());
        } catch (NullPointerException e) {
            return "-";
        }
    }

    private static String ids(List<? extends PhysicalCard> cards) {
        return cards.stream().map(c -> c.getCardId() + ":" + c.getBlueprintId()).collect(Collectors.joining(","));
    }

    /** A full random game: returns the accepted answers in order, and the fingerprint after each one. */
    private List<String[]> playRandomGame(String format, String d1, String d2, long seed, List<String> fingerprints) {
        Match m = newMatch(format, d1, d2, seed);
        Map<String, RandomDecisionBot> bots = Map.of(P1, new RandomDecisionBot(P1), P2, new RandomDecisionBot(P2));
        List<String[]> answers = new ArrayList<>();
        int asked = 0;
        while (!m.game().isFinished() && asked++ < MAX_DECISIONS) {
            String p = waitingPlayer(m);
            if (p == null) break;
            AwaitingDecision d = m.feedback().getAwaitingDecision(p);
            String a = bots.get(p).chooseAction(m.game().getGameState(), d);
            String stable = toStable(d, a);
            if (answer(m, p, a)) {
                answers.add(new String[]{p, stable});
                fingerprints.add(fingerprint(m));
            }
        }
        return answers;
    }

    private void loadLibrary() {
        if (library == null) {
            long t = System.nanoTime();
            library = new LotroCardBlueprintLibrary();
            formatLibrary = new LotroFormatLibrary(new DefaultAdventureLibrary(), library);
            System.out.printf("Card library loaded in %.1f s%n", (System.nanoTime() - t) / 1e9);
        }
    }

    @Test
    public void measureRandomGamesAndReplay() {
        Assumptions.assumeTrue(Boolean.getBoolean("spike"), "spike: run by hand, see class docs");
        loadLibrary();
        measure("fotr_block", FOTR_ARAGORN, FOTR_GANDALF);
        measure("war_block", BR_MOUTH, BR_SARUMAN);
    }

    private void measure(String format, String d1, String d2) {
        System.out.println("=== " + format + " ===");
        // Warm-up so the JIT settles before timing.
        for (int i = 0; i < 5; i++) playRandomGame(format, d1, d2, 1000 + i, new ArrayList<>());

        int games = 30;
        long totalNanos = 0;
        int totalDecisions = 0, finished = 0;
        List<String[]> sampleAnswers = null;
        List<String> sampleFingerprints = null;
        long sampleSeed = 0;
        for (int i = 0; i < games; i++) {
            List<String> fps = new ArrayList<>();
            long t = System.nanoTime();
            List<String[]> answers = playRandomGame(format, d1, d2, i, fps);
            totalNanos += System.nanoTime() - t;
            totalDecisions += answers.size();
            if (answers.size() < MAX_DECISIONS) finished++;
            if (sampleAnswers == null || answers.size() > sampleAnswers.size()) {
                sampleAnswers = answers;
                sampleFingerprints = fps;
                sampleSeed = i;
            }
        }
        double msPerGame = totalNanos / 1e6 / games;
        System.out.printf("random games: %.1f ms/game, %.0f decisions/game, %d/%d finished%n",
                msPerGame, (double) totalDecisions / games, finished, games);

        // Replay the longest game's answers with the same seed and compare state after every answer.
        long t = System.nanoTime();
        Match replay = newMatch(format, d1, d2, sampleSeed);
        int firstMismatch = -1;
        for (int k = 0; k < sampleAnswers.size(); k++) {
            String[] pa = sampleAnswers.get(k);
            if (!pa[0].equals(waitingPlayer(replay))
                    || !answer(replay, pa[0], fromStable(replay.feedback().getAwaitingDecision(pa[0]), pa[1]))
                    || !fingerprint(replay).equals(sampleFingerprints.get(k))) {
                firstMismatch = k;
                break;
            }
        }
        double replayMs = (System.nanoTime() - t) / 1e6;
        if (firstMismatch < 0) {
            System.out.printf("replay of %d answers: identical state at every step, %.1f ms%n", sampleAnswers.size(), replayMs);
        } else {
            System.out.printf("replay DIVERGED at answer %d of %d%n  original: %s%n  replay:   %s%n",
                    firstMismatch, sampleAnswers.size(), sampleFingerprints.get(firstMismatch), fingerprint(replay));
        }
        // A playout from mid-game costs about one replay to that point plus the rest of a random game.
        double playoutMs = msPerGame;
        System.out.printf("=> roughly %.0f playouts per 5 s bot move (single thread, from mid-game)%n", 5000 / playoutMs);
    }
}
