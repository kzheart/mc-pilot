import com.mct.core.handler.ActionHandler;
import com.mct.core.state.EventRecorder;
import com.mct.core.util.ActionException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * Run in a fresh JVM with an empty MCT_HOME and one compiled Yarn or Official
 * module, its mapped Minecraft jar and Gson on the classpath. No game launch.
 * MCT_HOME="$(mktemp -d)" java -cp "$module/build/classes/java/main:$mc:$gson" client-mod/tests/HandlerReliabilityTest.java
 */
public final class HandlerReliabilityTest extends ActionHandler {
    private HandlerReliabilityTest() { super(null, null); }

    @Override public Map<String, Object> handle(String action, Map<String, Object> params) {
        throw new AssertionError("unexpected dispatch");
    }

    @Override protected <T> T runOnClientThread(Task<T> task) {
        return task.run();
    }

    private static void expectCancellation(Runnable action) {
        try {
            action.run();
            throw new AssertionError("interruption returned success");
        } catch (ActionException error) {
            if (!"TIMEOUT".equals(error.getCode()) || !Thread.interrupted()) {
                throw new AssertionError("missing TIMEOUT or interrupt flag", error);
            }
        }
    }

    private void testInterrupts() throws Exception {
        FutureTask<Void> sleeping = new FutureTask<>(() -> {
            expectCancellation(() -> safeSleep(30_000));
            return null;
        });
        Thread worker = new Thread(sleeping);
        worker.setDaemon(true);
        worker.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (worker.isAlive() && worker.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < deadline) {
            Thread.sleep(1);
        }
        if (worker.getState() != Thread.State.TIMED_WAITING) throw new AssertionError("worker never slept");
        worker.interrupt();
        sleeping.get(2, TimeUnit.SECONDS);

        Thread.currentThread().interrupt();
        expectCancellation(() -> pollOnClientThread(1, () -> {
            throw new AssertionError("canceled request reached client");
        }, value -> true, "OTHER_TIMEOUT"));
        expectCancellation(() -> pollUntil(1, () -> {
            Thread.currentThread().interrupt();
            return true;
        }, Boolean::booleanValue));
    }

    private static void testEvents() throws Exception {
        EventRecorder events = EventRecorder.getInstance();
        if (System.getenv("MCT_HOME") == null || System.getenv("MCT_HOME").isEmpty() || Files.exists(events.getLogFile())) {
            throw new AssertionError("use a fresh temporary MCT_HOME");
        }
        for (int i = 0; i < 400; i++) events.record("evt-" + i, null);
        EventRecorder.Pointer pointer = events.drainPointer();
        if (pointer.count != 400 || !"evt-399".equals(pointer.lastType) || events.drainPointer().count != 0) {
            throw new AssertionError("incorrect event pointer");
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Files.exists(events.getLogFile())) {
                List<String> lines = Files.readAllLines(events.getLogFile());
                if (lines.size() == 400 && lines.get(399).endsWith("}")) {
                    for (int i = 0; i < lines.size(); i++) {
                        if (!lines.get(i).contains("\"type\":\"evt-" + i + "\"")) throw new AssertionError("event order");
                    }
                    return;
                }
            }
            Thread.sleep(10);
        }
        throw new AssertionError("event batches were not flushed");
    }

    public static void main(String[] args) throws Exception {
        new HandlerReliabilityTest().testInterrupts();
        testEvents();
        System.out.println("PASS handler interruption, polling, event pointer and ordered batch flush");
    }
}
