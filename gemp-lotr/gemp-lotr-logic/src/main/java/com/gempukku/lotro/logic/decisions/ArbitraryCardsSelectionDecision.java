package com.gempukku.lotro.logic.decisions;

import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.game.PhysicalCard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;

public abstract class ArbitraryCardsSelectionDecision extends AbstractAwaitingDecision {
    private final Collection<? extends PhysicalCard> _physicalCards;
    private final Collection<? extends PhysicalCard> _selectable;
    private final int _minimum;
    private final int _maximum;

    public ArbitraryCardsSelectionDecision(int id, String text, Collection<? extends PhysicalCard> physicalCards, int minimum, int maximum) {
        this(id, text, physicalCards, physicalCards, minimum, maximum);
    }

    public ArbitraryCardsSelectionDecision(int id, String text, Collection<? extends PhysicalCard> physicalCards, Collection<? extends PhysicalCard> selectable, int minimum, int maximum) {
        super(id, text, AwaitingDecisionType.ARBITRARY_CARDS);
        //Copies, in the order they were given: what is asked must not change once it has been asked.  The effects that
        // ask for cards one at a time (PutCardsFromHandOnTopOfDeck and the like) take each card chosen out of the
        // collection they asked with, and a decision that shared it would no longer say which card its "temp" IDs
        // stood for by the time its answer was written down (GameJournal), nor what it had asked.
        _physicalCards = Collections.unmodifiableList(new ArrayList<>(physicalCards));
        _selectable = selectable == physicalCards ? _physicalCards : Collections.unmodifiableList(new ArrayList<>(selectable));
        _minimum = minimum;
        _maximum = maximum;
        setParam("min", String.valueOf(minimum));
        setParam("max", String.valueOf(maximum));
        setParam("cardId", getCardIds(_physicalCards));
        setParam("blueprintId", getBlueprintIds(_physicalCards));
        setParam("selectable", getSelectable(_physicalCards, _selectable));
    }

    public ArbitraryCardsSelectionDecision(int id, String text, List<String> physicalCardIds, List<String> blueprintIds,
                                           List<String> selectable, int minimum, int maximum) {
        super(id, text, AwaitingDecisionType.ARBITRARY_CARDS);
        _physicalCards = null;
        _selectable = null;
        _minimum = minimum;
        _maximum = maximum;
        setParam("min", String.valueOf(minimum));
        setParam("max", String.valueOf(maximum));
        setParam("cardId", physicalCardIds.toArray(new String[0]));
        setParam("blueprintId", blueprintIds.toArray(new String[0]));
        setParam("selectable", selectable.toArray(new String[0]));
    }

    private String[] getSelectable(Collection<? extends PhysicalCard> physicalCards, Collection<? extends PhysicalCard> selectable) {
        String[] result = new String[physicalCards.size()];
        int index = 0;
        for (PhysicalCard physicalCard : physicalCards) {
            result[index] = String.valueOf(selectable.contains(physicalCard));
            index++;
        }
        return result;
    }

    private String[] getCardIds(Collection<? extends PhysicalCard> physicalCards) {
        String[] result = new String[physicalCards.size()];
        for (int i = 0; i < physicalCards.size(); i++)
            result[i] = "temp" + i;
        return result;
    }

    private String[] getBlueprintIds(Collection<? extends PhysicalCard> physicalCards) {
        String[] result = new String[physicalCards.size()];
        int index = 0;
        for (PhysicalCard physicalCard : physicalCards) {
            result[index] = physicalCard.getBlueprintId();
            index++;
        }
        return result;
    }

    /**
     * @return The cards on offer, in the order of the "temp" IDs the players are shown (the first is temp0).  Null if
     * this decision was rebuilt from its serialized form and so has no cards behind it.
     */
    public Collection<? extends PhysicalCard> getPhysicalCards() {
        return _physicalCards;
    }

    protected PhysicalCard getPhysicalCardByIndex(int index) {
        int i = 0;
        for (PhysicalCard physicalCard : _physicalCards) {
            if (i == index)
                return physicalCard;
            i++;
        }
        return null;
    }

    protected List<PhysicalCard> getSelectedCardsByResponse(String response) throws DecisionResultInvalidException {
        String[] cardIds;
        if (response.equals(""))
            cardIds = new String[0];
        else
            cardIds = response.split(",");

        if (cardIds.length < _minimum || cardIds.length > _maximum)
            throw new DecisionResultInvalidException();

        List<PhysicalCard> result = new LinkedList<>();
        try {
            for (String cardId : cardIds) {
                PhysicalCard card = getPhysicalCardByIndex(Integer.parseInt(cardId.substring(4)));
                if (result.contains(card) || !_selectable.contains(card))
                    throw new DecisionResultInvalidException();
                result.add(card);
            }
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            throw new DecisionResultInvalidException();
        }

        return result;
    }

    @Override
    public JSONObject toJson() {
        JSONObject obj = new JSONObject();
        obj.put("type", "ArbitraryCardsSelectionDecision");
        obj.put("id", getAwaitingDecisionId());
        obj.put("text", getText());
        obj.put("min", _minimum);
        obj.put("max", _maximum);
        obj.put("physicalCards", getDecisionParameters().get("cardId"));
        obj.put("blueprintIds", getDecisionParameters().get("blueprintId"));
        obj.put("selectable", getDecisionParameters().get("selectable"));
        return obj;
    }

    public static ArbitraryCardsSelectionDecision fromJson(JSONObject obj) {
        return new ArbitraryCardsSelectionDecision(obj.getInteger("id"), obj.getString("text"), Arrays.asList(obj.getObject("physicalCards", String[].class)),
                Arrays.asList(obj.getObject("blueprintIds", String[].class)), Arrays.asList(obj.getObject("selectable", String[].class)),
                obj.getInteger("min"), obj.getInteger("max")) {
            @Override
            public void decisionMade(String result) throws DecisionResultInvalidException {
                throw new UnsupportedOperationException("Not implemented in training context");
            }
        };
    }
}

