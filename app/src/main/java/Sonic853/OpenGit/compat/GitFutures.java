package com.Sonic853.OpenGit.compat;

import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;
import java9.util.concurrent.CompletableFuture;

/** Connect JGit's desugared functional interfaces to the pre-N CompletableFuture backport. */
public final class GitFutures {
    private GitFutures() {}

    public static <T> CompletableFuture<T> supplyAsync(Supplier<T> task) {
        return CompletableFuture.supplyAsync(task::get);
    }

    public static <T> CompletableFuture<T> supplyAsync(Supplier<T> task, Executor executor) {
        return CompletableFuture.supplyAsync(task::get, executor);
    }

    public static <T> CompletableFuture<T> exceptionally(CompletableFuture<T> task, Function<Throwable, T> fallback) {
        return task.exceptionally(fallback::apply);
    }
}
