package com.gempukku.lotro.bots.simulation;

import com.gempukku.lotro.game.LotroFormat;
import com.gempukku.lotro.logic.vo.LotroDeck;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Makes BotVsBot suites out of a folder of deck files laid out as &lt;folder&gt;/&lt;format code&gt;/&lt;deck&gt;.txt
 * (scripts/redbook_decks.py writes one from Red Book's archive): keeps the decks that are legal in their format
 * today, sets a fifth of each format's aside, and pairs each deck with the next one of its format.
 * <pre>
 *   BOT_MAIN=com.gempukku.lotro.bots.simulation.DeckSuite ./bot-vs-bot.sh decks/redbook --train 150 --test 60
 * </pre>
 * writes &lt;folder&gt;/suite-train.txt and suite-test.txt with at most that many matchups a format. The two never share
 * a deck, so a bot fitted on games of the first meets only decks it has not seen in the second. Also writes
 * usual-cards.json: how many copies of each card the training decks of each format hold between them.
 */
public final class DeckSuite {
    public static void main(String[] args) throws IOException {
        Path folder = Path.of(args[0]);
        int train = 150, test = 60;
        long seed = 1;
        for (int i = 1; i < args.length; i++)
            switch (args[i]) {
                case "--train" -> train = Integer.parseInt(args[++i]);
                case "--test" -> test = Integer.parseInt(args[++i]);
                case "--seed" -> seed = Long.parseLong(args[++i]);
                default -> throw new IllegalArgumentException(args[i]);
            }
        BotVsBot.Context ctx = BotVsBot.context(BotVsBot.defaultResources(), com.gempukku.lotro.bots.BotFiles.SHIPPED_MODELS);
        List<String> trainLines = new ArrayList<>(), testLines = new ArrayList<>();
        Map<String, Map<String, Integer>> usual = new TreeMap<>();
        List<Path> formats;
        try (Stream<Path> s = Files.list(folder)) {
            formats = s.filter(Files::isDirectory).sorted().toList();
        }
        for (Path dir : formats) {
            String code = dir.getFileName().toString();
            LotroFormat format = ctx.formats().getFormat(code);
            if (format == null) {
                System.out.printf("%-22s not a format here%n", code);
                continue;
            }
            List<Path> files;
            try (Stream<Path> s = Files.list(dir)) {
                files = s.filter(p -> p.toString().endsWith(".txt")).sorted().toList();
            }
            List<String> legal = new ArrayList<>();
            Map<String, Integer> why = new TreeMap<>();
            for (Path file : files) {
                try {
                    LotroDeck deck = BotVsBot.loadDeck(file.toString(), code, ctx);
                    List<String> errors = format.validateDeck(deck);
                    if (errors.isEmpty())
                        legal.add(file.toString());
                    else
                        why.merge(errors.get(0).replaceAll("[0-9]+", "N").replaceAll(":.*", ""), 1, Integer::sum);
                } catch (RuntimeException e) {
                    why.merge("unreadable", 1, Integer::sum);
                }
            }
            Collections.shuffle(legal, new Random(seed));
            int held = legal.size() / 5;
            // what decks of this format usually hold, from the training decks alone (Belief.Seen reads it)
            Map<String, Integer> counts = new TreeMap<>();
            for (String file : legal.subList(held, legal.size()))
                for (String card : BotVsBot.loadDeck(file, code, ctx).getDrawDeckCards())
                    counts.merge(card, 1, Integer::sum);
            if (!counts.isEmpty())
                usual.put(code, counts);
            pair(code, legal.subList(0, held), test, testLines);
            pair(code, legal.subList(held, legal.size()), train, trainLines);
            System.out.printf("%-22s %4d decks, %4d legal %s%n", code, files.size(), legal.size(),
                    why.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(3).toList());
        }
        Files.writeString(folder.resolve("usual-cards.json"), com.alibaba.fastjson2.JSON.toJSONString(usual));
        Files.write(folder.resolve("suite-train.txt"), trainLines);
        Files.write(folder.resolve("suite-test.txt"), testLines);
        System.out.printf("%d training matchups, %d test matchups%n", trainLines.size(), testLines.size());
    }

    private static void pair(String format, List<String> decks, int most, List<String> out) {
        for (int i = 0; i < decks.size() && i < most && decks.size() > 1; i++)
            out.add(format + " | " + decks.get(i) + " | " + decks.get((i + 1) % decks.size()));
    }
}
