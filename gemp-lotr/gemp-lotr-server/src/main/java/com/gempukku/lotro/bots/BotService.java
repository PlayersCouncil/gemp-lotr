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
 * How each plays is its {@link BotProfile}: set in code, a bot at a time, the model weights it plays on among the
 * rest. Two sets of weights are read at start. The ones that come with the game (bot-models/snaga, read relative
 * to the working directory) are always there, and Snaga, ~bot and the starter bots play on them as the FotR
 * starters bot. The other is a set from outside the repository, which the profiles that name it play on as what
 * BotVsBot calls {@code general@<model directory>} (FotrStarterBot with its extensions on, read through
 * {@link ModelDirectory} exactly as the harness reads them, markers and all); a machine that has not got it seats
 * those bots on the shipped weights by the profile they had there ({@link #externalModelDirectory},
 * {@link BotProfile#on}).
 * <p>
 * Two things are the server's and not the bot's, and are set in docker/.env (each a property of the same name in
 * lower case with dots in gemp-lotr.properties; see {@link #setting}): BOT_MODELS, the folder of that set where it
 * is not in its usual place, and BOT_COUNCIL_TRANSCRIPT, a file a council's decisions are written out to.
 * A set that is missing a required model, or a BOT_MODELS folder that does not exist, stops the server at startup
 * rather than playing a bot that answers every decision of that kind with the fallback.
 * <p>
 * Only one set from outside per process: EffectProbe's value model and copier are process-wide (see
 * ModelDirectory). The shipped models use neither.
 */
public class BotService {
    private static final boolean START_SIMULATIONS_AT_STARTUP = false;
    private static final boolean LOAD_MODELS_FROM_FILES = true;

    /** The setting (BOT_MODELS) naming the folder of the set of models from outside; see {@link #externalModelDirectory}. */
    public static final String MODELS_PROPERTY = "bot.models";

    /**
     * The longest a bot that thinks takes over an answer at a table: when it is up it gives the best answer it has
     * so far (CouncilBot.answerWithin). Past this the table itself steps in: LotroGameMediator has a bot that has
     * still not answered after BOT_DECISION_SECONDS lose the game, so that nothing runs away.
     */
    public static final int ANSWERS_WITHIN_MILLIS = 5000;

    /**
     * The setting (BOT_COUNCIL_TRANSCRIPT) naming a file to which every decision a council thinks over is added in
     * words: the answers tried, what each advocate made of them and which was taken.
     */
    public static final String TRANSCRIPT_PROPERTY = "bot.council.transcript";

    /**
     * The folder the notes and the council's judge are read from: bot-models/bot-notes (BotFiles.notes), unless
     * -Dbot.files names another (a test is not started where a server is).
     */
    private static Path botFile(String name) {
        return BotFiles.notes(name);
    }

    /**
     * A setting of the bots, or null when it is not set: the system property of that name if there is one (a test,
     * or -D on a command line), otherwise the property of that name in gemp-lotr.properties, each of which is an
     * environment variable (bot.models is BOT_MODELS), so that a server is set up in docker/.env alone.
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
    /** The models that come with the game (bot-models/snaga): every bot whose profile names no other set plays on them. */
    private final ModelRegistry modelRegistry;
    /**
     * The set of models from outside the repository that the profiles naming one play on, and where it was read
     * from; both null on a machine that has not got it, where those bots play by {@link BotProfile#without}.
     */
    private final ModelRegistry externalModels;
    private final Path externalDirectory;
    /** What a council needs, read when the first bot that sits as one is seated ({@link #council()}). */
    private Council council;
    /** The notes, read when the first bot that plays from them is seated ({@link #notes()}). */
    private com.gempukku.lotro.bots.council.Notes notes;
    /** The profiles' bots that have an account. */
    private final Set<String> registered = new HashSet<>();

    private record Council(CouncilJudge judge, GameCopier copier, Belief belief) {
    }

    public BotService(LotroCardBlueprintLibrary library, LotroFormatLibrary formatLibrary, PlayerDAO playerDAO) {
        this(library, formatLibrary, playerDAO, externalModelDirectory());
    }

    /**
     * {@code externalDirectory}: the set of models from outside the repository ({@link #externalModelDirectory}),
     * or null for a server that has none. The shipped models are read either way.
     */
    public BotService(LotroCardBlueprintLibrary library, LotroFormatLibrary formatLibrary, PlayerDAO playerDAO,
                      Path externalDirectory) {
        this.library = library;
        CardFeatures.init(library);
        this.formatLibrary = formatLibrary;
        this.playerDAO = playerDAO;
        this.externalDirectory = externalDirectory;
        // before the bots are made: each holds the registry it was given
        this.modelRegistry = new ModelRegistry();
        this.externalModels = externalDirectory == null ? null : loadModelDirectory(library, formatLibrary, externalDirectory);
        if (externalDirectory != null)
            System.out.println("Bot decision models ready, from " + externalDirectory.toAbsolutePath());

        fillBotParticipantList();


        if (START_SIMULATIONS_AT_STARTUP) {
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

    /**
     * Where the set of models is that the profiles naming one play on, or null on a machine that has not got it.
     * BOT_MODELS names the folder, and one named has to be there. Unnamed, it is looked for under the name the
     * profiles give it among the sets from outside ({@link BotFiles#EXTERNAL_MODELS}); not being there is no
     * fault, the set does not come with the game, and those bots then play as they did on the shipped models.
     */
    public static Path externalModelDirectory() {
        String dir = setting(MODELS_PROPERTY);
        if (dir != null)
            return Path.of(dir);
        String set = BotProfile.externalSet();
        if (set == null)
            return null;
        Path usual = BotFiles.EXTERNAL_MODELS.resolve(set);
        if (Files.isDirectory(usual))
            return usual;
        System.out.println("Bot models " + usual.toAbsolutePath() + " are not there: the bots profiled on " + set
                + " play on the shipped models, as they did before they had it");
        return null;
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
     * A bot named {@code name}, made as its {@link BotProfile} says: the FotR starters bot on bot-models/snaga (or with
     * BOT_MODELS what BotVsBot's general@ kind builds, extensions on), then the notes, then the council.
     */
    private BotPlayer newBot(String name) {
        return seated(name, BotProfile.of(name));
    }

    /** Whether this server has the set of models from outside that some profiles name. */
    public boolean hasExternalModels() {
        return externalModels != null;
    }

    /**
     * A bot of that name playing by that profile, made as every bot at a table is. For the harness (BotVsBot's
     * server@ kind), so that what is measured there is what the server seats.
     */
    public BotPlayer seated(String name, BotProfile asProfiled) {
        BotProfile profile = asProfiled.on(externalModels != null);
        BotPlayer bot = notedBot(name, profile);
        if (profile.council() != null) {
            CouncilBot.Options options = CouncilBot.Options.DEFAULT.with(councilOptions(profile.council()));
            if (options.millis() == 0) // what it thinks for of its own accord; ANSWERS_WITHIN_MILLIS is the most it takes
                options = options.with(Map.of("millis", "1500"));
            Council council = council();
            bot = new CouncilBot(bot, council.judge(), council.copier(), policy -> notedBot(policy, profile), council.belief(), options)
                    .answerWithin(ANSWERS_WITHIN_MILLIS);
        }
        // outside the council, as a rule: the site's action is taken whatever a council makes of it (it finds the
        // first site's companion worth about nothing and takes it half the time)
        if (profile.sites() != null)
            bot = new com.gempukku.lotro.bots.shape.SiteUse(bot, pairs(profile.sites()));
        // outermost: the rule answers the mulligan whatever a council would make of it (it judges an opening
        // before a card is played, which is noise)
        return profile.mulligans() ? new com.gempukku.lotro.bots.shape.Mulligan(bot, Map.of()) : bot;
    }

    /**
     * The plain bot as {@code profile} has it without a council, which is also what plays a council's copies:
     * answering from the notes if it has them, and not taking an action the game marks as doing nothing if it
     * heeds (Ketura, 2026-12-10). The heeding is outermost: neither the models nor the notes read the mark, and
     * the notes, which know a card and not the board, answer from the whole of what they are shown. Inside them
     * it struck the marked actions from the models' sight alone, and the notes went on playing them (Noble
     * Intentions 1_304 with no Hobbit in the skirmish).
     */
    private BotPlayer notedBot(String name, BotProfile profile) {
        BotPlayer bot = plainBot(name, profile.models() != null);
        if (profile.notes())
            bot = new com.gempukku.lotro.bots.council.NotesBot(bot, notes(), 5, 0, profile.assigns());
        return profile.heeds() ? new com.gempukku.lotro.bots.shape.Heed(bot, Map.of()) : bot;
    }

    private synchronized com.gempukku.lotro.bots.council.Notes notes() {
        if (notes == null) {
            Path file = botFile("council-notes.json");
            if (!Files.isRegularFile(file))
                throw new IllegalStateException("The notes a bot plays from are not there: " + file.toAbsolutePath());
            System.out.println("Bots answer from notes: " + file.toAbsolutePath());
            notes = com.gempukku.lotro.bots.council.Notes.load(file);
        }
        return notes;
    }

    private synchronized Council council() {
        if (council == null) {
            Path judgeFile = botFile("council-race.json"), cardsFile = botFile("council-usual-cards.json");
            if (!Files.isRegularFile(judgeFile))
                throw new IllegalStateException("The judge a council bot plays by is not there: " + judgeFile.toAbsolutePath());
            // without the file it supposes hidden cards from what its opponent has shown in the game alone
            Belief belief = Files.isRegularFile(cardsFile) ? Belief.Seen.fromFile(library, cardsFile)
                    : new Belief.Seen(library, Map.of());
            String transcript = setting(TRANSCRIPT_PROPERTY);
            if (transcript != null)
                writeTranscriptTo(Path.of(transcript));
            System.out.println("Bots sit as a council: judge " + judgeFile.toAbsolutePath() + ", usual cards "
                    + (Files.isRegularFile(cardsFile) ? cardsFile.toAbsolutePath() : "none"));
            long began = System.nanoTime();
            GameCopier copier = new GameCopier(library, formatLibrary);
            // worth a line in the log: it is the cards and the engine and should be the same on every start; a count
            // that is far larger says the walk has gone into something of the server's (GameCopier.isEngine)
            System.out.println("Bots' copies of a game share " + copier.sharedCount() + " objects with it, found in "
                    + (System.nanoTime() - began) / 1_000_000 + " ms");
            council = new Council(CouncilJudge.load(judgeFile), copier, belief);
        }
        return council;
    }

    /** {@code name=value} pairs with &amp; between, as a wrapper of bots/shape takes its options. */
    static Map<String, String> pairs(String text) {
        Map<String, String> options = new LinkedHashMap<>();
        for (String pair : text.split("&"))
            if (pair.contains("="))
                options.put(pair.substring(0, pair.indexOf('=')).trim(), pair.substring(pair.indexOf('=') + 1).trim());
        return options;
    }

    /**
     * A {@link BotProfile}'s council options as CouncilBot.Options.with takes them: {@code name=value} pairs with
     * &amp; or spaces between ("" for none). A name that is not one of the options is refused: misspelt, it would
     * otherwise be a council that quietly plays as if nothing had been asked.
     */
    static Map<String, String> councilOptions(String text) {
        Map<String, String> options = new LinkedHashMap<>();
        if (text == null || text.isBlank())
            return options;
        Set<String> known = new TreeSet<>();
        for (java.lang.reflect.RecordComponent component : CouncilBot.Options.class.getRecordComponents())
            known.add(component.getName());
        for (String pair : text.trim().split("[&\\s]+")) {
            int equals = pair.indexOf('=');
            String name = equals < 0 ? pair : pair.substring(0, equals);
            if (equals < 0 || !known.contains(name))
                throw new IllegalStateException("A bot's council options, " + text + ": \"" + pair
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
            throw new UncheckedIOException(named(TRANSCRIPT_PROPERTY) + "=" + file, e);
        }
    }

    /** The bot of the models alone: the shipped ones, or the set from outside ({@code external}), which is played as BotVsBot's general bot. */
    private FotrStarterBot plainBot(String name, boolean external) {
        if (!external)
            return new FotrStarterBot(new FotrStartersRLGameStateFeatures(), name, modelRegistry, null);
        return new FotrStarterBot(new FotrStartersRLGameStateFeatures(), name, externalModels, null, 0.0, true);
    }

    /**
     * Models only the extended bot uses, trained by BotTrain --bot general. Kept out of {@link #allTrainers()},
     * which is what the server loads, so the shipped bot-models/snaga stays a complete set without them.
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

    /** Every decision model the bot uses, one per .model file in bot-models/snaga. */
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
        BotProfile profile = BotProfile.of(bot.getBotPlayer().getName()).on(externalModels != null);
        if (profile.models() != null || profile.council() != null)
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

    /** Whether a participant of this name is a bot that plays whatever deck it is given: ~bot, or a {@link BotProfile}'s. */
    public static boolean playsAnyDeck(String name) {
        return GENERAL_BOT_NAME.equals(name) || BotProfile.isNamed(name);
    }

    /** The bot of that name ({@link #playsAnyDeck}) with that deck, given an account the first time it is seated. */
    public BotWithDeck getBotForDeck(String name, LotroDeck deck) {
        if (BotProfile.isNamed(name))
            synchronized (registered) {
                if (registered.add(name))
                    try {
                        playerDAO.registerBot(name);
                    } catch (LoginInvalidException e) {
                        throw new IllegalStateException("Wrong bot name - must start with ~ character: " + name);
                    }
            }
        return new BotWithDeck(newBot(name), deck);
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
