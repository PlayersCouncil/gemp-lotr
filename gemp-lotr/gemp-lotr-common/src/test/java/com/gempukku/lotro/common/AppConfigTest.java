package com.gempukku.lotro.common;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class AppConfigTest {
    private final Map<String, String> _environment = new HashMap<>();

    private String resolve(String value) {
        return AppConfig.resolve(value, _environment::get);
    }

    @Test
    public void aValueWithNothingToResolveIsLeftAsItIs() {
        assertNull(resolve(null));
        assertEquals("", resolve(""));
        assertEquals("/etc/gemp-lotr/web/", resolve("/etc/gemp-lotr/web/"));
        assertEquals("/* ping */ select 1", resolve("/* ping */ select 1"));
        // the regular expression that is origin.allowed.pattern, and a password someone put a dollar in
        assertEquals("^.*$", resolve("^.*$"));
        assertEquals("pa$word1", resolve("pa$word1"));
        // only the form with a default is one of ours
        assertEquals("${DB_CONTAINER_NAME}", resolve("${DB_CONTAINER_NAME}"));
        assertEquals("$DB_CONTAINER_NAME", resolve("$DB_CONTAINER_NAME"));
    }

    @Test
    public void theEnvironmentWinsAndTheDefaultIsForWhenItSaysNothing() {
        assertEquals("gempuser", resolve("${MYSQL_USER:-gempuser}"));

        _environment.put("MYSQL_USER", "someone");
        assertEquals("someone", resolve("${MYSQL_USER:-gempuser}"));
    }

    @Test
    public void aVariableLeftBlankIsAsIfUnset() {
        // docker/.env.example lists the PC account's settings with nothing after the equals sign
        _environment.put("SSO_MODE", "");
        _environment.put("MYSQL_USER", "   ");
        assertEquals("test", resolve("${SSO_MODE:-test}"));
        assertEquals("gempuser", resolve("${MYSQL_USER:-gempuser}"));
    }

    @Test
    public void theDefaultCanBeEmptyOrAnAddress() {
        assertEquals("", resolve("${SSO_ISSUER:-}"));
        assertEquals("http://localhost:1630", resolve("${SSO_ISSUER:-http://localhost:1630}"));
        assertEquals("^.*$", resolve("${ORIGIN:-^.*$}"));

        _environment.put("SSO_ISSUER", "https://auth.lotrtcgpc.net");
        assertEquals("https://auth.lotrtcgpc.net", resolve("${SSO_ISSUER:-}"));
        assertEquals("https://auth.lotrtcgpc.net", resolve("${SSO_ISSUER:-http://localhost:1630}"));
    }

    @Test
    public void onlyThePlaceholderIsReplacedAndAValueCanHoldSeveral() {
        String url = "jdbc:mysql://${DB_CONTAINER_NAME:-db}:3306/${MYSQL_DATABASE:-gemp_db}";
        assertEquals("jdbc:mysql://db:3306/gemp_db", resolve(url));

        _environment.put("DB_CONTAINER_NAME", "gemp_db_2");
        assertEquals("jdbc:mysql://gemp_db_2:3306/gemp_db", resolve(url));

        _environment.put("MYSQL_DATABASE", "another");
        assertEquals("jdbc:mysql://gemp_db_2:3306/another", resolve(url));
    }

    @Test
    public void whatTheEnvironmentHoldsIsTakenAsItIs() {
        // a password with a dollar, a backslash or a placeholder of its own in it is not read a second time
        _environment.put("MYSQL_PASSWORD", "p$1\\w${MYSQL_USER:-x}");
        assertEquals("p$1\\w${MYSQL_USER:-x}", resolve("${MYSQL_PASSWORD:-gemppassword}"));
    }

    /**
     * docker/.env is the one place a server is set up, and docker/.env.example is what it is copied from: a
     * variable gemp-lotr.properties reads that is not listed there is a setting nobody will find.
     */
    @Test
    public void everyVariableThePropertiesFileReadsIsListedInTheDockerEnvExample() throws Exception {
        java.nio.file.Path example = java.nio.file.Path.of("../docker/.env.example");
        org.junit.Assume.assumeTrue(java.nio.file.Files.isRegularFile(example));
        java.util.Set<String> listed = new java.util.TreeSet<>();
        for (String line : java.nio.file.Files.readAllLines(example))
            if (!line.startsWith("#") && line.contains("="))
                listed.add(line.substring(0, line.indexOf('=')).trim());

        // the values as the file gives them, comments left out: its heading explains the form with a ${NAME:-default}
        java.util.Properties file = new java.util.Properties();
        try (java.io.InputStream in = AppConfig.class.getResourceAsStream("/gemp-lotr.properties")) {
            file.load(in);
        }
        java.util.Set<String> read = new java.util.TreeSet<>();
        java.util.regex.Pattern placeholder = java.util.regex.Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_]*):-");
        for (String name : file.stringPropertyNames()) {
            java.util.regex.Matcher variable = placeholder.matcher(file.getProperty(name));
            while (variable.find())
                read.add(variable.group(1));
        }
        assertTrue("the bots' settings are among them: " + read, read.contains("BOT_COUNCIL_OPTIONS"));
        read.removeAll(listed);
        assertEquals("read by gemp-lotr.properties and missing from docker/.env.example", java.util.Set.of(), read);
    }

    @Test
    public void theBotsAreThePlainOnesWithNothingInTheEnvironment() {
        for (String name : new String[]{"bot.models", "bot.notes", "bot.council", "bot.council.cards",
                "bot.council.options", "bot.council.transcript"})
            assertEquals(name, "", AppConfig.getProperty(name));
    }

    @Test
    public void thePropertiesFileItselfResolvesWithNothingInTheEnvironment() {
        // what a run outside Docker gets (an IDE, these tests): the container's own addresses
        assertEquals("80", AppConfig.getProperty("port"));
        assertEquals("^.*$", AppConfig.getProperty("origin.allowed.pattern"));
    }
}
