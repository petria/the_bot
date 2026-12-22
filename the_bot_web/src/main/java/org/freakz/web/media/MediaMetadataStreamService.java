package org.freakz.web.media;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Service
public class MediaMetadataStreamService {

  private static final long HEARTBEAT_INTERVAL_SECONDS = 15L;

  private final Set<StreamSession> sessions = ConcurrentHashMap.newKeySet();
  private ExecutorService loaderExecutor;
  private ScheduledExecutorService heartbeatExecutor;

  public SseEmitter start(StreamWork work) {
    SseEmitter emitter = new SseEmitter(0L);
    StreamSession session = new StreamSession(emitter);
    sessions.add(session);
    emitter.onCompletion(() -> finish(session));
    emitter.onTimeout(() -> finish(session));
    emitter.onError(ignored -> finish(session));
    try {
      emitter.send(SseEmitter.event().comment("connected"));
    } catch (IOException e) {
      finish(session);
      emitter.completeWithError(e);
      return emitter;
    }

    session.heartbeat = heartbeatExecutor().scheduleWithFixedDelay(
        () -> sendHeartbeat(session), HEARTBEAT_INTERVAL_SECONDS, HEARTBEAT_INTERVAL_SECONDS, TimeUnit.SECONDS);
    loaderExecutor().execute(() -> {
      try {
        work.run(emitter);
        emitter.complete();
      } catch (Exception e) {
        fail(session, e);
      } finally {
        finish(session);
      }
    });
    return emitter;
  }

  @PreDestroy
  public void close() {
    for (StreamSession session : sessions) {
      finish(session);
      session.emitter.complete();
    }
    sessions.clear();
    if (loaderExecutor != null) {
      loaderExecutor.shutdownNow();
    }
    if (heartbeatExecutor != null) {
      heartbeatExecutor.shutdownNow();
    }
  }

  private void sendHeartbeat(StreamSession session) {
    if (session.done.get()) {
      return;
    }
    try {
      session.emitter.send(SseEmitter.event().comment("heartbeat"));
    } catch (IOException | IllegalStateException e) {
      finish(session);
      session.emitter.completeWithError(e);
    }
  }

  private void fail(StreamSession session, Exception error) {
    if (session.done.get()) {
      return;
    }
    String message = error.getMessage() == null || error.getMessage().isBlank()
        ? error.getClass().getSimpleName()
        : error.getMessage();
    try {
      session.emitter.send(SseEmitter.event().name("error").data(new MetadataStreamError(message)));
      session.emitter.complete();
    } catch (IOException | IllegalStateException e) {
      session.emitter.completeWithError(e);
    }
  }

  private void finish(StreamSession session) {
    if (session.done.compareAndSet(false, true)) {
      sessions.remove(session);
      if (session.heartbeat != null) {
        session.heartbeat.cancel(false);
      }
    }
  }

  private synchronized ExecutorService loaderExecutor() {
    if (loaderExecutor == null) {
      loaderExecutor = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "metadata-stream-loader");
        thread.setDaemon(true);
        return thread;
      });
    }
    return loaderExecutor;
  }

  private synchronized ScheduledExecutorService heartbeatExecutor() {
    if (heartbeatExecutor == null) {
      heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "metadata-stream-heartbeat");
        thread.setDaemon(true);
        return thread;
      });
    }
    return heartbeatExecutor;
  }

  @FunctionalInterface
  public interface StreamWork {
    void run(SseEmitter emitter) throws Exception;
  }

  public record MetadataStreamMeta(
      boolean enabled,
      String storageDir,
      String publicUrlPrefix,
      String detail) {
  }

  public record MetadataStreamComplete(int receivedItems, boolean cacheHit) {
  }

  public record MetadataStreamError(String message) {
  }

  private static final class StreamSession {
    private final SseEmitter emitter;
    private final AtomicBoolean done = new AtomicBoolean();
    private volatile ScheduledFuture<?> heartbeat;

    private StreamSession(SseEmitter emitter) {
      this.emitter = emitter;
    }
  }
}
