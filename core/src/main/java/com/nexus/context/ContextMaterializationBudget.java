package com.nexus.context;

import com.nexus.context.source.ContextDiscoveryBudget;
import com.nexus.security.ProjectTextDecoder;
import com.nexus.security.PublicCounterSnapshot;
import com.nexus.security.SafeFileIO;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Mutable per-request budget for physical task-source materialization.
 *
 * <p>The same instance is propagated across every project participating in a
 * federated request. Reads are bounded by cumulative bytes, physical file opens
 * and elapsed materialization time. When the byte budget is exactly exhausted,
 * one sentinel byte may be read to distinguish EOF from overflow; that byte is
 * never admitted into the returned content.</p>
 *
 * <p>Le délai ne compte que la matérialisation : {@link #pause()} suspend l'horloge pendant la recherche et la
 * découverte native, qui ont leurs propres bornes.</p>
 */
public final class ContextMaterializationBudget {

    private static final int READ_BUFFER_SIZE = 16 * 1024;
    private static final long NANOS_PER_MILLI = 1_000_000L;

    private final ContextMaterializationLimits limits;
    private final LongSupplier nanoClock;
    private final long startedAtNanos;
    private int openPauses;
    private long pausedAtNanos;
    private long pausedNanos;
    private int openedFiles;
    private long cumulativeBytes;
    private int unredactedFragments;

    ContextMaterializationBudget(ContextMaterializationLimits limits) {
        this(limits, System::nanoTime);
    }

    ContextMaterializationBudget(ContextMaterializationLimits limits, LongSupplier nanoClock) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.startedAtNanos = nanoClock.getAsLong();
    }

    /** Suspend l'horloge jusqu'à la fermeture ; les suspensions s'imbriquent. */
    synchronized ContextDiscoveryBudget.Pause pause() {
        if (openPauses++ == 0) {
            pausedAtNanos = nanoClock.getAsLong();
        }
        return this::resume;
    }

    private synchronized void resume() {
        if (--openPauses == 0) {
            pausedNanos += nanoClock.getAsLong() - pausedAtNanos;
        }
    }

    /**
     * Texte d'une source, décodé par {@link ProjectTextDecoder}. Un contenu devenu binaire depuis
     * l'indexation est refusé.
     */
    public synchronized String readTextNoFollow(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        consumeOpen(path);
        try (InputStream input = SafeFileIO.newInputStreamNoFollow(path);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[READ_BUFFER_SIZE];
            while (true) {
                checkpoint(path);
                long remaining = limits.maxCumulativeBytes() - cumulativeBytes;
                if (remaining == 0L) {
                    int sentinel = input.read();
                    checkpoint(path);
                    if (sentinel < 0) {
                        break;
                    }
                    throw byteLimitExceeded(path);
                }

                int allowed = (int) Math.min(READ_BUFFER_SIZE, remaining);
                int read = input.read(buffer, 0, allowed);
                checkpoint(path);
                if (read < 0) {
                    break;
                }
                if (read == 0) {
                    continue;
                }
                cumulativeBytes += read;
                output.write(buffer, 0, read);
            }
            byte[] content = output.toByteArray();
            ProjectTextDecoder.TextKind kind = ProjectTextDecoder.classify(content);
            if (kind == ProjectTextDecoder.TextKind.BINARY) {
                throw new IOException("Contenu binaire");
            }
            return ProjectTextDecoder.decode(content, kind);
        }
    }

    public ContextMaterializationLimits limits() {
        return limits;
    }

    public synchronized long remainingBytes() {
        return limits.maxCumulativeBytes() - cumulativeBytes;
    }

    public synchronized int remainingFiles() {
        return limits.maxOpenedFiles() - openedFiles;
    }

    public synchronized long elapsedMillis() {
        return activeMillis();
    }

    public synchronized Snapshot snapshot() {
        long elapsed = activeMillis();
        return new Snapshot(
                openedFiles,
                cumulativeBytes,
                remainingBytes(),
                remainingFiles(),
                elapsed,
                Math.max(0L, limits.maxDurationMillis() - elapsed));
    }

    private void consumeOpen(Path path) throws ContextMaterializationLimitExceededException {
        checkpoint(path);
        if (openedFiles >= limits.maxOpenedFiles()) {
            throw new ContextMaterializationLimitExceededException(
                    "Budget de matérialisation du contexte dépassé: maximum "
                            + limits.maxOpenedFiles() + " fichiers ouverts sur " + path);
        }
        openedFiles++;
    }

    /** Refuse la suite du travail sur {@code path} quand le délai de matérialisation est écoulé. */
    synchronized void checkpoint(Path path) throws ContextMaterializationLimitExceededException {
        long elapsed = activeMillis();
        if (elapsed >= limits.maxDurationMillis()) {
            throw new ContextMaterializationLimitExceededException(
                    "Budget de matérialisation du contexte dépassé: maximum "
                            + limits.maxDurationMillis() + " millisecondes sur " + path);
        }
    }

    synchronized boolean isTimeExhausted() {
        return activeMillis() >= limits.maxDurationMillis();
    }

    /** Compte des fragments écartés de la sélection, faute de temps pour leur redaction. */
    synchronized void recordUnredacted(int fragments) {
        unredactedFragments += fragments;
    }

    /** Compte depuis le dernier appel. */
    synchronized int drainUnredacted() {
        int drained = unredactedFragments;
        unredactedFragments = 0;
        return drained;
    }

    private long activeMillis() {
        long now = openPauses > 0 ? pausedAtNanos : nanoClock.getAsLong();
        long elapsedNanos = now - startedAtNanos - pausedNanos;
        if (elapsedNanos <= 0L) {
            return 0L;
        }
        return elapsedNanos / NANOS_PER_MILLI;
    }

    private ContextMaterializationLimitExceededException byteLimitExceeded(Path path) {
        return new ContextMaterializationLimitExceededException(
                "Budget de matérialisation du contexte dépassé: maximum "
                        + limits.maxCumulativeBytes() + " octets cumulés sur " + path);
    }

    public record Snapshot(
            int openedFiles,
            long cumulativeBytes,
            long remainingBytes,
            int remainingFiles,
            long elapsedMillis,
            long remainingDurationMillis) implements PublicCounterSnapshot {
    }
}
