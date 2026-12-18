package com.gempukku.lotro.scenario;

import org.hjson.JsonObject;
import org.hjson.JsonValue;

import java.util.ArrayList;
import java.util.List;

/**
 * A campaign: scenarios meant to be played one after another ("Decipher Puzzles").  A campaign file is HJSON, kept in
 * a campaigns/ folder beside the scenarios it lists:
 *
 *     {
 *         id: decipher
 *         title: Decipher Puzzles
 *         order: 10
 *         scenarios: [
 *             decipher-01-like-this-would-happen
 *             decipher-03-like-this-would-happen-2b
 *         ]
 *     }
 *
 * A campaign does two things: the list of scenarios (Play > Scenarios, My Scenarios) shows its scenarios together
 * under its title, in its order, the campaigns by their order; and a scenario that is part of one ends by offering the
 * next.  Nothing is locked until the one before it has been finished.  A campaign is meant to hold scenarios of one
 * kind (My Scenarios will not put another kind in one); a file that mixes them is shown under each kind's heading
 * with the scenarios of that kind.
 *
 * A player's own campaigns are kept in campaigns/ in their own folder, and written by My Scenarios (toHjson).
 *
 * @param id What the campaign is known as.  A player's own campaign is known as "&lt;player name&gt;/&lt;id&gt;".
 * @param order Where it comes among the campaigns: lower first.
 * @param owner The player whose campaign it is; null for one that ships with the game.
 * @param scenarios The ids of its scenarios, in the order they are to be played.  In a player's own campaign these
 *                  are that player's scenarios, already written as "&lt;player name&gt;/&lt;id&gt;".
 * @param summary What the file says the campaign is about; null if nothing.
 * @param unlock What the file says under unlock, as JSON (nothing reads it yet); null if nothing.
 * @param file The file's name in its campaigns/ folder; null for a campaign not read from a file.
 */
public record ScenarioCampaign(String id, String title, int order, String owner, List<String> scenarios, String summary, String unlock,
                               String file) {
    /** The id its own file gives it: a player's campaign without its owner's name in front. */
    public String fileId() {
        return owner == null ? id : id.substring(owner.length() + 1);
    }

    public ScenarioCampaign withFile(String file) {
        return new ScenarioCampaign(id, title, order, owner, scenarios, summary, unlock, file);
    }

    public ScenarioCampaign withTitle(String title) {
        return new ScenarioCampaign(id, title, order, owner, scenarios, summary, unlock, file);
    }

    public ScenarioCampaign withOrder(int order) {
        return new ScenarioCampaign(id, title, order, owner, scenarios, summary, unlock, file);
    }

    /** @param scenarios Written as they are known (a player's with their name in front). */
    public ScenarioCampaign withScenarios(List<String> scenarios) {
        return new ScenarioCampaign(id, title, order, owner, List.copyOf(scenarios), summary, unlock, file);
    }

    /** The campaign as its file says it: what parse reads back as this campaign. */
    public String toHjson() {
        StringBuilder out = new StringBuilder("{\n");
        out.append("\tid: ").append(fileId()).append('\n');
        out.append("\ttitle: ").append(JsonValue.valueOf(title).toString()).append('\n');
        out.append("\torder: ").append(order).append('\n');
        if (summary != null)
            out.append("\tsummary: ").append(JsonValue.valueOf(summary).toString()).append('\n');
        if (unlock != null)
            out.append("\tunlock: ").append(unlock).append('\n');
        out.append("\tscenarios: [\n");
        for (String scenario : scenarios) {
            String written = owner == null ? scenario : scenario.substring(owner.length() + 1);
            out.append("\t\t").append(written.matches("[A-Za-z0-9_.-]+") ? written : JsonValue.valueOf(written).toString()).append('\n');
        }
        out.append("\t]\n}\n");
        return out.toString();
    }

    /**
     * @param owner The player whose folder the file is in; null for the canonical folder.
     * @throws ScenarioFormatException if the file is not a campaign.
     */
    public static ScenarioCampaign parse(String hjson, String owner) throws ScenarioFormatException {
        JsonValue root;
        try {
            root = JsonValue.readHjson(hjson);
        } catch (RuntimeException exp) {
            throw new ScenarioFormatException("Not valid HJSON: " + exp.getMessage(), exp);
        }
        if (!root.isObject())
            throw new ScenarioFormatException("A campaign file has to be one { object }");
        JsonObject object = root.asObject();
        for (String name : object.names())
            if (!List.of("id", "title", "order", "unlock", "summary", "scenarios").contains(name))
                throw new ScenarioFormatException("campaign: unrecognized field '" + name + "' (known fields: id, title, order, summary, unlock, scenarios)");

        String id = string(object, "id");
        if (id == null || !id.matches("[a-z0-9][a-z0-9-]*"))
            throw new ScenarioFormatException("campaign.id: has to be lowercase letters, digits and dashes");
        String title = string(object, "title");
        if (title == null)
            throw new ScenarioFormatException("campaign.title: is missing");
        int order = 0;
        if (object.get("order") != null) {
            try {
                order = Integer.parseInt(string(object, "order"));
            } catch (NumberFormatException exp) {
                throw new ScenarioFormatException("campaign.order: has to be a whole number");
            }
        }
        JsonValue list = object.get("scenarios");
        if (list == null || !list.isArray())
            throw new ScenarioFormatException("campaign.scenarios: has to be a [list] of scenario ids");
        List<String> scenarios = new ArrayList<>();
        for (JsonValue value : list.asArray()) {
            String scenario = value.isString() ? value.asString().trim() : value.toString();
            if (scenario.isEmpty())
                continue;
            scenario = owner == null ? scenario : owner + "/" + scenario;
            if (scenarios.contains(scenario))
                throw new ScenarioFormatException("campaign.scenarios: '" + scenario + "' is listed twice");
            scenarios.add(scenario);
        }
        JsonValue unlock = object.get("unlock");
        return new ScenarioCampaign(owner == null ? id : owner + "/" + id, title, order, owner, List.copyOf(scenarios),
                string(object, "summary"), unlock == null || unlock.isNull() ? null : unlock.toString(), null);
    }

    private static String string(JsonObject object, String name) {
        JsonValue value = object.get(name);
        if (value == null || value.isNull())
            return null;
        return value.isString() ? value.asString().trim() : value.toString();
    }
}
