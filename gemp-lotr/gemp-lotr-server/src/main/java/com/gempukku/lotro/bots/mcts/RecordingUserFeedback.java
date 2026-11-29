package com.gempukku.lotro.bots.mcts;

import com.gempukku.lotro.game.DefaultUserFeedback;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The live game's feedback, writing every accepted answer, the human's and the bot's, into the game's record. */
public class RecordingUserFeedback extends DefaultUserFeedback {
    private final GameRecord record;
    /** Offered card ids per player, taken before the answer is applied (cards that move get new ids). */
    private final Map<String, List<Integer>> offeredIds = new HashMap<>();

    public RecordingUserFeedback(GameRecord record) {
        this.record = record;
    }

    @Override
    public void participantDecided(String playerId) {
        // Called just before the answer is given to the decision, while it is still pending.
        AwaitingDecision pending = getAwaitingDecision(playerId);
        if (pending != null)
            offeredIds.put(playerId, StableAnswers.offeredIds(pending));
        super.participantDecided(playerId);
    }

    @Override
    public void decisionAccepted(String playerId, AwaitingDecision decision, String answer) {
        record.add(new GameRecord.Answer(playerId, StableAnswers.toStable(offeredIds.remove(playerId), answer)));
        super.decisionAccepted(playerId, decision, answer);
    }
}
