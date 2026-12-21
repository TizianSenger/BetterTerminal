package dev.gimbal.media;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Formate, die Gimbal schreiben kann, und wie FFmpeg sie erzeugt. */
enum MediaFormat {
    MP4("MP4", "mp4", "mp4", 1, Set.of("h264", "hevc", "av1", "mpeg4", "vp9"), Set.of("aac", "mp3", "ac3", "eac3", "alac", "opus")),
    MOV("MOV (QuickTime)", "mov", "mov", 1, Set.of("h264", "hevc", "mpeg4", "prores", "mjpeg"),
            Set.of("aac", "mp3", "ac3", "alac", "pcm_s16le", "pcm_s24le", "pcm_s16be")),
    MKV("MKV (Matroska)", "mkv", "matroska", 1, Set.of("h264", "hevc", "av1", "mpeg4", "vp8", "vp9", "mpeg2video", "mpeg1video", "mjpeg", "prores", "theora", "wmv3", "vc1"),
            Set.of("aac", "mp3", "ac3", "eac3", "alac", "opus", "vorbis", "flac", "dts", "mp2", "pcm_s16le", "pcm_s24le")),
    WEBM("WebM", "webm", "webm", 0.6, Set.of("vp8", "vp9", "av1"), Set.of("opus", "vorbis")),
    AVI("AVI", "avi", "avi", 1.8, Set.of("mpeg4", "mjpeg"), Set.of("mp3", "ac3", "pcm_s16le")),
    WMV("WMV (Windows Media)", "wmv", "asf", 2.2, Set.of("wmv1", "wmv2", "wmv3"), Set.of("wmav1", "wmav2")),
    GIF("GIF, without sound", "gif", "gif", 0, Set.of(), Set.of()),
    MP3("MP3", "mp3", "mp3", 0, Set.of(), Set.of("mp3")),
    M4A("M4A (AAC)", "m4a", "ipod", 0, Set.of(), Set.of("aac", "alac")),
    WAV("WAV", "wav", "wav", 0, Set.of(), Set.of("pcm_s16le", "pcm_s24le")),
    FLAC("FLAC, without loss", "flac", "flac", 0, Set.of(), Set.of("flac")),
    OGG("OGG (Vorbis)", "ogg", "ogg", 0, Set.of(), Set.of("vorbis")),
    OPUS("Opus", "opus", "opus", 0, Set.of(), Set.of("opus")),
    AIFF("AIFF", "aiff", "aiff", 0, Set.of(), Set.of("pcm_s16be", "pcm_s24be")),
    WMA("WMA (Windows Media)", "wma", "asf", 0, Set.of(), Set.of("wmav1", "wmav2"));

    /** Bits je Bildpunkt; damit sieht H.264 auch bei Schrift in Bildschirmaufnahmen sauber aus. */
    private static final double BITS_PER_PIXEL = 0.12;
    static final int SOUND_BITS = 160_000;

    final String title;
    final String extension;
    private final String container;
    /** Wie viel Platz das Verfahren gegenueber H.264 braucht, um gleich gut auszusehen; 0 = kein Video. */
    private final double effort;
    private final Set<String> pictures;
    private final Set<String> sounds;

    MediaFormat(String title, String extension, String container, double effort, Set<String> pictures, Set<String> sounds) {
        this.title = title;
        this.extension = extension;
        this.container = container;
        this.effort = effort;
        this.pictures = pictures;
        this.sounds = sounds;
    }

    boolean video() {
        return effort > 0;
    }

    boolean soundOnly() {
        return effort == 0 && this != GIF;
    }

    static List<MediaFormat> forSound() {
        return Arrays.stream(values()).filter(MediaFormat::soundOnly).toList();
    }

    /** Das Format zu dieser Endung; null, wenn Gimbal es nicht schreiben kann. */
    static MediaFormat of(String extension) {
        String e = switch (extension) {
            case "m4v" -> "mp4";
            case "aif" -> "aiff";
            default -> extension;
        };
        return Arrays.stream(values()).filter(f -> f.extension.equals(e)).findFirst().orElse(null);
    }

    /** True, wenn das Bild unveraendert in diese Datei passt; dann geht nichts verloren. */
    boolean keepsPicture(String codec) {
        return pictures.contains(codec);
    }

    boolean keepsSound(List<String> codecs) {
        return sounds.containsAll(codecs);
    }

    /** Bitrate, mit der es gut aussieht. */
    long goodBits(double pixels, double fps) {
        return Math.max(500_000, Math.round(pixels * Math.min(60, fps) * BITS_PER_PIXEL * effort));
    }

    List<String> pictureCodec(long bits) {
        String b = String.valueOf(bits);
        return switch (this) {
            case WEBM -> List.of("-c:v", "libvpx-vp9", "-b:v", b, "-deadline", "good", "-cpu-used", "5", "-row-mt", "1", "-pix_fmt", "yuv420p");
            case AVI -> List.of("-c:v", "mpeg4", "-vtag", "xvid", "-b:v", b, "-pix_fmt", "yuv420p");
            case WMV -> List.of("-c:v", "wmv2", "-b:v", b, "-pix_fmt", "yuv420p");
            default -> List.of("-c:v", "libopenh264", "-b:v", b, "-pix_fmt", "yuv420p");
        };
    }

    /** Wie {@link #pictureCodec(long)}, aber auf der Grafikkarte, wenn das Format es erlaubt. @param encoder leer = keine */
    List<String> pictureCodec(long bits, String encoder) {
        boolean h264 = this == MP4 || this == MOV || this == MKV;
        if (!h264 || encoder.isEmpty()) return pictureCodec(bits);
        List<String> a = new ArrayList<>(List.of("-c:v", encoder, "-b:v", String.valueOf(bits), "-maxrate", String.valueOf(bits * 3 / 2), "-bufsize", String.valueOf(bits * 2), "-pix_fmt", "yuv420p"));
        if (encoder.endsWith("nvenc")) a.addAll(List.of("-preset", "p5", "-rc", "vbr"));
        return a;
    }

    List<String> soundCodec() {
        return switch (this) {
            case WEBM, OPUS -> List.of("-c:a", "libopus", "-b:a", "128k");
            case AVI, MP3 -> List.of("-c:a", "libmp3lame", "-q:a", "2");
            case WMV, WMA -> List.of("-c:a", "wmav2", "-b:a", "192k");
            case WAV -> List.of("-c:a", "pcm_s16le");
            case AIFF -> List.of("-c:a", "pcm_s16be");
            case FLAC -> List.of("-c:a", "flac");
            case OGG -> List.of("-c:a", "libvorbis", "-q:a", "6");
            case M4A -> List.of("-c:a", "aac", "-b:a", "192k");
            default -> List.of("-c:a", "aac", "-b:a", String.valueOf(SOUND_BITS));
        };
    }

    /** Der Rahmen der Datei; bei MP4 und MOV stehen die Angaben vorn, dann laeuft das Video im Netz sofort los. */
    List<String> container() {
        List<String> a = new ArrayList<>();
        if (this == MP4 || this == MOV) a.addAll(List.of("-movflags", "+faststart"));
        if (this == GIF) a.addAll(List.of("-loop", "0"));
        a.addAll(List.of("-f", container));
        return a;
    }

    @Override
    public String toString() {
        return title;
    }
}
