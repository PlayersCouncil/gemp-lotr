package com.gempukku.lotro.bots.shape;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.gempukku.lotro.bots.council.CouncilJudge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * When to move again, as fitted by scripts/move_trial.py from asks answered by a toss ({@link MoveTrial}): the chance
 * of winning the game if the fellowship stays and if it moves, each a logistic in the board as the council reads it.
 * It moves where moving is worth more than a margin.
 * <p>
 * A feature is named for a number of {@link CouncilJudge#read} ("mySite", "oppMinionsInPlay", ...), for the site
 * the fellowship is at ("site=4": one where it is there, else nought) or for the wrapped bot's own answer ("innerYes").
 */
public final class MovePolicy {
    private final int[] index;      // into the read; -1 for innerYes; -(10 + s) for site=s
    private final double[] mean, scale, stay, move;
    private final double stayBias, moveBias, margin;

    private MovePolicy(JSONObject o, double margin) {
        List<String> names = new ArrayList<>();
        for (String[] part : new String[][]{CouncilJudge.CONTEXT, CouncilJudge.FREE_PEOPLES, CouncilJudge.SHADOW})
            names.addAll(List.of(part));
        JSONArray features = o.getJSONArray("features");
        index = new int[features.size()];
        for (int i = 0; i < index.length; i++) {
            String f = features.getString(i);
            if (f.equals("innerYes")) index[i] = -1;
            else if (f.startsWith("site=")) index[i] = -(10 + Integer.parseInt(f.substring(5)));
            else if ((index[i] = names.indexOf(f)) < 0) throw new IllegalArgumentException("move policy: no such number as " + f);
        }
        mean = doubles(o.getJSONArray("mean"));
        scale = doubles(o.getJSONArray("scale"));
        stay = doubles(o.getJSONObject("stay").getJSONArray("weights"));
        move = doubles(o.getJSONObject("move").getJSONArray("weights"));
        stayBias = o.getJSONObject("stay").getDoubleValue("bias");
        moveBias = o.getJSONObject("move").getDoubleValue("bias");
        this.margin = margin;
    }

    public static MovePolicy load(String file, double margin) {
        try {
            return new MovePolicy(JSON.parseObject(Files.readString(Path.of(file))), margin);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The chance of winning if the fellowship stays, and if it moves. */
    public double[] chances(double[] read, boolean innerYes) {
        double s = stayBias, m = moveBias;
        for (int i = 0; i < index.length; i++) {
            double x = index[i] >= 0 ? read[index[i]] : index[i] == -1 ? (innerYes ? 1 : 0) : (read[3] == -index[i] - 10 ? 1 : 0);
            double z = (x - mean[i]) / scale[i];
            s += stay[i] * z;
            m += move[i] * z;
        }
        return new double[]{1 / (1 + Math.exp(-s)), 1 / (1 + Math.exp(-(s + m)))};
    }

    public boolean moves(double[] read, boolean innerYes) {
        double[] c = chances(read, innerYes);
        return c[1] - c[0] > margin;
    }

    private static double[] doubles(JSONArray a) {
        double[] out = new double[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.getDoubleValue(i);
        return out;
    }
}
