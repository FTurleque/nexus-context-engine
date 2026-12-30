package com.nexus.search;

/**
 * Requête refusée par {@link QueryPolicy} parce qu'elle dépasse {@link QueryPolicy#MAX_QUERY_UTF8_BYTES} octets
 * UTF-8. Le message ne contient que la limite et la taille : un adaptateur peut le rendre tel quel.
 */
public final class OversizedQueryException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /** @param measuredBytesOrMinimum taille mesurée, ou minimale quand la mesure s'arrête avant la fin */
    OversizedQueryException(int measuredBytesOrMinimum) {
        super("La requête dépasse la limite de " + QueryPolicy.MAX_QUERY_UTF8_BYTES
                + " octets UTF-8 (taille mesurée ou minimale "
                + measuredBytesOrMinimum + " octets)");
    }
}
