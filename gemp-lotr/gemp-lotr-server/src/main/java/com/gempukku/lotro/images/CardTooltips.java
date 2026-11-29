package com.gempukku.lotro.images;

/**
 * A card's name in a page of the server's own (a deck's list, a draft's description), showing the card's picture when
 * the mouse is over it: the pages' stylesheets draw {@code .tooltip} and {@code .ttimage}.
 */
public final class CardTooltips {
    private CardTooltips() {
    }

    /**
     * @param label       what the card is called on the page, already safe to write into HTML
     * @param blueprintId the card
     * @return the label, with the card's picture behind it when it has one (CardImages)
     */
    public static String html(String label, String blueprintId) {
        return html(label, blueprintId, CardImages.standard());
    }

    public static String html(String label, String blueprintId, CardImages images) {
        String image = images.imageUrl(blueprintId);
        if (image == null)
            return "<span class=\"tooltip\">" + label + "</span>";
        return "<span class=\"tooltip\">" + label
                + "<span><img class=\"ttimage\" src=\"" + image.replace("\"", "%22") + "\" ></span></span>";
    }
}
