package com.nexus.security;

import java.io.IOException;

/** Refus d'un chemin de projet, d'abord par {@link ProjectPathGuard}, à distinguer d'une erreur d'entrée-sortie. */
public final class UnsafeProjectPathException extends IOException {

    public UnsafeProjectPathException(String message) {
        super(message);
    }
}
