package dev.gimbal.weather;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Async;
import dev.gimbal.core.Http;
import dev.gimbal.core.Json;
import dev.gimbal.core.Settings;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Wetter von open-meteo.com (kein API-Schluessel noetig, frei fuer nicht kommerzielle Nutzung).
 * Gesendet werden nur Koordinaten bzw. der gesuchte Ortsname, und erst nachdem ein Ort gewaehlt wurde.
 */
public final class WeatherService {
    private static final long MAX_AGE_MS = 15 * 60_000;
    private static final long RETRY_MS = 2 * 60_000;

    public record Place(String name, String region, String country, double latitude, double longitude) {
        public String display() {
            StringBuilder s = new StringBuilder(name);
            if (!region.isBlank() && !region.equals(name)) s.append(", ").append(region);
            if (!country.isBlank()) s.append(", ").append(country);
            return s.toString();
        }
    }

    private final HttpClient http = Http.client();
    private final ReadOnlyObjectWrapper<WeatherData> data = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyStringWrapper error = new ReadOnlyStringWrapper("");
    private String loadedFor = "";
    private long loadedAt;
    /** Ort, zu dem data gehoert. */
    private String dataFor = "";

    /** Regelmaessig aufrufen, solange das Wetter zu sehen ist. Ohne Netz wird nur alle paar Minuten neu versucht. */
    public void keepFresh(Settings.Weather prefs) {
        if (!error.get().isEmpty() && System.currentTimeMillis() - loadedAt < RETRY_MS) return;
        refresh(prefs);
    }

    /** Laedt, wenn ein Ort gewaehlt ist und die Daten fehlen, veraltet sind oder zu einem anderen Ort gehoeren. */
    public void refresh(Settings.Weather prefs) {
        if (prefs.city.isBlank()) {
            data.set(null);
            loadedFor = "";
            return;
        }
        String key = prefs.city + "@" + prefs.latitude + "," + prefs.longitude;
        if (key.equals(loadedFor) && System.currentTimeMillis() - loadedAt < MAX_AGE_MS) return;
        if (!key.equals(dataFor)) data.set(null); // gleicher Ort: bis zur Antwort lieber das alte Wetter
        loadedFor = key;
        loadedAt = System.currentTimeMillis();
        error.set("");
        String city = prefs.city;
        String url = String.format(Locale.ROOT, "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                + "&current=temperature_2m,apparent_temperature,relative_humidity_2m,is_day,weather_code,wind_speed_10m"
                + "&hourly=temperature_2m,precipitation_probability,weather_code"
                + "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,precipitation_probability_max"
                + "&timezone=auto&forecast_days=8", prefs.latitude, prefs.longitude);
        Async.run(() -> parse(city, get(url)), d -> {
            if (!key.equals(loadedFor)) return;
            dataFor = key;
            data.set(d);
        }, t -> {
            if (!key.equals(loadedFor)) return;
            loadedFor = "";
            error.set("Weather not reachable. Are you online?");
        });
    }

    public void search(String name, Consumer<List<Place>> onResult, Consumer<Throwable> onError) {
        String url = "https://geocoding-api.open-meteo.com/v1/search?count=8&language=de&format=json&name="
                + URLEncoder.encode(name.trim(), StandardCharsets.UTF_8);
        Async.run(() -> {
            List<Place> places = new ArrayList<>();
            for (JsonNode n : get(url).path("results")) {
                places.add(new Place(n.path("name").asText(), n.path("admin1").asText(""), n.path("country").asText(""),
                        n.path("latitude").asDouble(), n.path("longitude").asDouble()));
            }
            return places;
        }, onResult, onError);
    }

    private JsonNode get(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15)).build();
        HttpResponse<String> r = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
        return Json.MAPPER.readTree(r.body());
    }

    static WeatherData parse(String city, JsonNode root) {
        JsonNode c = root.path("current");
        LocalDateTime now = LocalDateTime.parse(c.path("time").asText());
        WeatherData.Current current = new WeatherData.Current(now, c.path("weather_code").asInt(),
                c.path("is_day").asInt(1) == 1, c.path("temperature_2m").asDouble(),
                c.path("apparent_temperature").asDouble(), c.path("relative_humidity_2m").asInt(),
                c.path("wind_speed_10m").asDouble());

        JsonNode h = root.path("hourly");
        List<WeatherData.Hour> hours = new ArrayList<>();
        LocalDateTime thisHour = now.withMinute(0);
        for (int i = 0; i < h.path("time").size() && hours.size() < 25; i++) {
            LocalDateTime t = LocalDateTime.parse(h.path("time").get(i).asText());
            if (t.isBefore(thisHour)) continue;
            hours.add(new WeatherData.Hour(t, h.path("weather_code").path(i).asInt(),
                    h.path("temperature_2m").path(i).asDouble(), h.path("precipitation_probability").path(i).asInt()));
        }

        JsonNode d = root.path("daily");
        List<WeatherData.Day> days = new ArrayList<>();
        for (int i = 0; i < d.path("time").size(); i++) {
            days.add(new WeatherData.Day(LocalDate.parse(d.path("time").get(i).asText()),
                    d.path("weather_code").path(i).asInt(),
                    d.path("temperature_2m_min").path(i).asDouble(), d.path("temperature_2m_max").path(i).asDouble(),
                    d.path("precipitation_probability_max").path(i).asInt(),
                    LocalDateTime.parse(d.path("sunrise").get(i).asText()),
                    LocalDateTime.parse(d.path("sunset").get(i).asText())));
        }
        return new WeatherData(city, current, List.copyOf(hours), List.copyOf(days));
    }

    /** "12°" in der eingestellten Einheit. */
    public static String format(double celsius, boolean fahrenheit) {
        long v = Math.round(fahrenheit ? celsius * 9 / 5 + 32 : celsius);
        return v + "°";
    }

    public ReadOnlyObjectProperty<WeatherData> dataProperty() { return data.getReadOnlyProperty(); }
    public ReadOnlyStringProperty errorProperty() { return error.getReadOnlyProperty(); }
}
