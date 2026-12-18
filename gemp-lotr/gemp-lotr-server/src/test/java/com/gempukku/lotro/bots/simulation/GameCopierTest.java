package com.gempukku.lotro.bots.simulation;

import com.gempukku.lotro.framework.LoadedLibraries;
import com.gempukku.lotro.common.Phase;
import com.gempukku.lotro.game.LotroCardBlueprintLibrary;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * What a {@link GameCopier} takes for shared by every game. It finds that by walking from the card library, the
 * formats and the static fields of the engine's classes; on a server the walk must stop where the engine ends, or
 * it goes through the whole server (2026-12-16: seating a council ran a server out of heap, the walk having gone
 * from the library's refresh callbacks into the services that had asked for them).
 */
public class GameCopierTest extends LoadedLibraries {
    /** Stands for one of the server's services: not the engine's by its package, with something large behind it. */
    private static final class Service {
        final List<Object> everythingItKnows = new ArrayList<>(List.of(new Object[]{"a table"}, new StringBuilder("a cache")));
    }

    @Test
    public void whoAskedToHearOfAReloadIsNotPartOfTheLibrary() {
        Service service = new Service();
        Runnable callback = () -> service.everythingItKnows.clear();
        _cardLibrary.subscribeToRefreshes(callback);
        try {
            GameCopier copier = new GameCopier(_cardLibrary, _formatLibrary);
            assertTrue("the library itself is shared", copier.shares(_cardLibrary));
            assertFalse("the walk went into the library's callbacks", copier.shares(callback));
            assertFalse("the walk reached a service through its callback", copier.shares(service));
            assertFalse(copier.shares(service.everythingItKnows));
        } finally {
            _cardLibrary.unsubscribeFromRefreshes(callback);
        }
    }

    /** Should the engine come to hold one of the server's objects some other way, the walk stops at it. */
    @Test
    public void anObjectOfTheServersIsSharedWholeAndNotLookedInto() {
        Service service = new Service();
        GameCopier copier = new GameCopier(_cardLibrary, _formatLibrary, List.of(service));
        assertTrue(copier.shares(service));
        assertFalse("the walk went on into one of the server's objects", copier.shares(service.everythingItKnows));
        assertFalse(copier.shares(service.everythingItKnows.get(0)));
    }

    /**
     * The engine's classes are told by name, since a server runs from one jar that holds every class there is. In a
     * test the modules are apart, so the names can be held to the truth: every class of the engine's modules is the
     * engine's by name, and of the server's module only what shares a package with the engine.
     */
    @Test
    public void theEnginesClassesAreTheEnginesByName() {
        for (Class<?> anchor : List.of(LotroCardBlueprintLibrary.class, Phase.class))
            for (Class<?> engine : GameCopier.classesBesides(anchor))
                // but for a tool that is in no package (ValidateCards), which no game is made of
                assertTrue(engine.getName() + " is in an engine module, and GameCopier.isEngine does not know its package",
                        GameCopier.isEngine(engine.getName()) || !engine.getName().contains("."));

        assertFalse(GameCopier.isEngine("io.netty.buffer.PooledByteBufAllocator"));
        assertFalse(GameCopier.isEngine("com.gempukku.lotro.hall.HallServer"));
        assertFalse(GameCopier.isEngine("com.gempukku.lotro.db.DbAccess"));
        assertFalse(GameCopier.isEngine(GameCopier.class.getName()));
        for (Class<?> servers : GameCopier.classesBesides(GameCopier.class))
            if (GameCopier.isEngine(servers.getName())) {
                String name = servers.getName();
                assertTrue(name + " is the server's and is taken for the engine's: only the packages the two share may be",
                        name.startsWith("com.gempukku.lotro.game.") || name.startsWith("com.gempukku.lotro.packs."));
            }
    }

    /**
     * A class of the server's in a package it shares with the engine has its static fields walked as the engine's
     * are, and whatever they reach is then shared by every copy of every game. So it may keep only constants
     * there: a table of the games being played, say, would make every copy the game itself.
     */
    @Test
    public void theServersClassesInTheEnginesPackagesKeepOnlyConstantsInStaticFields() throws Exception {
        for (Class<?> listed : GameCopier.classesBesides(GameCopier.class)) {
            if (!GameCopier.isEngine(listed.getName()))
                continue;
            Class<?> servers = Class.forName(listed.getName(), true, listed.getClassLoader());
            for (Field field : servers.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive() || field.isSynthetic())
                    continue;
                field.setAccessible(true);
                String notConstant = notConstant(field.get(null), 0);
                if (notConstant != null)
                    fail(servers.getName() + "." + field.getName() + " is walked as the engine's statics are, and holds "
                            + notConstant);
            }
        }
    }

    /** Null if {@code value} is a constant through and through; else what in it is not. */
    private static String notConstant(Object value, int depth) throws IllegalAccessException {
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?> || value instanceof Class<?>
                || value instanceof java.util.regex.Pattern || value instanceof org.apache.logging.log4j.Logger
                || value.getClass().isArray() && value.getClass().getComponentType().isPrimitive())
            return null;
        if (depth > 4)
            return "something too deep to be a constant (" + value.getClass().getName() + ")";
        if (value instanceof Object[] array) {
            for (Object element : array) {
                String inside = notConstant(element, depth + 1);
                if (inside != null)
                    return inside;
            }
            return null;
        }
        if (value instanceof Collection<?> || value instanceof Map<?, ?>) {
            Collection<?> elements = value instanceof Map<?, ?> map ? new ArrayList<Object>(map.keySet()) {{
                addAll(map.values());
            }} : (Collection<?>) value;
            for (Object element : elements) {
                String inside = notConstant(element, depth + 1);
                if (inside != null)
                    return inside;
            }
            return null;
        }
        if (!value.getClass().getName().startsWith("com.gempukku."))
            return "a " + value.getClass().getName();
        for (Class<?> c = value.getClass(); c != null && c != Object.class; c = c.getSuperclass())
            for (Field field : c.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive())
                    continue;
                if (!Modifier.isFinal(field.getModifiers()))
                    return "a " + c.getName() + " whose " + field.getName() + " can be set";
                field.setAccessible(true);
                String inside = notConstant(field.get(value), depth + 1);
                if (inside != null)
                    return inside;
            }
        return null;
    }
}
