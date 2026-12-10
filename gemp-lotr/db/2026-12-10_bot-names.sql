-- The three bots a player can choose at Play > Play Against Bots (BotProfile.java): each plays under its own
-- account, as ~bot and the starter bots do.  The server also adds an account the first time such a bot is seated
-- (BotService.getBotForDeck); this puts them there beforehand.  Safe to run again: a name already there is left alone.

INSERT INTO player (name, password, type, create_ip)
SELECT bot.name, '', 'b', ''
FROM (SELECT '~Snaga-bot' AS name UNION ALL SELECT '~Goblin-bot' UNION ALL SELECT '~Uruk-bot') AS bot
WHERE NOT EXISTS (SELECT 1 FROM player p WHERE p.name = bot.name);
