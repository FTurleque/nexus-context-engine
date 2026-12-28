package com.nexus.security;

import java.io.IOException;

/** Refus d'un chemin par {@link ProjectPathGuard}, à distinguer d'une erreur d'entrée-sortie. */
public final class UnsafeProjectPathException extends IOException {

    UnsafeProjectPathException(String message) {
        super(message);
    }
}
