package com.nexus.context.source.git;

import com.nexus.context.source.ContextDiscoveryBudget;
import com.nexus.context.source.ContextDiscoveryLimitExceededException;
import com.nexus.context.source.RedactedFileVersion;
import org.eclipse.jgit.diff.ContentSource;
import org.eclipse.jgit.diff.DiffAlgorithm;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.diff.RawTextComparator;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.errors.LargeObjectException;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.patch.FileHeader;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.AbstractTreeIterator;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Diff local dont les lignes viennent des versions complètes redigées.
 *
 * <p>Les hunks sont calculés sur les versions d'origine : un secret modifié reste signalé. Chaque
 * version est lue une seule fois, la comparaison et la redaction portant sur les mêmes octets.
 * L'en-tête du patch vient de JGit et ne porte aucune ligne du fichier. Un fichier dont une version
 * n'est pas redigeable est omis en entier : aucun texte brut n'est servi en repli.</p>
 */
final class RedactedFileDiff {

    private final Repository repository;
    private final ContextDiscoveryBudget budget;
    private final long maxFileBytes = RedactedFileVersion.maxBytes();

    RedactedFileDiff(Repository repository, ContextDiscoveryBudget budget) {
        this.repository = repository;
        this.budget = budget;
    }

    /**
     * Écrit les patchs des chemins retenus par {@code paths}.
     *
     * @param cached  vrai pour le diff entre HEAD et l'index, faux entre l'index et l'arbre de travail
     * @param omitted reçoit le chemin Git de chaque fichier omis
     */
    void write(TreeFilter paths, boolean cached, OutputStream output, Consumer<String> omitted)
            throws IOException {
        try (DiffFormatter formatter = new DiffFormatter(output);
             ObjectReader reader = repository.newObjectReader();
             RevWalk revWalk = new RevWalk(reader)) {
            formatter.setRepository(repository);
            formatter.setPathFilter(paths);
            formatter.setBinaryFileThreshold((int) Math.min(maxFileBytes, Integer.MAX_VALUE));
            AbstractTreeIterator before = cached
                    ? headTree(reader, revWalk) : new DirCacheIterator(repository.readDirCache());
            AbstractTreeIterator after = cached
                    ? new DirCacheIterator(repository.readDirCache()) : new FileTreeIterator(repository);
            ContentSource oldSource = ContentSource.create(reader);
            ContentSource newSource = cached
                    ? ContentSource.create(reader) : ContentSource.create(new FileTreeIterator(repository));
            ContentSource.Pair sources = new ContentSource.Pair(oldSource, newSource);
            DiffAlgorithm algorithm = DiffAlgorithm.getAlgorithm(repository.getConfig().getEnum(
                    ConfigConstants.CONFIG_DIFF_SECTION, null, ConfigConstants.CONFIG_KEY_ALGORITHM,
                    DiffAlgorithm.SupportedAlgorithm.HISTOGRAM));
            for (DiffEntry entry : formatter.scan(before, after)) {
                budget.checkpoint();
                if (!writeEntry(formatter, sources, algorithm, entry, output)) {
                    omitted.accept(entry.getChangeType() == DiffEntry.ChangeType.DELETE
                            ? entry.getOldPath() : entry.getNewPath());
                }
            }
            formatter.flush();
        }
    }

    private AbstractTreeIterator headTree(ObjectReader reader, RevWalk revWalk) throws IOException {
        ObjectId head = repository.resolve(Constants.HEAD);
        if (head == null) {
            return new EmptyTreeIterator();
        }
        return new CanonicalTreeParser(null, reader, revWalk.parseCommit(head).getTree());
    }

    /** @return faux quand le patch de ce fichier est omis */
    private boolean writeEntry(
            DiffFormatter formatter,
            ContentSource.Pair sources,
            DiffAlgorithm algorithm,
            DiffEntry entry,
            OutputStream output) throws IOException {
        try {
            Optional<byte[]> before = read(sources, DiffEntry.Side.OLD, entry);
            Optional<byte[]> after = before.isPresent()
                    ? read(sources, DiffEntry.Side.NEW, entry) : Optional.empty();
            if (after.isEmpty()) {
                return false;
            }
            FileHeader header = formatter.toFileHeader(entry);
            byte[] headerBytes = header.getBuffer();
            // Contenu que Git juge binaire : la mention de JGit, sans contenu.
            if (header.getPatchType() != FileHeader.PatchType.UNIFIED
                    || RawText.isBinary(before.get()) || RawText.isBinary(after.get())) {
                output.write(headerBytes, header.getStartOffset(), header.getEndOffset() - header.getStartOffset());
                return true;
            }
            Optional<byte[]> redactedBefore = RedactedFileVersion.redact(before.get());
            Optional<byte[]> redactedAfter = redactedBefore.isPresent()
                    ? RedactedFileVersion.redact(after.get()) : Optional.empty();
            if (redactedAfter.isEmpty()) {
                return false;
            }
            output.write(headerBytes, header.getStartOffset(), header.getEndOffset() - header.getStartOffset());
            formatter.format(
                    algorithm.diff(RawTextComparator.DEFAULT, new RawText(before.get()), new RawText(after.get())),
                    new RawText(redactedBefore.get()),
                    new RawText(redactedAfter.get()));
            formatter.flush();
            return true;
        } catch (ContextDiscoveryLimitExceededException limitExceeded) {
            throw limitExceeded;
        } catch (IOException | LargeObjectException unreadable) {
            return false;
        }
    }

    /**
     * Octets d'une version, débités du budget ; vide au-delà de la taille maximale par fichier ou du
     * reste du budget. Une version absente vaut un contenu vide.
     */
    private Optional<byte[]> read(ContentSource.Pair sources, DiffEntry.Side side, DiffEntry entry)
            throws IOException {
        FileMode mode = entry.getMode(side);
        if (mode == FileMode.GITLINK) {
            ObjectId id = entry.getId(side).toObjectId();
            return Optional.of(("Subproject commit " + id.name() + "\n").getBytes(StandardCharsets.US_ASCII));
        }
        if (mode == FileMode.MISSING || mode.getObjectType() != Constants.OBJ_BLOB) {
            return Optional.of(new byte[0]);
        }
        long allowed = Math.min(maxFileBytes,
                budget.limits().maxCumulativeBytes() - budget.snapshot().cumulativeBytes());
        if (sources.size(side, entry) > allowed) {
            return Optional.empty();
        }
        ObjectLoader loader = sources.open(side, entry);
        try (InputStream input = loader.openStream()) {
            byte[] content = input.readNBytes((int) Math.min(allowed + 1, Integer.MAX_VALUE - 8L));
            if (content.length > allowed) {
                return Optional.empty();
            }
            budget.bytes(LocalGitContextSourceProvider.GIT_DIFF_WORK, content.length);
            return Optional.of(content);
        }
    }
}
