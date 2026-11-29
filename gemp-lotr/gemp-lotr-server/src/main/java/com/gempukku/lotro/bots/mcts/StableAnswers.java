package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.logic.decisions.ArbitraryCardsSelectionDecision;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Answers in a form that means the same thing in a rebuilt game.  Most answers already do (card ids, indexes into
 * lists the engine builds in a fixed order).  ARBITRARY_CARDS answers don't: "tempN" is a position in a list whose
 * order can differ between runs, so they are written as the chosen cards' real ids instead.
 */
public final class StableAnswers {
    private StableAnswers() {
    }

    /**
     * The ids of the cards an ARBITRARY_CARDS decision offers, in "tempN" order, or null for other decisions.
     * Take them before the decision is answered: a card that changes zone gets a new id.
     */
    public static List<Integer> offeredIds(AwaitingDecision decision) {
        if (!(decision instanceof ArbitraryCardsSelectionDecision cards))
            return null;
        return cards.getOfferedCards().stream().map(PhysicalCard::getCardId).toList();
    }

    /** For a decision that hasn't been answered yet. */
    public static String toStable(AwaitingDecision decision, String answer) {
        return toStable(offeredIds(decision), answer);
    }

    /** @param offeredIds what {@link #offeredIds} gave before the decision was answered */
    public static String toStable(List<Integer> offeredIds, String answer) {
        if (offeredIds == null || answer == null || answer.isEmpty())
            return answer;
        return Arrays.stream(answer.split(","))
                .map(temp -> String.valueOf(offeredIds.get(Integer.parseInt(temp.substring("temp".length())))))
                .collect(Collectors.joining(","));
    }

    public static String fromStable(AwaitingDecision decision, String stable) {
        if (!(decision instanceof ArbitraryCardsSelectionDecision cards) || stable == null || stable.isEmpty())
            return stable;
        List<PhysicalCard> offered = cards.getOfferedCards();
        List<String> temps = new ArrayList<>();
        for (String cardId : stable.split(",")) {
            for (int i = 0; i < offered.size(); i++) {
                if (String.valueOf(offered.get(i).getCardId()).equals(cardId))
                    temps.add("temp" + i);
            }
        }
        return String.join(",", temps);
    }
}
