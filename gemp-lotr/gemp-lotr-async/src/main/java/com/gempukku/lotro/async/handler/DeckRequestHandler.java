package com.gempukku.lotro.async.handler;

import com.gempukku.lotro.async.HttpProcessingException;
import com.gempukku.lotro.async.ResponseWriter;
import com.gempukku.lotro.chat.MarkdownParser;
import com.gempukku.lotro.collection.CollectionsManager;
import com.gempukku.lotro.common.JSONDefs;
import com.gempukku.lotro.common.Side;
import com.gempukku.lotro.db.DeckDAO;
import com.gempukku.lotro.db.DeckSerialization;
import com.gempukku.lotro.draft2.SoloDraftDefinitions;
import com.gempukku.lotro.draft3.TableDraftDefinition;
import com.gempukku.lotro.draft3.TableDraftDefinitions;
import com.gempukku.lotro.draft3.timer.DraftTimer;
import com.gempukku.lotro.game.*;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.hall.GameTimer;
import com.gempukku.lotro.db.vo.League;
import com.gempukku.lotro.league.LeagueSerieInfo;
import com.gempukku.lotro.league.LeagueService;
import com.gempukku.lotro.league.SealedEventDefinition;
import com.gempukku.lotro.packs.ProductLibrary;
import com.gempukku.lotro.logic.GameUtils;
import com.gempukku.lotro.logic.vo.LotroDeck;
import com.gempukku.util.JsonUtils;
import io.netty.handler.codec.http.HttpMethod;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.QueryStringDecoder;
import io.netty.handler.codec.http.multipart.HttpPostRequestDecoder;
import org.apache.commons.lang3.StringEscapeUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

public class DeckRequestHandler extends LotroServerRequestHandler implements UriRequestHandler {
    private final DeckDAO _deckDao;
    private final SortAndFilterCards _sortAndFilterCards;
    private final LotroCardBlueprintLibrary _library;
    private final LotroFormatLibrary _formatLibrary;
    private final SoloDraftDefinitions _draftLibrary;
    private final LotroServer _lotroServer;
    private final MarkdownParser _markdownParser;
    private final TableDraftDefinitions _tableDraftDefinitions;
    private final CollectionsManager _collectionsManager;
    private final LeagueService _leagueService;
    private final ProductLibrary _productLibrary;

    private static final Logger _log = LogManager.getLogger(DeckRequestHandler.class);

    public DeckRequestHandler(Map<Type, Object> context) {
        super(context);
        _deckDao = extractObject(context, DeckDAO.class);
        _sortAndFilterCards = new SortAndFilterCards();
        _library = extractObject(context, LotroCardBlueprintLibrary.class);
        _formatLibrary = extractObject(context, LotroFormatLibrary.class);
        _lotroServer = extractObject(context, LotroServer.class);
        _draftLibrary = extractObject(context, SoloDraftDefinitions.class);
        _markdownParser = extractObject(context, MarkdownParser.class);
        _tableDraftDefinitions = extractObject(context, TableDraftDefinitions.class);
        _collectionsManager = extractObject(context, CollectionsManager.class);
        _leagueService = extractObject(context, LeagueService.class);
        _productLibrary = extractObject(context, ProductLibrary.class);
    }

    @Override
    public void handleRequest(String uri, HttpRequest request, Map<Type, Object> context, ResponseWriter responseWriter, String remoteIp) throws Exception {
        if (uri.equals("/list") && request.method() == HttpMethod.GET) {
            listDecks(request, responseWriter);
        } else if (uri.equals("/libraryList") && request.method() == HttpMethod.GET) {
            listLibraryDecks(request, responseWriter);
        } else if (uri.equals("") && request.method() == HttpMethod.GET) {
            getDeck(request, responseWriter);
        } else if (uri.equals("") && request.method() == HttpMethod.POST) {
            saveDeck(request, responseWriter);
        } else if (uri.equals("/library") && request.method() == HttpMethod.GET) {
            getLibraryDeck(request, responseWriter);
        } else if (uri.equals("/share") && request.method() == HttpMethod.GET) {
            shareDeck(request, responseWriter);
        } else if (uri.equals("/html") && request.method() == HttpMethod.GET) {
            getDeckInHtml(request, responseWriter);
        } else if (uri.equals("/libraryHtml") && request.method() == HttpMethod.GET) {
            getLibraryDeckInHtml(request, responseWriter);
        } else if (uri.equals("/draftHtml") && request.method() == HttpMethod.GET) {
            getDraftInHtml(request, responseWriter);
        } else if (uri.equals("/rename") && request.method() == HttpMethod.POST) {
            renameDeck(request, responseWriter);
        } else if (uri.equals("/delete") && request.method() == HttpMethod.POST) {
            deleteDeck(request, responseWriter);
        } else if (uri.equals("/stats") && request.method() == HttpMethod.POST) {
            getDeckStats(request, responseWriter);
        } else if (uri.equals("/formats") && request.method() == HttpMethod.POST) {
            getAllFormats(request, responseWriter);
        } else if (uri.equals("/convert") && request.method() == HttpMethod.POST) {
            convertErrata(request, responseWriter);
        } else if (uri.equals("/statsJson") && request.method() == HttpMethod.POST) {
            getDeckStatsJson(request, responseWriter);
        } else if (uri.equals("/convertJson") && request.method() == HttpMethod.POST) {
            convertErrataJson(request, responseWriter);
        }else {
            throw new HttpProcessingException(404);
        }
    }



    private void getAllFormats(HttpRequest request, ResponseWriter responseWriter) throws IOException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String includeEventsStr = getFormParameterSafely(postDecoder, "includeEvents");
            boolean includeEvents = includeEventsStr != null && includeEventsStr.equalsIgnoreCase("true");

            var data = new JSONDefs.FullFormatReadout();
            data.Formats = _formatLibrary.getAllFormats().values().stream()
                    .map(LotroFormat::Serialize)
                    .collect(Collectors.toMap(x-> x.code, x-> x));

            data.HallTimers = new ArrayList<>();
            for (var entry : GameTimer.HALL_TIMERS.entrySet()) {
                var timer = entry.getValue();
                var info = new JSONDefs.TimerInfo();
                info.code = entry.getKey();
                info.name = timer.name();
                info.minutesPerPlayer = timer.maxSecondsPerPlayer() / 60;
                info.minutesPerDecision = timer.maxSecondsPerDecision() / 60;
                info.description = timer.describeLimits();
                data.HallTimers.add(info);
            }

            if(includeEvents)
            {
                data.SealedTemplates = _formatLibrary.GetAllSealedTemplates().values().stream()
                        .map(SealedEventDefinition::Serialize)
                        .collect(Collectors.toMap(x-> x.name, x-> x));
                data.DraftTemplates = _draftLibrary.getAllSoloDrafts().values().stream()
                        .map(soloDraft -> new JSONDefs.ItemStub(soloDraft.getCode(), soloDraft.getFormat()))
                        .collect(Collectors.toMap(x-> x.code, x-> x));
                data.TableDraftTemplates = _tableDraftDefinitions.getAllTableDrafts().stream()
                        .map(tableDraftDefinition -> new JSONDefs.ItemStub(tableDraftDefinition.getCode(), tableDraftDefinition.getName()))
                        .collect(Collectors.toMap(itemStub -> itemStub.name, itemStub -> itemStub));
                data.TableDraftTimerTypes = DraftTimer.getAllTypes();
            }

            String json = JsonUtils.Serialize(data);

            responseWriter.writeJsonResponse(json);
        } finally {
            postDecoder.destroy();
        }
    }

    private void getDeckStats(HttpRequest request, ResponseWriter responseWriter) throws IOException, HttpProcessingException, CardNotFoundException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String participantId = getFormParameterSafely(postDecoder, "participantId");
            String targetFormat = getFormParameterSafely(postDecoder, "targetFormat");
            String collectionName = getFormParameterSafely(postDecoder, "collectionName");
            String contents = getFormParameterSafely(postDecoder, "deckContents");
            String leagueCode = getFormParameterSafely(postDecoder, "leagueCode");

            //check for valid access
            Player player = getResourceOwnerSafely(request, participantId);

            LotroDeck deck = _lotroServer.createDeckWithValidate("tempDeck", contents, targetFormat, "");
            if (deck == null)
                throw new HttpProcessingException(400);

            int fpCount = 0;
            int shadowCount = 0;
            for (String card : deck.getDrawDeckCards()) {
                Side side = _library.getLotroCardBlueprint(card).getSide();
                if (side == Side.SHADOW)
                    shadowCount++;
                else if (side == Side.FREE_PEOPLE)
                    fpCount++;
            }

            StringBuilder sb = new StringBuilder();
            sb.append("<b>Free People</b>: " + fpCount + ", <b>Shadow</b>: " + shadowCount + "<br/>");

            StringBuilder valid = new StringBuilder();
            StringBuilder invalid = new StringBuilder();

            LotroFormat format = validateFormat(targetFormat);
            if(format == null || targetFormat == null)
            {
                responseWriter.writeHtmlResponse("Invalid format: " + targetFormat);
                return;
            }

            // Build RTMD deck validation context if a league code was provided
            DeckValidationContext deckContext = null;
            if (leagueCode != null && !leagueCode.isEmpty()) {
                League league = _leagueService.getLeagueByType(leagueCode);
                if (league != null) {
                    deckContext = _leagueService.buildDeckValidationContext(league, player.getName());
                }
            }

            List<String> validation = format.validateDeck(deck, deckContext);
            List<String> errataValidation = null;
            if (!format.getErrataCardMap().isEmpty()) {
                LotroDeck deckWithErrata = format.applyErrata(deck);
                errataValidation = format.validateDeck(deckWithErrata, deckContext);
            }

            if (collectionName != null && !collectionName.equals("default")) {
                // Check collection
                try {
                    CardCollection collection = _collectionsManager.getPlayerCollection(player, collectionName);

                    Map<String, Integer> deckCardCounts = CollectionUtils.getTotalCardCountForDeck(deck);

                    for (Map.Entry<String, Integer> cardCount : deckCardCounts.entrySet()) {
                        String overtID = cardCount.getKey();
                        String errataID = format.applyErrata(cardCount.getKey());
                        var baseIDs = format.findBaseCards(cardCount.getKey());

                        int collectionCount = collection.getItemCount(cardCount.getKey());

                        if (!errataID.equals(overtID)) {
                            collection.getItemCount(errataID);
                        }

                        var alts = _library.getAllAlternates(cardCount.getKey());
                        if (alts != null) {
                            for (String id : alts) {
                                collectionCount += collection.getItemCount(id);
                            }
                        }

                        if (collectionCount < cardCount.getValue()) {
                            String cardName = null;
                            try {
                                cardName = GameUtils.getFullName(_library.getLotroCardBlueprint(cardCount.getKey()));
                                validation.add("You don't have the required cards in collection: " + cardName + " required " + cardCount.getValue() + ", owned " + collectionCount);
                            } catch (CardNotFoundException e) {
                                // Ignore, card player has in a collection, should not disappear
                            }
                        }
                    }
                } catch (Exception e) {
                    validation.add("You don't have cards in the required collection to play in this format");
                }
            }

            if(validation.isEmpty()) {
                valid.append("<b>" + format.getName() + "</b>: <font color='green'>Valid</font><br/>");
            }
            else if(errataValidation != null && errataValidation.isEmpty()) {
                valid.append("<b>" + format.getName() + "</b>: <font color='green'>Valid</font> <font color='yellow'>(with errata automatically applied)</font><br/>");
                String output = String.join("<br>", validation).replace("\n", "<br>");
                invalid.append("<font color='yellow'>" + output + "</font><br/>");
            }
            else {
                String output = String.join("<br>", validation).replace("\n", "<br>");
                invalid.append("<b>" + format.getName() + "</b>: <font color='red'>" + output + "</font><br/>");
            }

            sb.append(valid);
            sb.append(invalid);

            responseWriter.writeHtmlResponse(sb.toString());
        } finally {
            postDecoder.destroy();
        }
    }

    /**
     * JSON version of /stats for callers outside the deckbuilder (Red Book).  Public: no login, so it validates the
     * deck against the format only, without the collection check or a league's deck context, which need a player.
     * Same rules otherwise, including the second pass with errata applied.
     *
     * Parameters: targetFormat (format code or name; unknown names fall back to Anything Goes, as /stats does, so the
     * response names the format actually used), deckContents (ring-bearer|ring|sites|draw deck[|map]).
     */
    private void getDeckStatsJson(HttpRequest request, ResponseWriter responseWriter) throws IOException, HttpProcessingException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String targetFormat = getFormParameterSafely(postDecoder, "targetFormat");
            String contents = getFormParameterSafely(postDecoder, "deckContents");

            Map<String, Object> result = new LinkedHashMap<>();

            LotroFormat format = targetFormat == null ? null : validateFormat(targetFormat);
            if (format == null) {
                result.put("error", "Invalid format: " + targetFormat);
                responseWriter.writeJsonResponse(400, JsonUtils.Serialize(result));
                return;
            }

            LotroDeck deck = contents == null ? null : _lotroServer.createDeckWithValidate("tempDeck", contents, targetFormat, "");
            if (deck == null) {
                result.put("error", "Invalid deck contents");
                responseWriter.writeJsonResponse(400, JsonUtils.Serialize(result));
                return;
            }

            int fpCount = 0;
            int shadowCount = 0;
            for (String card : deck.getDrawDeckCards()) {
                Side side;
                try {
                    side = _library.getLotroCardBlueprint(card).getSide();
                } catch (CardNotFoundException e) {
                    result.put("error", "Unknown card: " + card);
                    responseWriter.writeJsonResponse(400, JsonUtils.Serialize(result));
                    return;
                }
                if (side == Side.SHADOW)
                    shadowCount++;
                else if (side == Side.FREE_PEOPLE)
                    fpCount++;
            }

            List<String> validation = format.validateDeck(deck, null);
            List<String> errataValidation = null;
            if (!format.getErrataCardMap().isEmpty()) {
                LotroDeck deckWithErrata = format.applyErrata(deck);
                errataValidation = format.validateDeck(deckWithErrata, null);
            }

            result.put("formatCode", format.getCode());
            result.put("formatName", format.getName());
            result.put("freePeoplesCount", fpCount);
            result.put("shadowCount", shadowCount);
            result.put("valid", validation.isEmpty());
            result.put("problems", validation);
            // Only when the format has errata: whether the deck would be valid with them applied, and what's left
            result.put("validWithErrata", errataValidation == null ? null : errataValidation.isEmpty());
            result.put("problemsWithErrata", errataValidation);

            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
        } finally {
            postDecoder.destroy();
        }
    }

    /**
     * JSON version of /convert: the deck with the target format's errata applied.  Public, no login.
     *
     * Parameters: targetFormat, deckContents (as /statsJson).
     */
    private void convertErrataJson(HttpRequest request, ResponseWriter responseWriter) throws IOException, HttpProcessingException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String targetFormat = getFormParameterSafely(postDecoder, "targetFormat");
            String contents = getFormParameterSafely(postDecoder, "deckContents");

            Map<String, Object> result = new LinkedHashMap<>();
            if (targetFormat == null || contents == null) {
                result.put("error", "targetFormat and deckContents are required");
                responseWriter.writeJsonResponse(400, JsonUtils.Serialize(result));
                return;
            }

            var format = validateFormat(targetFormat);
            var converted = format.applyErrata(DeckSerialization.buildDeckFromContents("", contents, format.getName(), ""));

            result.put("formatCode", format.getCode());
            result.put("formatName", format.getName());
            result.put("ringBearer", converted.getRingBearer());
            result.put("ring", converted.getRing());
            result.put("sites", converted.getSites());
            result.put("drawDeck", converted.getDrawDeckCards());
            result.put("map", converted.getMap());
            result.put("deckContents", DeckSerialization.buildContentsFromDeck(converted));

            responseWriter.writeJsonResponse(JsonUtils.SerializeWithNulls(result));
        } finally {
            postDecoder.destroy();
        }
    }

    private void deleteDeck(HttpRequest request, ResponseWriter responseWriter) throws IOException, HttpProcessingException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String participantId = getFormParameterSafely(postDecoder, "participantId");
            String deckName = getFormParameterSafely(postDecoder, "deckName");
            Player resourceOwner = getResourceOwnerSafely(request, participantId);

            _deckDao.deleteDeckForPlayer(resourceOwner, deckName);

            responseWriter.writeXmlResponse(null);
        } finally {
            postDecoder.destroy();
        }
    }

    private void renameDeck(HttpRequest request, ResponseWriter responseWriter) throws IOException, HttpProcessingException, ParserConfigurationException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String participantId = getFormParameterSafely(postDecoder, "participantId");
            String deckName = getFormParameterSafely(postDecoder, "deckName");
            String oldDeckName = getFormParameterSafely(postDecoder, "oldDeckName");

            Player resourceOwner = getResourceOwnerSafely(request, participantId);

            LotroDeck deck = _deckDao.renameDeck(resourceOwner, oldDeckName, deckName);
            if (deck == null)
                throw new HttpProcessingException(404);

            responseWriter.writeXmlResponse(serializeDeck(deck));
        } finally {
            postDecoder.destroy();
        }
    }

    private void saveDeck(HttpRequest request, ResponseWriter responseWriter) throws IOException, HttpProcessingException, ParserConfigurationException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String participantId = getFormParameterSafely(postDecoder, "participantId");
            String deckName = getFormParameterSafely(postDecoder, "deckName");
            String targetFormat = getFormParameterSafely(postDecoder, "targetFormat");
            String notes = getFormParameterSafely(postDecoder, "notes");
            String contents = getFormParameterSafely(postDecoder, "deckContents");

            Player resourceOwner = getResourceOwnerSafely(request, participantId);

            LotroFormat validatedFormat = validateFormat(targetFormat);

            LotroDeck lotroDeck = _lotroServer.createDeckWithValidate(deckName, contents, validatedFormat.getName(), notes);
            if (lotroDeck == null)
                throw new HttpProcessingException(400);

            // If the target format is a league code, preserve it as-is in the DB
            // so the deckbuilder can re-associate the deck with the league on load.
            // Otherwise store the validated format name (existing behavior).
            String storedFormat = resolveLeagueFormat(targetFormat) != null
                    ? targetFormat
                    : validatedFormat.getName();
            _deckDao.saveDeckForPlayer(resourceOwner, deckName, storedFormat, notes, lotroDeck);

            DocumentBuilderFactory documentBuilderFactory = DocumentBuilderFactory.newInstance();
            DocumentBuilder documentBuilder = documentBuilderFactory.newDocumentBuilder();

            Document doc = documentBuilder.newDocument();
            Element deckElem = doc.createElement("ok");
            doc.appendChild(deckElem);

            responseWriter.writeXmlResponse(doc);
        } finally {
            postDecoder.destroy();
        }
    }

    private void shareDeck(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, CardNotFoundException {
        QueryStringDecoder queryDecoder = new QueryStringDecoder(request.uri());
        String participantId = getQueryParameterSafely(queryDecoder, "participantId");
        String deckName = getQueryParameterSafely(queryDecoder, "deckName");
        Player resourceOwner = getResourceOwnerSafely(request, participantId);

        var result = LotroDeck.GenerateDeckSharingURL(deckName, resourceOwner.getName());

        responseWriter.writeHtmlResponse(result);
    }

    private void getDeckInHtml(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, CardNotFoundException {
        QueryStringDecoder queryDecoder = new QueryStringDecoder(request.uri());
        String participantId = getQueryParameterSafely(queryDecoder, "participantId");
        String deckName = getQueryParameterSafely(queryDecoder, "deckName");
        String shareCode = getQueryParameterSafely(queryDecoder, "id");

        Player resourceOwner;
        LotroDeck deck;

        if (shareCode != null)
        {
            String code;
            try {
                code = new String(Base64.getDecoder().decode(shareCode), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ex) {
                // not a share code this server made (a mistyped or cut-short link)
                throw new HttpProcessingException(400);
            }
            String[] fields = code.split("\\|");
            if(fields.length != 2)
                throw new HttpProcessingException(400);

            String user = fields[0];
            String deckName2 = fields[1];

            resourceOwner = _playerDao.getPlayer(user);
            deck = _deckDao.getDeckForPlayer(resourceOwner, deckName2);
        }
        else {
            resourceOwner = getResourceOwnerSafely(request, participantId);
            deck = _deckDao.getDeckForPlayer(resourceOwner, deckName);
        }

        if (deck == null)
            throw new HttpProcessingException(404);

        String result = convertDeckToHTML(deck, resourceOwner.getName());

        responseWriter.writeHtmlResponse(result);
    }

    private void getLibraryDeckInHtml(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, CardNotFoundException {
        QueryStringDecoder queryDecoder = new QueryStringDecoder(request.uri());
        String deckName = getQueryParameterSafely(queryDecoder, "deckName");

        LotroDeck deck = _deckDao.getDeckForPlayer(getLibrarian(), deckName);

        if (deck == null)
            throw new HttpProcessingException(404);

        String result = convertDeckToHTML(deck, null);

        responseWriter.writeHtmlResponse(result);
    }

    private void getDraftInHtml(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, CardNotFoundException {
        QueryStringDecoder queryDecoder = new QueryStringDecoder(request.uri());
        String draftCode = getQueryParameterSafely(queryDecoder, "draftCode");

        TableDraftDefinition tableDraftDefinition = _tableDraftDefinitions.getTableDraftDefinition(draftCode);

        if (tableDraftDefinition == null)
            throw new HttpProcessingException(404);

        String result = tableDraftDefinition.getHtmlInfo();

        responseWriter.writeHtmlResponse(result);
    }

    public String convertDeckToHTML(LotroDeck deck, String author) throws CardNotFoundException {

        if (deck == null)
            return null;

        StringBuilder result = new StringBuilder();
        result.append("""
<html>
    <style>
        body {
            margin:50;
        }
        
        .tooltip {
          border-bottom: 1px dotted black; /* If you want dots under the hoverable text */
          color:#0000FF;
        }
        
        .tooltip span, .tooltip title {
            display:none;
        }
        .tooltip:hover span:not(.click-disabled),.tooltip:active span:not(.click-disabled) {
            display:block;
            position:fixed;
            overflow:hidden;
            background-color: #FAEBD7;
            width:auto;
            z-index:9999;
            top:20%;
            left:350px;
        }
        /* This prevents tooltip images from automatically shrinking if they are near the window edge.*/
        .tooltip span > img {
            max-width:none !important;
            overflow:hidden;
        }
                        
    </style>
    <body>""");
        result.append("<h1>" + StringEscapeUtils.escapeHtml3(deck.getDeckName()) + "</h1>");
        result.append("<h2>Format: " + StringEscapeUtils.escapeHtml3(deck.getTargetFormat()) + "</h2>");
        if(author != null) {
            result.append("<h2>Author: " + StringEscapeUtils.escapeHtml3(author) + "</h2>");
        }
        String ringBearer = deck.getRingBearer();
        if (ringBearer != null)
            result.append("<b>Ring-bearer:</b> " + generateCardTooltip(_library.getLotroCardBlueprint(ringBearer), ringBearer) + "<br/>");
        String ring = deck.getRing();
        if (ring != null)
            result.append("<b>Ring:</b> " + generateCardTooltip(_library.getLotroCardBlueprint(ring), ring) + "<br/>");

        var format = _formatLibrary.getFormatByName(deck.getTargetFormat());
        if(format != null && format.usesMaps()) {
            String map = deck.getMap();
            if(map != null)
                result.append("<b>Map:</b> " + generateCardTooltip(_library.getLotroCardBlueprint(map), map) + "<br/>");
        }

        DefaultCardCollection deckCards = new DefaultCardCollection();
        for (String card : deck.getDrawDeckCards())
            deckCards.addItem(_library.getBaseBlueprintId(card), 1);
        for (String site : deck.getSites())
            deckCards.addItem(_library.getBaseBlueprintId(site), 1);

        result.append("<br/>");
        result.append("<b>Adventure deck:</b><br/>");
        for (CardCollection.Item item : _sortAndFilterCards.process("cardType:SITE sort:siteNumber,twilight", deckCards.getAll(), _library, _formatLibrary))
            result.append(generateCardTooltip(item) + "<br/>");

        result.append("<br/>");
        result.append("<b>Free Peoples Draw Deck:</b><br/>");
        for (CardCollection.Item item : _sortAndFilterCards.process("side:FREE_PEOPLE sort:cardType,culture,name", deckCards.getAll(), _library, _formatLibrary))
            result.append(item.getCount() + "x " + generateCardTooltip(item) + "<br/>");

        result.append("<br/>");
        result.append("<b>Shadow Draw Deck:</b><br/>");
        for (CardCollection.Item item : _sortAndFilterCards.process("side:SHADOW sort:cardType,culture,name", deckCards.getAll(), _library, _formatLibrary))
            result.append(item.getCount() + "x " + generateCardTooltip(item) + "<br/>");

        result.append("<h3>Notes</h3><br>" + _markdownParser.renderMarkdown(deck.getNotes(), true));

        result.append("</body></html>");

        return result.toString();
    }

    private String generateCardTooltip(CardCollection.Item item) throws CardNotFoundException {
        return generateCardTooltip(_library.getLotroCardBlueprint(item.getBlueprintId()), item.getBlueprintId());
    }

    private String generateCardTooltip(LotroCardBlueprint bp, String bpid) throws CardNotFoundException {
        String[] parts = bpid.split("_");
        int setnum = Integer.parseInt(parts[0]);
        String set = String.format("%02d", setnum);
        String subset = "S";
        int version = 0;
        if(setnum >= 50 && setnum <= 69) {
            setnum -= 50;
            set = String.format("%02d", setnum);
            subset = "E";
            version = 1;
        }
        else if(setnum >= 70 && setnum <= 89) {
            setnum -= 70;
            set = String.format("%02d", setnum);
            subset = "E";
            version = 1;
        }
        else if(setnum >= 100 && setnum <= 149) {
            setnum -= 100;
            set = "V" + setnum;
        }
        int cardnum = Integer.parseInt(parts[1].replace("*", "").replace("T", ""));

        String id = "LOTR-EN" + set + subset + String.format("%03d", cardnum) + "." + String.format("%01d", version);
        String result = "<span class=\"tooltip\">" + GameUtils.getFullName(bp)
                + "<span><img class=\"ttimage\" src=\"https://wiki.lotrtcgpc.net/images/" + id + "_card.jpg\" ></span></span>";

        return result;
    }

    private void getDeck(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, ParserConfigurationException {
        QueryStringDecoder queryDecoder = new QueryStringDecoder(request.uri());
        String participantId = getQueryParameterSafely(queryDecoder, "participantId");
        String deckName = getQueryParameterSafely(queryDecoder, "deckName");

        Player resourceOwner = getResourceOwnerSafely(request, participantId);

        responseWriter.writeXmlResponse(serializeDeck(resourceOwner, deckName));
    }

    private void convertErrata(HttpRequest request, ResponseWriter responseWriter) throws IOException, HttpProcessingException, ParserConfigurationException {
        HttpPostRequestDecoder postDecoder = new HttpPostRequestDecoder(request);
        try {
            String participantId = getFormParameterSafely(postDecoder, "participantId");
            Player resourceOwner = getResourceOwnerSafely(request, participantId);

            String targetFormat = getFormParameterSafely(postDecoder, "targetFormat");
            String contents = getFormParameterSafely(postDecoder, "deckContents");

            var format = validateFormat(targetFormat);
            var originalDeck = DeckSerialization.buildDeckFromContents("", contents, format.getName(), "");

            responseWriter.writeXmlResponse(serializeDeck(format.applyErrata(originalDeck)));
        } finally {
            postDecoder.destroy();
        }
    }

    private void getLibraryDeck(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, ParserConfigurationException {
        QueryStringDecoder queryDecoder = new QueryStringDecoder(request.uri());
        String deckName = getQueryParameterSafely(queryDecoder, "deckName");

        responseWriter.writeXmlResponse(serializeDeck(getLibrarian(), deckName));
    }

    private record DeckEntry(LotroFormat format, String displayFormat, String deckName, boolean isRtmd) {}

    private void listDecks(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, ParserConfigurationException {
        QueryStringDecoder queryDecoder = new QueryStringDecoder(request.uri());
        String participantId = getQueryParameterSafely(queryDecoder, "participantId");

        Player resourceOwner = getResourceOwnerSafely(request, participantId);

        List<DeckEntry> decks = GetDeckNamesAndFormats(resourceOwner);
        SortDecks(decks);

        Document doc = ConvertDeckNamesToXML(decks);
        responseWriter.writeXmlResponse(doc);
    }

    private Document ConvertDeckNamesToXML(List<DeckEntry> deckNames) throws ParserConfigurationException {
        DocumentBuilderFactory documentBuilderFactory = DocumentBuilderFactory.newInstance();
        DocumentBuilder documentBuilder = documentBuilderFactory.newDocumentBuilder();
        Document doc = documentBuilder.newDocument();
        Element decksElem = doc.createElement("decks");

        for (DeckEntry entry : deckNames) {
            Element deckElem = doc.createElement("deck");
            deckElem.setTextContent(entry.deckName);
            deckElem.setAttribute("targetFormat", entry.displayFormat);
            decksElem.appendChild(deckElem);
        }
        doc.appendChild(decksElem);
        return doc;
    }

    /**
     * Returns deck entries with resolved format info.
     * RTMD league decks get a "Race: " prefix on the display format name.
     */
    private List<DeckEntry> GetDeckNamesAndFormats(Player player)
    {
        Set<Map.Entry<String, String>> names = new HashSet(_deckDao.getPlayerDeckNames(player));

        return names.stream()
                .map(pair -> {
                    String storedFormat = pair.getKey();
                    LotroFormat format = validateFormat(storedFormat);
                    boolean rtmd = isLeagueCode(storedFormat);
                    String displayName = rtmd
                            ? "Race: " + format.getName()
                            : format.getName();
                    return new DeckEntry(format, displayName, pair.getValue(), rtmd);
                })
                .collect(Collectors.toList());
    }

    /**
     * Sorts decks by format order, then name, then deck name.
     * RTMD decks sort after non-RTMD decks within the same format order.
     */
    private void SortDecks(List<DeckEntry> decks)
    {
        decks.sort(Comparator.comparing((DeckEntry deck) -> String.format("%02d", deck.format.getOrder()))
                .thenComparing(deck -> deck.isRtmd ? 1 : 0)
                .thenComparing(deck -> deck.format.getName())
                .thenComparing(deck -> deck.deckName));
    }

    private void listLibraryDecks(HttpRequest request, ResponseWriter responseWriter) throws HttpProcessingException, ParserConfigurationException {
        List<DeckEntry> starterDecks = new ArrayList<>();
        List<DeckEntry> championshipDecks = new ArrayList<>();

        List<DeckEntry> decks = GetDeckNamesAndFormats(getLibrarian());

        for (DeckEntry entry : decks) {

            if (entry.deckName.contains("Starter"))
                starterDecks.add(entry);
            else
                championshipDecks.add(entry);
        }

        SortDecks(starterDecks);
        SortDecks(championshipDecks);

        //Keeps all the championship decks at the bottom of the list
        starterDecks.addAll(championshipDecks);

        Document doc = ConvertDeckNamesToXML(starterDecks);

        // Write the XML response
        responseWriter.writeXmlResponse(doc);
    }

    private Document serializeDeck(Player player, String deckName) throws ParserConfigurationException {
        LotroDeck deck = _deckDao.getDeckForPlayer(player, deckName);

        // If the deck's target format is an expired league code, resolve it
        // to the league's underlying format and permanently update the DB.
        if (deck != null) {
            String storedTarget = deck.getTargetFormat();
            if (storedTarget != null && isLeagueCode(storedTarget)
                    && _leagueService.getLeagueByType(storedTarget) == null) {
                // League no longer active — look it up from DB to get its format,
                // then strip the league association permanently.
                String resolvedFormat = null;
                try {
                    long code = Long.parseLong(storedTarget);
                    League expiredLeague = _leagueService.getLeagueByCode(code);
                    if (expiredLeague != null) {
                        var leagueData = expiredLeague.getLeagueData(_productLibrary, _formatLibrary, _draftLibrary);
                        var series = leagueData.getSeries();
                        if (series != null && !series.isEmpty()) {
                            resolvedFormat = series.getFirst().getFormat().getName();
                        }
                    }
                } catch (Exception ex) {
                    _log.warn("Failed to resolve expired league code '{}': {}", storedTarget, ex.getMessage());
                }

                if (resolvedFormat == null) {
                    resolvedFormat = _formatLibrary.getFormatByName("Anything Goes").getName();
                }

                deck.setTargetFormat(resolvedFormat);
                _deckDao.saveDeckForPlayer(player, deckName, resolvedFormat, deck.getNotes(), deck);
            }
        }

        return serializeDeck(deck);
    }

    /**
     * Returns true if the string looks like a league code (all digits / unix timestamp).
     * Format codes and names are always alphabetic/underscore, so this is unambiguous.
     */
    private boolean isLeagueCode(String value) {
        if (value == null || value.isEmpty())
            return false;
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i)))
                return false;
        }
        return true;
    }

    private LotroFormat validateFormat(String name)
    {
        // Try by format code first
        LotroFormat validatedFormat = _formatLibrary.getFormat(name);

        // Try by format name
        if (validatedFormat == null) {
            try {
                validatedFormat = _formatLibrary.getFormatByName(name);
            } catch (Exception ignored) {}
        }

        // Try as a league code
        if (validatedFormat == null) {
            validatedFormat = resolveLeagueFormat(name);
        }

        // Fall back to Anything Goes
        if (validatedFormat == null) {
            validatedFormat = _formatLibrary.getFormatByName("Anything Goes");
        }

        return validatedFormat;
    }

    /**
     * Attempts to resolve a string as a league code and return the format
     * from that league's current serie. Returns null if not a valid league code.
     */
    private LotroFormat resolveLeagueFormat(String leagueCode) {
        if (leagueCode == null || leagueCode.isEmpty())
            return null;

        League league = _leagueService.getLeagueByType(leagueCode);
        if (league == null)
            return null;

        var leagueData = league.getLeagueData(_productLibrary, _formatLibrary, _draftLibrary);
        var series = leagueData.getSeries();
        if (series == null || series.isEmpty())
            return null;

        // Use the first serie's format (RTMD leagues typically have one serie)
        return series.getFirst().getFormat();
    }

    private Document serializeDeck(LotroDeck deck) throws ParserConfigurationException {
        DocumentBuilderFactory documentBuilderFactory = DocumentBuilderFactory.newInstance();
        DocumentBuilder documentBuilder = documentBuilderFactory.newDocumentBuilder();

        Document doc = documentBuilder.newDocument();
        Element deckElem = doc.createElement("deck");
        doc.appendChild(deckElem);

        if (deck == null)
            return doc;

        String storedTarget = deck.getTargetFormat();
        LotroFormat validatedFormat = validateFormat(storedTarget);

        Element targetFormat = doc.createElement("targetFormat");
        targetFormat.setAttribute("formatName", validatedFormat.getName());
        targetFormat.setAttribute("formatCode", validatedFormat.getCode());

        // If the stored target is a league code, include it so the client
        // can re-associate the deck with the league in the deckbuilder.
        League associatedLeague = _leagueService.getLeagueByType(storedTarget);
        if (associatedLeague != null) {
            targetFormat.setAttribute("leagueCode", storedTarget);
        }

        deckElem.appendChild(targetFormat);

        Element notes = doc.createElement("notes");
        notes.setTextContent(deck.getNotes());
        deckElem.appendChild(notes);

        if (deck.getRingBearer() != null) {
            Element ringBearer = doc.createElement("ringBearer");
            ringBearer.setAttribute("blueprintId", deck.getRingBearer());
            deckElem.appendChild(ringBearer);
        }

        if (deck.getRing() != null) {
            Element ring = doc.createElement("ring");
            ring.setAttribute("blueprintId", deck.getRing());
            deckElem.appendChild(ring);
        }

        if (deck.getMap() != null) {
            Element map = doc.createElement("map");
            map.setAttribute("blueprintId", deck.getMap());
            deckElem.appendChild(map);
        }

        for (CardItem cardItem : _sortAndFilterCards.process("sort:siteNumber,twilight", createCardItems(deck.getSites()), _library, _formatLibrary)) {
            Element site = doc.createElement("site");
            site.setAttribute("blueprintId", cardItem.getBlueprintId());
            deckElem.appendChild(site);
        }

        for (CardItem cardItem : _sortAndFilterCards.process("sort:cardType,culture,name", createCardItems(deck.getDrawDeckCards()), _library, _formatLibrary)) {
            Element card = doc.createElement("card");
            String side;
            try {
                side = _library.getLotroCardBlueprint(cardItem.getBlueprintId()).getSide().toString();
            } catch (CardNotFoundException e) {
                side = "FREE_PEOPLE";
            }
            catch (NullPointerException e) {
                _log.debug("Non-sided card?? " + cardItem.getBlueprintId());
                side = "FREE_PEOPLE";
            }
            card.setAttribute("side", side);
            card.setAttribute("blueprintId", cardItem.getBlueprintId());
            deckElem.appendChild(card);
        }

        return doc;
    }

    private List<CardItem> createCardItems(List<String> blueprintIds) {
        List<CardItem> cardItems = new LinkedList<>();
        for (String blueprintId : blueprintIds)
            cardItems.add(new BasicCardItem(blueprintId));

        return cardItems;
    }
}
