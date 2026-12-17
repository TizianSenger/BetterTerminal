package dev.gimbal.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TabNamesTest {
    @Test
    void tellsTabsWithTheSameNameApart() {
        assertEquals(List.of("a/pom.xml", "b/pom.xml", "Main.java"),
                TabStrip.distinct(List.of("pom.xml", "pom.xml", "Main.java"), List.of("a", "b", "a")));
        assertEquals(List.of("demo", "demo 2", "demo 3"),
                TabStrip.distinct(List.of("demo", "demo", "demo"), List.of("x", "x", "x")), "Terminals im selben Ordner");
        assertEquals(List.of("x/demo", "java/demo", "x/demo 2"),
                TabStrip.distinct(List.of("demo", "demo", "demo"), List.of("x", "java", "x")));
        assertEquals(List.of("Start", "Settings"), TabStrip.distinct(List.of("Start", "Settings"), List.of("", "")));
    }
}
