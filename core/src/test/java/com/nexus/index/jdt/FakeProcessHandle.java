package com.nexus.index.jdt;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/** Processus fictif : seuls son heure de départ et son arrêt comptent. */
class FakeProcessHandle implements ProcessHandle {

    private final Instant start;
    private final Runnable onDestroy;
    private volatile boolean alive = true;

    FakeProcessHandle(Instant start, Runnable onDestroy) {
        this.start = start;
        this.onDestroy = onDestroy;
    }

    @Override
    public long pid() {
        return 1L;
    }

    @Override
    public Optional<ProcessHandle> parent() {
        return Optional.empty();
    }

    @Override
    public Stream<ProcessHandle> children() {
        return Stream.empty();
    }

    @Override
    public Stream<ProcessHandle> descendants() {
        return Stream.empty();
    }

    @Override
    public Info info() {
        return new FakeInfo(Optional.ofNullable(start));
    }

    @Override
    public CompletableFuture<ProcessHandle> onExit() {
        return CompletableFuture.completedFuture(this);
    }

    @Override
    public boolean supportsNormalTermination() {
        return true;
    }

    @Override
    public boolean destroy() {
        alive = false;
        onDestroy.run();
        return true;
    }

    @Override
    public boolean destroyForcibly() {
        return destroy();
    }

    @Override
    public boolean isAlive() {
        return alive;
    }

    @Override
    public int compareTo(ProcessHandle other) {
        return Long.compare(pid(), other.pid());
    }

    private record FakeInfo(Optional<Instant> startInstant) implements Info {

        @Override
        public Optional<String> command() {
            return Optional.empty();
        }

        @Override
        public Optional<String> commandLine() {
            return Optional.empty();
        }

        @Override
        public Optional<String[]> arguments() {
            return Optional.empty();
        }

        @Override
        public Optional<Duration> totalCpuDuration() {
            return Optional.empty();
        }

        @Override
        public Optional<String> user() {
            return Optional.empty();
        }
    }
}
