package com.nexus.search.semantic;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Port d'embeddings optionnel pour la recherche sémantique.
 *
 * <p>NEXUS ne suppose ni fournisseur, ni transport, ni runtime. Une implémentation
 * locale ou externe doit être configurée explicitement par la composition
 * applicative qui souhaite activer la recherche sémantique.</p>
 */
public interface EmbeddingProvider {

    /**
     * Identité stable du provider/transport. Les implémentations peuvent la
     * surcharger lorsqu'elles disposent d'un identifiant métier plus explicite.
     */
    default String providerId() {
        return getClass().getName();
    }

    /** Identité stable et observable du modèle utilisé. */
    String modelId();

    /**
     * Empreinte du contenu du modèle servi sous {@link #modelId()}, qui change quand ce contenu change sans que
     * son nom change. Vide quand le fournisseur ne sait pas la donner : seule l'identité par nom s'applique.
     *
     * @throws EmbeddingProviderUnavailableException si le fournisseur ne répond pas
     */
    default Optional<String> modelDigest() throws IOException {
        return Optional.empty();
    }

    /** Comme {@link #modelDigest()}, sans attendre plus de {@code maxWait}. */
    default Optional<String> modelDigest(Duration maxWait) throws IOException {
        Objects.requireNonNull(maxWait, "maxWait");
        return modelDigest();
    }

    /** Dimension exacte des vecteurs produits par ce provider. */
    int dimensions();

    /** Produit le vecteur correspondant au texte fourni. */
    float[] embed(String text) throws IOException;

    /**
     * Produit le vecteur d'une requête de recherche.
     *
     * <p>Le fallback reste volontairement identique à {@link #embed(String)} afin
     * de préserver les providers existants. Les modèles instruction-aware peuvent
     * surcharger cette méthode sans modifier la représentation des documents déjà
     * indexés.</p>
     */
    default float[] embedQuery(String query) throws IOException {
        return embed(query);
    }

    /**
     * Produit le vecteur d'une requête en n'attendant pas plus de {@code maxWait}
     * (temps restant de l'échéance globale d'une requête fédérée). Le fallback
     * ignore le plafond pour préserver les providers existants ; les transports
     * à timeout configurable le surchargent pour utiliser le plus petit des deux.
     */
    default float[] embedQuery(String query, Duration maxWait) throws IOException {
        Objects.requireNonNull(maxWait, "maxWait");
        return embedQuery(query);
    }

    /**
     * Produit plusieurs vecteurs en un appel logique. L'implémentation par
     * défaut reste séquentielle pour préserver tous les providers existants ;
     * les transports capables de batcher peuvent surcharger cette méthode.
     */
    default List<float[]> embedAll(List<String> texts) throws IOException {
        Objects.requireNonNull(texts, "texts");
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            vectors.add(embed(text));
        }
        return List.copyOf(vectors);
    }
}
