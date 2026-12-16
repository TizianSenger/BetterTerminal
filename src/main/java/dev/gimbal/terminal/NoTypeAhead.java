package dev.gimbal.terminal;

import com.jediterm.core.typeahead.TypeAheadTerminalModel;

/**
 * JediTerm verlangt ein Modell fuer die Tipp-Vorhersage. Gimbal zeichnet selbst und sagt nichts voraus;
 * dieses Modell meldet deshalb nur "aus".
 */
final class NoTypeAhead implements TypeAheadTerminalModel {
    @Override public void insertCharacter(char ch, int index) {}
    @Override public void removeCharacters(int from, int count) {}
    @Override public void moveCursor(int index) {}
    @Override public void forceRedraw() {}
    @Override public void clearPredictions() {}
    @Override public void lock() {}
    @Override public void unlock() {}
    @Override public boolean isUsingAlternateBuffer() { return false; }
    @Override public LineWithCursorX getCurrentLineWithCursor() { return new LineWithCursorX(new StringBuffer(), 0); }
    @Override public int getTerminalWidth() { return 80; }
    @Override public boolean isTypeAheadEnabled() { return false; }
    @Override public long getLatencyThreshold() { return Long.MAX_VALUE; }
    @Override public ShellType getShellType() { return ShellType.Unknown; }
}
