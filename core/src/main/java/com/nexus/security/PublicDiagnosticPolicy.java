package com.nexus.security;

import com.nexus.security.redaction.SensitiveContentRedactor;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Projection des diagnostics internes aux frontières publiques. Ne doit pas être
 * appliquée aux requêtes du client ni au corps source (redigé avant estimation).
 */
public final class PublicDiagnosticPolicy {
    // Aucun délimiteur ne permet de terminer sûrement un chemin dans du texte libre.
    // Dès détection d'un chemin inconnu, masquer le message complet évite les suffixes.
    private static final String INTERNAL_PATH = "[INTERNAL_PATH]";
    private static final Pattern ABSOLUTE = Pattern.compile(
            "(?<![\\p{L}\\p{N}_./\\\\])(?:[A-Za-z]:[/\\\\]|\\\\\\\\|/)");
    // Chemin collé à un point, tel « refusée./home/… », ou lecteur Windows collé à un point, « _ » ou « é ».
    // Les autres formes collées restent visibles : « a./b/c » ou « café/home/x » sont des chemins relatifs.
    private static final Pattern GLUED_ROOT = Pattern.compile(
            "(?<=[\\p{L}\\p{N}_])\\./(?:home|Users|root|tmp|var|etc|opt|mnt|media|srv|usr|private|Volumes)/");
    private static final Pattern GLUED_DRIVE = Pattern.compile(
            "[._[\\p{L}&&[^\\p{ASCII}]]][A-Za-z]:\\\\(?=[^\\\\\\s]+\\\\)");
    private static final int MAX_VALUES = 100_000;
    private static final int MAX_TEXT = 1_048_576;
    private static final Pattern FILE_URI = Pattern.compile("(?i)file:[^\\s\"'<>|,;()]*");
    private final List<Pattern> roots;

    public PublicDiagnosticPolicy(List<Path> projectRoots) {
        roots = projectRoots.stream().map(root -> {
            boolean windows = root.getFileSystem().getSeparator().equals("\\");
            String normalized = root.toAbsolutePath().normalize().toString();
            if (windows) normalized = normalized.replace('\\', '/');
            String expression = windows ? Pattern.quote(normalized).replace("/", "\\E[/\\\\]\\Q")
                    : Pattern.quote(normalized);
            int flags = windows ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
            String separator = windows ? "[/\\\\]" : "/";
            return Pattern.compile("(?<![\\p{L}\\p{N}_])" + expression
                    + "(?=" + separator + "|$)" + separator + "?", flags);
        }).toList();
    }

    public static PublicDiagnosticPolicy internal() {
        return new PublicDiagnosticPolicy(List.of());
    }

    /**
     * Message d'une exception pour un diagnostic interne : son message, ou le nom simple de sa
     * classe quand il est nul ou blanc. Ne filtre rien : la valeur ne doit atteindre une sortie
     * publique qu'après {@link #text(String)} ou une projection publique. Le CLI local est un canal
     * interne (l'utilisateur lit sa propre machine) : il l'affiche sans filtre, comme avant ; REST et
     * MCP passent par leurs messages publics, jamais par cette valeur brute.
     */
    public static String causeMessage(Throwable cause) {
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }

    public String text(String value) {
        if (value == null) return null;
        if (value.length() > MAX_TEXT) throw new IllegalStateException("Diagnostic public trop volumineux");
        if (FILE_URI.matcher(value).find()) return INTERNAL_PATH;
        String result = value;
        for (Pattern root : roots) result = root.matcher(result).replaceAll(Matcher.quoteReplacement("./"));
        if (ABSOLUTE.matcher(result).find() || GLUED_ROOT.matcher(result).find()
                || GLUED_DRIVE.matcher(result).find()
                || result.contains("/../") || result.contains("\\..\\")) return INTERNAL_PATH;
        return SensitiveContentRedactor.redact(result);
    }

    /** Les causes libres restent internes ; seuls code, catégorie et chemin validé sortent. */
    public record Diagnostic(String code, String message, Path repositoryPath, String causeCategory) { }

    public String render(Diagnostic diagnostic, Path projectRoot) {
        String path;
        try {
            path = PublicProjectPathPolicy.expose(projectRoot, diagnostic.repositoryPath());
        } catch (IllegalArgumentException | IllegalStateException exception) {
            path = INTERNAL_PATH;
        }
        return text(diagnostic.code()) + ": " + text(diagnostic.message()) + " : " + path
                + " (" + text(diagnostic.causeCategory()) + ")";
    }

    public List<String> texts(List<String> values) {
        if (values.size() > MAX_VALUES) throw new IllegalStateException("Trop de diagnostics publics");
        return values.stream().map(this::text).toList();
    }

    /**
     * Copie triée dont chaque clé est filtrée et chaque valeur gardée telle quelle. Deux clés rendues égales par le
     * filtre sont refusées : l'une masquerait la valeur de l'autre.
     */
    public <V> SortedMap<String, V> keys(Map<String, V> values) {
        if (values.size() > MAX_VALUES) throw new IllegalStateException("Trop de diagnostics publics");
        SortedMap<String, V> result = new TreeMap<>();
        for (var entry : values.entrySet()) {
            String safeKey = text(entry.getKey());
            if (result.containsKey(safeKey)) {
                throw new IllegalStateException("Clés de diagnostic public confondues après filtrage");
            }
            result.put(safeKey, entry.getValue());
        }
        return Collections.unmodifiableSortedMap(result);
    }
}
