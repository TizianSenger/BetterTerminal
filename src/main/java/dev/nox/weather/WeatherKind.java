package dev.nox.weather;

/** Wetterlagen, fuer die es ein Icon und eine Himmel-Animation gibt. */
public enum WeatherKind {
    CLEAR, PARTLY_CLOUDY, CLOUDY, FOG, DRIZZLE, RAIN, SNOW, THUNDER;

    /** WMO-Wettercodes, wie Open-Meteo sie liefert. */
    public static WeatherKind ofCode(int code) {
        return switch (code) {
            case 0, 1 -> CLEAR;
            case 2 -> PARTLY_CLOUDY;
            case 45, 48 -> FOG;
            case 51, 53, 55, 56, 57 -> DRIZZLE;
            case 61, 63, 65, 66, 67, 80, 81, 82 -> RAIN;
            case 71, 73, 75, 77, 85, 86 -> SNOW;
            case 95, 96, 99 -> THUNDER;
            default -> CLOUDY;
        };
    }

    public static String describe(int code) {
        return switch (code) {
            case 0 -> "Klar";
            case 1 -> "Überwiegend klar";
            case 2 -> "Teilweise bewölkt";
            case 3 -> "Bedeckt";
            case 45 -> "Nebel";
            case 48 -> "Reifnebel";
            case 51, 53, 55 -> "Nieselregen";
            case 56, 57 -> "Gefrierender Nieselregen";
            case 61 -> "Leichter Regen";
            case 63 -> "Regen";
            case 65 -> "Starker Regen";
            case 66, 67 -> "Gefrierender Regen";
            case 71 -> "Leichter Schneefall";
            case 73 -> "Schneefall";
            case 75 -> "Starker Schneefall";
            case 77 -> "Schneegriesel";
            case 80, 81 -> "Regenschauer";
            case 82 -> "Heftige Schauer";
            case 85, 86 -> "Schneeschauer";
            case 95 -> "Gewitter";
            case 96, 99 -> "Gewitter mit Hagel";
            default -> "Bewölkt";
        };
    }
}
