package com.nexus.security.redaction;

/**
 * Portée ouverte pendant la lecture d'un texte de configuration, chaînée à celle qui l'entoure. Elle porte
 * les entrées qui lui appartiennent en propre. Les champs {@code limited}, {@code block} et {@code heredoc}
 * désignent la portée la plus proche de cette sorte, elle-même comprise.
 */
final class ConfigurationScope {
    /** Ouvrants et fermants d'un groupe, rang par rang. */
    static final String OPENERS = "{[(";
    static final String CLOSERS = "}])";

    /**
     * {@code GROUP} : crochets ; {@code TAG} : balise ; {@code MAPPING} : entrées YAML de même retrait ;
     * {@code OPAQUE} : littéral, commentaire, heredoc ou scalaire, dont les crochets ne comptent pas dehors.
     */
    enum Kind { ROOT, GROUP, TAG, MAPPING, OPAQUE }

    private final Kind kind;
    private final ConfigurationScope parent;
    /** Nombre de portées ouvertes depuis la zone limitée la plus proche : ses crochets ne comptent pas dehors. */
    private final int nesting;
    /** Crochets ouverts depuis la zone opaque la plus proche, par sorte. */
    private final int[] groups = new int[OPENERS.length()];
    private char closer;
    private int column = -1;
    private int start;
    private int limit = Integer.MAX_VALUE;
    private String terminator;
    private char enclosing;
    private boolean comment;
    private boolean shared;
    /** Vrai quand une virgule suit la dernière entrée de la portée. */
    private boolean separated;
    private ConfigurationScope limited;
    private ConfigurationScope block;
    private ConfigurationScope heredoc;
    private NamedValueObject object = new NamedValueObject();
    /** Entrées d'une ligne qui n'appartiennent pas à l'objet de la portée. */
    private final NamedValueObject inline = new NamedValueObject();

    private ConfigurationScope(Kind kind, ConfigurationScope parent, int nesting) {
        this.kind = kind;
        this.parent = parent;
        this.nesting = nesting;
        if (parent == null) return;
        limited = parent.limited;
        block = parent.block;
        heredoc = parent.heredoc;
        enclosing = parent.enclosing;
        comment = parent.comment;
        if (kind != Kind.OPAQUE) System.arraycopy(parent.groups, 0, groups, 0, groups.length);
    }

    static ConfigurationScope root() {
        return new ConfigurationScope(Kind.ROOT, null, 0);
    }

    ConfigurationScope group(char opener) {
        ConfigurationScope scope = new ConfigurationScope(Kind.GROUP, this, nesting + 1);
        int rank = OPENERS.indexOf(opener);
        scope.closer = CLOSERS.charAt(rank);
        scope.groups[rank]++;
        return scope;
    }

    /** Balise ; elle remplace une balise restée ouverte. */
    ConfigurationScope tag() {
        ConfigurationScope outer = kind == Kind.TAG ? parent : this;
        return new ConfigurationScope(Kind.TAG, outer, outer.nesting + 1);
    }

    ConfigurationScope mapping(int column) {
        ConfigurationScope scope = new ConfigurationScope(Kind.MAPPING, this, nesting + 1);
        scope.column = column;
        return scope;
    }

    /** Corps d'un scalaire YAML de bloc dont la clé est en {@code column} : une ligne au même retrait le ferme. */
    ConfigurationScope block(int column) {
        ConfigurationScope scope = new ConfigurationScope(Kind.OPAQUE, this, nesting + 1);
        scope.column = column;
        scope.block = scope;
        return scope;
    }

    ConfigurationScope heredoc(String terminator) {
        ConfigurationScope scope = new ConfigurationScope(Kind.OPAQUE, this, nesting + 1);
        scope.terminator = terminator;
        scope.heredoc = scope;
        return scope;
    }

    ConfigurationScope literal(int start, int limit, char quote) {
        ConfigurationScope scope = limitedTo(start, limit);
        scope.enclosing = quote;
        return scope;
    }

    ConfigurationScope comment(int start, int limit) {
        ConfigurationScope scope = limitedTo(start, limit);
        scope.comment = true;
        return scope;
    }

    /** Scalaire YAML sur une ligne ; {@code shared} quand il est la valeur d'une entrée, dont il garde l'objet. */
    ConfigurationScope plainScalar(int start, int limit, boolean shared) {
        ConfigurationScope scope = limitedTo(start, limit);
        scope.shared = shared;
        if (shared) scope.object = object;
        return scope;
    }

    private ConfigurationScope limitedTo(int start, int limit) {
        ConfigurationScope scope = new ConfigurationScope(Kind.OPAQUE, this, 0);
        scope.start = start;
        scope.limit = Math.min(limit, limit());
        scope.limited = scope;
        return scope;
    }

    /** Fin de la zone limitée la plus proche, ou {@link Integer#MAX_VALUE}. */
    int limit() {
        return limited == null ? Integer.MAX_VALUE : limited.limit;
    }

    /** Début de la zone limitée la plus proche, ou {@code -1}. */
    int limitedStart() {
        return limited == null ? -1 : limited.start;
    }

    /** Portée qui reste ouverte en {@code index}. */
    ConfigurationScope at(int index) {
        ConfigurationScope scope = this;
        while (scope.limited != null && scope.limited.limit <= index) scope = scope.limited.parent;
        return scope;
    }

    /** Portée qui reste ouverte sur une ligne de retrait {@code indentation}. */
    ConfigurationScope atIndentation(int indentation) {
        ConfigurationScope scope = this;
        while (scope.block != null && scope.block.column >= indentation) scope = scope.block.parent;
        while (scope.kind == Kind.MAPPING && scope.column > indentation) scope = scope.parent;
        return scope;
    }

    /** Portée des entrées YAML de colonne {@code column} ; {@code item} en ouvre une nouvelle. */
    ConfigurationScope entriesAt(int column, boolean item) {
        ConfigurationScope scope = this;
        while (scope.kind == Kind.MAPPING && scope.column > column) scope = scope.parent;
        boolean same = scope.kind == Kind.MAPPING && scope.column == column;
        if (same && !item) return scope;
        return (same ? scope.parent : scope).mapping(column);
    }

    /** Portée après {@code closer}, ou la même quand aucun groupe de cette sorte n'est ouvert dans la zone. */
    ConfigurationScope closed(char closer) {
        if (groups[CLOSERS.indexOf(closer)] == 0) return this;
        ConfigurationScope scope = this;
        while (scope.closer != closer) scope = scope.parent;
        return scope.parent;
    }

    boolean inGroup() {
        for (int count : groups) {
            if (count > 0) return true;
        }
        return false;
    }

    ConfigurationScope parent() {
        return parent;
    }

    Kind kind() {
        return kind;
    }

    int nesting() {
        return nesting;
    }

    char enclosing() {
        return enclosing;
    }

    boolean isComment() {
        return comment;
    }

    /** Portée du heredoc le plus proche, ou {@code null}. */
    ConfigurationScope heredoc() {
        return heredoc;
    }

    String terminator() {
        return terminator;
    }

    NamedValueObject object() {
        return object;
    }

    /** Objet que commente une entrée placée à même un commentaire, ou {@code null} ailleurs. */
    NamedValueObject commentedObject() {
        return comment && limited == this ? parent.object : null;
    }

    /**
     * Un point-virgule sépare deux instructions : les entrées suivantes forment un autre objet. Entre
     * accolades, des membres affectés un à un ({@code { name = "a"; value = "b"; }}) restent dans le même.
     */
    void endStatement() {
        boolean members = closer == '}' && object.crossStatement();
        if (!shared && !members) object.clear();
        inline.clear();
    }

    void separate() {
        separated = true;
    }

    /**
     * Objet auquel appartient une entrée de la ligne {@code lineStart} : celui de la portée quand l'entrée
     * ouvre sa ligne ({@code leading}), suit une virgule, suit le {@code ;} d'un membre ou suit une autre entrée sur la même ligne ; sinon
     * un objet propre à la ligne.
     */
    NamedValueObject objectFor(int lineStart, boolean leading) {
        boolean member = switch (kind) {
            case TAG -> true;
            case GROUP -> leading || separated || object.isEmpty() || object.isCrossed();
            case MAPPING -> leading;
            default -> false;
        };
        separated = false;
        if (member || object.endsOnLine(lineStart)) return object;
        if (!inline.endsOnLine(lineStart)) inline.clear();
        return inline;
    }
}
