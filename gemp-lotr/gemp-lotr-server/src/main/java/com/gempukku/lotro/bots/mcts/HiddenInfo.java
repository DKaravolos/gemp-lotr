package com.gempukku.lotro.bots.mcts;

/** What the search bot may know of the cards it can't see.  Set with bot.search.hiddenInfo in gemp-lotr.properties. */
public enum HiddenInfo {
    /**
     * The bot knows the opponent's decklist, not where the cards are: each playout deals the opponent a fresh hand
     * from their hand and draw deck together, and shuffles both draw decks.
     */
    DECKLIST,
    /** The bot sees the opponent's real hand and both real deck orders.  Stronger, and a cheat. */
    EVERYTHING;

    /** Reads the property value ("decklist" or "everything"); anything else, or nothing, is DECKLIST. */
    public static HiddenInfo parse(String value) {
        return "everything".equalsIgnoreCase(value == null ? null : value.trim()) ? EVERYTHING : DECKLIST;
    }
}
