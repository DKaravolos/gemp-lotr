package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.game.LotroFormat;
import com.gempukku.lotro.logic.vo.LotroDeck;

import java.util.*;

/**
 * Everything needed to rebuild a game from its start: format, decks, the seed of its {@link SeededGameRandom}, and
 * what happened since, in order.  The live game appends to it; bots take snapshots of it from their own threads.
 */
public class GameRecord {
    /** Something that steers the game: an accepted answer, or a change to a player's auto-pass settings. */
    public sealed interface Event permits Answer, AutoPass {
    }

    /** An accepted answer, as {@link StableAnswers#toStable} wrote it. */
    public record Answer(String playerId, String answer) implements Event {
    }

    /** Auto-pass settings change which decisions the game asks at all, so they are replayed too. */
    public record AutoPass(String playerId, Set<Phase> phases) implements Event {
    }

    private final LotroFormat format;
    private final Map<String, LotroDeck> decks;
    private final long seed;
    private final List<Event> events = new ArrayList<>();
    private final Map<String, Set<Phase>> autoPassNow = new HashMap<>();

    public GameRecord(LotroFormat format, Map<String, LotroDeck> decks, long seed) {
        this.format = format;
        // Card ids are handed out in the order the game walks this map, so the live game and every rebuilt one
        // must be given this same map (LotroGameMediator does).
        this.decks = Collections.unmodifiableMap(new LinkedHashMap<>(decks));
        this.seed = seed;
    }

    public LotroFormat getFormat() {
        return format;
    }

    public Map<String, LotroDeck> getDecks() {
        return decks;
    }

    public long getSeed() {
        return seed;
    }

    /** Adds an event.  An auto-pass setting the player already has is left out: clients send it again and again. */
    public synchronized void add(Event event) {
        if (event instanceof AutoPass autoPass && autoPass.phases().equals(autoPassNow.put(autoPass.playerId(), autoPass.phases())))
            return;
        events.add(event);
    }

    public synchronized List<Event> snapshot() {
        return List.copyOf(events);
    }
}
