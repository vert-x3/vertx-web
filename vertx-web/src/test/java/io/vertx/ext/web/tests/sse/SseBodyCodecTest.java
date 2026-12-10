package io.vertx.ext.web.tests.sse;

import io.vertx.core.Future;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.internal.buffer.BufferInternal;
import io.vertx.core.internal.http.ContentDecoder;
import io.vertx.core.internal.http.FlowController;
import io.vertx.core.streams.ReadStream;
import io.vertx.ext.web.codec.BodyCodec;
import io.vertx.ext.web.codec.impl.BodyCodecInternal;
import io.vertx.ext.web.codec.SseEvent;
import io.vertx.junit5.Checkpoint;
import io.vertx.junit5.VertxTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@VertxTest
public class SseBodyCodecTest {

  static class TestFlowController implements FlowController {

    boolean paused;
    int resumes;

    @Override
    public FlowController pause() {
      paused = true;
      return this;
    }

    @Override
    public FlowController fetch(long amount) {
      if (paused) {
        paused = false;
        resumes++;
      }
      return this;
    }
  }

  private static ContentDecoder<Future<Void>> createDecoder(BodyCodec<Void> codec) throws Exception {
    return ((BodyCodecInternal<Void>) codec).decoder();
  }

  private static ContentDecoder<Future<Void>> decoder(BodyCodec<Void> codec) throws Exception {
    ContentDecoder<Future<Void>> decoder = createDecoder(codec);
    decoder.init(new TestFlowController());
    return decoder;
  }

  private static void write(ContentDecoder<?> decoder, Buffer data) {
    decoder.handle(((BufferInternal) data).getByteBuf());
  }

  @Test
  public void testBasicEventParsing() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("event: test\ndata: hello world\nid: 1\n\n"));
    assertEquals(1, events.size());

    SseEvent event = events.get(0);
    assertEquals("test", event.event());
    assertEquals("hello world", event.data());
    assertEquals("1", event.id());
    assertEquals(0, event.retry());
  }

  @Test
  public void testFlowExcludesConsumedBytes() throws Exception {
    TestFlowController controller = new TestFlowController();
    List<Boolean> full = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream ->
      stream.handler(event -> full.add(controller.paused)));
    ContentDecoder<Future<Void>> decoder = createDecoder(codec);
    decoder.init(controller);

    write(decoder, Buffer.buffer("data: " + "a".repeat(4096) + "\n\ndata: next\n\n"));

    assertEquals(List.of(false, false), full);
    assertFalse(controller.paused);
  }

  @Test
  public void testMultipleEvents() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("event: first\ndata: data1\n\nevent: second\ndata: data2\n\n"));
    assertEquals(2, events.size());

    assertEquals("first", events.get(0).event());
    assertEquals("data1", events.get(0).data());
    assertEquals("second", events.get(1).event());
    assertEquals("data2", events.get(1).data());
  }

  @Test
  public void testRetryField() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("retry: 5000\ndata: test\n\n"));
    assertEquals(1, events.size());
    assertEquals(5000, events.get(0).retry());
  }

  @Test
  public void testInvalidRetryField(Checkpoint checkpoint) throws Exception {
    AtomicReference<Throwable> caught = new AtomicReference<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(evt -> fail("Should not receive event"));
      stream.exceptionHandler(err -> {
        caught.set(err);
        assertNotNull(caught.get());
        assertTrue(caught.get().getMessage().contains("Invalid \"retry\" value"));
        checkpoint.flag();
      });
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);
    write(decoder, Buffer.buffer("retry: invalid\ndata: test\n\n"));
  }

  @Test
  public void testCommentLines() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer(": this is a comment\ndata: actual data\n\n"));
    assertEquals(1, events.size());
    assertEquals("actual data", events.get(0).data());
  }

  @Test
  public void testFieldWithoutColon() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data\nevent: test\n\n"));
    assertEquals(1, events.size());
    assertEquals("test", events.get(0).event());
    assertEquals("", events.get(0).data());
  }

  @Test
  public void testFieldWithLeadingSpace() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: value with space\nevent: test\n\n"));
    assertEquals(1, events.size());
    assertEquals("value with space", events.get(0).data());
  }

  @Test
  public void testMultipleDataFields() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: line1\ndata: line2\ndata: line3\n\n"));
    assertEquals(1, events.size());
    // Per SSE spec: multiple data fields should be concatenated with newlines
    assertEquals("line1\nline2\nline3", events.get(0).data());
  }

  @Test
  public void testUnknownFieldsIgnored() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("unknown: value\ndata: test\ncustom: ignored\n\n"));
    assertEquals(1, events.size());
    assertEquals("test", events.get(0).data());
  }

  @Test
  public void testLargeSplitEventDoesNotPauseFlow() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    TestFlowController controller = new TestFlowController();
    ContentDecoder<Future<Void>> decoder = createDecoder(BodyCodec.sseStream(eventsStream -> eventsStream.handler(events::add)));
    decoder.init(controller);

    String halfPayload = "x".repeat(5_000);
    write(decoder, Buffer.buffer("data: " + halfPayload));
    assertFalse(controller.paused);
    assertTrue(events.isEmpty());

    write(decoder, Buffer.buffer(halfPayload + "\n\n"));
    assertEquals(1, events.size());
    assertEquals(halfPayload.repeat(2), events.get(0).data());
  }

  @Test
  public void testResumeAfterFetchingBufferedEvents() throws Exception {
    AtomicReference<ReadStream<SseEvent>> events = new AtomicReference<>();
    TestFlowController controller = new TestFlowController();
    ContentDecoder<Future<Void>> decoder = createDecoder(BodyCodec.sseStream(stream -> events.set(stream.pause())));
    decoder.init(controller);

    String event = "data: " + "x".repeat(1_500) + "\n\n";
    write(decoder, Buffer.buffer(event.repeat(4)));
    assertTrue(controller.paused);

    // Fetching one event leaves two events' worth of bytes between the watermarks.
    events.get().fetch(1);
    assertEquals(0, controller.resumes);
    assertTrue(controller.paused);

    events.get().fetch(2);
    assertEquals(1, controller.resumes);
    assertFalse(controller.paused);

    events.get().fetch(1);
    assertEquals(1, controller.resumes);
  }

  @Test
  public void testStreamEnded() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    AtomicReference<Boolean> endCalled = new AtomicReference<>(false);

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> endCalled.set(true));
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: test\n\n"));
    assertEquals(1, events.size());

    Future<Void> result = decoder.handleEnd();
    assertTrue(result.succeeded());
    assertTrue(endCalled.get());
  }

  @Test
  public void testEndWithPendingData() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: incomplete"));
    assertEquals(0, events.size()); // No complete event yet

    decoder.handleEnd();
    // Incomplete data should not be dispatched
    assertEquals(0, events.size());
  }

  @Test
  public void testCarriageReturnLineSeparator() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: test\r\r"));
    assertEquals(1, events.size());
    assertEquals("test", events.get(0).data());
  }

  @Test
  public void testPauseResume() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.pause();
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: test1\n\ndata: test2\n\n"));
    // Events should not be delivered while paused
    assertEquals(0, events.size());
  }

  @Test
  public void testFetch() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.pause();
      stream.handler(events::add);
      stream.fetch(1);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: test1\n\ndata: test2\n\n"));
    // Only one event should be delivered
    assertEquals(1, events.size());
    assertEquals("test1", events.get(0).data());
  }

  @Test
  public void testMultipleDataFieldsWithTrailingNewline() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    // According to SSE spec, when concatenating multiple data fields:
    // 1. Append each field value with a newline
    // 2. Remove the final trailing newline before dispatching
    write(decoder, Buffer.buffer("data: first\ndata: second\ndata: third\n\n"));
    assertEquals(1, events.size());
    // The trailing newline after "third" should be stripped
    assertEquals("first\nsecond\nthird", events.get(0).data());
  }

  @Test
  public void testSingleDataFieldNoTrailingNewline() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    // Single data field - no trailing newline to strip
    write(decoder, Buffer.buffer("data: single line\n\n"));
    assertEquals(1, events.size());
    assertEquals("single line", events.get(0).data());
  }

  @Test
  public void testMultipleDataFieldsWithEmptyLines() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    // Test with empty data fields (should still add newlines)
    write(decoder, Buffer.buffer("data: line1\ndata:\ndata: line3\n\n"));
    assertEquals(1, events.size());
    // Empty data field still contributes a newline
    assertEquals("line1\n\nline3", events.get(0).data());
  }

  @Test
  public void testDataFieldWithActualNewlines() throws Exception {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    ContentDecoder<Future<Void>> decoder = decoder(codec);

    // SSE spec allows multiline data by using multiple data: fields
    write(decoder, Buffer.buffer("data: This is\ndata: a multiline\ndata: message\n\n"));
    assertEquals(1, events.size());
    assertEquals("This is\na multiline\nmessage", events.get(0).data());
  }

  @Test
  public void testEventParsingAcrossResponseBuffers() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> stream.handler(events::add));
    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("event: greeting\ndata: hello"));
    assertTrue(events.isEmpty());
    write(decoder, Buffer.buffer(" world\nid: 1\n\n"));

    assertEquals(1, events.size());
    assertEquals("greeting", events.get(0).event());
    assertEquals("hello world", events.get(0).data());
    assertEquals("1", events.get(0).id());
  }

  @Test
  public void testDataLineLimitDiscardsEventAndContinues() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.exceptionHandler(errors::add);
    }, 2, -1);
    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: one\ndata: two\n"));
    write(decoder, Buffer.buffer("data: three\n\ndata: accepted\n\n"));

    assertEquals(1, errors.size());
    assertTrue(errors.get(0).getMessage().contains("maximum number of data lines"));
    assertEquals(1, events.size());
    assertEquals("accepted", events.get(0).data());
  }

  @Test
  public void testEventSizeLimitDiscardsEventAndContinuesAcrossBuffers() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();
    TestFlowController controller = new TestFlowController();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.exceptionHandler(errors::add);
    }, -1, 5_006);
    ContentDecoder<Future<Void>> decoder = createDecoder(codec);
    decoder.init(controller);

    // The partial line is exactly 5,006 UTF-8 bytes, above the queue's high watermark.
    write(decoder, Buffer.buffer("data: " + "é".repeat(2_500)));
    assertFalse(controller.paused);
    assertTrue(errors.isEmpty());

    write(decoder, Buffer.buffer("x"));
    assertEquals(1, errors.size());
    assertInstanceOf(IllegalStateException.class, errors.get(0));
    assertTrue(errors.get(0).getMessage().contains("maximum size of 5006 bytes"));

    write(decoder, Buffer.buffer("\n\ndata: ok\n\n"));
    assertEquals(1, errors.size());
    assertEquals(1, events.size());
    assertEquals("ok", events.get(0).data());
  }

  @Test
  public void testDataLineLimitDiscardsEntireEventWhenMoreLinesFollow() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.exceptionHandler(errors::add);
    }, 2, -1);
    ContentDecoder<Future<Void>> decoder = decoder(codec);

    // Event 1: 4 data lines, limit is 2 — lines 3 and 4 appear before the event terminator
    write(decoder, Buffer.buffer("data: one\ndata: two\ndata: three\ndata: four\n\n"));
    // Event 2: within limit
    write(decoder, Buffer.buffer("data: accepted\n\n"));

    // Exactly one error for the oversized event
    assertEquals(1, errors.size());
    assertTrue(errors.get(0).getMessage().contains("maximum number of data lines"));
    // No spurious empty event; only the second, valid event must be delivered
    assertEquals(1, events.size());
    assertEquals("accepted", events.get(0).data());
  }

  @Test
  public void testErrorDeliveredWhilePaused() throws Exception {
    List<Throwable> errors = new ArrayList<>();
    List<SseEvent> events = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.pause();
      stream.handler(events::add);
      stream.exceptionHandler(errors::add);
    }, 1, -1);
    ContentDecoder<Future<Void>> decoder = decoder(codec);

    write(decoder, Buffer.buffer("data: one\ndata: two\n\n"));

    assertEquals(1, errors.size());
    assertTrue(errors.get(0).getMessage().contains("maximum number of data lines"));
    assertEquals(0, events.size());
  }
}
