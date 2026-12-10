package com.gempukku.lotro.bots;

import com.gempukku.lotro.bots.random.RandomLearningBot;
import com.gempukku.lotro.bots.rl.LearningStep;
import com.gempukku.lotro.bots.rl.ReplayBuffer;
import com.gempukku.lotro.bots.council.Belief;
import com.gempukku.lotro.bots.council.CouncilBot;
import com.gempukku.lotro.bots.council.CouncilJudge;
import com.gempukku.lotro.bots.rl.fotrstarters.FotrStarterBot;
import com.gempukku.lotro.bots.simulation.GameCopier;
import com.gempukku.lotro.bots.rl.fotrstarters.FotrStartersLearningStepsPersistence;
import com.gempukku.lotro.bots.rl.fotrstarters.FotrStartersRLGameStateFeatures;
import com.gempukku.lotro.bots.rl.fotrstarters.models.ModelIO;
import com.gempukku.lotro.bots.rl.fotrstarters.models.ModelRegistry;
import com.gempukku.lotro.bots.rl.fotrstarters.models.Trainer;
import com.gempukku.lotro.bots.rl.fotrstarters.CardFeatures;
import com.gempukku.lotro.bots.rl.fotrstarters.models.arbitrarycards.CardFromDiscardTrainer;
import com.gempukku.lotro.bots.rl.fotrstarters.models.arbitrarycards.StartingFellowshipTrainer;
import com.gempukku.lotro.bots.rl.fotrstarters.models.assignment.FpAssignmentTrainer;
import com.gempukku.lotro.bots.rl.fotrstarters.models.assignment.ShadowAssignmentTrainer;
import com.gempukku.lotro.bots.rl.fotrstarters.models.cardaction.*;
import com.gempukku.lotro.bots.rl.fotrstarters.models.cardselection.*;
import com.gempukku.lotro.bots.rl.fotrstarters.models.integerchoice.BurdenTrainer;
import com.gempukku.lotro.bots.rl.fotrstarters.models.multiplechoice.AnotherMoveTrainer;
import com.gempukku.lotro.bots.rl.fotrstarters.models.multiplechoice.GoFirstTrainer;
import com.gempukku.lotro.bots.rl.fotrstarters.models.multiplechoice.MulliganTrainer;
import com.gempukku.lotro.bots.simulation.FotrStartersSimulation;
import com.gempukku.lotro.bots.simulation.SimpleBatchSimulationRunner;
import com.gempukku.lotro.bots.simulation.SimulationRunner;
import com.gempukku.lotro.bots.simulation.SimulationStats;
import com.gempukku.lotro.common.AppConfig;
import com.gempukku.lotro.common.DateUtils;
import com.gempukku.lotro.db.DeckSerialization;
import com.gempukku.lotro.db.LoginInvalidException;
import com.gempukku.lotro.db.PlayerDAO;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.LotroFormat;
import com.gempukku.lotro.game.formats.LotroFormatLibrary;
import com.gempukku.lotro.logic.vo.LotroDeck;
import smile.classification.SoftClassifier;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * The bots people play on the server: ~bot, which plays any deck, and the starter bots offered per format.
 * <p>
 * By default they are the FotR starters bot on the models shipped in bot-models/, read relative to the working
 * directory. What else they can be is set in docker/.env (BOT_MODELS, BOT_NOTES, BOT_COUNCIL and the rest: each is
 * a property of the same name in lower case with dots, in gemp-lotr.properties); see {@link #setting}. With
 * {@code BOT_MODELS=<model directory>} they are instead the bot BotVsBot calls
 * {@code general@<model directory>}: FotrStarterBot with its extensions on, on that directory's models, read through
 * {@link ModelDirectory} exactly as the harness reads them, markers and all.
 * A directory that is missing a required model, or does not exist, stops the server at startup rather than playing a
 * bot that answers every decision of that kind with the fallback.
 * <p>
 * Only one model directory per process: EffectProbe's value model and copier are process-wide (see ModelDirectory).
 */
public class BotService {
    private static final boolean START_SIMULATIONS_AT_STARTUP = false;
    private static final boolean LOAD_MODELS_FROM_FILES = true;

    /** The setting (BOT_MODELS) naming a model directory to play instead of bot-models/; see the class comment. */
    public static final String MODELS_PROPERTY = "bot.models";

    /**
     * The setting (BOT_COUNCIL) naming a council's judge file (bot-models/council-race.json): with it, every bot
     * seated is a CouncilBot around the bot that would have been seated, and tries its answers on copies of the game
     * before it gives one. bot.council.cards (BOT_COUNCIL_CARDS) names the file of cards decks usually hold, from
     * which it supposes what it cannot see (otherwise council-usual-cards.json beside the judge, if there is one).
     * bot.council.options (BOT_COUNCIL_OPTIONS) is CouncilBot.Options as BotVsBot writes them after a kind's "?",
     * {@code millis=1500&side=fp}: millis is how long it may think over one decision (1500 unless given; a table
     * gives a bot five seconds). bot.council.transcript (BOT_COUNCIL_TRANSCRIPT) names a file to which every
     * decision it thinks over is added in words: the answers tried, what each advocate made of them and which was
     * taken.
     */
    public static final String COUNCIL_PROPERTY = "bot.council";

    /**
     * The setting (BOT_NOTES) naming a notes file (bot-models/council-notes.json): with it, every bot seated answers
     * from a council's notes on cards where they have a view (NotesBot), which costs nothing at the table: a table
     * lookup a decision. With bot.council as well, the council sits around that bot and plays its copies with it.
     */
    public static final String NOTES_PROPERTY = "bot.notes";

    /**
     * A setting of the bots, or null when it is not set: the system property of that name if there is one (a test,
     * or -D on a command line), otherwise the property of that name in gemp-lotr.properties, each of which is an
     * environment variable (bot.council is BOT_COUNCIL), so that a server is set up in docker/.env alone.
     */
    static String setting(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank())
            value = AppConfig.getProperty(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** A setting as a person changing it knows it: its environment variable and its property. */
    private static String named(String name) {
        return name.toUpperCase().replace('.', '_') + " (" + name + ")";
    }

    public static final String GENERAL_BOT_NAME = "~bot";

    private final LotroCardBlueprintLibrary library;
    private final LotroFormatLibrary formatLibrary;
    private final PlayerDAO playerDAO;

    private final Random random = new Random();
    private final Map<String, List<BotWithDeck>> formatBotsMap = new HashMap<>();

    private final ReplayBuffer replayBuffer = new ReplayBuffer(100_000);
    private final ModelRegistry modelRegistry;
    /** The BOT_MODELS directory the bots play from, or null for the shipped bot-models/. */
    private final Path modelDirectory;
    /** What BOT_COUNCIL asks for, or null: the bots answer alone. */
    private final Council council;
    /** What BOT_NOTES names, or null: the bots answer without notes. */
    private final com.gempukku.lotro.bots.council.Notes notes;

    private record Council(CouncilJudge judge, GameCopier copier, Belief belief, CouncilBot.Options options) {
    }

    public BotService(LotroCardBlueprintLibrary library, LotroFormatLibrary formatLibrary, PlayerDAO playerDAO) {
        this(library, formatLibrary, playerDAO, configuredModelDirectory());
    }

    /** {@code modelDirectory} as BOT_MODELS would give it; null plays the shipped bot-models/. */
    public BotService(LotroCardBlueprintLibrary library, LotroFormatLibrary formatLibrary, PlayerDAO playerDAO,
                      Path modelDirectory) {
        this.library = library;
        CardFeatures.init(library);
        this.formatLibrary = formatLibrary;
        this.playerDAO = playerDAO;
        this.modelDirectory = modelDirectory;
        // before the bots are made: each holds the registry it was given
        this.modelRegistry = modelDirectory == null ? new ModelRegistry() : loadModelDirectory(library, formatLibrary,
                modelDirectory);

        this.notes = configuredNotes();
        this.council = configuredCouncil(library, formatLibrary);

        fillBotParticipantList();


        if (modelDirectory != null) {
            System.out.println("Bot decision models ready, from " + modelDirectory.toAbsolutePath());
        } else if (START_SIMULATIONS_AT_STARTUP) {
            runSelfPlayTrainingLoop(5, 10000);
        } else {
            System.out.println("Loading bot models");

            List<Trainer> trainers = allTrainers();

            FotrStartersLearningStepsPersistence persistence = new FotrStartersLearningStepsPersistence();

            for (Trainer trainer : trainers) {
                if (LOAD_MODELS_FROM_FILES) {
                    // Load trained models
                    SoftClassifier<double[]> model = ModelIO.loadModel(trainer.getClass());
                    modelRegistry.registerModel(trainer.getClass(), model);
                } else {
                    // Train models on last simulation steps
                    List<LearningStep> steps = persistence.load(trainer);
                    SoftClassifier<double[]> model = trainer.train(steps);
                    modelRegistry.registerModel(trainer.getClass(), model);
                    ModelIO.saveModel(trainer.getClass(), model);
                }
            }

            System.out.println("Bot decision models ready");
        }
    }

    private static Path configuredModelDirectory() {
        String dir = setting(MODELS_PROPERTY);
        return dir == null ? null : Path.of(dir);
    }

    private static ModelRegistry loadModelDirectory(LotroCardBlueprintLibrary library, LotroFormatLibrary formatLibrary,
                                                    Path dir) {
        if (!Files.isDirectory(dir))
            throw new IllegalStateException(named(MODELS_PROPERTY) + "=" + dir + ": no such directory");
        System.out.println("Loading bot models from " + dir.toAbsolutePath());
        // Without this the skirmish probe has no copier and gives every option zeros, and a set-3 directory reads
        // zeros where card abilities go: the bot plays, just not the bot the directory was measured as.
        ModelDirectory.prepare(library, formatLibrary, AppConfig.getCardsPath());
        ModelRegistry registry;
        try {
            registry = ModelDirectory.load(dir);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot load bot models from " + dir.toAbsolutePath(), e);
        }
        System.out.println("Bot models: feature set " + registry.getFeatureVersion() + ", "
                + registry.getRegisteredTrainerTypes().size() + " models"
                + (registry.isAnyPhaseFirst() ? ", any-phase-first" : "")
                + (registry.isAnyPhaseRich() ? ", any-phase-rich" : "")
                + (registry.isSkirmishProbe() ? ", skirmish-probe" : "")
                + (registry.isReconcilePlain() ? ", reconcile-plain" : "")
                + (registry.isPassByMass() ? ", pass-by-mass" : "")
                + (registry.isNoSkirmishRule() ? ", no-skirmish-rule" : "")
                + (registry.isNumberBid() ? ", number-bid" : "")
                + (registry.getAssignProbe().isEmpty() ? "" : ", assign-probe " + registry.getAssignProbe())
                + (registry.getProbeContexts().isEmpty() ? "" : ", probe-contexts " + registry.getProbeContexts()
                + " length " + registry.getProbeLength()));
        return registry;
    }

    /**
     * A bot named {@code name}: the FotR starters bot on bot-models/, or with BOT_MODELS what BotVsBot's
     * general@ kind builds, extensions on.
     */
    private BotPlayer newBot(String name) {
        BotPlayer bot = notedBot(name);
        if (council == null)
            return bot;
        return new CouncilBot(bot, council.judge(), council.copier(), this::notedBot, council.belief(), council.options());
    }

    /** The plain bot, answering from the notes BOT_NOTES names where they have a view. */
    private BotPlayer notedBot(String name) {
        FotrStarterBot bot = plainBot(name);
        return notes == null ? bot : new com.gempukku.lotro.bots.council.NotesBot(bot, notes,
                Integer.getInteger("notes.least", 5), Double.parseDouble(System.getProperty("notes.worth", "0")));
    }

    private static com.gempukku.lotro.bots.council.Notes configuredNotes() {
        String file = setting(NOTES_PROPERTY);
        if (file == null)
            return null;
        Path notesFile = Path.of(file);
        if (!Files.isRegularFile(notesFile))
            throw new IllegalStateException(named(NOTES_PROPERTY) + "=" + notesFile + ": no such file");
        System.out.println("Bots answer from notes: " + notesFile.toAbsolutePath());
        return com.gempukku.lotro.bots.council.Notes.load(notesFile);
    }

    private static Council configuredCouncil(LotroCardBlueprintLibrary library, LotroFormatLibrary formatLibrary) {
        String file = setting(COUNCIL_PROPERTY);
        if (file == null)
            return null;
        Path judgeFile = Path.of(file);
        if (!Files.isRegularFile(judgeFile))
            throw new IllegalStateException(named(COUNCIL_PROPERTY) + "=" + judgeFile + ": no such file");
        String cards = setting(COUNCIL_PROPERTY + ".cards");
        Path cardsFile = cards == null ? judgeFile.resolveSibling("council-usual-cards.json") : Path.of(cards);
        if (cards != null && !Files.isRegularFile(cardsFile))
            throw new IllegalStateException(named(COUNCIL_PROPERTY + ".cards") + "=" + cardsFile + ": no such file");
        // without the file it supposes hidden cards from what its opponent has shown in the game alone
        Belief belief = Files.isRegularFile(cardsFile) ? Belief.Seen.fromFile(library, cardsFile)
                : new Belief.Seen(library, Map.of());
        CouncilBot.Options options = CouncilBot.Options.DEFAULT.with(councilOptions(setting(COUNCIL_PROPERTY + ".options")));
        if (options.millis() == 0)
            options = options.with(Map.of("millis", "1500"));
        String transcript = setting(COUNCIL_PROPERTY + ".transcript");
        if (transcript != null)
            writeTranscriptTo(Path.of(transcript));
        System.out.println("Bots sit as a council: judge " + judgeFile.toAbsolutePath() + ", usual cards "
                + (Files.isRegularFile(cardsFile) ? cardsFile.toAbsolutePath() : "none") + ", " + options);
        return new Council(CouncilJudge.load(judgeFile), new GameCopier(library, formatLibrary), belief, options);
    }

    /**
     * bot.council.options as CouncilBot.Options.with takes them: {@code name=value} pairs with &amp; or spaces
     * between. A name that is not one of the options stops the server at startup, as a file that is not there
     * does: misspelt, it would otherwise be a council that quietly plays as if nothing had been asked.
     */
    static Map<String, String> councilOptions(String text) {
        Map<String, String> options = new LinkedHashMap<>();
        if (text == null)
            return options;
        Set<String> known = new TreeSet<>();
        for (java.lang.reflect.RecordComponent component : CouncilBot.Options.class.getRecordComponents())
            known.add(component.getName());
        for (String pair : text.trim().split("[&\\s]+")) {
            int equals = pair.indexOf('=');
            String name = equals < 0 ? pair : pair.substring(0, equals);
            if (equals < 0 || !known.contains(name))
                throw new IllegalStateException(named(COUNCIL_PROPERTY + ".options") + "=" + text + ": \"" + pair
                        + "\" is not name=value with a name among " + known);
            options.put(name, pair.substring(equals + 1));
        }
        return options;
    }

    /** Every sitting of a council bot, written out for a person to read (CouncilBot.transcript), added to a file. */
    private static void writeTranscriptTo(Path file) {
        try {
            java.io.PrintWriter out = new java.io.PrintWriter(Files.newBufferedWriter(file, java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND), true);
            CouncilBot.transcript = text -> {
                synchronized (out) {
                    out.println(java.time.LocalTime.now().withNano(0) + "  " + text);
                }
            };
        } catch (IOException e) {
            throw new UncheckedIOException(named(COUNCIL_PROPERTY + ".transcript") + "=" + file, e);
        }
    }

    private FotrStarterBot plainBot(String name) {
        if (modelDirectory == null)
            return new FotrStarterBot(new FotrStartersRLGameStateFeatures(), name, modelRegistry, null);
        return new FotrStarterBot(new FotrStartersRLGameStateFeatures(), name, modelRegistry, null, 0.0, true);
    }

    /**
     * Models only the extended bot uses, trained by BotTrain --bot general. Kept out of {@link #allTrainers()},
     * which is what the server loads, so the shipped bot-models/ stays a complete set without them.
     */
    public static List<Trainer> extendedTrainers() {
        List<Trainer> trainers = new ArrayList<>(allTrainers());
        trainers.add(new AnyPhaseCardActionTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.arbitrarycards.CardFromDeckTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.arbitrarycards.PlayAsIfFromHandTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.arbitrarycards.HandDiscardPickTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.multiplechoice.GenericChoiceTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.cardselection.ReconcileChoiceTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.cardselection.ExertChoiceTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.integerchoice.NumberChoiceTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.cardselection.SkirmishOrderChoiceTrainer());
        trainers.add(new com.gempukku.lotro.bots.rl.fotrstarters.models.cardselection.CharacterChoiceTrainer());
        return trainers;
    }

    /** Every decision model the bot uses, one per .model file in bot-models/. */
    public static List<Trainer> allTrainers() {
        return List.of(
                new GoFirstTrainer(),
                new MulliganTrainer(),
                new AnotherMoveTrainer(),
                new BurdenTrainer(),
                new ReconcileTrainer(),
                new SanctuaryTrainer(),
                new ArcheryWoundTrainer(),
                new AttachItemTrainer(),
                new SkirmishOrderTrainer(),
                new HealTrainer(),
                new DiscardFromHandTrainer(),
                new ExertTrainer(),
                new DiscardFromPlayTrainer(),
                new PlayFromHandTrainer(),
                new FallBackCardSelectionTrainer(),
                new CardFromDiscardTrainer(),
                new StartingFellowshipTrainer(),
                new FellowshipCardActionAnswerer.FellowshipPlayCardTrainer(),
                new FellowshipCardActionAnswerer.FellowshipUseCardTrainer(),
                new FellowshipCardActionAnswerer.FellowshipHealTrainer(),
                new FellowshipCardActionAnswerer.FellowshipTransferTrainer(),
                new ShadowCardActionAnswerer.ShadowPlayCardTrainer(),
                new ShadowCardActionAnswerer.ShadowUseCardTrainer(),
                new ManeuverCardActionAnswerer.ManeuverPlayCardTrainer(),
                new ManeuverCardActionAnswerer.ManeuverUseCardTrainer(),
                new SkirmishFpCardActionAnswerer.SkirmishFpPlayCardTrainer(),
                new SkirmishFpCardActionAnswerer.SkirmishFpUseCardTrainer(),
                new SkirmishShadowCardActionAnswerer.SkirmishShadowPlayCardTrainer(),
                new SkirmishShadowCardActionAnswerer.SkirmishShadowUseCardTrainer(),
                new RegroupCardActionAnswerer.RegroupPlayCardTrainer(),
                new OptionalResponsesCardActionTrainer(),
                new ShadowAssignmentTrainer(),
                new FpAssignmentTrainer()
        );
    }

    /**
     * Gemp's bot, to answer for a scenario's opponent seat by whatever name that seat has (see ScenarioBot).  The
     * same models as the bot of an ordinary game.
     */
    public ScenarioBot scenarioBot() {
        return new ScenarioBot(modelRegistry);
    }

    private void startFotrStartersSimulation(BotPlayer b1, BotPlayer b2, int games) {
        System.out.println(games + " games simulation started");
        SimulationRunner simulationRunner = new SimpleBatchSimulationRunner(
                new FotrStartersSimulation(library, formatLibrary), b1, b2, games);

        ZonedDateTime start = DateUtils.Now();
        SimulationStats simulationStats = simulationRunner.run();
        System.out.println(DateUtils.HumanDuration(Duration.between(DateUtils.Now(), start).abs()));

        System.out.println(simulationStats);
    }

    private void runSelfPlayTrainingLoop(int generations, int gamesPerGeneration) {
        System.out.println("Starting self-play training loop for " + generations + " generations");

        FotrStartersLearningStepsPersistence persistence = new FotrStartersLearningStepsPersistence();

        replayBuffer.addListener(10_000, buffer -> {
            persistence.save(buffer.sampleBatch(buffer.size()));
            replayBuffer.clear();
        });

        for (int generation = 0; generation <= generations; generation++) {
            System.out.println("=== Generation " + generation + " ===");

            // Step 1: Run simulations with current model
            if (generation == 0) {
                startFotrStartersSimulation(
                        new RandomLearningBot(new FotrStartersRLGameStateFeatures(), "~randomBot1", replayBuffer),
                        new RandomLearningBot(new FotrStartersRLGameStateFeatures(), "~randomBot2", replayBuffer),
                        1000);
            } else {
                startFotrStartersSimulation(
                        new FotrStarterBot(new FotrStartersRLGameStateFeatures(), "~trainBot" + generation, modelRegistry, replayBuffer),
                        new RandomLearningBot(new FotrStartersRLGameStateFeatures(), "~randomBot", replayBuffer),
                        gamesPerGeneration / 5
                );
                startFotrStartersSimulation(
                        new FotrStarterBot(new FotrStartersRLGameStateFeatures(), "~trainBotOne" + generation, modelRegistry, replayBuffer),
                        new FotrStarterBot(new FotrStartersRLGameStateFeatures(), "~trainBotTwo" + generation, modelRegistry, replayBuffer),
                        gamesPerGeneration * 4 / 5
                );
            }

            // Step 2: Save data
            persistence.save(replayBuffer.sampleBatch(replayBuffer.size()));
            replayBuffer.clear();

            // Step 3: Aggregate all historical data and retrain
            List<Trainer> trainers = allTrainers();

            ZonedDateTime start = DateUtils.Now();
            for (Trainer trainer : trainers) {
                List<LearningStep> steps = persistence.load(trainer);
                SoftClassifier<double[]> model = trainer.train(steps);
                modelRegistry.registerModel(trainer.getClass(), model);
                ModelIO.saveModel(trainer.getClass(), model);
            }
            System.out.println("Training " + DateUtils.HumanDuration(Duration.between(DateUtils.Now(), start).abs()));
        }

        System.out.println("Self-play training loop complete.");
    }

    public BotWithDeck getBotParticipant(LotroFormat lotroFormat) {
        List<BotWithDeck> botList = formatBotsMap.get(lotroFormat.getCode());
        if (botList == null || botList.isEmpty()) {
            return null;
        }
        BotWithDeck bot = botList.get(random.nextInt(botList.size()));
        // The listed bots are shared by every game they play, and FotrStarterBot keeps loop-detection state across
        // decisions; BotVsBot, whose numbers a model directory comes with, plays every game with a fresh one.
        // A council bot counts the decisions it has thought over in its game.
        if (modelDirectory != null || council != null)
            return new BotWithDeck(newBot(bot.getBotPlayer().getName()), bot.getLotroDeck());
        return bot;
    }

    public boolean hasBotParticipant(LotroFormat format) {
        return formatBotsMap.containsKey(format.getCode());
    }


    public BotWithDeck getBotForDeck(LotroDeck deck) {
        // TODO something better than making starter bot play anything
        return new BotWithDeck(newBot(GENERAL_BOT_NAME), deck);
    }

    private void fillBotParticipantList() {
        List<BotWithDeck> fotrBots = new ArrayList<>();
        String aragornBotName = "~AragornBot";
        LotroDeck aragornStarter = DeckSerialization.buildDeckFromContents("Aragorn Starter",
                "1_290|1_2|1_320,1_327,1_340,1_346,1_349,1_351,1_355,1_358,1_361|1_365,1_365,1_92,1_94,1_94,1_97," +
                        "1_97,1_101,1_104,1_104,1_106,1_107,1_107,1_296,1_296,1_299,1_299,1_51,1_108,1_108,1_110,1_110,1_309," +
                        "1_311,1_116,1_116,1_116,1_117,1_117,1_117,1_121,1_121,1_121,1_133,1_133,1_141,1_141,1_145,1_150," +
                        "1_150,1_150,1_150,1_151,1_151,1_151,1_152,1_152,1_152,1_152,1_153,1_153,1_153,1_153,1_154,1_154," +
                        "1_154,1_157,1_157,1_158,1_158", "fotr_block", "Aragorn Starter");
        fotrBots.add(new BotWithDeck(newBot(aragornBotName), aragornStarter));

        String gandalfBotName = "~GandalfBot";
        LotroDeck gandalfStarter = DeckSerialization.buildDeckFromContents("Gandalf Starter",
                "1_290|1_2|1_326,1_331,1_337,1_345,1_349,1_350,1_353,1_359,1_360|1_70,1_97,1_286,1_286,1_286,1_37," +
                        "1_37,1_364,1_364,1_12,1_12,1_296,1_296,1_299,1_76,1_76,1_76,1_51,1_51,1_78,1_78,1_78,1_78,1_304," +
                        "1_304,1_84,1_312,1_26,1_26,1_86,1_168,1_168,1_168,1_176,1_176,1_176,1_176,1_177,1_178,1_178,1_178" +
                        ",1_178,1_179,1_179,1_179,1_180,1_180,1_180,1_180,1_181,1_181,1_181,1_187,1_187,1_187,1_191," +
                        "1_191,1_191,1_196,1_196", "fotr_block", "Gandalf Starter");
        fotrBots.add(new BotWithDeck(newBot(gandalfBotName), gandalfStarter));

        try {
            playerDAO.registerBot(GENERAL_BOT_NAME);

            playerDAO.registerBot(aragornBotName);
            playerDAO.registerBot(gandalfBotName);

            formatBotsMap.put("fotr_block", fotrBots);
        } catch (LoginInvalidException e) {
            throw new IllegalStateException("Wrong bot name - must start with ~ character.");
        }
    }

    public class BotWithDeck {
        private BotPlayer botPlayer;
        private LotroDeck lotroDeck;

        public BotWithDeck(BotPlayer botPlayer, LotroDeck lotroDeck) {
            this.botPlayer = botPlayer;
            this.lotroDeck = lotroDeck;
        }

        public BotPlayer getBotPlayer() {
            return botPlayer;
        }

        public LotroDeck getLotroDeck() {
            return lotroDeck;
        }
    }
}
