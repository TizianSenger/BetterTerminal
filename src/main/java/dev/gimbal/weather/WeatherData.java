package dev.gimbal.weather;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Vorhersage fuer einen Ort. Temperaturen in Grad Celsius, Zeiten in der Ortszeit. */
public record WeatherData(String city, Current current, List<Hour> hours, List<Day> days) {

    public record Current(LocalDateTime time, int code, boolean day, double temperature, double feelsLike,
                          int humidity, double windKmh) {
        public WeatherKind kind() {
            return WeatherKind.ofCode(code);
        }
    }

    public record Hour(LocalDateTime time, int code, double temperature, int rainChance) {}

    public record Day(LocalDate date, int code, double min, double max, int rainChance,
                      LocalDateTime sunrise, LocalDateTime sunset) {
        public WeatherKind kind() {
            return WeatherKind.ofCode(code);
        }
    }
}
