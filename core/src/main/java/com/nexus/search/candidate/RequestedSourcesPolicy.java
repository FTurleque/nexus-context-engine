package com.nexus.search.candidate;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * Conversion unique des sources de contexte demandées par un client (REST, MCP) en types de
 * candidats. La règle est celle de MCP, la plus tolérante sur les blancs et la seule bornée :
 * une entrée vide ou blanche est ignorée, la casse ne compte pas, une liste de plus d'entrées
 * qu'il n'existe de types est refusée avant toute conversion, et une liste dont toutes les
 * entrées sont ignorées vaut absence de filtre.
 *
 * <p>La CLI n'a pas d'option de sources demandées : elle construit ses contextes sans filtre
 * (divergence déclarée par {@code PublicOutputSchema}).</p>
 */
public final class RequestedSourcesPolicy {

    /** Nombre maximal d'entrées acceptées : un élément par type de source existant. */
    public static final int MAX_REQUESTED_SOURCES = CandidateType.values().length;

    private RequestedSourcesPolicy() {
    }

    /**
     * Convertit les sources demandées.
     *
     * @param requested {@code null} (aucun filtre) ou collection d'entrées de type texte
     * @return l'ensemble non modifiable des types retenus, vide pour aucun filtre
     * @throws IllegalArgumentException si la valeur n'est pas une collection, si elle compte trop
     *         d'entrées, si une entrée n'est pas un texte ou si une valeur est inconnue
     */
    public static Set<CandidateType> parse(Object requested) {
        if (requested == null) {
            return Set.of();
        }
        if (!(requested instanceof Collection<?> values)) {
            throw new IllegalArgumentException("requestedSources doit être un tableau");
        }
        if (values.size() > MAX_REQUESTED_SOURCES) {
            throw new IllegalArgumentException(
                    "requestedSources doit contenir au plus " + MAX_REQUESTED_SOURCES + " éléments");
        }
        Set<CandidateType> retained = EnumSet.noneOf(CandidateType.class);
        for (Object value : values) {
            if (!(value instanceof String text)) {
                throw new IllegalArgumentException("requestedSources doit contenir uniquement des chaînes");
            }
            String trimmed = text.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            retained.add(type(trimmed));
        }
        return Set.copyOf(retained);
    }

    private static CandidateType type(String trimmed) {
        try {
            return CandidateType.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Source de contexte inconnue : " + trimmed, exception);
        }
    }
}
