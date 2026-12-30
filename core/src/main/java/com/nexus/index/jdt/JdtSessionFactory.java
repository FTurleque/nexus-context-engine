package com.nexus.index.jdt;

import java.io.IOException;
import java.nio.file.Path;

/** Ouvre une session pour la racine canonique d'un projet. */
@FunctionalInterface
interface JdtSessionFactory {

    JdtSession open(JdtConfiguration configuration, Path projectRoot) throws IOException;
}
