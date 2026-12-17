package dev.gimbal.core;

/** Ersetzt einen Bereich. @param start Zeichenposition im Ausgangstext mit \n */
public record TextChange(int start, int end, String text) {}
