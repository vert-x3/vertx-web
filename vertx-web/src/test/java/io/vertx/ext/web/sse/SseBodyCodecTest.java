package io.vertx.ext.web.sse;

import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.streams.ReadStream;
import io.vertx.ext.web.codec.BodyCodec;
import io.vertx.ext.web.codec.SseEvent;
import io.vertx.ext.web.codec.spi.BodyStream;
import io.vertx.test.core.VertxTestBase;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class SseBodyCodecTest extends VertxTestBase {

  @Test
  public void testBasicEventParsing() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("event: test\ndata: hello world\nid: 1\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());

          SseEvent event = events.get(0);
          assertEquals("test", event.event());
          assertEquals("hello world", event.data());
          assertEquals("1", event.id());
          assertEquals(0, event.retry());

          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testMultipleEvents() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("event: first\ndata: data1\n\nevent: second\ndata: data2\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(2, events.size());

          assertEquals("first", events.get(0).event());
          assertEquals("data1", events.get(0).data());
          assertEquals("second", events.get(1).event());
          assertEquals("data2", events.get(1).data());

          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testIdStaysInEffectForLaterEvents() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    stream.write(Buffer.buffer(
      "id: 42\ndata: first\n\n" +
      "data: second\n\n" +
      "id: 43\ndata: third\n\n" +
      "data: fourth\n\n" +
      "id\ndata: fifth\n\n" +
      "data: sixth\n\n"));

    assertEquals(6, events.size());
    assertEquals("42", events.get(0).id());
    assertEquals("42", events.get(1).id());
    assertEquals("43", events.get(2).id());
    assertEquals("43", events.get(3).id());
    // An empty id field resets the last event id
    assertEquals("", events.get(4).id());
    assertEquals("", events.get(5).id());
  }

  @Test
  public void testIdStaysInEffectAfterDiscardedEvent() {
    List<SseEvent> events = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.exceptionHandler(errors::add);
    }, 1, -1);

    BodyStream<Void> stream = stream(codec);

    // The id line is read before the event goes over the data lines limit
    stream.write(Buffer.buffer(
      "id: 42\ndata: first\n\n" +
      "id: 43\ndata: a\ndata: b\n\n" +
      "data: last\n\n"));

    assertEquals(1, errors.size());
    assertEquals(2, events.size());
    assertEquals("42", events.get(0).id());
    assertEquals("last", events.get(1).data());
    assertEquals("43", events.get(1).id());
  }

  @Test
  public void testIdWithNullIsIgnored() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    stream.write(Buffer.buffer("id: 1\ndata: a\n\nid: 2\u00003\ndata: b\n\n"));

    assertEquals(2, events.size());
    assertEquals("1", events.get(0).id());
    assertEquals("1", events.get(1).id());
  }

  @Test
  public void testBlockWithoutDataIsNotDispatched() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    stream.write(Buffer.buffer(
      ": keep-alive\n\n" +
      "event: ignored\n\n" +
      "id: 7\n\n" +
      "retry: 5000\n\n" +
      "\n" +
      "data: x\n\n"));

    assertEquals(1, events.size());
    assertEquals("x", events.get(0).data());
    // The event type is reset with the block, while the id and the reconnection time stay in effect
    assertEquals("message", events.get(0).event());
    assertEquals("7", events.get(0).id());
    assertEquals(5000, events.get(0).retry());
  }

  @Test
  public void testRetryStaysInEffectForLaterEvents() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    stream.write(Buffer.buffer(
      "retry: 3000\ndata: a\n\n" +
      "data: b\n\n" +
      "retry: 1000\ndata: c\n\n"));

    assertEquals(3, events.size());
    assertEquals(3000, events.get(0).retry());
    assertEquals(3000, events.get(1).retry());
    assertEquals(1000, events.get(2).retry());
  }

  @Test
  public void testByteOrderMarkAtStreamStartIsIgnored() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    // The BOM is split across writes, a BOM later in the stream is not ignored and makes the field unknown
    stream.write(Buffer.buffer().appendByte((byte) 0xEF));
    stream.write(Buffer.buffer().appendByte((byte) 0xBB).appendByte((byte) 0xBF).appendString("data: a\r\n\r\n"));
    stream.write(Buffer.buffer("\uFEFFdata: b\ndata: c\n\n"));

    assertEquals(2, events.size());
    assertEquals("a", events.get(0).data());
    assertEquals("c", events.get(1).data());
  }

  @Test
  public void testOnlyOneByteOrderMarkIsIgnored() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    stream.write(Buffer.buffer("\uFEFF\uFEFFdata: a\n\ndata: b\n\n"));

    assertEquals(1, events.size());
    assertEquals("b", events.get(0).data());
  }

  @Test
  public void testEmptyEventTypeIsMessage() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    stream.write(Buffer.buffer(
      "event:\ndata: a\n\n" +
      "event: foo\nevent:\ndata: b\n\n" +
      "event\ndata: c\n\n"));

    assertEquals(3, events.size());
    assertEquals("message", events.get(0).event());
    assertEquals("message", events.get(1).event());
    assertEquals("message", events.get(2).event());
  }

  @Test
  public void testRetryField() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("retry: 5000\ndata: test\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals(5000, events.get(0).retry());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testInvalidRetryFieldIsIgnored() {
    List<SseEvent> events = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.exceptionHandler(errors::add);
    });

    BodyStream<Void> stream = stream(codec);
    // Only ASCII digits are a valid retry value, anything else is ignored (including overflowing values)
    stream.write(Buffer.buffer(
      "retry: invalid\ndata: a\n\n" +
      "retry: -5\ndata: b\n\n" +
      "retry: +5\ndata: c\n\n" +
      "retry: 5 \ndata: d\n\n" +
      "retry\ndata: e\n\n" +
      "retry: \u0665\ndata: f\n\n" +
      "retry: 99999999999\ndata: g\n\n" +
      "retry: 3000\nretry: oops\ndata: h\n\n"));

    assertEquals(Collections.emptyList(), errors);
    assertEquals(8, events.size());
    for (int i = 0; i < 7; i++) {
      assertEquals(String.valueOf((char) ('a' + i)), events.get(i).data());
      assertEquals(0, events.get(i).retry());
    }
    // A later invalid retry does not override a previous valid one
    assertEquals("h", events.get(7).data());
    assertEquals(3000, events.get(7).retry());
  }

  @Test
  public void testCommentLines() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer(": this is a comment\ndata: actual data\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals("actual data", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testFieldWithoutColon() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data\nevent: test\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals("test", events.get(0).event());
          assertEquals("", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testFieldWithLeadingSpace() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data: value with space\nevent: test\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals("value with space", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testMultipleDataFields() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data: line1\ndata: line2\ndata: line3\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          // Per SSE spec: multiple data fields should be concatenated with newlines
          assertEquals("line1\nline2\nline3", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testUnknownFieldsIgnored() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("unknown: value\ndata: test\ncustom: ignored\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals("test", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testLargeSplitEventDoesNotFillWriteQueue() {
    List<SseEvent> events = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> stream.handler(events::add));

    codec.create(onSuccess(stream -> {
      String halfPayload = String.join("", Collections.nCopies(5_000, "x"));
      stream.write(Buffer.buffer("data: " + halfPayload)).onComplete(onSuccess(v -> {
        assertFalse(stream.writeQueueFull());
        assertTrue(events.isEmpty());

        stream.write(Buffer.buffer(halfPayload + "\n\n")).onComplete(onSuccess(w -> {
          assertEquals(1, events.size());
          assertEquals(halfPayload + halfPayload, events.get(0).data());
          testComplete();
        }));
      }));
    }));

    await();
  }

  @Test
  public void testDrainAfterFetchingBufferedEvents() {
    AtomicReference<ReadStream<SseEvent>> events = new AtomicReference<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> events.set(stream.pause()));

    codec.create(onSuccess(body -> {
      AtomicInteger drains = new AtomicInteger();
      body.drainHandler(v -> drains.incrementAndGet());

      String event = "data: " + String.join("", Collections.nCopies(1_500, "x")) + "\n\n";
      body.write(Buffer.buffer(String.join("", Collections.nCopies(4, event)))).onComplete(onSuccess(v -> {
        assertTrue(body.writeQueueFull());

        // Fetching one event leaves two events' worth of bytes between the watermarks.
        events.get().fetch(1);
        assertEquals(0, drains.get());
        assertTrue(body.writeQueueFull());

        events.get().fetch(2);
        assertEquals(1, drains.get());
        assertFalse(body.writeQueueFull());

        events.get().fetch(1);
        assertEquals(1, drains.get());
        testComplete();
      }));
    }));

    await();
  }

  @Test
  public void testStreamEnded() {
    List<SseEvent> events = new ArrayList<>();
    AtomicReference<Boolean> endCalled = new AtomicReference<>(false);

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> endCalled.set(true));
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data: test\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());

          stream.end().onComplete(endAr -> {
            assertTrue(endAr.succeeded());
            assertTrue(endCalled.get());
            testComplete();
          });
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testEndWithPendingData() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data: incomplete");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(0, events.size()); // No complete event yet

          stream.end().onComplete(endAr -> {
            assertTrue(endAr.succeeded());
            // Incomplete data should not be dispatched
            assertEquals(0, events.size());
            testComplete();
          });
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testCarriageReturnLineSeparator() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data: test\r\r");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals("test", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testWriteQueueMethods() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        stream.setWriteQueueMaxSize(100);
        assertFalse(stream.writeQueueFull());

        AtomicReference<Void> drainCalled = new AtomicReference<>();
        stream.drainHandler(v -> drainCalled.set(v));

        testComplete();
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testExceptionHandler() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        AtomicReference<Throwable> exception = new AtomicReference<>();
        stream.exceptionHandler(exception::set);

        // The exceptionHandler returns null in the current implementation
        // This test just verifies it doesn't crash
        testComplete();
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testResultFuture() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Future<Void> result = stream.result();
        assertFalse(result.isComplete()); // Not complete until end() is called

        stream.end(endAr -> {
          assertTrue(endAr.succeeded());
          assertTrue(result.isComplete()); // Now complete after end()
          assertTrue(result.succeeded());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testPauseResume() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.pause();
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data: test1\n\ndata: test2\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          // Events should not be delivered while paused
          assertEquals(0, events.size());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testFetch() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.pause();
      stream.handler(events::add);
      stream.fetch(1);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        Buffer data = Buffer.buffer("data: test1\n\ndata: test2\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          // Only one event should be delivered
          assertEquals(1, events.size());
          assertEquals("test1", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testMultipleDataFieldsWithTrailingNewline() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        // According to SSE spec, when concatenating multiple data fields:
        // 1. Append each field value with a newline
        // 2. Remove the final trailing newline before dispatching
        Buffer data = Buffer.buffer("data: first\ndata: second\ndata: third\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          // The trailing newline after "third" should be stripped
          assertEquals("first\nsecond\nthird", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testSingleDataFieldNoTrailingNewline() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        // Single data field - no trailing newline to strip
        Buffer data = Buffer.buffer("data: single line\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals("single line", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testMultipleDataFieldsWithEmptyLines() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        // Test with empty data fields (should still add newlines)
        Buffer data = Buffer.buffer("data: line1\ndata:\ndata: line3\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          // Empty data field still contributes a newline
          assertEquals("line1\n\nline3", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }

  @Test
  public void testEmptyDataLinesAtStartOrEnd() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    BodyStream<Void> stream = stream(codec);

    // Each data line contributes its value followed by a LF, the last LF is removed on dispatch
    stream.write(Buffer.buffer(
      "data:\ndata: x\n\n" +
      "data: a\ndata:\n\n" +
      "data:\ndata:\n\n" +
      "data:\ndata: a\ndata:\n\n" +
      "data: a\ndata: \n\n"));

    assertEquals(5, events.size());
    assertEquals("\nx", events.get(0).data());
    assertEquals("a\n", events.get(1).data());
    assertEquals("\n", events.get(2).data());
    assertEquals("\na\n", events.get(3).data());
    assertEquals("a\n", events.get(4).data());
  }

  @Test
  public void testDataFieldWithActualNewlines() {
    List<SseEvent> events = new ArrayList<>();

    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
    });

    codec.create(ar -> {
      if (ar.succeeded()) {
        BodyStream<Void> stream = ar.result();

        // SSE spec allows multiline data by using multiple data: fields
        Buffer data = Buffer.buffer("data: This is\ndata: a multiline\ndata: message\n\n");
        stream.write(data).onComplete(writeAr -> {
          assertTrue(writeAr.succeeded());
          assertEquals(1, events.size());
          assertEquals("This is\na multiline\nmessage", events.get(0).data());
          testComplete();
        });
      } else {
        fail(ar.cause().getMessage());
      }
    });

    await();
  }
  @Test
  public void testWriteQueueExcludesConsumedBytes() throws Exception {
    AtomicReference<BodyStream<Void>> body = new AtomicReference<>();
    List<Boolean> full = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream ->
      stream.handler(event -> full.add(body.get().writeQueueFull())));
    codec.create(ar -> { body.set(ar.result()); });

    body.get().write(Buffer.buffer("data: " + new String(new char[4096]).replace('\0', 'a') + "\n\ndata: next\n\n"));

    assertEquals(java.util.Arrays.asList(false, false), full);
  }

  @Test
  public void testEventParsingAcrossResponseBuffers() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> stream.handler(events::add));
    AtomicReference<BodyStream<Void>> ref = new AtomicReference<>();
    codec.create(ar -> { ref.set(ar.result()); });
    BodyStream<Void> stream = ref.get();

    stream.write(Buffer.buffer("event: greeting\ndata: hello"));
    assertTrue(events.isEmpty());
    stream.write(Buffer.buffer(" world\nid: 1\n\n"));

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
    AtomicReference<BodyStream<Void>> ref = new AtomicReference<>();
    codec.create(ar -> { ref.set(ar.result()); });
    BodyStream<Void> stream = ref.get();

    stream.write(Buffer.buffer("data: one\ndata: two\n"));
    stream.write(Buffer.buffer("data: three\n\ndata: accepted\n\n"));

    assertEquals(1, errors.size());
    assertTrue(errors.get(0).getMessage().contains("maximum number of data lines"));
    assertEquals(1, events.size());
    assertEquals("accepted", events.get(0).data());
  }

  @Test
  public void testEventSizeLimitDiscardsEventAndContinuesAcrossBuffers() throws Exception {
    List<SseEvent> events = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();
    BodyCodec<Void> codec = BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.exceptionHandler(errors::add);
    }, -1, 5_006);
    AtomicReference<BodyStream<Void>> ref = new AtomicReference<>();
    codec.create(ar -> { ref.set(ar.result()); });
    BodyStream<Void> stream = ref.get();

    // The partial line is exactly 5,006 UTF-8 bytes, above the queue's high watermark.
    stream.write(Buffer.buffer("data: " + String.join("", Collections.nCopies(2_500, "é"))));
    assertFalse(stream.writeQueueFull());
    assertTrue(errors.isEmpty());

    stream.write(Buffer.buffer("x"));
    assertEquals(1, errors.size());
    assertTrue(errors.get(0) instanceof IllegalStateException);
    assertTrue(errors.get(0).getMessage().contains("maximum size of 5006 bytes"));

    stream.write(Buffer.buffer("\n\ndata: ok\n\n"));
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
    AtomicReference<BodyStream<Void>> ref = new AtomicReference<>();
    codec.create(ar -> { ref.set(ar.result()); });
    BodyStream<Void> stream = ref.get();

    // Event 1: 4 data lines, limit is 2 — lines 3 and 4 appear before the event terminator
    stream.write(Buffer.buffer("data: one\ndata: two\ndata: three\ndata: four\n\n"));
    // Event 2: within limit
    stream.write(Buffer.buffer("data: accepted\n\n"));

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
    AtomicReference<BodyStream<Void>> ref = new AtomicReference<>();
    codec.create(ar -> { ref.set(ar.result()); });
    BodyStream<Void> stream = ref.get();

    stream.write(Buffer.buffer("data: one\ndata: two\n\n"));

    assertEquals(1, errors.size());
    assertTrue(errors.get(0).getMessage().contains("maximum number of data lines"));
    assertEquals(0, events.size());
  }

  private static BodyStream<Void> stream(BodyCodec<Void> codec) {
    AtomicReference<BodyStream<Void>> ref = new AtomicReference<>();
    codec.create((AsyncResult<BodyStream<Void>> ar) -> ref.set(ar.result()));
    return ref.get();
  }
}
