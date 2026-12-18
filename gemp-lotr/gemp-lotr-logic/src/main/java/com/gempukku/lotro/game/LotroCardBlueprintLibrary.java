package com.gempukku.lotro.game;

import com.gempukku.lotro.cards.build.InvalidCardDefinitionException;
import com.gempukku.lotro.cards.build.LotroCardBlueprintBuilder;
import com.gempukku.lotro.common.AppConfig;
import com.gempukku.lotro.common.BlueprintUtils;
import com.gempukku.lotro.common.JSONDefs;
import com.gempukku.lotro.common.Names;
import com.gempukku.lotro.game.packs.DefaultSetDefinition;
import com.gempukku.lotro.game.packs.SetDefinition;
import com.gempukku.lotro.logic.GameUtils;
import com.gempukku.util.JsonUtils;
import org.apache.commons.io.IOUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hjson.JsonValue;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

public class LotroCardBlueprintLibrary {
    private static final Logger logger = LogManager.getLogger(LotroCardBlueprintLibrary.class);

    /**
     * Set number of the "Future Prizes" placeholder cards: a promised prize whose card does not exist yet is handed
     * out as {@code 404_<placeholderId>}.  Every id in the set renders as the single base card {@link #PLACEHOLDER_BASE_ID}
     * with the promise's label as its title (see {@link #registerPlaceholder}).
     */
    public static final String PLACEHOLDER_SET = "404";
    public static final String PLACEHOLDER_BASE_ID = PLACEHOLDER_SET + "_0";
    public static final String PLACEHOLDER_TITLE = "Future Prize";

    private final Map<String, LotroCardBlueprint> _blueprints = new HashMap<>();
    // Registered placeholder titles and the proxies built for them.  Kept apart from _blueprints so that reloading
    // the card definitions does not forget them.
    private final Map<String, String> _placeholderTitles = new ConcurrentHashMap<>();
    private final Map<String, LotroCardBlueprint> _placeholderBlueprints = new ConcurrentHashMap<>();
    private final Map<String, String> _blueprintMapping = new HashMap<>();
    private final Map<String, Set<String>> _fullBlueprintMapping = new HashMap<>();
    private final Map<String, SetDefinition> _allSets = new LinkedHashMap<>();

    private final LotroCardBlueprintBuilder cardBlueprintBuilder = new LotroCardBlueprintBuilder();

    private final Semaphore collectionReady = new Semaphore(1);
    private final File _cardPath;
    private final File _mappingsPath;
    private final File _setDefsPath;
    private final File _raritiesFolder;

    // Whoever asked to hear when the cards are read again: the server's own services, not part of the library.
    // transient so that a walk of what the library holds (the bots' GameCopier, which leaves the transient fields of
    // this code's classes alone) does not go on through them into the whole server.
    private final transient Set<Runnable> refreshCallbacks = new HashSet<>();

    public LotroCardBlueprintLibrary() {
        this(AppConfig.getCardsPath(), AppConfig.getMappingsPath(), AppConfig.getSetDefinitionsPath(), AppConfig.getResourceFile("rarities"));
    }

    public LotroCardBlueprintLibrary(File cardsPath, File mappingsPath, File setDefinitionPath, File raritiesFolder) {
        _cardPath = cardsPath;
        _mappingsPath = mappingsPath;
        _setDefsPath = setDefinitionPath;
        _raritiesFolder = raritiesFolder;
        logger.info("Locking blueprint library in constructor");
        //This will be released after the library has been init'd; until then all functional uses should block
        collectionReady.acquireUninterruptibly();
        logger.info("Unlocking blueprint library in constructor");

        loadSets();
        loadMappings();
        try {
            loadCards(_cardPath, true);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        finally {
            collectionReady.release();
        }
    }

    public boolean subscribeToRefreshes(Runnable callback) {
        return refreshCallbacks.add(callback);
    }

    public boolean unsubscribeFromRefreshes(Runnable callback) {
        return refreshCallbacks.remove(callback);
    }

    public Map<String, SetDefinition> getSetDefinitions() {
        return Collections.unmodifiableMap(_allSets);
    }

    public Map<String, String> getAllMappings() {
        return Collections.unmodifiableMap(_blueprintMapping);
    }

    public Map<String, Set<String>> getFullMappings() {
        return Collections.unmodifiableMap(_fullBlueprintMapping);
    }

    public void reloadAllDefinitions() {
        reloadSets();
        reloadMappings();
        reloadCards();
        errataMappings = null;
        getErrata();

        for (var callback : refreshCallbacks) {
            callback.run();
        }
    }

    private void reloadSets() {
        try {
            collectionReady.acquire();
            loadSets();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        finally {
            collectionReady.release();
        }
    }

    private void reloadMappings() {
        try {
            collectionReady.acquire();
            loadMappings();
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        finally {
            collectionReady.release();
        }
    }

    private void reloadCards() {
        try {
            collectionReady.acquire();
            // placeholder proxies wrap the base placeholder card, which is about to be replaced
            _placeholderBlueprints.clear();
            loadCards(_cardPath, false);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        finally {
            collectionReady.release();
        }
	}

    private void loadSets() {
        try {
            final InputStreamReader reader = new InputStreamReader(new FileInputStream(_setDefsPath), StandardCharsets.UTF_8);
            try {
                var setDefs = JsonUtils.ConvertArray(reader, JSONDefs.Set.class);

                for (JSONDefs.Set def : setDefs) {
                    if (def == null)
                        continue;

                    var set = new DefaultSetDefinition(def);
                    readSetRarityFile(set, set.getSetId(), def.rarityFile);
                    _allSets.put(set.getSetId(), set);
                }

            } finally {
                IOUtils.closeQuietly(reader);
            }
        } catch (IOException exp) {
            throw new RuntimeException("Unable to read card rarities: " + exp);
        } catch (Exception exp) {
            throw new RuntimeException("Unable to parse setConfig.hjson file: " + exp);
        }
    }

    private void loadMappings() {
        try {
            try (BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(new FileInputStream(_mappingsPath), StandardCharsets.UTF_8))) {
                String line;

                _blueprintMapping.clear();
                _fullBlueprintMapping.clear();

                while ((line = bufferedReader.readLine()) != null) {
                    if (!line.startsWith("#")) {
                        String[] split = line.split(",");
                        _blueprintMapping.put(split[0], split[1]);
                        addAlternatives(split[0], split[1]);
                    }
                }
            }
        } catch (IOException exp) {
            throw new RuntimeException("Problem loading blueprintMapping.txt", exp);
        }
    }

    private void loadCards(File path, boolean initial) throws Exception {
        if (path.isFile()) {
            loadCardsFromFile(path, initial);
        } else if (path.isDirectory()) {
            for (File file : path.listFiles()) {
                loadCards(file, initial);
            }
        }
    }

    public static Map<String, LotroCardBlueprint> loadCardsFromFile(LotroCardBlueprintBuilder cardBlueprintBuilder, InputStream inputStream) throws Exception {
        Map<String, LotroCardBlueprint> result = new HashMap<>();
        JSONParser parser = new JSONParser();
        try (Reader reader = new InputStreamReader(inputStream, StandardCharsets.UTF_8)) {
            //This will read both json and hjson, producing standard json
            String json = JsonValue.readHjson(reader).toString();
            final JSONObject cardsFile = (JSONObject) parser.parse(json);
            final Set<Map.Entry<String, JSONObject>> cardsInFile = cardsFile.entrySet();
            for (Map.Entry<String, JSONObject> cardEntry : cardsInFile) {
                String blueprintId = cardEntry.getKey();
                final JSONObject cardDefinition = cardEntry.getValue();
                try {
                    final var lotroCardBlueprint = cardBlueprintBuilder.buildFromJson(blueprintId, cardDefinition);
                    result.put(blueprintId, lotroCardBlueprint);
                } catch (InvalidCardDefinitionException exp) {
                    logger.error("Unable to load card " + blueprintId, exp);
                }
            }
        }
        return result;
    }

    private void loadCardsFromFile(File file, boolean validateNew) throws Exception {
        if (!JsonUtils.IsValidHjsonFile(file))
            return;

        try {
            Map<String, LotroCardBlueprint> loadedCards = loadCardsFromFile(cardBlueprintBuilder, new FileInputStream(file));
            for (Map.Entry<String, LotroCardBlueprint> cardBlueprintEntry : loadedCards.entrySet()) {
                String blueprintId = cardBlueprintEntry.getKey();
                if (validateNew && _blueprints.containsKey(blueprintId))
                    logger.error(blueprintId + " from " +
                            file.getAbsolutePath() + " - Replacing existing card definition!");
                _blueprints.put(blueprintId, cardBlueprintEntry.getValue());
            }
        } catch (FileNotFoundException exp) {
            logger.error("Failed to find file " + file.getAbsolutePath(), exp);
            throw exp;
        } catch (IOException exp) {
            logger.error("Error while loading file " + file.getAbsolutePath(), exp);
            throw exp;
        } catch (ParseException exp) {
            logger.error("Failed to parse file " + file.getAbsolutePath(), exp);
            throw exp;
        } catch (Exception exp) {
            logger.error("Unexpected error while parsing file " + file.getAbsolutePath(), exp);
            throw exp;
        }
        logger.debug("Loaded JSON card file " + file.getName());
    }

    public String getBaseBlueprintId(String blueprintId) {
        blueprintId = BlueprintUtils.stripModifiers(blueprintId);
        String base = _blueprintMapping.get(blueprintId);
        if (base != null)
            return base;
        return blueprintId;
    }

    private void addAlternatives(String newBlueprint, String existingBlueprint) {
        Set<String> existingAlternates = _fullBlueprintMapping.get(existingBlueprint);
        if (existingAlternates != null) {
            for (String existingAlternate : existingAlternates) {
                addAlternative(newBlueprint, existingAlternate);
                addAlternative(existingAlternate, newBlueprint);
            }
        }
        addAlternative(newBlueprint, existingBlueprint);
        addAlternative(existingBlueprint, newBlueprint);
    }

    private void addAlternative(String from, String to) {
        Set<String> list = _fullBlueprintMapping.get(from);
        if (list == null) {
            list = new HashSet<>();
            _fullBlueprintMapping.put(from, list);
        }
        list.add(to);
    }

    public Map<String, LotroCardBlueprint> getBaseCards() {
        try {
            collectionReady.acquire();
            var data = Collections.unmodifiableMap(_blueprints);
            collectionReady.release();
            return data;
        } catch (InterruptedException exp) {
            throw new RuntimeException("LotroCardBlueprintLibrary.getBaseCard() interrupted: ", exp);
        }
    }

    public Set<String> getAllAlternates(String blueprintId) {
        try {
            collectionReady.acquire();
            var data = _fullBlueprintMapping.get(blueprintId);
            collectionReady.release();
            return data;
        } catch (InterruptedException exp) {
            throw new RuntimeException("LotroCardBlueprintLibrary.getAllAlternates() interrupted: ", exp);
        }
    }

    public String getErrataSet(String setNum) {
        return String.valueOf(getErrataSet(Integer.parseInt(setNum)));
    }

    public int getErrataSet(int setNum) {
        if(setNum > 19)
            return setNum;

        return setNum + 50;
    }

    public String getErrataBase(String setNum) {
        return String.valueOf(getErrataBase(Integer.parseInt(setNum)));
    }

    public int getErrataBase(int setNum) {
        if(setNum > 69 || setNum < 50)
            return setNum;

        return setNum - 50;
    }

    private Map<String, JSONDefs.ErrataInfo> errataMappings = null;

    public Map<String, JSONDefs.ErrataInfo> getErrata() {
        try {
            if (errataMappings == null) {
                collectionReady.acquire();
                errataMappings = new HashMap<>();
                for (String id : _blueprints.keySet()) {
                    var parts = id.split("_");
                    int setID = Integer.parseInt(parts[0]);
                    String cardID = parts[1];
                    JSONDefs.ErrataInfo card = null;
                    String base;
                    if (setID >= 50 && setID <= 69) {
                        base = "" + (setID - 50) + "_" + cardID;
                    } else if (setID >= 70 && setID <= 89) {
                        base = "" + (setID - 70) + "_" + cardID;
                    } else if (setID >= 150 && setID <= 199) {
                        base = "" + (setID - 50) + "_" + cardID;
                    } else
                        continue;

                    if (errataMappings.containsKey(base)) {
                        card = errataMappings.get(base);
                    } else {
                        var basecard = _blueprints.get(base);

                        //This should only really happen when errata IDs are made
                        //that do not line up with their official counterparts, such
                        //as when making multiple errata candidates.
                        if (basecard == null)
                            continue;
                        card = new JSONDefs.ErrataInfo();
                        card.BaseID = base;
                        card.Name = GameUtils.getFullName(basecard);
                        card.LinkText = GameUtils.getDeluxeCardLink(id, basecard);
                        card.ErrataIDs = new HashMap<>();
                        errataMappings.put(base, card);

                    }

                    card.addPCErrata(id);
                }

                collectionReady.release();
            }
            return errataMappings;
        } catch (InterruptedException exp) {
            throw new RuntimeException("LotroCardBlueprintLibrary.getErrata() interrupted: ", exp);
        }
    }

    public boolean hasAlternateInSet(String blueprintId, String setNo) {
        try {
            collectionReady.acquire();
            var alternatives = _fullBlueprintMapping.get(blueprintId);
            collectionReady.release();

            if (alternatives != null)
                for (String alternative : alternatives)
                    if (alternative.startsWith(setNo + "_"))
                        return true;

            return false;
        } catch (InterruptedException exp) {
            throw new RuntimeException("LotroCardBlueprintLibrary.hasAlternateInSet() interrupted: ", exp);
        }
    }

    public LotroCardBlueprint getLotroCardBlueprint(String blueprintId) throws CardNotFoundException {
        blueprintId = BlueprintUtils.stripModifiers(blueprintId);
        LotroCardBlueprint bp = null;

        try {
            collectionReady.acquire();
            if (_blueprints.containsKey(blueprintId)) {
                bp = _blueprints.get(blueprintId);
            }

            if(bp == null) {
                if(_blueprintMapping.containsKey(blueprintId)) {
                    bp = _blueprints.get(_blueprintMapping.get(blueprintId));
                }
                else if (isPlaceholderId(blueprintId)) {
                    bp = getPlaceholderBlueprint(blueprintId);
                }
                else {
                    collectionReady.release();
                    throw new CardNotFoundException(blueprintId);
                }

            }

            collectionReady.release();

            if(bp == null)
                throw new CardNotFoundException(blueprintId + " was somehow null");

            return bp;
        } catch (InterruptedException exp) {
            throw new RuntimeException("LotroCardBlueprintLibrary.getLotroCardBlueprint() interrupted: ", exp);
        }
    }

    /**
     * @return true for any id of the placeholder set ({@code 404_N}), whether or not it is registered
     */
    public static boolean isPlaceholderId(String blueprintId) {
        if (blueprintId == null)
            return false;
        String[] parts = BlueprintUtils.stripModifiers(blueprintId).split("_");
        return parts.length == 2 && PLACEHOLDER_SET.equals(parts[0]) && !parts[1].isEmpty()
                && parts[1].chars().allMatch(Character::isDigit);
    }

    /**
     * Gives a placeholder id a title: from now on {@code getLotroCardBlueprint(blueprintId)} returns a card that
     * renders like {@link #PLACEHOLDER_BASE_ID} but is called {@code title}.  Registrations survive a reload of the
     * card definitions.  Re-registering an id replaces its title.
     */
    public void registerPlaceholder(String blueprintId, String title) {
        if (!isPlaceholderId(blueprintId))
            throw new IllegalArgumentException("Not a placeholder blueprint id: " + blueprintId);
        String id = BlueprintUtils.stripModifiers(blueprintId);
        _placeholderTitles.put(id, (title == null || title.isBlank()) ? PLACEHOLDER_TITLE : title.trim());
        _placeholderBlueprints.remove(id);
    }

    /**
     * Forgets a placeholder's title.  The id keeps resolving, as a plain "Future Prize", so that a resolved (or
     * forgotten) placeholder still held somewhere still renders.
     */
    public void unregisterPlaceholder(String blueprintId) {
        if (blueprintId == null)
            return;
        String id = BlueprintUtils.stripModifiers(blueprintId);
        _placeholderTitles.remove(id);
        _placeholderBlueprints.remove(id);
    }

    /**
     * @return the registered placeholder ids and their titles
     */
    public Map<String, String> getRegisteredPlaceholders() {
        return Collections.unmodifiableMap(_placeholderTitles);
    }

    /**
     * Builds (and caches) the blueprint for a placeholder id: a proxy over the base placeholder card that reports
     * the id and the registered title.  Must be called with the collection lock held.
     */
    private LotroCardBlueprint getPlaceholderBlueprint(String blueprintId) {
        LotroCardBlueprint cached = _placeholderBlueprints.get(blueprintId);
        if (cached != null)
            return cached;

        final LotroCardBlueprint base = _blueprints.get(PLACEHOLDER_BASE_ID);
        if (base == null) {
            logger.error("Placeholder base card " + PLACEHOLDER_BASE_ID + " is not defined; cannot render " + blueprintId);
            return null;
        }
        if (PLACEHOLDER_BASE_ID.equals(blueprintId))
            return base;

        final String title = _placeholderTitles.getOrDefault(blueprintId, PLACEHOLDER_TITLE);
        final String sanitizedTitle = Names.SanitizeName(title);
        final String id = blueprintId;

        LotroCardBlueprint proxy = (LotroCardBlueprint) Proxy.newProxyInstance(
                LotroCardBlueprint.class.getClassLoader(),
                new Class<?>[]{LotroCardBlueprint.class},
                (self, method, args) -> {
                    switch (method.getName()) {
                        case "getId":
                            return id;
                        case "getTitle":
                        case "getFullName":
                            return title;
                        case "getSanitizedTitle":
                        case "getSanitizedFullName":
                            return sanitizedTitle;
                        case "getParent":
                            return base;
                        case "setId":
                            return null;
                        case "equals":
                            return self == args[0];
                        case "hashCode":
                            return System.identityHashCode(self);
                        case "toString":
                            return "Placeholder[" + id + ": " + title + "]";
                        default:
                            try {
                                return method.invoke(base, args);
                            } catch (InvocationTargetException exp) {
                                throw exp.getCause();
                            }
                    }
                });
        _placeholderBlueprints.put(blueprintId, proxy);
        return proxy;
    }

//    private LotroCardBlueprint findJavaBlueprint(String blueprintId) throws CardNotFoundException {
//        if (_blueprintMapping.containsKey(blueprintId))
//            return getLotroCardBlueprint(_blueprintMapping.get(blueprintId));
//
//        String[] blueprintParts = blueprintId.split("_");
//
//        String setNumber = blueprintParts[0];
//        String cardNumber = blueprintParts[1];
//
//        for (String packageName : _packageNames) {
//            LotroCardBlueprint blueprint;
//            try {
//                blueprint = tryLoadingFromPackage(packageName, setNumber, cardNumber);
//            } catch (IllegalAccessException | InstantiationException | NoSuchMethodException e) {
//                throw new CardNotFoundException(blueprintId);
//            }
//            if (blueprint != null)
//                return blueprint;
//        }
//
//        throw new CardNotFoundException(blueprintId);
//    }

//    private LotroCardBlueprint tryLoadingFromPackage(String packageName, String setNumber, String cardNumber) throws IllegalAccessException, InstantiationException, NoSuchMethodException {
//        try {
//            Class clazz = Class.forName("com.gempukku.lotro.cards.set" + setNumber + packageName + ".Card" + setNumber + "_" + normalizeId(cardNumber));
//            return (LotroCardBlueprint) clazz.getDeclaredConstructor().newInstance();
//        } catch (ClassNotFoundException | InvocationTargetException e) {
//            // Ignore
//            return null;
//        }
//    }

    private String normalizeId(String blueprintPart) {
        int id = Integer.parseInt(blueprintPart);
        if (id < 10)
            return "00" + id;
        else if (id < 100)
            return "0" + id;
        else
            return String.valueOf(id);
    }

    private void determineNeedsLoadingFlag(JSONObject setDefinition, Set<String> flags) {
        Boolean needsLoading = (Boolean) setDefinition.get("needsLoading");
        if (needsLoading == null)
            needsLoading = true;
        if (needsLoading)
            flags.add("needsLoading");
    }

    private void determineMerchantableFlag(JSONObject setDefinition, Set<String> flags) {
        Boolean merchantable = (Boolean) setDefinition.get("merchantable");
        if (merchantable == null)
            merchantable = true;
        if (merchantable)
            flags.add("merchantable");
    }

    private void determineOriginalSetFlag(JSONObject setDefinition, Set<String> flags) {
        Boolean originalSet = (Boolean) setDefinition.get("originalSet");
        if (originalSet == null)
            originalSet = true;
        if (originalSet)
            flags.add("originalSet");
    }

    private void readSetRarityFile(DefaultSetDefinition rarity, String setNo, String rarityFile) throws IOException {
        BufferedReader bufferedReader = new BufferedReader(new InputStreamReader(new FileInputStream(new File(_raritiesFolder, rarityFile)), StandardCharsets.UTF_8));
        try {
            String line;

            while ((line = bufferedReader.readLine()) != null) {
                String blueprintId = setNo + "_" + line.substring(setNo.length() + 1);
                if (line.endsWith("T")) {
                    if (!line.startsWith(setNo))
                        throw new IllegalStateException("Seems the rarity is for some other set");
                    rarity.addTengwarCard(blueprintId);
                } else {
                    if (!line.startsWith(setNo))
                        throw new IllegalStateException("Seems the rarity is for some other set");
                    String cardRarity = line.substring(setNo.length(), setNo.length() + 1);
                    rarity.addCard(blueprintId, cardRarity);
                }
            }
        } finally {
            IOUtils.closeQuietly(bufferedReader);
        }
    }
}
