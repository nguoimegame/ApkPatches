package app.jaecoo.extension.youtube;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** A Binder call handed to YouTube's main thread and awaited there for a bounded time. */
final class MainCall {

    private MainCall() {
    }

    /**
     * Runs [block] on [main] and waits up to [timeoutMs]. A call that times out returns null and is
     * cancelled, so it never runs later on a busy main thread (a late attach would build a surface
     * nobody shows, or start the player again after the service was destroyed).
     */
    static <T> T await(Executor main, Callable<T> block, long timeoutMs) throws Exception {
        FutureTask<T> task = new FutureTask<>(block);
        main.execute(task);
        try {
            return task.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            task.cancel(false);
            return null;
        }
    }
}
