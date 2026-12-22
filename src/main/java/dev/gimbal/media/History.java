package dev.gimbal.media;

import java.util.ArrayList;
import java.util.List;

/** Staende einer Bearbeitung mit beliebig weitem Rueckgaengig. Ein Stand ist unveraenderlich. Von mehreren Threads aus benutzbar. */
final class History<T> {
    private final List<T> states = new ArrayList<>();
    private int current;
    private T saved;
    /** True, solange der jetzige Stand von der letzten Aenderung stammt und nicht von Rueckgaengig oder Wiederholen. */
    private boolean fresh;

    History(T start) {
        states.add(start);
        saved = start;
    }

    synchronized T now() {
        return states.get(current);
    }

    /** Ein neuer Stand; was rueckgaengig gemacht war, ist damit weg. */
    synchronized void push(T next) {
        states.subList(current + 1, states.size()).clear();
        states.add(next);
        current++;
        fresh = true;
    }

    /**
     * Aendert den jetzigen Stand, ohne einen neuen anzulegen. Stammt er nicht von der letzten Aenderung, etwa gleich nach
     * Rueckgaengig oder ganz am Anfang, entsteht doch ein neuer: Sonst ginge der Stand verloren, zu dem man zurueckwollte.
     */
    synchronized void amend(T next) {
        if (!fresh) {
            push(next);
            return;
        }
        states.set(current, next);
    }

    synchronized boolean canUndo() {
        return current > 0;
    }

    synchronized boolean canRedo() {
        return current < states.size() - 1;
    }

    /** Der Stand, zu dem {@link #undo} fuehrt. */
    synchronized T before() {
        return states.get(Math.max(0, current - 1));
    }

    /** Der Stand, zu dem {@link #redo} fuehrt. */
    synchronized T after() {
        return states.get(Math.min(states.size() - 1, current + 1));
    }

    synchronized void undo() {
        if (canUndo()) current--;
        fresh = false;
    }

    synchronized void redo() {
        if (canRedo()) current++;
        fresh = false;
    }

    /** True, wenn der Stand ein anderer ist als zuletzt gespeichert. */
    synchronized boolean modified() {
        return !now().equals(saved);
    }

    synchronized void saved(T state) {
        saved = state;
    }
}
