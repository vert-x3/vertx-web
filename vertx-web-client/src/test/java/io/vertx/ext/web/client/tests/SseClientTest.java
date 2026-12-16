package io.vertx.ext.web.client.tests;

import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import io.vertx.junit5.Checkpoint;
import io.vertx.junit5.VertxTest;
import io.vertx.ext.web.client.WebClient;
import io.vertx.ext.web.client.WebClientOptions;
import io.vertx.ext.web.codec.BodyCodec;
import io.vertx.ext.web.codec.SseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

@VertxTest
public class SseClientTest {

  private static final String LARGE_EVENT_DATA = "x".repeat(10_000);

  private Vertx vertx;
  private WebClient client;
  private HttpServer server;

  @BeforeEach
  public void setup(Vertx vertx) {
    this.vertx = vertx;
    client = WebClient.create(vertx, new WebClientOptions().setDefaultPort(8080).setDefaultHost("localhost"));

    server = vertx.createHttpServer().requestHandler(req -> {
      String path = req.path();
      req.response().setChunked(true);

      // set headers
      req.response().headers().add("Content-Type", "text/event-stream;charset=UTF-8");
      req.response().headers().add("Connection", "keep-alive");
      req.response().headers().add("Cache-Control", "no-cache");
      req.response().headers().add("Access-Control-Allow-Origin", "*");

      if (null != path) switch (path) {
        case "/basic":
          int count = Integer.parseInt(req.getParam("count"));
          vertx.setPeriodic(50, new Handler<Long>() {
            private int index = 0;

            @Override
            public void handle(Long timerId) {
              if (index < count) {
                String event = String.format("event: event%d\ndata: data%d\nid: %d\n\n", index, index, index);
                index++;
                req.response().write(event);
              } else {
                vertx.cancelTimer(timerId);
                req.response().end();
              }
            }
          });
          break;
        case "/multiline-data":
          req.response().write("data: line1\ndata: line2\ndata: line3\n\n");
          req.response().end();
          break;
        case "/large-split-event":
        case "/large-split-multiline-event": {
          String firstLine = "data: " + LARGE_EVENT_DATA + "\n";
          int split = firstLine.length() / 2;
          String remaining = firstLine.substring(split) + (path.equals("/large-split-event")
            ? "\n" : "data: second line\n\ndata: next event\n\n");
          // The first chunk exceeds the codec's 4 KiB watermark before the line ends.
          req.response().write(firstLine.substring(0, split))
            .compose(v -> req.response().end(remaining));
          break;
        }
        case "/comments":
          req.response().write(": this is a comment\ndata: test data\n\n");
          req.response().end();
          break;
        case "/no-data-blocks":
          req.response().write(": keep-alive\n\nevent: foo\n\nid: 7\n\nretry: 5000\n\nevent: foo\nid: 8\n\ndata: x\n\n");
          req.response().end();
          break;
        case "/empty-data":
          req.response().write("event: foo\ndata:\n\n");
          req.response().end();
          break;
        case "/null-id":
          req.response().write("id: 5\nid: a\u0000b\ndata: x\n\nid: a\u0000b\ndata: y\n\nid: 7\ndata: z\n\n");
          req.response().end();
          break;
        case "/retry":
          req.response().write("retry: 5000\ndata: test\n\n");
          req.response().end();
          break;
        case "/no-event-type":
          req.response().write("data: message without event type\n\n");
          req.response().end();
          break;
        case "/burst":
          // Send many events quickly to test backpressure
          count = Integer.parseInt(req.getParam("count"));
          for (int i = 0; i < count; i++) {
            String event = String.format("data: burst%d\n\n", i);
            req.response().write(event);
          }
          req.response().end();
          break;
        case "/slow":{
          // Send events slowly to test pause/resume
          count = Integer.parseInt(req.getParam("count"));
          vertx.setPeriodic(200, new Handler<Long>() {
            private int index = 0;

            @Override
            public void handle(Long timerId) {
              if (index < count) {
                String event = String.format("data: slow%d\n\n", index);
                index++;
                req.response().write(event);
              } else {
                vertx.cancelTimer(timerId);
                req.response().end();
              }
            }
          }); break;
          }
        case "/invalid-retry":
          req.response().write("retry: not-a-number\ndata: test\n\n");
          req.response().end();
          break;
        default:
          break;
      }
    });

    server
      .listen(8080)
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testGetSseEvents(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/basic?count=5").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> {
        assertEquals(5, events.size());
        for (int i = 0; i < 5; i++) {
          assertEquals("event" + i, events.get(i).event());
          assertEquals("data" + i, events.get(i).data());
          assertEquals(String.valueOf(i), events.get(i).id());
        }
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testMultilineData(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/multiline-data").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> {
        assertEquals(1, events.size());
        // Per SSE spec, multi-line data should be joined by newlines
        assertEquals("line1\nline2\nline3", events.get(0).data());
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testLargeSplitEvent(Checkpoint checkpoint) {
    List<String> events = new ArrayList<>();

    client.get("/large-split-event").as(BodyCodec.sseStream(stream -> {
      stream.handler(event -> events.add(event.data()));
      stream.endHandler(v -> checkpoint.flag());
    }))
      .send()
      .await();

    assertEquals(List.of(LARGE_EVENT_DATA), events);
  }

  @ParameterizedTest
  @CsvSource({
    "2, 6000, maximum size of 6000 bytes",
    "1, 12000, maximum number of data lines of 1"
  })
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testLargeSplitEventExceedsLimit(int maxDataLines, int maxEventSize, String limitMessage,
                                             Checkpoint checkpoint) {
    List<String> events = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();

    client.get("/large-split-multiline-event").as(BodyCodec.sseStream(stream -> {
      stream.handler(event -> events.add(event.data()));
      stream.exceptionHandler(errors::add);
      stream.endHandler(v -> checkpoint.flag());
    }, maxDataLines, maxEventSize))
      .send()
      .await();

    assertEquals(1, errors.size());
    assertInstanceOf(IllegalStateException.class, errors.get(0));
    assertEquals("SSE event exceeds the " + limitMessage, errors.get(0).getMessage());
    assertEquals(List.of("next event"), events);
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testComments(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/comments").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> {
        assertEquals(1, events.size());
        assertEquals("test data", events.get(0).data());
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testBlocksWithoutDataAreNotDispatched(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/no-data-blocks").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> checkpoint.flag());
    }))
      .send()
      .await();

    assertEquals(1, events.size());
    assertEquals("x", events.get(0).data());
    assertEquals("message", events.get(0).event());
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testIdWithNullIsIgnored(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/null-id").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> checkpoint.flag());
    }))
      .send()
      .await();

    assertEquals(3, events.size());
    assertEquals("5", events.get(0).id());
    assertNull(events.get(1).id());
    assertEquals("7", events.get(2).id());
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testEmptyDataFieldIsDispatched(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/empty-data").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> checkpoint.flag());
    }))
      .send()
      .await();

    assertEquals(1, events.size());
    assertEquals("foo", events.get(0).event());
    assertEquals("", events.get(0).data());
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testRetryField(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/retry").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> {
        assertEquals(1, events.size());
        assertEquals("test", events.get(0).data());
        assertEquals(5000, events.get(0).retry());
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testNoEventType(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/no-event-type").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> {
        assertEquals(1, events.size());
        assertEquals("message without event type", events.get(0).data());
        // Per SSE spec, the default event type is "message".
        // This implementation uses null. This test verifies the implementation's behavior.
        assertEquals("message", events.get(0).event());
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testBurstEvents(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();

    client.get("/burst?count=100").as(BodyCodec.sseStream(stream -> {
      stream.handler(events::add);
      stream.endHandler(v -> {
        assertEquals(100, events.size());
        for (int i = 0; i < 100; i++) {
          assertEquals("burst" + i, events.get(i).data());
        }
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testPauseResume(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();
    final AtomicInteger pauseCount = new AtomicInteger(0);

    client.get("/basic?count=10").as(BodyCodec.sseStream(stream -> {
      stream.handler(event -> {
        events.add(event);
        // Pause after every 3 events
        if (events.size() % 3 == 0 && pauseCount.get() < 2) {
          stream.pause();
          pauseCount.incrementAndGet();
          // Resume after a short delay
          vertx.setTimer(100, id -> stream.resume());
        }
      });
      stream.endHandler(v -> {
        assertEquals(10, events.size());
        assertTrue(pauseCount.get() >= 2, "Stream should have been paused at least twice");
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testFetch(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();
    final AtomicInteger fetchCount = new AtomicInteger(0);

    client.get("/basic?count=10").as(BodyCodec.sseStream(stream -> {
      stream.pause(); // Start paused
      stream.handler(event -> {
        events.add(event);
        fetchCount.incrementAndGet();
        // Only fetch 3 events total
        if (fetchCount.get() < 3) {
          stream.fetch(1);
        } else {
          // After receiving 3 events, complete the test
          vertx.setTimer(500, id -> {
            assertEquals(3, events.size());
            checkpoint.flag();
          });
        }
      });
      stream.endHandler(v -> {
        // End handler may not be called if we don't fetch all events
      });
      // Kick off by fetching the first event
      stream.fetch(1);
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 15, unit = TimeUnit.SECONDS)
  public void testBackpressure(Checkpoint checkpoint) throws Exception {
    final List<SseEvent> events = new ArrayList<>();
    final List<Long> timestamps = new ArrayList<>();

    client.get("/slow?count=5").as(BodyCodec.sseStream(stream -> {
      stream.handler(event -> {
        timestamps.add(System.currentTimeMillis());
        events.add(event);
        // Simulate slow processing by pausing briefly
        if (events.size() < 5) {
          stream.pause();
          vertx.setTimer(50, id -> stream.resume());
        }
      });
      stream.endHandler(v -> {
        assertEquals(5, events.size());
        // Verify events were received over time (not all at once)
        long totalTime = timestamps.get(timestamps.size() - 1) - timestamps.get(0);
        assertTrue(totalTime >= 750, "Events should be spread over time due to backpressure. Total time was " + totalTime);
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

  @Test
  @Timeout(value = 10, unit = TimeUnit.SECONDS)
  public void testExceptionHandler(Checkpoint checkpoint) throws Exception {
    final List<Throwable> exceptions = new ArrayList<>();

    client.get("/invalid-retry").as(BodyCodec.sseStream(stream -> {
      stream.handler(event -> {
        // This might or might not be called depending on when the parser fails
      });
      stream.exceptionHandler(exceptions::add);
      stream.endHandler(v -> {
        assertEquals(1, exceptions.size(), "Expected one exception");
        assertTrue(exceptions.get(0) instanceof RuntimeException, "Expected a RuntimeException");
        assertTrue(exceptions.get(0).getMessage().contains("Invalid \"retry\" value"));
        assertNotNull(exceptions.get(0).getCause(), "Expected a cause for the exception");
        assertTrue(exceptions.get(0).getCause() instanceof NumberFormatException, "Expected cause to be a NumberFormatException");
        checkpoint.flag();
      });
    }))
      .send()
      .await();
  }

}
