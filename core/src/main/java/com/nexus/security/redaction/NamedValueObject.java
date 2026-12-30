package com.nexus.security.redaction;

import java.util.ArrayList;
import java.util.List;

/** Entrées {@code name}, {@code key} et {@code value} d'un même objet, dans leur ordre de lecture. */
final class NamedValueObject {
    static final String NAME = "name";
    static final String KEY = "key";
    static final String VALUE = "value";

    /**
     * Entrée dont la valeur commence en {@code value}. {@code column} vaut {@code -1} quand la clé n'ouvre
     * pas sa ligne ; {@code assigned} signale un {@code =} au lieu d'un {@code :}, {@code scalar} une valeur
     * YAML qui court jusqu'à la fin de sa ligne, {@code enclosing} la quote de la chaîne qui contient
     * l'entrée, ou {@code 0}.
     */
    record Entry(String keyword, int value, int column, boolean quotedKey, boolean assigned, boolean scalar,
            char enclosing) {
        boolean holdsValue() {
            return VALUE.equals(keyword);
        }
    }

    /** Début de la ligne de la dernière entrée, ou {@code -1} pour un objet vide. */
    private int line = -1;
    private boolean named;
    private boolean keyed;
    /** Vrai quand un nom de l'objet est sensible. */
    private boolean secret;
    /** Vrai quand une valeur suit le dernier nom. */
    private boolean valued;
    /** Vrai quand la dernière entrée est un membre affecté : un nom, ou une valeur citée. */
    private boolean memberAssigned;
    /** Vrai quand un {@code ;} suit cette entrée. */
    private boolean crossed;
    /** Vrai quand un nom commenté suit le nom de l'objet : les valeurs commentées ensuite sont les siennes. */
    private boolean commentNamed;
    /** Valeurs lues tant qu'aucun nom n'est sensible. */
    private List<Entry> waiting = List.of();

    boolean isEmpty() {
        return line < 0;
    }

    boolean endsOnLine(int lineStart) {
        return line == lineStart;
    }

    void clear() {
        line = -1;
        named = false;
        keyed = false;
        secret = false;
        valued = false;
        memberAssigned = false;
        crossed = false;
        commentNamed = false;
        waiting = List.of();
    }

    boolean isNamed() {
        return named || keyed;
    }

    void assignMember(boolean assigned) {
        memberAssigned = assigned;
        crossed = false;
    }

    /** Passe un {@code ;} et retourne vrai quand l'objet continue derrière lui. */
    boolean crossStatement() {
        crossed = memberAssigned;
        return crossed;
    }

    boolean isCrossed() {
        return crossed;
    }

    /** Masque une valeur commentée quand le nom de l'objet, déjà lu, est sensible. */
    void addCommentedValue(Entry entry, List<Entry> masked) {
        if (secret && !commentNamed) masked.add(entry);
    }

    void addCommentedName() {
        commentNamed = true;
    }

    /** Ajoute une valeur, à {@code masked} si le nom de l'objet est déjà connu pour sensible. */
    void addValue(Entry entry, int lineStart, List<Entry> masked) {
        line = lineStart;
        valued = true;
        if (secret) {
            masked.add(entry);
            return;
        }
        if (waiting.isEmpty()) waiting = new ArrayList<>(1);
        waiting.add(entry);
    }

    /**
     * Ajoute un nom et masque les valeurs en attente s'il est sensible. Un second nom de même mot-clé ouvre
     * un autre objet, sauf sur la ligne d'un diff ({@code diff}) sans valeur entre les deux : l'ancien nom et
     * le nouveau désignent alors la même valeur.
     */
    void addName(String keyword, boolean sensitive, int lineStart, boolean diff, List<Entry> masked) {
        boolean key = KEY.equals(keyword);
        boolean repeated = key ? keyed : named;
        if (repeated && (valued || !diff)) clear();
        line = lineStart;
        keyed |= key;
        named |= !key;
        commentNamed = false;
        secret |= sensitive;
        valued = false;
        if (secret) {
            masked.addAll(waiting);
            waiting = List.of();
        }
    }
}
