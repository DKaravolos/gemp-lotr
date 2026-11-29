package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.common.Zone;
import com.gempukku.lotro.game.GameRandom;
import com.gempukku.lotro.game.PhysicalCard;

import java.util.*;

/**
 * Every shuffle and random pick decided by a seed, so that a game rebuilt from the same seed and the same answers
 * reaches the same state.  The engine hands cards over in an order that can differ between runs, so cards are
 * sorted by card id (which does not differ) before the seeded shuffle.
 * <p>
 * A playout calls {@link #reseed} once it has caught up with the real game, so that its future is not the real one.
 */
public class SeededGameRandom implements GameRandom {
    private Random random;

    public SeededGameRandom(long seed) {
        random = new Random(seed);
    }

    public void reseed(long seed) {
        random = new Random(seed);
    }

    @Override
    public void shuffleDeck(String playerId, List<? extends PhysicalCard> deck) {
        deck.sort(Comparator.comparingInt(PhysicalCard::getCardId));
        Collections.shuffle(deck, random);
    }

    @Override
    public List<PhysicalCard> pickCards(String playerId, Zone zone, Collection<? extends PhysicalCard> cards, int count) {
        List<PhysicalCard> list = new ArrayList<>(cards);
        list.sort(Comparator.comparingInt(PhysicalCard::getCardId));
        Collections.shuffle(list, random);
        return new LinkedList<>(list.subList(0, Math.min(count, list.size())));
    }

    @Override
    public void shufflePlayers(List<String> players) {
        Collections.sort(players);
        Collections.shuffle(players, random);
    }
}
