package io.vertx.ext.web.codec.impl;

import io.vertx.codegen.annotations.Nullable;
import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.streams.ReadStream;
import io.vertx.core.streams.WriteStream;
import io.vertx.ext.web.codec.BodyCodec;
import io.vertx.ext.web.codec.SseEvent;
import io.vertx.ext.web.codec.spi.BodyStream;
import java.util.concurrent.atomic.AtomicLong;

/**
 * A codec for processing and decoding Server Sent Event from streaming HTTP body content .
 */
public class SseBodyCodec implements BodyCodec<Void> {

  private final Handler<ReadStream<SseEvent>> handler;
  private final int maxDataLines;
  private final int maxEventSize;

  public SseBodyCodec(Handler<ReadStream<SseEvent>> handler) {
    this(handler, 10_000, 10_485_760);
  }

  public SseBodyCodec(Handler<ReadStream<SseEvent>> handler, int maxDataLines, int maxEventSize) {
    if (maxDataLines == 0 || maxDataLines < -1) {
      throw new IllegalArgumentException("maxDataLines must be greater than zero or -1");
    }
    if (maxEventSize == 0 || maxEventSize < -1) {
      throw new IllegalArgumentException("maxEventSize must be greater than zero or -1");
    }
    this.handler = handler;
    this.maxDataLines = maxDataLines;
    this.maxEventSize = maxEventSize;
  }

  @Override
  public void create(Handler<AsyncResult<BodyStream<Void>>> completionHandler) {
    SseBodyStream stream = new SseBodyStream(maxDataLines, maxEventSize);
    handler.handle(stream);
    completionHandler.handle(Future.succeededFuture(stream));
  }

  static class SseBodyStream implements BodyStream<Void>, ReadStream<SseEvent> {

    private static final int LOW_WATERMARK = 1024;
    private static final int HIGH_WATERMARK = 4 * 1024;
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final int maxDataLines;
    private final int maxEventSize;
    private Handler<SseEvent> handler;
    private Handler<Void> endHandler;
    private final AtomicLong demand = new AtomicLong(Long.MAX_VALUE);
    private Buffer pending = Buffer.buffer();
    private int pendingPos;
    private Buffer line = Buffer.buffer();
    private SseEventBuilder eventBuilder = new SseEventBuilder();
    private int eventSize;
    private int dataLines;
    private boolean discarding;
    private boolean discardedLineHasContent;
    private boolean skipLf;
    private boolean atStreamStart = true;
    private SseEvent pendingEvent;
    private volatile boolean ended;
    private Handler<Void> drainHandler;
    private Handler<Throwable> errorHandler;
    private boolean writeQueueFull;
    private volatile boolean failed;
    private final Object lock = new Object();
    private final Promise<Void> promise = Promise.promise();

    SseBodyStream(int maxDataLines, int maxEventSize) {
      this.maxDataLines = maxDataLines;
      this.maxEventSize = maxEventSize;
    }

    @Override
    public ReadStream<SseEvent> handler(@Nullable Handler<SseEvent> handler) {
      this.handler = handler;
      return this;
    }

    @Override
    public ReadStream<SseEvent> pause() {
      demand.set(0L);
      return this;
    }

    @Override
    public ReadStream<SseEvent> resume() {
      demand.set(Long.MAX_VALUE);
      check();
      return this;
    }

    @Override
    public ReadStream<SseEvent> fetch(long l) {
      if (l <= 0) {
        return this;
      }
      demand.getAndAdd(l);
      check();
      return this;
    }

    @Override
    public ReadStream<SseEvent> endHandler(@Nullable Handler<Void> handler) {
      this.endHandler = handler;
      return this;
    }

    void check() {
      if (failed) {
        return;
      }
      while (true) {
        if (pendingEvent != null) {
          if (demand.get() == 0L) {
            break;
          }
          demand.updateAndGet(d -> d == Long.MAX_VALUE ? d : d - 1);
          Handler<SseEvent> h = handler;
          SseEvent evt = pendingEvent;
          pendingEvent = null;
          if (h != null) {
            h.handle(evt);
          }
          continue;
        }
        ParseResult result;
        try {
          synchronized (lock) {
            result = nextResult();
          }
        } catch (Exception e) {
          failed = true;
          handle(e);
          handleEnd();
          return;
        }
        if (result == null) {
          if (ended) {
            handleEnd();
          }
          break;
        }
        if (result.error != null) {
          handle(result.error);
          continue;
        }
        if (demand.get() == 0L) {
          pendingEvent = result.event;
          break;
        }
        demand.updateAndGet(d -> d == Long.MAX_VALUE ? d : d - 1);
        Handler<SseEvent> h = handler;
        if (h != null) {
          h.handle(result.event);
        }
      }
      Handler<Void> h = null;
      synchronized (lock) {
        if (writeQueueFull && pending.length() - pendingPos < LOW_WATERMARK) {
          writeQueueFull = false;
          h = drainHandler;
        }
      }
      if (h != null) {
        h.handle(null);
      }
    }

    private void handleEnd() {
      Handler<Void> h = endHandler;
      if (h != null) {
        h.handle(null);
      }
    }

    private ParseResult nextResult() {
      while (pendingPos < pending.length()) {
        ParseResult result = processByte(pending.getByte(pendingPos++));
        if (result != null) {
          compactPending();
          return result;
        }
      }
      compactPending();
      return null;
    }

    private ParseResult processByte(byte b) {
      if (skipLf) {
        skipLf = false;
        if (b == '\n') {
          return null;
        }
      }

      eventSize++;
      ParseResult result = null;
      if (!discarding && maxEventSize != -1 && eventSize > maxEventSize) {
        discard();
        result = ParseResult.error(new IllegalStateException("SSE event exceeds the maximum size of " + maxEventSize + " bytes"));
      }

      if (b == '\n' || b == '\r') {
        if (b == '\r') {
          skipLf = true;
        }
        if (atStreamStart) {
          atStreamStart = false;
          // A single U+FEFF BYTE ORDER MARK character, if any, at the start of the stream must be
          // ignored. Its UTF-8 encoding cannot contain a line ending, so it is entirely in the first line.
          if (startsWithBom(line)) {
            line = line.getBuffer(UTF8_BOM.length, line.length());
          }
        }
        if (discarding) {
          if (discardedLineHasContent) {
            discardedLineHasContent = false;
          } else {
            resetEvent();
          }
        } else if (line.length() == 0) {
          SseEvent event = eventBuilder.build();
          resetEvent();
          // A block without any data line is not dispatched
          return event == null ? null : ParseResult.event(event);
        } else {
          String value = line.toString("UTF-8");
          line = Buffer.buffer();
          if (isDataLine(value)) {
            if (++dataLines > maxDataLines && maxDataLines != -1) {
              discard();
              if (result == null) {
                result = ParseResult.error(new IllegalStateException("SSE event exceeds the maximum number of data lines of " + maxDataLines));
              }
            } else {
              eventBuilder.parseLine(value);
            }
          } else {
            eventBuilder.parseLine(value);
          }
        }
      } else if (!discarding) {
        line.appendByte(b);
      } else {
        discardedLineHasContent = true;
      }
      return result;
    }

    private static boolean startsWithBom(Buffer line) {
      if (line.length() < UTF8_BOM.length) {
        return false;
      }
      for (int i = 0; i < UTF8_BOM.length; i++) {
        if (line.getByte(i) != UTF8_BOM[i]) {
          return false;
        }
      }
      return true;
    }

    private static boolean isDataLine(String line) {
      int colon = line.indexOf(':');
      return (colon == -1 ? line : line.substring(0, colon)).equals("data");
    }

    private void discard() {
      discardedLineHasContent = line.length() > 0;
      discarding = true;
      line = Buffer.buffer();
      eventBuilder = eventBuilder.next();
    }

    private void resetEvent() {
      eventBuilder = eventBuilder.next();
      line = Buffer.buffer();
      eventSize = 0;
      dataLines = 0;
      discarding = false;
      discardedLineHasContent = false;
    }

    private void compactPending() {
      if (pendingPos == pending.length()) {
        pending = Buffer.buffer();
        pendingPos = 0;
      }
    }

    @Override
    public void write(Buffer buffer, Handler<AsyncResult<Void>> handler) {
      synchronized (lock) {
        compactPending();
        pending.appendBuffer(buffer);
      }
      check();
      if (handler != null) {
        handler.handle(Future.succeededFuture());
      }
    }

    @Override
    public Future<Void> write(Buffer buffer) {
      Promise<Void> promise = Promise.promise();
      write(buffer, promise);
      return promise.future();
    }

    @Override
    public boolean writeQueueFull() {
      synchronized (lock) {
        // Only unread input counts toward the queue. The partial line needs more bytes to finish.
        if (pending.length() - pendingPos >= HIGH_WATERMARK) {
          writeQueueFull = true;
        }
        return writeQueueFull;
      }
    }

    @Override
    public WriteStream<Buffer> drainHandler(@Nullable Handler<Void> handler) {
      synchronized (lock) {
        drainHandler = handler;
      }
      return this;
    }

    @Override
    public void end(Handler<AsyncResult<Void>> handler) {
      ended = true;
      check();
      promise.tryComplete();
      if (handler != null) {
        handler.handle(Future.succeededFuture());
      }
    }

    @Override
    public Future<Void> result() {
      return promise.future();
    }

    @Override
    public SseBodyStream exceptionHandler(@Nullable Handler<Throwable> handler) {
      this.errorHandler = handler;
      return this;
    }

    @Override
    public void handle(Throwable throwable) {
      Handler<Throwable> h = errorHandler;
      if (h != null) {
        h.handle(throwable);
      }
    }

    @Override
    public WriteStream<Buffer> setWriteQueueMaxSize(int i) {
      return this;
    }

    private static class ParseResult {

      final SseEvent event;
      final Throwable error;

      private ParseResult(SseEvent event, Throwable error) {
        this.event = event;
        this.error = error;
      }

      static ParseResult event(SseEvent event) {
        return new ParseResult(event, null);
      }

      static ParseResult error(Throwable error) {
        return new ParseResult(null, error);
      }
    }
  }

  private static class SseEventBuilder {

    // The id and retry fields set the stream's "last event ID buffer" and reconnection time: unlike
    // the other fields they are not reset when an event is dispatched, they stay in effect for the
    // following events until another valid field replaces them. Keeping them also means that a block
    // without data, which is not dispatched (e.g. a lone "retry: 5000"), still applies to later events.
    private String id;
    private String event = "message";
    private StringBuilder data = new StringBuilder();
    private boolean hasData;
    private int retry;

    /**
     * @return a builder for the next event of the stream, keeping the last event id and the reconnection time
     */
    SseEventBuilder next() {
      return new SseEventBuilder().id(id).retry(retry);
    }

    SseEventBuilder id(String id) {
      this.id = id;
      return this;
    }

    SseEventBuilder event(String event) {
      this.event = event;
      return this;
    }

    SseEventBuilder data(String data) {
      // The spec appends the value followed by a LF to the data buffer, then removes the last LF when
      // the event is dispatched: this is equivalent to separating the values of the data lines with a
      // LF. The separator depends on a previous data line having been read, not on the buffer being
      // non-empty, since a data line can have an empty value.
      if (hasData) {
        this.data.append('\n');
      }
      this.data.append(data);
      hasData = true;
      return this;
    }

    SseEventBuilder retry(int retry) {
      this.retry = retry;
      return this;
    }

    void parseLine(String line) {
      int colonIndex = line.indexOf(':');
      if (colonIndex == 0) {
        return;
      }
      if (colonIndex == -1) {
        processField(line, "");
        return;
      }
      String field = line.substring(0, colonIndex);
      String value = line.substring(colonIndex + 1);
      // Remove leading space from value if present (SSE spec)
      if (value.startsWith(" ")) {
        value = value.substring(1);
      }
      processField(field, value);
    }

    private void processField(String field, String value) {
      // Field names must be compared literally, with no case folding performed.
      switch (field) {
        case "event":
          event(value);
          break;
        case "data":
          data(value);
          break;
        case "id":
          // If the field value does not contain U+0000 NULL, then set the last event ID buffer to the
          // field value. Otherwise, ignore the field.
          if (value.indexOf('\0') == -1) {
            id(value);
          }
          break;
        case "retry":
          // If the field value consists of only ASCII digits, then interpret the field value as an
          // integer in base ten, and set the event stream's reconnection time to that integer.
          // Otherwise, ignore the field.
          // An invalid value is therefore not an error: the field is skipped, the event is still
          // dispatched and keeps any retry value set by a previous valid "retry" field.
          int retry = parseRetry(value);
          if (retry != -1) {
            retry(retry);
          }
          break;
        default:
          // Ignore unknown fields as per SSE spec
          break;
      }
    }

    /**
     * Parses a {@code retry} field value as the SSE specification defines it.
     * <p>
     * {@link Integer#parseInt(String)} is not used because it is more lenient than the specification:
     * it accepts a leading {@code +} or {@code -} sign and non-ASCII digits (e.g. Arabic-Indic digits),
     * which must make the field ignored. A value made of digits only that does not fit an {@code int}
     * cannot be represented as a reconnection time, so it is ignored as well.
     *
     * @return the value as a base ten integer, or {@code -1} when it is not only ASCII digits or does not fit an {@code int}
     */
    private static int parseRetry(String value) {
      if (value.isEmpty()) {
        return -1;
      }
      int result = 0;
      for (int i = 0; i < value.length(); i++) {
        char c = value.charAt(i);
        if (c < '0' || c > '9') {
          return -1;
        }
        int digit = c - '0';
        if (result > (Integer.MAX_VALUE - digit) / 10) {
          return -1;
        }
        result = result * 10 + digit;
      }
      return result;
    }

    /**
     * @return the event, or {@code null} when no data line was read: as per the SSE spec, such a block
     *         is not dispatched
     */
    public SseEvent build() {
      if (!hasData) {
        return null;
      }
      // The values are joined without a trailing LF (see data(String)), so there is no LF to remove:
      // a trailing LF here comes from an empty last data line and must be kept.
      // If the event type buffer has a value other than the empty string, it is the event type,
      // otherwise the type stays "message" (e.g. after an "event:" field with an empty value).
      String type = this.event.isEmpty() ? "message" : this.event;
      return new SseEvent(this.id, type, this.data.toString(), this.retry);
    }
  }
}
