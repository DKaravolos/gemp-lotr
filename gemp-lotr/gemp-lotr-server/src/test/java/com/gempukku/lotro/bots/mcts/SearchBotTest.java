package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.bots.AssignmentLegality;
import com.gempukku.lotro.bots.BotDecisionFallback;
import com.gempukku.lotro.bots.BotPlayer;
import com.gempukku.lotro.bots.random.RandomDecisionBot;
import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.db.DeckSerialization;
import com.gempukku.lotro.game.DefaultAdventureLibrary;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.game.state.GameState;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.logic.decisions.DecisionResultInvalidException;
import com.gempukku.lotro.logic.timing.DefaultLotroGame;
import com.gempukku.lotro.logic.vo.LotroDeck;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

public class SearchBotTest {
    private static final String HUMAN = "human";
    private static final String BOT = "~bot";

    static final String FOTR_ARAGORN = "1_290|1_2|1_320,1_327,1_340,1_346,1_349,1_351,1_355,1_358,1_361|1_365,1_365,1_92,1_94,1_94,1_97,1_97,1_101,1_104,1_104,1_106,1_107,1_107,1_296,1_296,1_299,1_299,1_51,1_108,1_108,1_110,1_110,1_309,1_311,1_116,1_116,1_116,1_117,1_117,1_117,1_121,1_121,1_121,1_133,1_133,1_141,1_141,1_145,1_150,1_150,1_150,1_150,1_151,1_151,1_151,1_152,1_152,1_152,1_152,1_153,1_153,1_153,1_153,1_154,1_154,1_154,1_157,1_157,1_158,1_158";
    static final String FOTR_GANDALF = "1_290|1_2|1_326,1_331,1_337,1_345,1_349,1_350,1_353,1_359,1_360|1_70,1_97,1_286,1_286,1_286,1_37,1_37,1_364,1_364,1_12,1_12,1_296,1_296,1_299,1_76,1_76,1_76,1_51,1_51,1_78,1_78,1_78,1_78,1_304,1_304,1_84,1_312,1_26,1_26,1_86,1_168,1_168,1_168,1_176,1_176,1_176,1_176,1_177,1_178,1_178,1_178,1_178,1_179,1_179,1_179,1_180,1_180,1_180,1_180,1_181,1_181,1_181,1_187,1_187,1_187,1_191,1_191,1_191,1_196,1_196";
    // Black Rider starters (sets 11-12), from product/12-BR-Starters.hjson.
    static final String BR_MOUTH = "11_164|11_2|11_241,12_187,11_253,11_254,12_190,11_245,11_240,11_259,11_243|11_153,11_153,11_153,11_153,11_145,12_114,12_114,12_125,12_125,11_160,11_160,11_160,11_160,12_113,12_113,12_113,12_113,11_156,11_156,11_156,11_166,11_166,11_168,11_159,11_150,11_150,11_150,11_150,11_148,12_117,12_73,12_73,11_73,11_73,11_73,11_95,11_95,11_95,11_95,11_97,11_97,11_97,11_89,11_89,12_61,12_61,12_55,12_55,12_55,12_65,12_65,12_65,11_92,11_92,11_92,12_78,12_78,12_78,12_60,12_60";
    static final String BR_SARUMAN = "11_164|11_2|11_241,11_258,12_188,11_245,11_231,12_189,11_242,11_256,11_260|12_123,12_123,12_123,12_123,12_126,12_126,12_126,12_126,11_166,11_166,11_166,11_166,11_65,11_65,12_133,11_174,11_174,11_174,11_174,11_168,11_172,11_172,11_169,11_169,11_163,11_162,11_162,11_162,11_167,11_167,12_144,12_144,12_151,12_151,12_151,11_196,11_196,11_196,12_159,12_159,12_159,11_198,11_198,11_198,11_202,11_202,11_202,11_202,11_189,11_189,12_152,12_152,12_152,11_187,11_187,12_153,12_153,12_153,12_146,12_146";

    private static LotroCardBlueprintLibrary library;
    private static LotroFormatLibrary formatLibrary;
    private static ExecutorService executor;

    @BeforeAll
    static void setUp() {
        library = new LotroCardBlueprintLibrary();
        formatLibrary = new LotroFormatLibrary(new DefaultAdventureLibrary(), library);
        executor = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors());
    }

    @AfterAll
    static void tearDown() {
        executor.shutdownNow();
    }

    /** A game run the way LotroGameMediator runs a bot game: recorded, seeded, answered the same way. */
    static class LiveGame {
        final GameRecord record;
        final RecordingUserFeedback feedback;
        final DefaultLotroGame game;

        LiveGame(String format, String humanDeck, String botDeck, long seed) {
            this(format, HUMAN, humanDeck, BOT, botDeck, seed);
        }

        LiveGame(String format, String p1, String deck1, String p2, String deck2, long seed) {
            Map<String, LotroDeck> decks = new HashMap<>();
            decks.put(p1, DeckSerialization.buildDeckFromContents("d1", deck1, format, ""));
            decks.put(p2, DeckSerialization.buildDeckFromContents("d2", deck2, format, ""));
            record = new GameRecord(formatLibrary.getFormat(format), decks, seed);
            feedback = new RecordingUserFeedback(record);
            game = new DefaultLotroGame(record.getFormat(), record.getDecks(), feedback, library);
            feedback.setGame(game);
            game.getGameState().setRandom(new SeededGameRandom(seed));
        }

        void setAutoPass(String player, Set<Phase> phases) {
            record.add(new GameRecord.AutoPass(player, phases));
            game.setPlayerAutoPassSettings(player, phases);
        }

        String waiting() {
            for (String p : record.getDecks().keySet())
                if (feedback.getAwaitingDecision(p) != null) return p;
            return null;
        }

        void answer(String player, String answer) throws DecisionResultInvalidException {
            AwaitingDecision decision = feedback.getAwaitingDecision(player);
            feedback.participantDecided(player);
            String accepted = BotDecisionFallback.decide(game, player, decision, answer);
            feedback.decisionAccepted(player, decision, accepted);
            game.carryOutPendingActionsUntilDecisionNeeded();
        }
    }

    /** Plays a game to the end; returns the winner, or null if it got stuck. */
    private static String play(LiveGame live, BotPlayer human, BotPlayer bot, Runnable afterEachAnswer) throws DecisionResultInvalidException {
        live.game.startGame();
        for (int i = 0; i < 5000 && !live.game.isFinished(); i++) {
            String p = live.waiting();
            if (p == null) return null;
            BotPlayer who = p.equals(bot.getName()) ? bot : human;
            String a = who.chooseAction(live.game.getGameState(), live.feedback.getAwaitingDecision(p), new AssignmentLegality(live.game));
            live.answer(p, a);
            afterEachAnswer.run();
        }
        return live.game.getWinnerPlayerId();
    }

    private static String fingerprint(DefaultLotroGame game, Supplier<AwaitingDecision> humanDecision, Supplier<AwaitingDecision> botDecision) {
        GameState s = game.getGameState();
        StringBuilder sb = new StringBuilder();
        sb.append(s.getCurrentPhase()).append('|').append(s.getCurrentPlayerId())
                .append("|tw=").append(s.getTwilightPool()).append("|bu=").append(s.getBurdens());
        for (String p : List.of(HUMAN, BOT)) {
            sb.append('|').append(p).append('@').append(s.getPlayerPosition(p))
                    .append(" hand=").append(zone(() -> s.getHand(p)))
                    .append(" deck=").append(zone(() -> s.getDeck(p)));
        }
        sb.append("|play=").append(s.getInPlay().stream()
                .map(c -> c.getCardId() + ":" + c.getBlueprintId() + "w" + s.getWounds(c)).sorted().collect(Collectors.joining(",")));
        for (AwaitingDecision d : new AwaitingDecision[]{humanDecision.get(), botDecision.get()})
            sb.append("|d=").append(d == null ? "-" : d.getText());
        return sb.toString();
    }

    private static String zone(Supplier<List<? extends PhysicalCard>> getter) {
        try {
            return getter.get().stream().map(c -> c.getCardId() + ":" + c.getBlueprintId()).collect(Collectors.joining(","));
        } catch (NullPointerException e) {
            return "-"; // zone doesn't exist yet during pre-game setup
        }
    }

    private void assertReplayMatchesLive(String format, String d1, String d2, long seed) throws Exception {
        LiveGame live = new LiveGame(format, d1, d2, seed);
        live.setAutoPass(HUMAN, Set.of(Phase.FELLOWSHIP)); // before the start, as a client sends it
        int[] answers = {0};
        List<String> mismatches = new ArrayList<>();
        play(live, new RandomDecisionBot(HUMAN), new RandomDecisionBot(BOT), () -> {
            answers[0]++;
            if (answers[0] == 20)
                live.setAutoPass(HUMAN, Set.of(Phase.FELLOWSHIP, Phase.MANEUVER)); // changed mid-game
            if (answers[0] % 5 == 0 && mismatches.isEmpty()) {
                try {
                    ReplayedGame replay = ReplayedGame.replay(live.record, live.record.snapshot(), library);
                    String expected = fingerprint(live.game, () -> live.feedback.getAwaitingDecision(HUMAN), () -> live.feedback.getAwaitingDecision(BOT));
                    String actual = fingerprint(replay.getGame(), () -> replay.getDecision(HUMAN), () -> replay.getDecision(BOT));
                    if (!expected.equals(actual))
                        mismatches.add("after " + answers[0] + " answers:\n live:   " + expected + "\n replay: " + actual);
                } catch (ReplayedGame.DivergedException e) {
                    mismatches.add("after " + answers[0] + " answers: " + e.getMessage());
                }
            }
        });
        assertTrue(answers[0] > 20, "game too short to test: " + answers[0] + " answers");
        assertEquals(List.of(), mismatches);
    }

    @Test
    public void replayOfRecordedFotrGameMatchesLiveGame() throws Exception {
        for (long seed = 1; seed <= 10; seed++)
            assertReplayMatchesLive("fotr_block", FOTR_ARAGORN, FOTR_GANDALF, seed);
    }

    @Test
    public void replayOfRecordedBlackRiderGameMatchesLiveGame() throws Exception {
        for (long seed = 1; seed <= 10; seed++)
            assertReplayMatchesLive("war_block", BR_MOUTH, BR_SARUMAN, seed);
    }

    @Test
    public void searchBotFinishesAGameInEachHiddenInfoMode() throws Exception {
        for (HiddenInfo mode : HiddenInfo.values()) {
            LiveGame live = new LiveGame("war_block", BR_MOUTH, BR_SARUMAN, 7);
            SearchBot bot = new SearchBot(BOT, live.record, library, executor, 2, 20, mode, 2);
            String winner = play(live, new RandomDecisionBot(HUMAN), bot, () -> {
            });
            assertNotNull(winner, mode + ": game did not finish");
            assertEquals(0, bot.failedPlayouts.get(), mode + ": playouts failed (see log)");
        }
    }

    @Test
    public void hiddenInfoSetting() {
        assertEquals(HiddenInfo.DECKLIST, HiddenInfo.parse(null));
        assertEquals(HiddenInfo.DECKLIST, HiddenInfo.parse("decklist"));
        assertEquals(HiddenInfo.EVERYTHING, HiddenInfo.parse(" Everything "));
        assertEquals(HiddenInfo.DECKLIST, HiddenInfo.parse("nonsense"));
    }

    /**
     * Benchmark, not a test: the search bot's win rate against random play.  Slow, so run by hand:
     * mvn -pl gemp-lotr-server test -Dtest=SearchBotTest#searchBotBeatsRandomPlay -Dbenchmark=true
     */
    @Test
    public void searchBotBeatsRandomPlay() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("benchmark"), "benchmark: run by hand, see method docs");
        long think = Long.getLong("thinkMillis", 300);
        int games = Integer.getInteger("games", 10);
        String[][] matchups = {{"fotr_block", FOTR_ARAGORN, FOTR_GANDALF}, {"war_block", BR_MOUTH, BR_SARUMAN}};
        for (String[] m : matchups) {
            int botWins = 0, finished = 0;
            long start = System.currentTimeMillis();
            for (int g = 0; g < games; g++) {
                // swap decks each game so neither side always has the better deck
                LiveGame live = g % 2 == 0 ? new LiveGame(m[0], m[1], m[2], 100 + g) : new LiveGame(m[0], m[2], m[1], 100 + g);
                SearchBot bot = new SearchBot(BOT, live.record, library, executor,
                        Runtime.getRuntime().availableProcessors(), think, HiddenInfo.DECKLIST, Integer.getInteger("playoutTurns", 2));
                String winner = play(live, new RandomDecisionBot(HUMAN), bot, () -> {
                });
                if (winner != null) finished++;
                if (BOT.equals(winner)) botWins++;
            }
            System.out.printf("%s: search bot (%d ms/decision) won %d of %d games vs random (%d finished), %.0f s%n",
                    m[0], think, botWins, games, finished, (System.currentTimeMillis() - start) / 1000.0);
        }
    }

    /**
     * Benchmark, not a test: the search bot against the FotR-starter bot it replaces, in Fellowship Block, swapping
     * decks each game.  The old bot loads its models from ./bot-models, so run it from a directory that has them:
     * ln -s ../bot-models gemp-lotr-server/bot-models (once), then
     * mvn -pl gemp-lotr-server test -Dtest=SearchBotTest#searchBotVsFotrStarterBot -Dbenchmark=true
     */
    @Test
    public void searchBotVsFotrStarterBot() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("benchmark"), "benchmark: run by hand, see method docs");
        Assumptions.assumeTrue(new java.io.File("bot-models").isDirectory(), "needs ./bot-models, see method docs");
        com.gempukku.lotro.db.PlayerDAO noDatabase = (com.gempukku.lotro.db.PlayerDAO) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{com.gempukku.lotro.db.PlayerDAO.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? true : null);
        com.gempukku.lotro.bots.BotService service = new com.gempukku.lotro.bots.BotService(library, formatLibrary, noDatabase);
        BotPlayer old = service.getBotParticipant(formatLibrary.getFormat("fotr_block")).getBotPlayer();

        long think = Long.getLong("thinkMillis", 1000);
        int games = Integer.getInteger("games", 10);
        int searchWins = 0, finished = 0;
        long start = System.currentTimeMillis();
        for (int g = 0; g < games; g++) {
            LiveGame live = g % 2 == 0
                    ? new LiveGame("fotr_block", old.getName(), FOTR_ARAGORN, BOT, FOTR_GANDALF, 200 + g)
                    : new LiveGame("fotr_block", old.getName(), FOTR_GANDALF, BOT, FOTR_ARAGORN, 200 + g);
            SearchBot bot = new SearchBot(BOT, live.record, library, executor,
                    Runtime.getRuntime().availableProcessors(), think, HiddenInfo.DECKLIST, Integer.getInteger("playoutTurns", 2));
            String winner = play(live, old, bot, () -> {
            });
            if (winner != null) finished++;
            if (BOT.equals(winner)) searchWins++;
            System.out.printf("game %d: %s won (search bot had %s, %d failed playouts)%n", g + 1, winner,
                    g % 2 == 0 ? "Gandalf" : "Aragorn", bot.failedPlayouts.get());
        }
        System.out.printf("fotr_block: search bot (%d ms/decision) won %d of %d games vs %s (%d finished), %.0f s%n",
                think, searchWins, games, old.getName(), finished, (System.currentTimeMillis() - start) / 1000.0);
    }

    /**
     * Benchmark, not a test: search bot playouts cut off after 2 turns and scored, against playouts to the end.
     * mvn -pl gemp-lotr-server test -Dtest=SearchBotTest#cutOffPlayoutsVsFullPlayouts -Dbenchmark=true
     */
    @Test
    public void cutOffPlayoutsVsFullPlayouts() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("benchmark"), "benchmark: run by hand, see method docs");
        long think = Long.getLong("thinkMillis", 1000);
        int games = Integer.getInteger("games", 10);
        int workers = Math.max(1, Runtime.getRuntime().availableProcessors() / 2); // the two bots think in turn
        String[][] matchups = {{"fotr_block", FOTR_ARAGORN, FOTR_GANDALF}, {"war_block", BR_MOUTH, BR_SARUMAN}};
        for (String[] m : matchups) {
            int cutOffWins = 0, finished = 0;
            for (int g = 0; g < games; g++) {
                String fullName = "~full", cutName = "~cut";
                LiveGame live = g % 2 == 0
                        ? new LiveGame(m[0], fullName, m[1], cutName, m[2], 300 + g)
                        : new LiveGame(m[0], fullName, m[2], cutName, m[1], 300 + g);
                SearchBot full = new SearchBot(fullName, live.record, library, executor, workers, think, HiddenInfo.DECKLIST, 0);
                SearchBot cut = new SearchBot(cutName, live.record, library, executor, workers, think, HiddenInfo.DECKLIST, 2);
                String winner = play(live, full, cut, () -> {
                });
                if (winner != null) finished++;
                if (cutName.equals(winner)) cutOffWins++;
            }
            System.out.printf("%s: cut-off playouts won %d of %d games vs full playouts (%d finished, %d ms/decision)%n",
                    m[0], cutOffWins, games, finished, think);
        }
    }
}
