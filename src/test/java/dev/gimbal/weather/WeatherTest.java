package dev.gimbal.weather;

import dev.gimbal.core.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WeatherTest {
    @Test
    void parsesForecast() throws Exception {
        String json = """
                {"current":{"time":"2026-12-16T20:45","temperature_2m":9.6,"apparent_temperature":7.1,
                  "relative_humidity_2m":74,"is_day":0,"weather_code":61,"wind_speed_10m":13.2},
                 "hourly":{"time":["2026-12-16T19:00","2026-12-16T20:00","2026-12-16T21:00"],
                  "temperature_2m":[10,9.5,9],"precipitation_probability":[1,2,null],"weather_code":[3,61,61]},
                 "daily":{"time":["2026-12-16","2026-12-17"],"weather_code":[61,71],"temperature_2m_max":[10,3],
                  "temperature_2m_min":[8,-2],"sunrise":["2026-12-16T08:30","2026-12-17T08:31"],
                  "sunset":["2026-12-16T16:00","2026-12-17T16:00"],"precipitation_probability_max":[90,40]}}""";
        WeatherData d = WeatherService.parse("Hamburg", Json.MAPPER.readTree(json));
        assertEquals(WeatherKind.RAIN, d.current().kind());
        assertFalse(d.current().day());
        assertEquals(2, d.hours().size(), "vergangene Stunden fallen weg");
        assertEquals(20, d.hours().get(0).time().getHour());
        assertEquals(WeatherKind.SNOW, d.days().get(1).kind());
        assertEquals("-2°", WeatherService.format(d.days().get(1).min(), false));
        assertEquals("50°", WeatherService.format(10, true));
    }
}
