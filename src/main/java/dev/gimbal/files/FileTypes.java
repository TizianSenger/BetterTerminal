package dev.gimbal.files;

import dev.gimbal.core.Texts;
import dev.gimbal.raw.RawPhoto;
import java.util.Locale;
import java.nio.file.Path;
import java.util.Set;

/** Ordnet Dateien nach ihrer Endung ein. */
public final class FileTypes {
    private static final Set<String> IMAGES = Set.of("png", "jpg", "jpeg", "jfif", "gif", "bmp", "webp", "svg", "tif", "tiff");
    /** Bilder, die nur FFmpeg lesen kann. */
    private static final Set<String> OTHER_IMAGES = Set.of("heic", "heif", "avif", "jxl", "psd", "tga", "ico", "jp2", "exr", "dds", "pbm", "pgm", "ppm", "qoi");
    private static final Set<String> VIDEOS = Set.of("mp4", "m4v");
    private static final Set<String> OTHER_VIDEOS = Set.of("mkv", "webm", "avi", "mov", "wmv", "mpg", "mpeg", "vob", "m2ts", "mts", "flv", "f4v",
            "3gp", "3g2", "ogv", "asf", "divx", "mxf", "dv", "m2v");
    private static final Set<String> AUDIO = Set.of("mp3", "wav", "m4a", "aac", "aif", "aiff");
    private static final Set<String> OTHER_AUDIO = Set.of("flac", "ogg", "oga", "opus", "wma", "amr", "ac3", "eac3", "mka", "caf", "au", "ape", "wv", "weba",
            "m4b", "mp2", "dts", "tta", "aifc");
    private static final Set<String> ARCHIVES = Set.of("zip", "jar", "war", "7z", "rar", "gz", "tar", "tgz");
    private static final Set<String> PROGRAMS = Set.of("exe", "msi", "com", "scr", "lnk", "appx", "msix", "vbs", "vbe",
            "jse", "wsf", "hta", "pif", "cpl", "url");
    private static final Set<String> BINARY = Set.of("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods",
            "class", "dll", "so", "dylib", "bin", "iso", "db", "sqlite", "ttf", "otf", "woff", "woff2");
    private static final Set<String> SCRIPTS = Set.of("bat", "cmd", "ps1", "sh");
    private static final Set<String> CONFIG = Set.of("json", "yml", "yaml", "toml", "ini", "properties", "xml", "conf", "cfg");
    private static final Set<String> CODE = Set.of("java", "kt", "js", "ts", "jsx", "tsx", "py", "c", "cpp", "h", "cs",
            "go", "rs", "html", "css", "sql", "gradle", "groovy");

    private FileTypes() {}

    public static String extension(Path p) {
        String n = Texts.name(p);
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean isImage(Path p) { return IMAGES.contains(extension(p)) || OTHER_IMAGES.contains(extension(p)) || RawPhoto.handles(p); }

    /** Bilder, die weder JavaFX noch Java selbst lesen; dafuer braucht es FFmpeg. */
    public static boolean needsImageConversion(Path p) { return OTHER_IMAGES.contains(extension(p)); }

    public static boolean isVideo(Path p) { return VIDEOS.contains(extension(p)) || OTHER_VIDEOS.contains(extension(p)); }
    public static boolean isMedia(Path p) { return isVideo(p) || AUDIO.contains(extension(p)) || OTHER_AUDIO.contains(extension(p)); }

    /** Ton oder Video, das JavaFX nicht selbst abspielt; dafuer braucht es FFmpeg. */
    public static boolean needsConversion(Path p) { return OTHER_VIDEOS.contains(extension(p)) || OTHER_AUDIO.contains(extension(p)); }

    /** Muster aller Tondateien fuer ein Auswahlfenster, etwa "*.mp3". */
    public static java.util.List<String> soundPatterns() {
        return java.util.stream.Stream.concat(AUDIO.stream(), OTHER_AUDIO.stream()).sorted().map(e -> "*." + e).toList();
    }

    /** Muster aller Videodateien fuer ein Auswahlfenster, etwa "*.mp4". */
    public static java.util.List<String> videoPatterns() {
        return java.util.stream.Stream.concat(VIDEOS.stream(), OTHER_VIDEOS.stream()).sorted().map(e -> "*." + e).toList();
    }

    public static boolean isPdf(Path p) { return "pdf".equals(extension(p)); }

    /** Programme werden nie per Klick gestartet. */
    public static boolean isProgram(Path p) { return PROGRAMS.contains(extension(p)) || "jar".equals(extension(p)); }

    /** Dateien, die das System mit einem anderen Programm oeffnen soll. */
    public static boolean isForeign(Path p) {
        String e = extension(p);
        return BINARY.contains(e) || ARCHIVES.contains(e) && !"jar".equals(e);
    }

    public static String icon(Path p) {
        String e = extension(p);
        if (isImage(p)) return "fth-image";
        if (VIDEOS.contains(e) || OTHER_VIDEOS.contains(e)) return "fth-film";
        if (AUDIO.contains(e) || OTHER_AUDIO.contains(e)) return "fth-music";
        if (ARCHIVES.contains(e)) return "fth-archive";
        if (PROGRAMS.contains(e)) return "fth-box";
        if (SCRIPTS.contains(e)) return "fth-terminal";
        if (CONFIG.contains(e)) return "fth-settings";
        if (CODE.contains(e)) return "fth-code";
        if ("pdf".equals(e)) return "fth-book-open";
        return "fth-file-text";
    }

    /** CSS-Klasse fuer die Farbe eines Datei-Icons. */
    public static String tone(String icon) {
        return switch (icon) {
            case "fth-folder" -> "icon-folder";
            case "fth-code" -> "icon-code";
            case "fth-image", "fth-film", "fth-music" -> "icon-media";
            case "fth-terminal", "fth-box" -> "icon-script";
            case "fth-settings" -> "icon-config";
            default -> "icon-plain";
        };
    }
}
