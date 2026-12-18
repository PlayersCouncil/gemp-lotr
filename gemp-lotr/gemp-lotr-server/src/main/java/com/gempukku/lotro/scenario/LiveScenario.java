package com.gempukku.lotro.scenario;

import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.game.GameJournal;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import com.gempukku.lotro.game.LotroFormat;
import com.gempukku.lotro.game.PhysicalCard;
import com.gempukku.lotro.logic.decisions.AwaitingDecision;
import com.gempukku.lotro.scenario.ScenarioDefinition.Advance;
import com.gempukku.lotro.scenario.ScenarioDefinition.Allow;
import com.gempukku.lotro.scenario.ScenarioDefinition.Coverage;
import com.gempukku.lotro.scenario.ScenarioDefinition.EndResult;
import com.gempukku.lotro.scenario.ScenarioDefinition.Fallback;
import com.gempukku.lotro.scenario.ScenarioDefinition.Message;
import com.gempukku.lotro.scenario.ScenarioDefinition.OffScriptResult;
import com.gempukku.lotro.scenario.ScenarioDefinition.Step;
import com.gempukku.lotro.scenario.ScenarioDirector.RenderedMessage;
import com.gempukku.lotro.scenario.ScenarioSession.Ruling;
import com.gempukku.util.JsonUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * A scenario with a person in one of its seats.
 *
 * The session rules on every decision; this acts on the rulings.  A ruling on the person's decision becomes a
 * "step event" on their screen: the step's messages, and which answers the step allows.  (If the step is a pause,
 * the person reads it and says so, and the decision is ruled on again for the step behind it.)  A ruling on the other
 * seat's decision becomes that seat's answer, given after a short pause so that the person can follow what happened
 * (and, if the step has something to say first, not until the person has read it).  When the script says the
 * scenario is over, this ends the game.
 *
 * Everything here runs on whichever thread is running the game, inside the game's lock, with one exception: the
 * opponent's answers are handed to the host from a timer, exactly as a bot's are.
 */
public class LiveScenario implements ScenarioSession.Listener {
    private static final Logger LOG = LogManager.getLogger(LiveScenario.class);

    /** The one account every scenario's opponent plays as.  What it is called on screen is up to the scenario. */
    public static final String OPPONENT_PLAYER = "~Scenario";

    /** The kinds of thing a scenario puts on the person's screen (see GameState.showScenarioEvent). */
    public static final String INFO = "info";
    /** The scripted opponent's name, shown to everybody at the game (GameState.showSharedScenarioEvent). */
    public static final String NAMES = "names";
    /** A held puzzle's slots and the solver's picks so far, shown to everybody at the game (see heldEvent). */
    public static final String HELD = "held";
    /** A puzzle's opening, shown to everybody at the game (see openingEvent). */
    public static final String OPENING = "opening";
    public static final String STEP = "step";
    public static final String END = "end";
    /** The scenario's opening (see briefingEvent). */
    public static final String BRIEFING = "briefing";

    public enum Result {
        /** The scenario ran to an end that counts as done. */
        COMPLETE,
        /** It ran to an end that does not: the script said so, or the person lost the game. */
        FAILED,
        /** The game went somewhere the script does not cover. */
        OFF_SCRIPT,
        /** The person left: conceded, or stopped answering. */
        ABANDONED,
        /** The game broke and was called off. */
        ERROR,
        /**
         * A sandbox's game ended (by its own rules, or by its script): there is nothing in a sandbox to complete or
         * to fail, so a sandbox never ends COMPLETE or FAILED, and a person's progress in one is never "complete".
         */
        ENDED
    }

    /** The part of a live game that a scenario needs: a way to answer for the opponent. */
    public interface Host {
        /**
         * Answers a decision on the opponent's behalf.  Called from a timer thread, never from inside the game.
         * @param decision The decision the answer is for.  If the opponent is no longer being asked exactly this,
         *                 the answer is to be dropped.
         */
        void opponentAnswers(String player, AwaitingDecision decision, String answer);
    }

    /**
     * Gemp's bot, answering for the opponent's seat where no step, order or author does (opponent.fallback: bot).  See
     * com.gempukku.lotro.bots.ScenarioBot.
     */
    public interface Bot {
        /**
         * Called inside the game's lock, on the thread running the game.
         * @param player The seat's player, by its name in the game: the bot plays as that player, in whichever role
         *               it has at the time.
         * @param seed What the bot's chance is to come from.  It is worked out from the game (see botAnswer), so that
         *             a game built again from its journal has the bot answer the same way in the same place.
         * @return The bot's answer; null if it has none.
         */
        String answer(com.gempukku.lotro.game.state.LotroGame game, String player, AwaitingDecision decision, long seed);
    }

    /** Turns a message's text (Markdown, card links) into what the client displays. */
    public interface TextRenderer {
        String render(String text);
    }

    /**
     * Somebody writing the scenario while playing it (see ScenarioAuthoring).  A game with an author never ends for
     * leaving its script: where the script has nothing to say, the person plays on, and what they do can become
     * script.  The opponent's seat is theirs to answer as well, wherever the script does not answer for it.
     */
    public interface Author {
        /**
         * The opponent is being asked something the script gives no answer to.
         * @return True to leave the decision waiting for the author to answer (see Held and AuthorAnswers); false to
         * have the opponent do what it would do in a game with no author (its fallback).
         */
        boolean holds(Ruling ruling);

        /** A decision, of either seat's, has been answered.  Called inside the game's lock. */
        void answered(Ruling ruling, String answer);

        /**
         * Whether a step of the person's is being written as it is played, so that it restricts nothing (see
         * ScenarioSession.WritingInto).
         */
        default boolean writesInto(Step step) {
            return false;
        }

        /** The person has taken one of the choices a pause ends in. */
        default void chose(String choice) { }

        /** See ScenarioSession.Listener.passedByItself.  Called inside the game's processing. */
        default void passedByItself(String player, Phase phase, Step used, boolean frontier) { }
    }

    private final ScenarioDefinition _def;
    private final LotroCardBlueprintLibrary _library;
    private final LotroFormat _format;
    private final ScenarioTable _table;
    private final ScenarioSession _session;
    private final String _human;
    private final String _opponent;
    private final TextRenderer _renderer;
    private final ScheduledExecutorService _timer;
    private Host _host;

    /** The opponent's next answer, from when its decision arrives until the answer is given. */
    private Move _move;
    /** Set when the script has lost its place, to be dealt with as soon as the game stops working. */
    private String _offScript;
    /** Set once the game has left its script and been allowed to carry on: from then on it is an ordinary game. */
    private boolean _carryingOn;
    private boolean _botFallbackReported;
    /** Plays the opponent where the script leaves it to the bot; null where there is none (a test, the headless runner). */
    private Bot _bot;
    private int _lastCheckpoint;
    private Integer _resumedAt;
    /** Set for a game that took the place of another when that one was taken back (see Again). */
    private boolean _takenBack;
    /** Set for a game that follows an earlier game's journal before anybody connects (a checkpoint, a take-back). */
    private final boolean _followed;
    /** The person has read the opening already, on the page that started this game (see SetBriefed). */
    private boolean _briefed;
    private boolean _begun;
    /** Where the scenario stands in its campaign, as the client is to be told; null if it is in none. */
    private Map<String, Object> _campaign;
    /** The decision whose answer takes the step now on the person's screen off it again; null if there is none. */
    private Object _stepShownFor;
    /** Stands in for "whatever the person answers next". */
    private static final Object ANY_ANSWER = new Object();
    /** A game that has gone wrong can go on going wrong; this many problems are kept and the rest only counted. */
    private static final int PROBLEM_LIMIT = 100;
    private int _problemsDropped;
    private Result _result;
    private final List<String> _problems = new ArrayList<>();
    private final List<Runnable> _whenSettled = new ArrayList<>();

    private Author _author;
    /** The opponent's decision that is waiting for the author to answer it; null if none is. */
    private Ruling _held;
    /** Set while a changed step is being shown afresh (see Reshow). */
    private boolean _reshowing;
    /** If set, the script plays itself up to this step before anybody is shown anything. */
    private boolean _draftTest;
    private Integer _runTo;
    /** In a block, how far into it the script plays itself: to one of its steps (from 1), or past so many decisions. */
    private int _runToSub;
    private int _runToTimes;
    private java.util.function.Function<Step, String> _runChoices;
    private String _runProblem;
    /** A sandbox's stopping, editing and starting (kind: sandbox, and no author at the table); null otherwise. */
    private ScenarioSandbox _sandbox;
    /** What the info event last said of the sandbox's mode, to send it again when that changes. */
    private String _sandboxShown;
    private String _endReason;

    private static final class Move {
        final AwaitingDecision decision;
        final String answer;
        /** The step whose messages the person has to dismiss first; 0 if there is nothing to wait for. */
        final int awaiting;
        boolean released;

        Move(AwaitingDecision decision, String answer, int awaiting) {
            this.decision = decision;
            this.answer = answer;
            this.awaiting = awaiting;
        }
    }

    /**
     * @param humanPlayer The name of the person playing.
     * @param timer Runs the opponent's answers after their pause.
     */
    public LiveScenario(ScenarioDefinition def, LotroCardBlueprintLibrary library, LotroFormat format, String humanPlayer,
                        TextRenderer renderer, ScheduledExecutorService timer) {
        this(def, library, format, humanPlayer, renderer, timer, null);
    }

    /**
     * @param earlier The journal of an earlier game of this scenario for this game to repeat before anybody
     *                connects, so that it starts where that journal ends; null to start at the beginning.  See
     *                CheckpointJournal for the usual source of one.
     */
    public LiveScenario(ScenarioDefinition def, LotroCardBlueprintLibrary library, LotroFormat format, String humanPlayer,
                        TextRenderer renderer, ScheduledExecutorService timer, GameJournal earlier) {
        this(def, library, format, humanPlayer, renderer, timer, earlier, Map.of());
    }

    /**
     * @param picks For a puzzle with slots: the cards the solver picked, slot id -> blueprint (see SlotBounds, which
     *              is to have checked them).  Empty for none: a puzzle with slots is then laid out with them empty and
     *              held (see Holding) until a game with picks takes its place.
     */
    public LiveScenario(ScenarioDefinition def, LotroCardBlueprintLibrary library, LotroFormat format, String humanPlayer,
                        TextRenderer renderer, ScheduledExecutorService timer, GameJournal earlier, Map<String, String> picks) {
        _picks = picks == null ? Map.of() : Map.copyOf(picks);
        _def = def;
        _library = library;
        _format = format;
        _human = humanPlayer;
        _opponent = OPPONENT_PLAYER;
        _renderer = renderer;
        _timer = timer;
        _table = new ScenarioTable(def, library, format, humanPlayer, OPPONENT_PLAYER);
        _session = new ScenarioSession(_table);
        _session.Listen(this);
        if (def.kind == ScenarioDefinition.Kind.SANDBOX) {
            _sandbox = new ScenarioSandbox(def, _table, humanPlayer);
            //(what the person may see depends on the seat they look from as well as the one they sit in)
            _sandbox.LookingFrom(this::Looking);
            otherSeat(def.otherSeatInForce());
            _table.OnNote(this::followOtherSeat);
        }
        _followed = earlier != null;
        if (earlier != null)
            _table.Follow(earlier);
        _table.Picks(_picks);
        _table.Prepare();
        //(an ended sandbox says why its game ended: the game itself keeps no reason once it has said it)
        if (_sandbox != null)
            _table.game().addGameResultListener(new com.gempukku.lotro.logic.timing.GameResultListener() {
                @Override
                public void gameFinished(String winnerPlayerId, String winReason, Map<String, String> loserPlayerIdsWithReasons) {
                    _endReason = loserPlayerIdsWithReasons.values().stream().filter(reason -> !reason.equals("Other player won"))
                            .findFirst().orElse(winReason);
                }

                @Override
                public void gameCancelled() { }
            });
    }

    public ScenarioDefinition Definition() { return _def; }
    public ScenarioTable Table() { return _table; }
    public ScenarioSession Session() { return _session; }
    public String HumanPlayer() { return _human; }
    public String OpponentPlayer() { return _opponent; }

    /** How the scenario ended; null while it is still going. */
    public Result Result() { return _result; }

    /** The sandbox's controls (Stop, edits, Start); null for a scenario that is not a sandbox, or has an author. */
    public ScenarioSandbox Sandbox() { return _sandbox; }

    /** Whether the game is stopped for the person to change its board: nobody's answer is taken meanwhile. */
    public boolean Stopped() { return _sandbox != null && _sandbox.Stopped(); }

    /**
     * Everything that went wrong with the script during this run.  A scenario that passes the headless runner
     * produces none on its scripted path; anything here is either a path the runner did not take or a bug.
     */
    public List<String> Problems() {
        List<String> all = new ArrayList<>(_problems);
        if (_problemsDropped > 0)
            all.add("... and " + _problemsDropped + " more");
        all.addAll(_table.Problems());
        return all;
    }

    public void SetHost(Host host) {
        _host = host;
    }

    /**
     * @return Whether this game can be taken back to an earlier point by building it again (see Again).  A game
     * with an author cannot: what the author has written since is not in the journal, and the authoring tool has
     * its own way of going back.  Nor can a draft's test, or a game the script played itself into.
     */
    public boolean CanBeBuiltAgain() {
        return _author == null && !_draftTest && _runTo == null;
    }

    /**
     * Builds this scenario's game again, to take this one's place when it is taken back to an earlier point
     * (LotroGameMediator.revertTo): the same scenario for the same person, following this game's journal as far as
     * it is given.  Whatever was waiting to hear how this game ends will hear how that one does, if it is kept;
     * this one is to be discarded then, and that one if it is not.
     * @param earlier This game's journal up to the point to go back to.
     * @return The game, built and not yet begun.
     */
    public LiveScenario Again(GameJournal earlier) {
        if (!CanBeBuiltAgain())
            throw new IllegalStateException("A scenario's game with an author is not built again");
        LiveScenario again = new LiveScenario(_def, _library, _format, _human, _renderer, _timer, earlier, _picks);
        again._campaign = _campaign;
        again._previousBest = _previousBest;
        again._resumedAt = _resumedAt;
        again._takenBack = true;
        again._briefed = _briefed;
        again._whenSettled.addAll(_whenSettled);
        again._bot = _bot;
        //(a page looking from the other seat goes on looking from it: a take-back is not the page's doing.  Who
        // plays the other seat is not carried: the rebuilt game has it as the journal had it at that point)
        again._looking = _looking;
        return again;
    }

    /**
     * Gives the game Gemp's bot, to answer for the opponent where the scenario says opponent.fallback: bot.  To be
     * called before Begin.  Without one, such a scenario's opponent does as little as it can, and says so.
     */
    public void SetBot(Bot bot) {
        _bot = bot;
    }

    /**
     * The bot's answer to an opponent's decision no step or order answers; the least the opponent can do if there is
     * no bot, or it has no answer.  Its chance is seeded from the scenario, how many answers the game has had, and
     * the decision itself: all of them the same in a game built again from its journal, so that the bot answers the
     * same way there.
     */
    private String botAnswer(Ruling ruling) {
        if (_bot != null) {
            try {
                long seed = java.util.Objects.hash(_def.id, _table.Journal().answers().size(), GameJournal.fingerprint(ruling.decision()));
                String answer = _bot.answer(_table.game(), ruling.player(), ruling.decision(), seed);
                if (answer != null)
                    return answer;
            } catch (RuntimeException exp) {
                LOG.error("Scenario " + _def.id + ": the bot could not answer \"" + ruling.decision().getText() + "\"", exp);
                problem("the bot could not answer \"" + ruling.decision().getText() + "\" (" + exp + "); the opponent did as little as it can");
            }
        } else if (!_botFallbackReported) {
            _botFallbackReported = true;
            problem("opponent.fallback is 'bot', and this game has no bot to play the opponent; it does as little as it can instead");
        }
        return AnswerCompiler.leastAnswer(ruling.decision());
    }

    /**
     * Gives the game an author.  To be called before Begin.
     */
    public void SetAuthor(Author author) {
        _author = author;
        //(the authoring tool changes a sandbox's board its own way, writing what it does into the file; and the opponent
        // there is the script's, with the author answering for it where the script does not)
        _sandbox = null;
        _session.Director().FallbackInstead(null);
        _session.WritingInto(author::writesInto);
    }

    /**
     * Has the script play itself, both seats, from the start up to a step: Begin leaves the game waiting on the
     * first decision that step applies to, with nothing of the way there shown to anybody.  If the script cannot get
     * that far (a decision it has no answer for, an answer the game will not take) the game is left where the script
     * stopped, and RunProblem says why.  To be called before Begin.
     * @param step The number of the step to stop at; anything past the last step runs the whole script.
     * @param choices Says which of a pause's choices to take; null (or a null answer) takes the first.
     */
    public void RunTo(int step, java.util.function.Function<Step, String> choices) {
        RunTo(step, 0, 0, choices);
    }

    /**
     * The same, to somewhere inside a block (where the step is one; otherwise the two say nothing).
     * @param sub One of the block's steps, counting from 1: the script stops at the first decision that goes to it
     *            (or where the block ends, if none does).  0 for none in particular.
     * @param times With no step named: how many decisions the block's steps are to have answered before the script
     *              stops.  0 stops at the block's first.
     */
    public void RunTo(int step, int sub, int times, java.util.function.Function<Step, String> choices) {
        _runTo = step;
        _runToSub = Math.max(0, sub);
        _runToTimes = Math.max(0, times);
        _runChoices = choices;
        //(an author sent to a step that is only a pass the game makes by itself is stopped there all the same, to
        // give it something to say)
        if (_author != null && step >= 1 && step <= _def.steps.size()) {
            Step target = _def.steps.get(step - 1);
            if (sub > 0 && sub <= target.children.size())
                target = target.children.get(sub - 1);
            _session.Director().holdFor(target);
        }
    }

    /** Whether a decision that goes to the step the script was sent to is where it was sent. */
    private boolean farEnough(Step step, ScenarioDirector director) {
        if (step.parent == null)
            return true;
        return _runToSub > 0 ? step.sub == _runToSub : director.answeredInBlock() >= _runToTimes;
    }

    /**
     * Says that this is a player's game of a draft somebody is writing: the person's screen is told, so that it can
     * show them the way back to writing it.  To be called before Begin.
     */
    public void SetDraftTest() {
        _draftTest = true;
    }

    /** Why the script could not play itself as far as it was asked to; null if it did (or was not asked). */
    public String RunProblem() { return _runProblem; }

    /** The opponent's decision that is waiting for the author; null if none is. */
    public Ruling Held() { return _held; }

    /**
     * The author answers the opponent's waiting decision.  Like any answer of the opponent's, it is handed to the
     * host, so this is to be called from outside the game's lock.
     */
    public void AuthorAnswers(String answer) {
        Ruling held = _held;
        if (held == null || _result != null)
            return;
        _host.opponentAnswers(_opponent, held.decision(), answer);
    }

    /**
     * Authoring: the steps in hand have been changed, and are put on the person's screen again as they now are.  To
     * be called inside the game's lock.
     */
    public void Reshow() {
        _reshowing = true;
        try {
            _session.Refresh();
        } finally {
            _reshowing = false;
        }
    }

    private void runScript() {
        ScenarioDirector director = _session.Director();
        for (int guard = 0; guard < 5000; guard++) {
            if (_table.GameIsFinished() || director.end() != null) {
                //Fair enough if the whole script was asked for.  Short of that, the script did not get where it was sent.
                Step reached = director.currentStep();
                if (_table.GameIsFinished())
                    _runProblem = "the game was over (" + (_human.equals(_table.game().getWinnerPlayerId()) ? "won" : "lost")
                            + " by its own rules) " + (reached == null ? "after the last step" : "before " + reached.describe());
                else if (reached != null && reached.number <= _runTo)
                    _runProblem = "the step before " + reached.describe() + " ended the scenario";
                return;
            }
            //(the judging moment has come, or the puzzle's rules were broken: the scenario ends at its next rest, AfterActions)
            if (_table.Verdict() != null || _table.Breach() != null)
                return;
            Ruling ruling = _session.Ruling(_human) != null ? _session.Ruling(_human) : _session.Ruling(_opponent);
            if (ruling == null)
                return;
            Step step = ruling.step();
            if (step != null && (step.number > _runTo || (step.number == _runTo && farEnough(step, director))))
                return;
            //Past the end of the script is where an author writes, so the script stops there.  Not for the opponent
            // while a solution is played, though: the solution is the person's answers only, and the opponent
            // answers past the script as it would in a player's game (its orders, its fallback), as the headless
            // runner has it do.  The play stops at the person's first decision its answers do not reach.
            if (step == null && director.atFrontier() && !onTape(ruling) && (_tape.isEmpty() || ruling.player().equals(_human)))
                return;
            //(sent so far into a block, to a decision that none of the block's steps covers: that is where it is)
            Step at = director.currentStep();
            if (step == null && at != null && at.block && at.number == _runTo && _runToSub == 0 && _runToTimes > 0
                    && director.answeredInBlock() >= _runToTimes)
                return;
            if (ruling.problem() != null) {
                _runProblem = (step == null ? "" : step.describe() + ": ") + ruling.problem();
                return;
            }
            if (step != null && step.pause) {
                _session.Read(ruling.player(), step.number, _runChoices == null ? null : _runChoices.apply(step));
                continue;
            }
            String answer = ruling.answer();
            //(a solution being played: its next answer, where the script has none for the person)
            if (onTape(ruling)) {
                ScenarioDefinition.Answer next = _tape.get(_taped++);
                try {
                    answer = AnswerCompiler.compile(_table, ruling.decision(), next);
                } catch (ScenarioScriptException exp) {
                    _runProblem = "the solution's answer " + _taped + ", " + next.source() + ", does not fit: " + exp.getMessage();
                    return;
                }
            }
            if (answer == null && step == null && !ruling.player().equals(_human) && _def.fallback != Fallback.FAIL)
                answer = _def.fallback == Fallback.BOT ? botAnswer(ruling) : AnswerCompiler.leastAnswer(ruling.decision());
            if (answer == null) {
                _runProblem = ruling.noAnswer() != null ? step.describe() + ": " + ruling.noAnswer()
                        : step != null ? step.describe() + " has no answer for the script to play"
                        : "no step covers " + director.describe(ruling.player(), ruling.decision());
                return;
            }
            try {
                _table.PlayerDecided(ruling.player(), answer);
            } catch (RuntimeException exp) {
                _runProblem = (step == null ? "" : step.describe() + ": ") + "the game would not take the answer \"" + answer + "\": " + exp;
                return;
            }
        }
        _runProblem = "the script went on for more than 5000 decisions";
    }

    /**
     * Says where the scenario stands in a campaign ({id, title, position, count, next}; see
     * ScenarioLibrary.campaignInfo), for the person's screen to offer the next one when this one is done.  To be
     * called before Begin.
     */
    public void SetCampaign(Map<String, Object> campaign) {
        _campaign = campaign;
    }

    /**
     * @return The title of the campaign the scenario is played as part of (the first of the campaigns' order, where
     * several list it: see ScenarioLibrary.campaignOf); null if it is in none.
     */
    public String CampaignTitle() {
        Object title = _campaign == null ? null : _campaign.get("title");
        return title instanceof String text && !text.isBlank() ? text : null;
    }

    /**
     * Has something done as soon as the scenario has settled how it ended.  That can be just before its game ends
     * (the scenario ended the game) or just after (the game ended the scenario).  It is done inside the game's lock.
     */
    public void WhenSettled(Runnable action) {
        _whenSettled.add(action);
    }

    private void settled(Result result) {
        _result = result;
        for (Runnable action : _whenSettled) {
            try {
                action.run();
            } catch (RuntimeException exp) {
                LOG.error("Scenario " + _def.id + ": something watching for its end failed", exp);
            }
        }
    }

    /**
     * Sets the game going.  To be called once, inside the game's lock, before anybody has connected.
     */
    public void Begin() {
        //A puzzle waiting for its picks is laid out and held: nobody is asked anything (see Holding)
        _session.Hold(Holding());
        //Until the game has got to where the person comes in (the first decision, or the end of an earlier game it
        // is repeating), nothing is shown and the opponent does not act for itself
        _table.Begin();
        if (_runTo != null)
            runScript();
        _begun = true;
        //A sandbox opens stopped, in edit mode, at its first decision that can be asked again
        if (_sandbox != null)
            _sandbox.Opened();
        //(a game taken back did not start anywhere new: it is still the game that started where the first one did)
        if (!_takenBack && _table.FollowedAnything() && _session.Director().currentStep() != null)
            _resumedAt = _session.Director().currentStep().number;
        showEvent(INFO, JsonUtils.SerializeWithNulls(infoEvent()));
        //Whoever watches is told the scripted opponent's name and nothing else of the scenario's (see namesEvent)
        _table.gameState().showSharedScenarioEvent(NAMES, JsonUtils.SerializeWithNulls(namesEvent()));
        //...and, of a puzzle, its opening, and while it is held, its slots and what the solver has put in them so far
        if (_def.kind == ScenarioDefinition.Kind.PUZZLE && !_def.opening.isEmpty() && _author == null)
            _table.gameState().showSharedScenarioEvent(OPENING, JsonUtils.SerializeWithNulls(openingEvent()));
        if (Holding()) {
            //(a puzzle held again by Change cards comes back with the cards it was built with, those that still fit)
            if (!_seed.isEmpty())
                _heldPicks = fitting(_seed);
            _table.gameState().showSharedScenarioEvent(HELD, JsonUtils.SerializeWithNulls(heldEvent()));
        }
        //(the opening comes before anything the script says, so that the page has it before the first step)
        if (!_def.opening.isEmpty() || _author != null)
            show(BRIEFING, briefingEvent(BriefingShows()));
        _flipShown = flipKey();
        for (String player : List.of(_opponent, _human)) {
            Ruling ruling = _session.Ruling(player);
            if (ruling != null)
                act(ruling);
        }
        AfterActions();
    }

    /**
     * @return The number of the checkpoint step this game started at; null if it started at the beginning.
     */
    public Integer ResumedAt() { return _resumedAt; }

    /**
     * @return The journal to give a new game of this scenario so that it starts at the last checkpoint this game
     * reached; null if it has not reached one.
     */
    public GameJournal CheckpointJournal() {
        return _lastCheckpoint == 0 ? null : _table.Journal().upTo(stepMark(_lastCheckpoint));
    }

    /** The number of the last checkpoint step reached; 0 if none has been. */
    public int LastCheckpoint() { return _lastCheckpoint; }

    private static String stepMark(int stepNumber) {
        return "step:" + stepNumber;
    }

    @Override
    public void ruled(Ruling ruling) {
        //Each step's first decision is marked in the journal, so that a later game can be brought to that point
        //(a block is reached once, by whichever of its steps takes its first decision; a checkpoint is the block's)
        Step reached = ruling.step();
        if (reached != null && _session.Director().arrives(reached)) {
            _table.Journal().mark(stepMark(reached.number));
            if (reached.parent != null ? reached.parent.checkpoint : reached.checkpoint)
                _lastCheckpoint = reached.number;
        }
        if (_begun)
            act(ruling);
    }

    private void act(Ruling ruling) {
        //Once the scenario is over, or about to be ended (by its last step, or for leaving its script), nothing more
        // is shown or played: the game is ended as soon as it has stopped working.  (Nor, while it is held, is anything.)
        if (_session.Holding() || _result != null || _session.Director().end() != null || (_offScript != null && !carriesOnOffScript()))
            return;
        Step step = ruling.step();
        if (ruling.problem() != null)
            problem((step == null ? "" : step.describe() + ": ") + ruling.problem());

        if (ruling.player().equals(_human)) {
            if (step != null) {
                showStep(stepEvent(ruling, false), ruling.decision());
            } else {
                clearStep();
                //(with an author at the table, this is not the end of anything: it is where the writing happens)
                if (_def.coverageInForce() == Coverage.STRICT && _author == null)
                    offScript("no step covers the player's decision: " + _session.Director().describe(ruling.player(), ruling.decision()));
            }
            return;
        }

        //Ruled on again (it can happen to any decision whose answer is rejected): the move already stands.  Unless
        // its step has been rewritten meanwhile, and what it says and does is being put up afresh.
        if (_move != null && _move.decision == ruling.decision()) {
            if (!_reshowing || _move.released)
                return;
            _move = null;
        }

        //(ruled on again, a decision that was left for the author may no longer be)
        if (_held != null && _held.decision() == ruling.decision())
            _held = null;
        if (!OpponentAnswersItself()) {
            //The person plays the other seat (a sandbox's otherSeat: person): nothing answers for it, and its decision
            // waits for the person, who answers it from the table seen from that seat.  Anything its step has to say
            // is shown, with nothing waiting on its being read, as it is for an author answering for the opponent.
            if (step != null && !ruling.shown().messages().isEmpty())
                showStep(stepEvent(ruling, true), ruling.decision());
            return;
        }
        String answer = ruling.answer();
        if (answer == null && _author != null && _author.holds(ruling)) {
            //Left for the author.  Anything the step has to say is shown, with nothing waiting on its being read.
            _held = ruling;
            if (step != null && !ruling.shown().messages().isEmpty())
                showStep(stepEvent(ruling, true), ruling.decision());
            return;
        }
        if (answer == null) {
            if (step == null && _def.fallbackInForce() == Fallback.FAIL && _author != null) {
                //An author who is not answering for the opponent has it do the least it can, and is told that a
                // player's game would have stopped here
                problem("no step covers the opponent's decision (" + _session.Director().describe(ruling.player(), ruling.decision())
                        + "), and opponent.fallback is 'fail': a player's game leaves its script here.  The opponent has done as little as it can.");
            } else if (step == null && _def.fallbackInForce() == Fallback.FAIL) {
                offScript("no step covers the opponent's decision: " + _session.Director().describe(ruling.player(), ruling.decision()));
                if (!carriesOnOffScript())
                    return;
            }
            //(the bot plays on in a game that has left its script and carries on as well; and a sandbox's other seat
            // given to the bot is played as fallback: bot plays it)
            if (step == null && (_def.fallback == Fallback.BOT || (_sandbox != null && _otherSeat == ScenarioDefinition.OtherSeat.BOT)))
                answer = botAnswer(ruling);
            else
                answer = AnswerCompiler.leastAnswer(ruling.decision());
        }

        boolean hasMessages = step != null && !ruling.shown().messages().isEmpty();
        if (hasMessages)
            showStep(stepEvent(ruling, true), ruling.decision());
        _move = new Move(ruling.decision(), answer, hasMessages ? step.number : 0);
        if (!hasMessages)
            release(_move);
    }

    private void showStep(Map<String, Object> event, Object shownFor) {
        show(STEP, event);
        _stepShownFor = shownFor;
    }

    private void clearStep() {
        _table.gameState().clearScenarioEvent(_human, STEP);
        if (CanFlip())
            _table.gameState().clearScenarioEvent(_opponent, STEP);
        _stepShownFor = null;
    }

    @Override
    public void passedByItself(String player, Phase phase, Step used, boolean frontier) {
        if (_author == null || _result != null)
            return;
        try {
            _author.passedByItself(player, phase, used, frontier);
        } catch (RuntimeException exp) {
            LOG.error("Scenario " + _def.id + ": its author could not be told about a pass", exp);
        }
    }

    @Override
    public void answered(Ruling ruling, String answer) {
        if (_held != null && _held.decision() == ruling.decision())
            _held = null;
        //(the script playing itself to where its author wants to be is not the author doing anything)
        if (_author != null && _begun) {
            try {
                _author.answered(ruling, answer);
            } catch (RuntimeException exp) {
                LOG.error("Scenario " + _def.id + ": its author could not be told about an answer", exp);
                problem("an answer could not be written into the script: " + exp);
            }
        }
        //Only the answer the step on screen was waiting for takes it off the screen
        if (_stepShownFor == ruling.decision() || (_stepShownFor == ANY_ANSWER && ruling.player().equals(_human)))
            clearStep();
        if (_move != null && _move.decision == ruling.decision()) {
            if (!_move.answer.equals(answer))
                problem((ruling.step() == null ? "" : ruling.step().describe() + ": ") + "the game would not take the opponent's answer \""
                        + _move.answer + "\" and was given \"" + answer + "\" instead");
            _move = null;
        }
    }

    /**
     * The person has read a step that waits to be read: the messages of an opponent's step, so that the opponent may
     * go ahead; or a pause over one of their own decisions, so that the script moves on to the step that decision
     * really belongs to.  To be called inside the game's lock, and followed by AfterActions (a pause can be the end
     * of the scenario).
     * @param stepNumber The step whose messages they were.
     * @param choice The name of the button they pressed, if the step ended in a choice; null otherwise.
     */
    public void Acknowledge(String player, int stepNumber, String choice) {
        if (!player.equals(_human) || _result != null)
            return;
        if (_move != null && !_move.released && _move.awaiting == stepNumber) {
            clearStep();
            release(_move);
            return;
        }
        //(the session tells this about the ruling that follows, and that puts the next step on the screen)
        boolean read = _session.Read(_human, stepNumber, choice);
        if (read && choice != null && _author != null)
            _author.chose(choice);
        if (read && _session.Director().end() != null)
            clearStep();
    }

    public void Acknowledge(String player, int stepNumber) {
        Acknowledge(player, stepNumber, null);
    }

    private void release(Move move) {
        move.released = true;
        String player = _opponent;
        _timer.schedule(() -> {
            try {
                _host.opponentAnswers(player, move.decision, move.answer);
            } catch (RuntimeException exp) {
                LOG.error("Scenario " + _def.id + ": the opponent could not answer", exp);
            }
        }, Math.max(0, _def.opponentDelayMs), TimeUnit.MILLISECONDS);
    }

    @Override
    public void atRest() {
        AfterActions();
    }

    /**
     * To be called, inside the game's lock, each time the game has stopped working and is waiting again.  This is
     * where the scenario ends, if it is time for it to.  (The session calls it too, before it rules on whatever is
     * waiting; the caller of the game still has to, because a game that ends with nothing waiting never gets as far
     * as the session.)
     */
    public void AfterActions() {
        if (_result != null || !_begun || _session.Holding())
            return;

        if (_table.SeatingProblem() != null) {
            //The game's own opening seated the players the other way round from the scenario's chairs: whatever the
            // script says from here is about the wrong seat, so the game is not the scenario's.  The scenario's mistake.
            problem(_table.SeatingProblem());
            finish(Result.ERROR, List.of(), "This scenario's opening went wrong: " + _table.SeatingProblem() + ".", false, true);
            return;
        }
        if (_table.game().isFinished() && _table.PathEnded() != null) {
            //Not the game's own ending: the scenario's path ran out under the fellowship (ScenarioTable.EndOfThePath),
            // which is the scenario's mistake and not the person's
            problem(_table.PathEnded());
            finish(Result.ERROR, List.of(), "This scenario's adventure path has run out: " + _table.PathEnded() + ".", false, false);
            return;
        }
        //The person has done what the puzzle's rules forbid (rules.forbid): failed, with the rule said
        if (_table.Breach() != null) {
            finish(Result.FAILED, closing(_def.outcome.loseMessages), _renderer.render(_table.Breach()), false, true);
            return;
        }
        //The judging moment has come (outcome.judge): the scenario is over, whatever else the game has done since
        ScenarioTable.Verdict verdict = _table.Verdict();
        if (verdict != null) {
            judged(verdict);
            return;
        }
        if (_table.game().isFinished()) {
            //The game got there first: somebody won it by its own rules
            gameEnded();
            return;
        }

        ScenarioDefinition.End end = _session.Director().end();
        if (end != null) {
            finish(end.result == EndResult.COMPLETE ? Result.COMPLETE : Result.FAILED, closing(end.messages), null, false, true);
        } else if (_offScript != null) {
            if (carriesOnOffScript()) {
                //The person carries on with an ordinary game, and is told so once.  The script is still followed if
                // the game finds its way back to it.
                Map<String, Object> notice = new LinkedHashMap<>();
                notice.put("type", "offscript");
                notice.put("message", text(_def.outcome.offScriptMessage));
                showStep(notice, ANY_ANSWER);
                _offScript = null;
                _carryingOn = true;
            } else {
                finish(Result.OFF_SCRIPT, List.of(), text(_def.outcome.offScriptMessage),
                        _def.outcome.offScriptResult == OffScriptResult.RESTART, true);
            }
        } else if (_def.outcome.lose != null && _table.Holds(_def.outcome.lose, _human)) {
            finish(Result.FAILED, closing(_def.outcome.loseMessages), text(_def.outcome.loseMessage), false, true);
        } else if (_def.outcome.win != null && _table.Holds(_def.outcome.win, _human)) {
            finish(Result.COMPLETE, closing(_def.outcome.winMessages), null, false, true);
        }
        if (_result == null)
            sandboxShown();
    }

    /**
     * Sends the info event again if what it says of the sandbox's mode has changed since it was last sent: whether
     * the game is stopped, and whether Stop or Start would be taken (which changes with each decision).
     */
    public void sandboxShown() {
        if (!_begun || _result != null)
            return;
        if (_sandbox != null) {
            String now = _sandbox.Stopped() + "|" + _sandbox.CanStop() + "|" + _sandbox.CanStart() + "|" + flipKey();
            if (now.equals(_sandboxShown))
                return;
            _sandboxShown = now;
            _flipShown = flipKey();
            showEvent(INFO, JsonUtils.SerializeWithNulls(infoEvent()));
            return;
        }
        //(an author's game: the seat the page looks from.  Whose decision it waits on is in the authoring state)
        if (!CanFlip() || Looking().key().equals(_flipShown))
            return;
        _flipShown = Looking().key();
        showEvent(INFO, JsonUtils.SerializeWithNulls(infoEvent()));
    }

    /** What the info event says of the seats that, when it changes, has the info event sent again (see sandboxShown). */
    private String flipKey() {
        return _sandbox != null ? Looking().key() + "|" + _otherSeat + "|" + WaitingOn() : Looking().key();
    }

    /** What sandboxShown last sent of the seats. */
    private String _flipShown;

    /**
     * The game has ended by its own rules: a Ring-bearer killed or corrupted, a fellowship surviving its last site.
     * What that counts as, and what is said, is the scenario's outcome.gameWon or outcome.gameLost; without them, as
     * it always was: complete if the person won, failed (with loseMessage) if they lost.  Where the scenario says
     * nothing to say and its own 'win' (or 'lose') has come true with the game's end, its winMessages (loseMessages)
     * are said.
     */
    private void gameEnded() {
        if (_table.game().isCancelled()) {
            finish(Result.ERROR, List.of(), null, false, false);
            return;
        }
        boolean won = _human.equals(_table.game().getWinnerPlayerId());
        if (_sandbox != null) {
            //Nothing in a sandbox is won or lost: it is over, and the person may set it up again (Reset)
            finish(Result.ENDED, closing(won ? _def.outcome.winMessages : _def.outcome.loseMessages), null, false, false);
            return;
        }
        ScenarioDefinition.End ending = won ? _def.outcome.gameWon : _def.outcome.gameLost;
        Result result = ending != null ? (ending.result == EndResult.COMPLETE ? Result.COMPLETE : Result.FAILED)
                : won || scoredToTheEnd(_def) ? Result.COMPLETE : Result.FAILED;
        List<Message> said = ending != null ? ending.messages : List.of();
        if (said.isEmpty() && won && _def.outcome.win != null && _table.Holds(_def.outcome.win, _human))
            said = _def.outcome.winMessages;
        else if (said.isEmpty() && !won && _def.outcome.lose != null && _table.Holds(_def.outcome.lose, _human))
            said = _def.outcome.loseMessages;
        finish(result, closing(said), result == Result.FAILED ? text(_def.outcome.loseMessage) : null, false, false);
    }

    /** Closing messages as the panel that ends the scenario shows them, filled in from the board as it is now, and those with a condition only if it holds. */
    private List<Map<String, Object>> closing(List<Message> said) {
        List<Map<String, Object>> messages = new ArrayList<>();
        for (Message message : said)
            //(one with a condition is said if it holds as the scenario ends)
            if (_session.Director().saysAtTheEnd(message))
                messages.add(messageJson(new RenderedMessage(message,
                    message.header == null ? null : Templates.render(_table, message.header),
                    Templates.render(_table, message.text)), Advance.NEXT));
        return messages;
    }

    /**
     * The person has walked away from the scenario (conceded, or stopped answering).  To be called before the game
     * is told that they lost, so that the loss is not taken for a failed attempt.
     */
    public void Abandoned() {
        if (_result == null)
            finish(Result.ABANDONED, List.of(), null, false, false);
    }

    /**
     * The game is being thrown away before anybody has seen it.  Nothing is shown, and nothing that was waiting to
     * hear how the scenario ended is told anything.
     */
    public void Discard() {
        _whenSettled.clear();
        _move = null;
        if (_result == null)
            _result = Result.ABANDONED;
    }

    private boolean carriesOnOffScript() {
        return _def.outcome.offScriptResult == OffScriptResult.CONTINUE;
    }

    /**
     * Something outside the script went wrong with the game, and whoever is running it is about to end it.  To be
     * called before they do, so that however the game then ends is not taken for the scenario's result.
     */
    public void Broke(String what) {
        if (_result != null)
            return;
        problem(what);
        try {
            finish(Result.ERROR, List.of(), null, false, false);
        } catch (RuntimeException exp) {
            //Whatever broke may well break this too.  The result has to be settled regardless.
            LOG.error("Scenario " + _def.id + ": could not show how it ended", exp);
            if (_result == null)
                settled(Result.ERROR);
        }
    }

    private void offScript(String what) {
        //A game that has left its script and carried on is an ordinary game: nothing more is expected of it
        if (_carryingOn)
            return;
        //With an author at the table, where the script has nothing to say is where the writing happens
        if (_author != null)
            return;
        _offScript = what;
        problem("off script: " + what + ".  The script was waiting on "
                + (_session.Director().currentStep() == null ? "nothing: every step has been used" : _session.Director().currentStep().describe()));
    }

    private void finish(Result result, List<Map<String, Object>> messages, String message, boolean restart, boolean endGame) {
        //(a sandbox's script can end it too, but a sandbox is never complete or failed: see Result.ENDED)
        if (_sandbox != null && (result == Result.COMPLETE || result == Result.FAILED))
            result = Result.ENDED;
        _move = null;
        clearStep();

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "end");
        event.put("result", result.name().toLowerCase());
        event.put("messages", messages);
        event.put("message", message);
        event.put("restart", restart);
        //Whether there is a checkpoint to go back to, and if so which step it is
        event.put("checkpoint", _lastCheckpoint == 0 ? null : _lastCheckpoint);
        if (result == Result.ENDED) {
            //An ended sandbox: who won the game, if the game itself ended ("human", "opponent", or null), and why
            String winner = _table.game().getWinnerPlayerId();
            event.put("winner", winner == null ? null : winner.equals(_human) ? "human" : "opponent");
            event.put("reason", _endReason);
            event.put("reset", true);
        }
        puzzleEnd(result, event);
        show(END, event);
        settled(result);

        if (endGame) {
            if (result == Result.ENDED)
                _table.game().playerWon(_human, "The sandbox ended");
            else if (result == Result.COMPLETE)
                _table.game().playerWon(_human, "Scenario complete");
            else
                _table.game().playerWon(_opponent, result == Result.OFF_SCRIPT ? "Scenario left its script" : "Scenario failed");
        }
    }

    private void problem(String problem) {
        //(a step that is put up again, as an author's is each time they change it, says again whatever is wrong with it)
        if (!_problems.isEmpty() && _problems.getLast().equals(problem))
            return;
        if (_problems.size() >= PROBLEM_LIMIT) {
            _problemsDropped++;
            return;
        }
        _problems.add(problem);
        LOG.warn("Scenario " + _def.id + " v" + _def.version + " (player " + _human + "): " + problem);
    }

    private void show(String kind, Map<String, Object> event) {
        showEvent(kind, JsonUtils.SerializeWithNulls(event));
    }

    /**
     * Puts something on the person's screen.  In a game whose table can be seen from the other seat (CanFlip), it
     * is shown to that seat's player as well: a page looking from there is that player's page (see Look), and is
     * shown what the person is shown, and sent it again when it connects.
     */
    private void showEvent(String kind, String json) {
        _table.gameState().showScenarioEvent(_human, kind, json);
        if (CanFlip())
            _table.gameState().showScenarioEvent(_opponent, kind, json);
    }

    private String text(String text) {
        return text == null ? null : _renderer.render(Templates.render(_table, text));
    }

    /**
     * What everybody at the game is shown of the scenario, spectators included: the account the scripted opponent
     * plays under, and the name a spectator's page shows it by (as the hall's table names it: see
     * ScenarioDefinition.opponentTableName; the person's own page goes by the info event's), and the person playing
     * (whose side of the table a spectator watches from).  Nothing else: the scenario's steps, messages, slots, picks and solutions are the person's alone.
     */
    private Map<String, Object> namesEvent() {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", NAMES);
        event.put("opponent", _opponent);
        //(as the hall's table names it, which is where a spectator came from: the person's own page goes by the info's)
        event.put("opponentName", _def.opponentTableName());
        //(whose side of the table a spectator watches from: the person's, all game long)
        event.put("human", _human);
        return event;
    }

    /**
     * A puzzle's opening as everybody at the game is shown it, spectators included: {type: "opening", messages:
     * [{header, html}]}, each message's heading and text as the solver reads them, and nothing else of them (where
     * they point, what they wait for) or of the scenario.  A spectator's page keeps the last one up, as the solver's
     * does (the objective).
     */
    private Map<String, Object> openingEvent() {
        List<Map<String, Object>> messages = new ArrayList<>();
        for (Message message : _def.opening) {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("header", message.header == null ? null : Templates.render(_table, message.header));
            json.put("html", _renderer.render(Templates.render(_table, message.text)));
            messages.add(json);
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", OPENING);
        event.put("messages", messages);
        return event;
    }

    /**
     * A held puzzle as everybody at the game is shown it, spectators included: {type: "held", additionalCards, slots:
     * [{id, label, zone, seat, on, position, siteNumber, comes: {tokens, wounds}}], picks: {slot id: {blueprintId,
     * name}}, change}: where each slot is drawn and what it is called (as slotInfo says, without what it may hold: its
     * pool and filter are the solver's search), the cards in them so far (HoldPicks), and how many times they have been
     * changed (so that a page told of them twice, by the event and by the answer to its own change, goes by the later).
     */
    private Map<String, Object> heldEvent() {
        List<Map<String, Object>> slots = new ArrayList<>();
        for (Map<String, Object> slot : slotInfo(_def, Map.of(), _library)) {
            Map<String, Object> json = new LinkedHashMap<>();
            for (String key : List.of("id", "label", "zone", "seat", "on", "position", "siteNumber", "comes"))
                if (slot.containsKey(key))
                    json.put(key, slot.get(key));
            slots.add(json);
        }
        Map<String, Object> picks = new LinkedHashMap<>();
        for (Map.Entry<String, String> pick : _heldPicks.entrySet()) {
            Map<String, Object> card = new LinkedHashMap<>();
            card.put("blueprintId", pick.getValue());
            card.put("name", SlotBounds.nameOf(pick.getValue(), _library));
            picks.put(pick.getKey(), card);
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", HELD);
        event.put("additionalCards", _def.additionalCardsInForce().written);
        event.put("slots", slots);
        event.put("picks", picks);
        event.put("change", _heldChange);
        return event;
    }

    /** A held puzzle as heldEvent shows it, for the solver's page; null while none is held.  Inside the game's lock. */
    public Map<String, Object> HeldEvent() {
        return Holding() ? heldEvent() : null;
    }

    /** The cards the solver of a held puzzle has put in its slots so far (slot id -> blueprint); see HoldPicks. */
    private Map<String, String> _heldPicks = Map.of();
    /** How many times the picks so far have been changed (heldEvent's change). */
    private int _heldChange;
    /** The picks a held puzzle starts with (SeedHeldPicks); empty for none. */
    private Map<String, String> _seed = Map.of();

    /**
     * Has a held puzzle start with these cards in its slots, as its picks so far (Change cards: the cards of the game
     * just played, to change one and Submit again).  Those that no longer fit their slots (the file has changed since)
     * are left out.  To be called before Begin; nothing for a game that is not held.
     */
    public void SeedHeldPicks(Map<String, String> picks) {
        _seed = picks == null ? Map.of() : Map.copyOf(picks);
    }

    /** The picks of these that fit their slots, in the order of the slots (a slot not named, or blank, is empty). */
    private Map<String, String> fitting(Map<String, String> picks) {
        Map<String, String> named = new LinkedHashMap<>();
        for (String id : _def.slots.keySet()) {
            String pick = picks.get(id);
            if (pick != null && !pick.isBlank())
                named.put(id, pick.trim());
        }
        Map<String, String> checked = SlotBounds.check(_def, named, false, _library);
        Map<String, String> kept = new LinkedHashMap<>();
        named.forEach((id, pick) -> {
            if (checked.get(id) == null)
                kept.put(id, pick);
        });
        return java.util.Collections.unmodifiableMap(kept);
    }

    /**
     * The solver of a held puzzle has put cards in its slots, changed or emptied them: the picks so far, every one of
     * them (a slot not named is empty).  Kept, and shown to everybody at the game (heldEvent), so that whoever watches
     * sees the slots filled as the solver fills them.  Only the picks that fit their slots are kept; the game is not
     * changed (Submit builds a fresh one).  To be called inside the game's lock.
     * @return Null if every pick was kept; otherwise why not.
     */
    public String HoldPicks(Map<String, String> picks) {
        if (!Holding())
            return "This puzzle is not waiting for its cards";
        Map<String, String> kept = fitting(picks);
        _heldPicks = kept;
        _heldChange++;
        _table.gameState().showSharedScenarioEvent(HELD, JsonUtils.SerializeWithNulls(heldEvent()));
        return kept.size() == picks.values().stream().filter(pick -> pick != null && !pick.isBlank()).count()
                ? null : "Not every card fits its slot: only those that do were kept";
    }

    /** The picks so far of a held puzzle (HoldPicks); empty while none is held. */
    public Map<String, String> HeldPicks() { return _heldPicks; }

    private Map<String, Object> infoEvent() {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "info");
        event.put("id", _def.id);
        event.put("version", _def.version);
        event.put("kind", _def.kind.name().toLowerCase());
        event.put("title", _def.title);
        event.put("coverage", _def.coverageInForce().name().toLowerCase());
        event.put("human", _human);
        event.put("humanSeat", _def.human.key());
        //Whether the seats take turns (each playing both roles), or the person's seat keeps its role all game
        event.put("twoSided", !_def.oneSided);
        //How the game opens: the board laid out ("board"), or the game's own opening played ("game")
        event.put("opening", _def.setup.realOpening ? "game" : "board");
        event.put("opponent", _opponent);
        event.put("opponentName", _def.opponentDisplayName());
        event.put("autoAccept", _def.autoAccept);
        event.put("autoDismissDeckReveal", _def.dismissesDeckReveal());
        //(null: the person's own speed)
        event.put("animationSpeed", _def.animationSpeed);
        //How far a bubble sits from what it points at where its message does not say; null for the stock distance
        event.put("bubbleGap", _def.bubbleGap);
        //Set if the game did not start at the beginning: the checkpoint step it was brought back to
        event.put("resumedAt", _resumedAt);
        event.put("campaign", _campaign);
        //Whether the person is writing the scenario as they play it (the authoring panel goes with this)
        event.put("author", _author != null);
        //...or playing a draft of it as a player would, to see what they will see
        event.put("draftTest", _draftTest);
        //Edit mode and play mode (a sandbox): what the person may change in edit mode, and whether Stop or Start
        // would be taken now.  Sent again whenever one of these changes (see AfterActions).
        event.put("mode", Stopped() ? "edit" : "play");
        event.put("level", _sandbox != null ? _def.level() : "none");
        event.put("tools", _sandbox != null ? _sandbox.Tools() : List.of());
        event.put("canStop", _sandbox != null && _sandbox.CanStop());
        event.put("canStart", _sandbox != null && _sandbox.CanStart());
        puzzleInfo(event);
        //The hidden piles the person may look in (options.openPiles); their cards are the person's alone to ask for
        List<String> open = new ArrayList<>();
        for (ScenarioDefinition.OpenPile pile : _def.openPiles)
            open.add(pile.written);
        event.put("openPiles", open);
        //The seats: which the person looks from, who plays the other one, and whose decision the game waits on
        event.putAll(SeatState());
        return event;
    }

    /**
     * @param opponents Whether the step is the opponent's: its messages are then all there is to it, and the person
     *                  is asked to say when they have read them.
     */
    private Map<String, Object> stepEvent(Ruling ruling, boolean opponents) {
        Step step = ruling.step();
        ScenarioDirector.Presentation shown = ruling.shown();
        Map<String, Integer> cards = new LinkedHashMap<>();
        //Where on its card each printed thing a message points at is: "frodo:strength" -> {left, top, width, height}
        Map<String, double[]> parts = new LinkedHashMap<>();

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "step");
        event.put("step", step.number);
        //(one of the steps of a block: which of them, counting from 1; 0 for a step of the script itself)
        event.put("sub", step.sub);
        event.put("name", step.id);
        event.put("seat", opponents ? "opponent" : "human");
        //A step that waits to be read: an opponent's (which then acts), or a pause over the person's own decision
        event.put("acknowledge", opponents || step.pause);
        event.put("pause", step.pause);
        event.put("checkpoint", step.checkpoint);
        //Where the game is, for the person: the role they play now (in a two-sided game the Free Peoples player on
        // their own turns, the Shadow player on the opponent's), whose turn it is, and which turn
        event.put("role", ScenarioParser.roleName(_table.RoleOf(_human)));
        event.put("turnOf", _table.TurnSeat() == _def.human ? "human" : "opponent");
        event.put("turn", _table.gameState().getTurnNumber());
        //The last checkpoint reached, this step's own included: while it is set, starting the scenario again with
        // from=checkpoint picks up there.  Null before any has been reached.
        event.put("lastCheckpoint", _lastCheckpoint == 0 ? null : _lastCheckpoint);

        //The last message shown when the decision arrives stays up while the person answers; the ones before it
        // each wait for "Next".  A message tied to a moment inside the answering is part of the answering.
        RenderedMessage lastAtStart = null;
        for (RenderedMessage message : shown.messages())
            if (message.message().on == null)
                lastAtStart = message;
        List<Map<String, Object>> messages = new ArrayList<>();
        for (RenderedMessage message : shown.messages()) {
            Advance advance = message.message().advance;
            if (opponents || step.pause) {
                //Nothing here waits for an answer: there is none to give until the step has been read
                if (advance == null || advance == Advance.DECISION)
                    advance = Advance.NEXT;
            } else if (advance == null) {
                advance = message == lastAtStart || message.message().on != null ? Advance.DECISION : Advance.NEXT;
            }
            messages.add(messageJson(message, advance));
            //Which of the step's messages it is, counting from 0 as the file has them: with conditions ('require'),
            // some may not be said, and the authoring panel knows a message by its place in the file
            messages.getLast().put("index", step.messages.indexOf(message.message()));
            noteCards(message.message(), cards);
            noteParts(message.message(), parts);
        }
        event.put("messages", messages);
        event.put("parts", parts);

        Allow allow = step.allow;
        if (opponents || shown.allowed() == null || allow == null) {
            event.put("allow", null);
        } else {
            Map<String, Object> allowed = new LinkedHashMap<>();
            allowed.put("answers", shown.allowed());
            allowed.put("pass", shown.passAllowed());
            allowed.put("otherwise", text(allow.otherwise));
            Map<String, String> hints = new LinkedHashMap<>();
            for (Map.Entry<String, String> hint : allow.hints.entrySet()) {
                hints.put(hint.getKey(), text(hint.getValue()));
                noteCard(hint.getKey(), cards);
            }
            allowed.put("hints", hints);
            event.put("allow", allowed);
        }
        event.put("cards", cards);
        return event;
    }

    private Map<String, Object> messageJson(RenderedMessage rendered, Advance advance) {
        Message message = rendered.message();
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("header", rendered.header());
        json.put("html", _renderer.render(rendered.text()));
        //(the first of them by itself as well, which is all there was before a message could point at several things:
        // the recorded games of that time say it so, and the client reads either)
        json.put("anchor", message.anchor.isEmpty() ? null : message.anchor.getFirst());
        json.put("anchors", message.anchor);
        json.put("gap", message.gap);
        json.put("highlight", message.highlight);
        json.put("highlightStyle", message.highlightStyle);
        json.put("avoid", message.avoid);
        json.put("side", message.side);
        json.put("advance", advance.name().toLowerCase());
        json.put("advanceCard", message.advanceCard);
        List<Map<String, String>> choices = new ArrayList<>();
        for (Map.Entry<String, String> choice : message.choices.entrySet()) {
            Map<String, String> button = new LinkedHashMap<>();
            button.put("name", choice.getKey());
            button.put("label", choice.getValue());
            choices.add(button);
        }
        json.put("choices", choices);
        if (message.on == null) {
            json.put("on", null);
        } else {
            Map<String, Object> on = new LinkedHashMap<>();
            on.put("moment", message.on.kind().name().toLowerCase());
            on.put("card", message.on.card());
            json.put("on", on);
        }
        json.put("zoom", message.zoom == null ? null : CardFaces.describe(_def, message.zoom, _library));
        return json;
    }

    /** Collects the cards a message refers to, with the IDs they have at this moment. */
    private void noteCards(Message message, Map<String, Integer> cards) {
        for (String target : message.anchor)
            noteCard(Anchors.cardAlias(target), cards);
        for (String target : message.highlight)
            noteCard(Anchors.cardAlias(target), cards);
        for (String target : message.avoid)
            noteCard(Anchors.cardAlias(target), cards);
        if (message.on != null)
            noteCard(message.on.card(), cards);
        noteCard(message.advanceCard, cards);
    }

    private void noteParts(Message message, Map<String, double[]> parts) {
        List<String> anchors = new ArrayList<>(message.highlight);
        anchors.addAll(message.avoid);
        anchors.addAll(message.anchor);
        for (String anchor : anchors) {
            String part = Anchors.printedPart(anchor);
            if (part == null)
                continue;
            String alias = Anchors.cardAlias(anchor);
            double[] rect = CardFaces.region(_def, alias, part, _library);
            if (rect != null)
                parts.put(alias + ":" + part.toLowerCase(), rect);
        }
    }

    private void noteCard(String alias, Map<String, Integer> cards) {
        if (alias == null)
            return;
        PhysicalCard card;
        try {
            card = _table.Card(alias);
        } catch (IllegalStateException exp) {
            //(a card named before the cards are dealt, in a game whose own opening is played: the scenario's mistake,
            // and nothing to point at)
            problem(exp.getMessage());
            return;
        }
        cards.put(alias, card.getCardId());
    }

    /* ---- the opening ---- */

    /**
     * Says that the person has already read the scenario's opening on the page that started this game: they started
     * it from there (Start again, Change cards), so it is not shown to them again by itself.  To be called before
     * Begin.
     */
    public void SetBriefed(boolean briefed) {
        _briefed = briefed;
    }

    /**
     * Whether the page is to show the scenario's opening by itself when it arrives at this game: the person comes to
     * the scenario here (from the Game Hall, or the campaign's previous scenario), a puzzle held for its picks among
     * them.  Not where they have been here already: a game built with their picks, one picked up at a checkpoint or
     * taken back, one started again from the page (SetBriefed).  Nor where an author is writing the draft at the
     * table: they read it from the scenario's menu, and each of its messages is put up as they work on it.
     */
    public boolean BriefingShows() {
        return !_def.opening.isEmpty() && !_briefed && _picks.isEmpty() && !_followed && _author == null && _runTo == null;
    }

    /**
     * Authoring: the opening has been changed, and is put on the page again as it now is (not shown by itself).  To be
     * called inside the game's lock.
     */
    public void BriefingChanged() {
        if (_begun)
            show(BRIEFING, briefingEvent(false));
    }

    /**
     * The scenario's opening, for the page to show over the table and to read again from the scenario's menu: {type:
     * "briefing", shows (whether the page shows it by itself on arriving, see BriefingShows), messages (as a step's
     * are, each waiting for Next unless it waits for a card's information), cards (the card id of each name the
     * messages point at that is on the table now), parts}.  It is kept as the last of its kind, so a page that
     * connects again is sent it again.
     */
    private Map<String, Object> briefingEvent(boolean shows) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("type", "briefing");
        event.put("shows", shows);
        Map<String, Integer> cards = new LinkedHashMap<>();
        Map<String, double[]> parts = new LinkedHashMap<>();
        List<Map<String, Object>> messages = new ArrayList<>();
        for (int i = 0; i < _def.opening.size(); i++) {
            Message message = _def.opening.get(i);
            RenderedMessage rendered = new RenderedMessage(message,
                    message.header == null ? null : Templates.render(_table, message.header), Templates.render(_table, message.text));
            messages.add(messageJson(rendered, message.advance == null ? Advance.NEXT : message.advance));
            messages.getLast().put("index", i);
            //(a slot's card is not on a held puzzle's table, and the game's own opening deals its cards later: what is
            // not there is not pointed at, and is no fault of the scenario's)
            for (String alias : briefingCards(message))
                if (_table.HasCard(alias))
                    cards.put(alias, _table.Card(alias).getCardId());
            noteParts(message, parts);
        }
        event.put("messages", messages);
        event.put("cards", cards);
        event.put("parts", parts);
        return event;
    }

    /** The cards an opening message points at, outlines or keeps clear of, and the one whose information it waits for. */
    private static List<String> briefingCards(Message message) {
        List<String> aliases = new ArrayList<>();
        for (List<String> anchors : List.of(message.anchor, message.highlight, message.avoid))
            for (String target : anchors)
                if (Anchors.cardAlias(target) != null)
                    aliases.add(Anchors.cardAlias(target));
        if (message.advanceCard != null)
            aliases.add(message.advanceCard);
        return aliases;
    }

    /* ---- puzzles: the picks, holding, the judging moment, the score, unlisted solutions ---- */

    /** The solver's picks this game was built with (slot id -> blueprint); empty if none. */
    private final Map<String, String> _picks;
    /** The person's best score before this game (scenario_progress.best_score); null if they have none. */
    private Integer _previousBest;
    private Integer _score;
    private boolean _unlisted;

    /** The picks this game was built with, slot id -> blueprint; empty for none. */
    public Map<String, String> Picks() { return _picks; }

    /**
     * Whether this is a puzzle waiting for its picks: it has slots and none of them was filled.  Such a game is laid out
     * with its slots empty and held: nobody is asked anything, the opponent does nothing, and the page is told it is
     * in edit mode.  It is never played: a game built with the picks takes its place.  (A game with an author is not
     * held: the author plays the draft with its slots as they are.)
     */
    public boolean Holding() {
        return !_def.slots.isEmpty() && _picks.isEmpty() && _author == null;
    }

    /** The person's best score so far, for the end of the game to compare this one's with.  To be called before Begin. */
    public void SetPreviousBest(Integer best) {
        _previousBest = best;
    }

    /** The score this game ended with (outcome.score); null while it goes on, or for an unscored scenario. */
    public Integer Score() { return _score; }

    /**
     * Whether this game solved its puzzle with picks that none of the author's solutions lists.  Never for a puzzle
     * with no slots: there is nothing to compare.
     */
    public boolean Unlisted() { return _unlisted; }

    /** A scored scenario whose own end is the end: no 'win' anywhere, so it is complete once it has been played out. */
    static boolean scoredToTheEnd(ScenarioDefinition def) {
        return def.outcome.score != null && def.outcome.win == null && (def.outcome.judge == null || def.outcome.judge.win() == null);
    }

    /** The judging moment has come: won or failed, as the judge found, with the scenario's usual closing words. */
    private void judged(ScenarioTable.Verdict verdict) {
        _score = verdict.score();
        if (verdict.won())
            finish(Result.COMPLETE, closing(_def.outcome.winMessages), null, false, true);
        else
            finish(Result.FAILED, closing(_def.outcome.loseMessages), text(_def.outcome.loseMessage), false, true);
    }

    /**
     * What the end of a puzzle tells the page: its score ({value, label, better, best}, best counting this game's if it
     * counts: a complete one), and whether it was solved with picks no listed solution has (unlisted).
     */
    private void puzzleEnd(Result result, Map<String, Object> event) {
        ScenarioDefinition.Score scored = _def.outcome.score;
        if (scored != null && _score == null && result != Result.ERROR && result != Result.ABANDONED)
            _score = _table.Score();
        if (scored == null) {
            event.put("score", null);
        } else {
            Map<String, Object> score = new LinkedHashMap<>();
            score.put("value", _score);
            score.put("label", scored.label());
            score.put("better", scored.higherBetter() ? "higher" : "lower");
            Integer best = _previousBest;
            if (result == Result.COMPLETE && _score != null)
                best = better(scored, best, _score);
            score.put("best", best);
            //(whether this game's is the best so far: the page's "a new best")
            score.put("newBest", result == Result.COMPLETE && _score != null && !_score.equals(_previousBest) && _score.equals(best));
            event.put("score", score);
        }
        _unlisted = result == Result.COMPLETE && !_def.slots.isEmpty() && !_picks.isEmpty()
                && _def.solutions.stream().noneMatch(solution -> SlotBounds.same(solution.picks(), _picks, _library));
        event.put("unlisted", _unlisted);
    }

    /** The better of two scores, as the scenario counts better; the one that is there if the other is not. */
    public static Integer better(ScenarioDefinition.Score scored, Integer one, Integer other) {
        if (one == null)
            return other;
        if (other == null)
            return one;
        return scored.higherBetter() ? Math.max(one, other) : Math.min(one, other);
    }

    /**
     * The cards of the hidden piles the scenario lets the person look in (options.openPiles), for their page:
     * {cards: [...]}, each as BoardView describes a card (its pile as its zone, its seat as its owner, its place in
     * the pile as `at`, 0 for a deck's top), pile by pile in OpenPile's order.  Only read: no deck is shuffled or put in
     * another order, and nothing is revealed, so nothing a card or rules.forbid looks for happens.  Null for a scenario
     * that opens none.  Asked for on the person's behalf only (see LotroGameMediator.scenarioPiles).
     */
    public Map<String, Object> OpenPiles() {
        if (_def.openPiles.isEmpty())
            return null;
        Map<PhysicalCard, Integer> places = BoardView.places(_table);
        List<Map<String, Object>> cards = new ArrayList<>();
        for (ScenarioDefinition.OpenPile pile : _def.openPiles) {
            Seat seat = pile.opponents ? _def.human.other() : _def.human;
            String player = _table.Player(seat);
            com.gempukku.lotro.game.state.GameState state = _table.gameState();
            List<? extends PhysicalCard> there = switch (pile.zone) {
                case DECK -> state.getDeck(player);
                case HAND -> state.getHand(player);
                default -> state.getAdventureDeck(player);
            };
            for (int at = 0; at < there.size(); at++) {
                com.gempukku.lotro.game.PhysicalCardImpl card = (com.gempukku.lotro.game.PhysicalCardImpl) there.get(at);
                String alias = _table.AliasOf(card);
                Map<String, Object> json = BoardView.card(_table, alias != null ? alias : "card" + card.getCardId(), card, seat, places);
                json.put("at", at);
                cards.add(json);
            }
        }
        Map<String, Object> piles = new LinkedHashMap<>();
        piles.put("cards", cards);
        return piles;
    }

    /**
     * What the page is told of a puzzle in the info event: mode ("edit" while it waits for its picks, otherwise
     * "play"), level ("puzzle" for a puzzle with slots, otherwise "none"), undo (whether taking back is allowed), and
     * for a puzzle with slots, each slot (see slotInfo) and additionalCards (the row of the table, as the solver sees
     * it, that shows the slots with no place on the table: ScenarioDefinition.AdditionalCards' written name).
     */
    private void puzzleInfo(Map<String, Object> event) {
        //(a sandbox has said its own mode and level: see infoEvent)
        if (Holding())
            event.put("mode", "edit");
        if (!_def.slots.isEmpty())
            event.put("level", "puzzle");
        event.put("undo", _def.undoAllowed());
        if (!_def.slots.isEmpty()) {
            event.put("slots", slotInfo(_def, _picks, _library));
            event.put("additionalCards", _def.additionalCardsInForce().written);
        }
    }

    /**
     * Each slot as the page shows it: [{id, label, zone, seat, on, position, bound, pool, filter, overlap, comes:
     * {tokens, wounds}, pick, pickName}].  'bound' is the search that finds what it may hold (the pool and the slot's
     * filter, as one text); where the two say the same key, 'overlap' lists it, and the page searches with 'pool' and
     * 'filter' each (see SlotBounds).  'pick' is the blueprint in it, null while it is empty.
     */
    public static List<Map<String, Object>> slotInfo(ScenarioDefinition def, Map<String, String> picks, LotroCardBlueprintLibrary library) {
        List<Map<String, Object>> slots = new ArrayList<>();
        for (ScenarioDefinition.Slot slot : def.slots.values()) {
            Map<String, Object> json = new LinkedHashMap<>();
            json.put("id", slot.id());
            json.put("label", slot.label());
            json.put("zone", ScenarioParser.slotZoneName(slot.zone()));
            json.put("seat", slot.seat() == def.human ? "human" : "opponent");
            json.put("on", slot.on());
            json.put("position", slot.position());
            json.put("bound", SlotBounds.bound(def, slot));
            json.put("pool", def.pool);
            json.put("filter", slot.filter());
            json.put("overlap", SlotBounds.overlap(def, slot));
            Map<String, Object> comes = new LinkedHashMap<>();
            comes.put("tokens", slot.tokens());
            comes.put("wounds", slot.wounds());
            json.put("comes", comes);
            String pick = picks.get(slot.id());
            json.put("pick", pick);
            json.put("pickName", pick == null ? null : SlotBounds.nameOf(pick, library));
            slots.add(json);
        }
        return slots;
    }

    /** A solution's answers, for the script playing itself to give where it has none for the person (see PlayAnswers). */
    private List<ScenarioDefinition.Answer> _tape = List.of();
    private int _taped;

    /**
     * Has the script, as it plays itself (RunTo), give the person these answers, one after another, wherever it has
     * no answer of its own for them: a solution played through.  To be called before Begin, with a RunTo past the
     * last step.
     */
    public void PlayAnswers(List<ScenarioDefinition.Answer> answers) {
        _tape = answers == null ? List.of() : List.copyOf(answers);
        _taped = 0;
    }

    /** Whether a solution's answers have the next answer to this decision (the person's, with no answer of the script's). */
    private boolean onTape(Ruling ruling) {
        return _taped < _tape.size() && ruling.player().equals(_human) && ruling.problem() == null
                && (ruling.answer() == null || ruling.noAnswer() != null) && (ruling.step() == null || !ruling.step().pause);
    }

    /** How many of a solution's answers the script gave as it played itself (see PlayAnswers). */
    public int AnswersPlayed() { return _taped; }

    /* ---- the other seat: who plays it (a sandbox's otherSeat), and the table seen from it (the flip) ---- */

    /** A journal note: who plays a sandbox's other seat from here on; its value script, bot or person. */
    static final String OTHER_SEAT_NOTE = "sandbox.otherSeat";

    /** Who plays a sandbox's other seat now: options.otherSeat, then as the person sets it (SetOtherSeat). */
    private ScenarioDefinition.OtherSeat _otherSeat = ScenarioDefinition.OtherSeat.SCRIPT;
    /** The seat the person's page shows the table from (see Look); null for the seat they sit in. */
    private Seat _looking;

    /** Who plays a sandbox's other seat now; null for a scenario that is not a sandbox (or has an author). */
    public ScenarioDefinition.OtherSeat OtherSeat() {
        return _sandbox == null ? null : _otherSeat;
    }

    /** Who can be given a sandbox's other seat here, as the page offers it: script, bot (if this server has one), person. */
    public List<String> OtherSeats() {
        if (_sandbox == null)
            return List.of();
        List<String> choices = new ArrayList<>();
        choices.add("script");
        if (_bot != null)
            choices.add("bot");
        choices.add("person");
        return choices;
    }

    /**
     * Whether whoever plays the opponent's seat answers it by itself (its script, orders, fallback, the bot, or the
     * author through AuthorAnswers): everywhere but a sandbox whose other seat the person plays.
     */
    public boolean OpponentAnswersItself() {
        return _sandbox == null || _otherSeat != ScenarioDefinition.OtherSeat.PERSON;
    }

    /**
     * Whether an answer of the person's to this player's decision is to be taken: their own, always; the other
     * seat's, in a sandbox whose other seat they play, or when the authoring tool has left that decision for the
     * author.  (Elsewhere the other seat answers for itself, and an answer of the person's would race it.)
     */
    public boolean PersonAnswersFor(String player) {
        if (player.equals(_human))
            return true;
        if (!player.equals(_opponent))
            return false;
        if (_sandbox != null)
            return _otherSeat == ScenarioDefinition.OtherSeat.PERSON;
        return _author != null && _held != null && _held.player().equals(player);
    }

    /**
     * The person gives a sandbox's other seat to the script, the bot or themselves.  Allowed whether the game is
     * stopped or not.  It is written in the journal (a game taken back or built again has it as it was at that
     * point), and is a place to go back to.  If the other seat is waiting on a decision, whoever now plays it is
     * given it at once (and given to the person, it waits).  To be called inside the game's lock.
     * @param to "script", "bot" or "person".
     * @return Null if done; otherwise why not.
     */
    public String SetOtherSeat(String to) {
        if (_sandbox == null)
            return "Only a sandbox's other seat can be given to the bot or to you.";
        if (_result != null || _table.GameIsFinished())
            return "The game is over.";
        ScenarioDefinition.OtherSeat seat;
        try {
            seat = ScenarioDefinition.OtherSeat.valueOf(to == null ? "" : to.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exp) {
            return "'" + to + "' is not who can play the other seat: it is " + String.join(", ", OtherSeats()) + ".";
        }
        if (seat == ScenarioDefinition.OtherSeat.BOT && _bot == null)
            return "This server has no bot to play the other seat.";
        if (seat == _otherSeat)
            return null;
        _sandbox.Point(otherSeatLabel(seat));
        _table.Journal().note(_human, OTHER_SEAT_NOTE, seat.name().toLowerCase(java.util.Locale.ROOT));
        otherSeat(seat);
        otherSeatChanged();
        return null;
    }

    private String otherSeatLabel(ScenarioDefinition.OtherSeat seat) {
        return "Gave the " + _def.human.other().key() + " seat to " + switch (seat) {
            case SCRIPT -> "the script";
            case BOT -> "the bot";
            case PERSON -> "you";
        };
    }

    private void otherSeat(ScenarioDefinition.OtherSeat seat) {
        _otherSeat = seat;
        //(played by the bot, the opponent's rules are fallback: bot's, with none of the sandbox's or the eager one's)
        _session.Director().FallbackInstead(seat == ScenarioDefinition.OtherSeat.BOT ? Fallback.BOT : null);
    }

    /** A note of a journal this game follows: who plays the other seat from there on, written into this game's journal too. */
    private void followOtherSeat(GameJournal.Entry note) {
        if (!note.detail().equals(OTHER_SEAT_NOTE))
            return;
        ScenarioDefinition.OtherSeat seat = ScenarioDefinition.OtherSeat.valueOf(note.value().toUpperCase(java.util.Locale.ROOT));
        _sandbox.Point(otherSeatLabel(seat));
        _table.Journal().note(_human, OTHER_SEAT_NOTE, note.value());
        otherSeat(seat);
    }

    /**
     * Whoever now plays the other seat is given the decision it is waiting on, if any: the script or the bot answers
     * it (ruled on afresh, where no step has it, for the orders and fallback now in force); the person is left to.
     */
    private void otherSeatChanged() {
        if (!_begun)
            return;
        if (_otherSeat == ScenarioDefinition.OtherSeat.PERSON) {
            //(an answer of the script's or the bot's that is on its way is dropped: see LotroGameMediator)
            _move = null;
            return;
        }
        Ruling ruling = _session.Ruling(_opponent);
        if (ruling == null || _table.userFeedback().getAwaitingDecision(_opponent) != ruling.decision())
            return;
        if (ruling.step() == null)
            _session.Reroute(_opponent);
        else
            act(ruling);
    }

    /**
     * Whether the person may look at the table from the other seat (LotroGameMediator.sandboxFlip): in a sandbox,
     * and for an author at the table, who answers for the opponent already.
     */
    public boolean CanFlip() {
        return _sandbox != null || _author != null;
    }

    /** The seat the person's page shows the table from: the one they sit in, unless they have flipped it. */
    public Seat Looking() {
        return _looking != null ? _looking : _def.human;
    }

    /**
     * The person's page now shows the table from this seat (LotroGameMediator.sandboxFlip, which gives the page its
     * channel).  Not written in the journal: it changes what one page is shown, not the game.  The info event is sent
     * again, saying so.  To be called inside the game's lock.
     */
    public void Look(Seat seat) {
        _looking = seat == _def.human ? null : seat;
        sandboxShown();
    }

    /** The seat whose decision the game is waiting on ("freeps" or "shadow"); the person's if both; null if neither, or the game is over. */
    public String WaitingOn() {
        if (_table.GameIsFinished() || _result != null)
            return null;
        if (_table.userFeedback().getAwaitingDecision(_human) != null)
            return _def.human.key();
        if (_table.userFeedback().getAwaitingDecision(_opponent) != null)
            return _def.human.other().key();
        return null;
    }

    /**
     * What the info event and a sandbox's state say of the seats: {seat (looked from), otherSeat (null but in a
     * sandbox), otherSeats, waitingOn, canFlip}.
     */
    public Map<String, Object> SeatState() {
        Map<String, Object> seats = new LinkedHashMap<>();
        seats.put("seat", Looking().key());
        seats.put("otherSeat", OtherSeat() == null ? null : OtherSeat().name().toLowerCase(java.util.Locale.ROOT));
        seats.put("otherSeats", OtherSeats());
        seats.put("waitingOn", WaitingOn());
        seats.put("canFlip", CanFlip());
        return seats;
    }
}
