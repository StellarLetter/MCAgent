package me.stellarletter.qqagent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class CommandRootsTest {
    @Test
    void normalizesVanillaWorldEditAndNamespacedRoots() {
        assertEquals("give", CommandRoots.normalizeToken("give"));
        assertEquals("give", CommandRoots.normalizeToken("/give"));
        assertEquals("give", CommandRoots.normalizeToken("minecraft:give"));
        assertEquals("//set", CommandRoots.normalizeToken("//set"));
        assertEquals("gmask", CommandRoots.normalizeToken("/gmask"));
        assertEquals("//", CommandRoots.normalizeToken("//"));
    }

    @Test
    void requiresInnerCommandForExecuteAndReturn() {
        assertEquals(List.of("execute", "tp"),
                CommandRoots.requiredRoots("execute as @a at @s run tp @s 0 64 0"));
        assertEquals(List.of("execute", "tellraw"),
                CommandRoots.requiredRoots("execute as @a run tellraw @a {\"text\":\"run /give\"}"));
        assertEquals(List.of("return", "give"),
                CommandRoots.requiredRoots("return run give @s stone"));
        assertEquals(List.of("give"), CommandRoots.requiredRoots("give @s stone"));
        assertEquals(List.of("//set"), CommandRoots.requiredRoots("//set stone"));
    }
}
