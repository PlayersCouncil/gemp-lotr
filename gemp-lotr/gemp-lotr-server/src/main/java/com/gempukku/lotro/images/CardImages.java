package com.gempukku.lotro.images;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.common.AppConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

/**
 * Where a card's picture is, for everything the server names a picture in itself: a share link's preview, a deck's or
 * a draft's page.  The answer is the browser's: the card image table the Angular app is built with
 * (gemp-lotr-frontend: scripts/extract-card-data.mjs builds it from lotrtcg-card-data, so from the wiki, and
 * core/cards/card-blueprint.ts reads it), which the app's build leaves in the web root as {@value #TABLE}.  It is
 * re-read when the file changes, so a new build of the app is picked up without a restart.
 *
 * <p>No picture's address is worked out here from a card's number: a card the table has no picture for has none
 * (null), and so has every card while the app has not been built.
 */
public class CardImages {
    private static final Logger _log = LogManager.getLogger(CardImages.class);

    /** the card image table, relative to the web root */
    public static final String TABLE = "ng/card-images.json";

    // "1_2T": the tengwar printing of 1_2 (the T follows the card number)
    private static final Pattern TENGWAR = Pattern.compile("(_\\d+)T");
    // a whole address, or a path of this site: used as it is
    private static final Pattern ADDRESS = Pattern.compile("^(?:[A-Za-z][A-Za-z0-9+.-]*:|/).*");

    private static CardImages _standard;

    private final File _table;
    private JSONObject _cards = new JSONObject();
    private JSONObject _local = new JSONObject();
    private String _pictures = "";
    private String _fingerprint = null;

    /** @param webRoot the web root the table is read from; null for none (no card has a picture then) */
    public CardImages(File webRoot) {
        _table = webRoot == null ? null : new File(webRoot, TABLE);
    }

    /** The table of this server's own web root (web.path). */
    public static synchronized CardImages standard() {
        if (_standard == null) {
            String webPath = AppConfig.getWebPath();
            _standard = new CardImages(webPath == null ? null : new File(webPath));
        }
        return _standard;
    }

    /**
     * @param blueprintId as the game names the card, markers and all ("1_2", "1_2*", "1_2T")
     * @return the address of the card's picture (https://..., or a path of this site starting with / for a picture
     * Gemp serves itself), or null when it has none
     */
    public synchronized String imageUrl(String blueprintId) {
        if (blueprintId == null)
            return null;
        load();
        boolean tengwar = TENGWAR.matcher(blueprintId).find();
        String bare = TENGWAR.matcher(blueprintId.replace("*", "").replace("^", "")).replaceFirst("$1");
        String local = _local.getString(bare);
        if (local != null)
            return address(local);
        JSONObject card = _cards.getJSONObject(bare);
        if (card == null)
            return null;
        String picture = tengwar ? card.getString("tengwar") : null;
        if (picture == null)
            picture = card.getString("image");
        return picture == null ? null : address(picture);
    }

    private String address(String picture) {
        return ADDRESS.matcher(picture).matches() ? picture : _pictures + picture;
    }

    private void load() {
        if (_table == null)
            return;
        String fingerprint = _table.lastModified() + "/" + _table.length();
        if (fingerprint.equals(_fingerprint))
            return;
        _fingerprint = fingerprint;
        _cards = new JSONObject();
        _local = new JSONObject();
        _pictures = "";
        if (!_table.isFile()) {
            _log.warn("No card image table at " + _table.getAbsolutePath()
                    + " (the Angular app has not been built): the server names no card pictures");
            return;
        }
        try {
            JSONObject table = JSON.parseObject(Files.readString(_table.toPath(), StandardCharsets.UTF_8));
            _pictures = table.getString("cdn") + table.getString("size");
            if (table.getJSONObject("cards") != null)
                _cards = table.getJSONObject("cards");
            if (table.getJSONObject("local") != null)
                _local = table.getJSONObject("local");
        } catch (IOException | RuntimeException exp) {
            _log.warn("Could not read the card image table " + _table.getAbsolutePath() + ": " + exp.getMessage());
        }
    }
}
