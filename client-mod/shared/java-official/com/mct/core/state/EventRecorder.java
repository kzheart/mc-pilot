package com.mct.core.state;

import com.mct.core.protocol.JsonUtil;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;

/**
 * 事件总线：把关键运行时事件追加写入 JSONL 文件，并维护一个"自上次响应以来发生的事件"指针，
 * 供 WebSocket 响应层夹带给调用方。
 *
 * 日志路径：${MCT_HOME:-~/.mct}/logs/<clientName>/events.jsonl
 */
public final class EventRecorder {

    private static final EventRecorder INSTANCE = new EventRecorder();
    private final ArrayBlockingQueue<String> lines = new ArrayBlockingQueue<>(1024);
    private volatile boolean stopping;
    private final Path logFile;

    private int pendingCount = 0;
    private String lastType = null;

    private EventRecorder() {
        this.logFile = resolveLogFile();
        if (logFile != null) {
            Thread writer = new Thread(this::writeEvents, "mct-event-writer");
            writer.setDaemon(true);
            writer.start();
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                stopping = true;
                lines.offer(""); // Wake an idle writer. A full queue is already runnable.
                try {
                    writer.join(1000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            }, "mct-event-flush"));
        }
    }

    public static EventRecorder getInstance() {
        return INSTANCE;
    }

    public Path getLogFile() {
        return logFile;
    }

    /**
     * 记录一个事件：写入 JSONL 并累加 pending 计数。
     * 任何 I/O 异常都会被吞掉（打印 stderr），绝不让事件记录影响主流程。
     */
    public void record(String type, Map<String, Object> payload) {
        LinkedHashMap<String, Object> entry = new LinkedHashMap<>();
        long now = Instant.now().toEpochMilli();
        entry.put("t", now);
        entry.put("iso", Instant.ofEpochMilli(now).toString());
        entry.put("type", type);
        if (payload != null && !payload.isEmpty()) {
            entry.put("payload", payload);
        }

        String line = JsonUtil.toJson(entry) + "\n";

        synchronized (this) {
            pendingCount++;
            lastType = type;
            // Count every event for WS, even when a slow disk forces us to drop the newest line.
            if (logFile != null && !stopping) lines.offer(line);
        }
    }

    private void writeEvents() {
        ArrayList<String> batch = new ArrayList<>(128);
        try {
            while (!stopping || !lines.isEmpty()) {
                String first = lines.take();
                if (first.isEmpty()) return;
                try {
                    Files.createDirectories(logFile.getParent());
                    try (BufferedWriter writer = Files.newBufferedWriter(logFile, StandardCharsets.UTF_8,
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                        do {
                            batch.add(first);
                            lines.drainTo(batch, 127);
                            for (String line : batch) writer.write(line);
                            writer.flush();
                            batch.clear();
                            if (stopping && lines.isEmpty()) return;
                            first = lines.take();
                        } while (!first.isEmpty());
                    }
                } catch (IOException | SecurityException e) {
                    // Drop the failed batch. The next event will reopen the file.
                    batch.clear();
                    System.err.println("[mct] Failed to append event log: " + e.getMessage());
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 读取并重置"自上次调用以来"的事件指针。
     * 在每个 WS 响应构造完成后调用。
     */
    public Pointer drainPointer() {
        synchronized (this) {
            Pointer p = new Pointer(pendingCount, lastType);
            pendingCount = 0;
            lastType = null;
            return p;
        }
    }

    private static Path resolveLogFile() {
        try {
            String home = System.getenv("MCT_HOME");
            if (home == null || home.isEmpty()) {
                home = System.getProperty("user.home") + "/.mct";
            }
            String clientName = System.getenv("MCT_CLIENT_NAME");
            if (clientName == null || clientName.isEmpty()) {
                clientName = "default";
            }
            return Paths.get(home, "logs", clientName, "events.jsonl");
        } catch (Exception e) {
            System.err.println("[mct] EventRecorder failed to resolve log path: " + e.getMessage());
            return null;
        }
    }

    public static final class Pointer {
        public final int count;
        public final String lastType;

        public Pointer(int count, String lastType) {
            this.count = count;
            this.lastType = lastType;
        }
    }
}
