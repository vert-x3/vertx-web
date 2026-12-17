package io.vertx.ext.web.client.tests;

import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Promise;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import io.vertx.core.streams.WriteStream;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.codec.BodyCodec;
import io.vertx.ext.web.codec.spi.BodyStream;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the content decoder path of body codecs.
 *
 * @author <a href="mailto:julien@julienviet.com">Julien Viet</a>
 */
public class BodyDecoderTest extends WebClientTestBase {

  private void startServer(Handler<HttpServerRequest> handler) {
    server.requestHandler(handler);
    startServer();
  }

  @Test
  public void testDecodeJsonObjectChunked() {
    JsonObject expected = new JsonObject().put("firstName", "John").put("lastName", "Doe").put("age", 42);
    String json = expected.encode();
    int mid = json.length() / 2;
    startServer(req -> {
      HttpServerResponse resp = req.response().setChunked(true);
      resp.write(json.substring(0, mid));
      resp.end(json.substring(mid));
    });
    HttpResponse<JsonObject> resp = webClient.get(DEFAULT_TEST_URI).as(BodyCodec.jsonObject()).send().await();
    assertThat(resp.body()).isEqualTo(expected);
  }

  @Test
  public void testDecodeBuffer() {
    byte[] expected = new byte[256 * 1024];
    ThreadLocalRandom.current().nextBytes(expected);
    startServer(req -> req.response().end(Buffer.buffer(expected)));
    HttpResponse<Buffer> resp = webClient.get(DEFAULT_TEST_URI).send().await();
    assertThat(resp.body().getBytes()).isEqualTo(expected);
  }

  @Test
  public void testDecodeStringWithEncoding() {
    String expected = "héllo wörld";
    startServer(req -> req.response().end(Buffer.buffer(expected.getBytes(StandardCharsets.ISO_8859_1))));
    HttpResponse<String> resp = webClient.get(DEFAULT_TEST_URI).as(BodyCodec.string("ISO-8859-1")).send().await();
    assertThat(resp.body()).isEqualTo(expected);
  }

  @Test
  public void testDecodeNone() {
    startServer(req -> req.response().end("some content"));
    HttpResponse<Void> resp = webClient.get(DEFAULT_TEST_URI).as(BodyCodec.none()).send().await();
    assertThat(resp.statusCode()).isEqualTo(200);
    assertThat(resp.body()).isNull();
  }

  @Test
  public void testDecodeEmptyBody() {
    startServer(req -> req.response().end());
    HttpResponse<JsonObject> resp = webClient.get(DEFAULT_TEST_URI).as(BodyCodec.jsonObject()).send().await();
    assertThat(resp.body()).isNull();
  }

  @Test
  public void testDecodeFailure() {
    startServer(req -> req.response().end("not-json"));
    assertThatThrownBy(() -> webClient.get(DEFAULT_TEST_URI).as(BodyCodec.jsonObject()).send().await())
      .isInstanceOf(DecodeException.class);
  }

  @Test
  public void testLegacyBodyStreamCodec() {
    startServer(req -> {
      HttpServerResponse resp = req.response().setChunked(true);
      resp.write("Hello ");
      resp.end("World");
    });
    // A codec written against the BodyStream contract, BodyCodec remains a functional interface
    BodyCodec<String> legacy = () -> new BodyStream<String>() {
      final Buffer buffer = Buffer.buffer();
      final Promise<String> result = Promise.promise();
      @Override
      public Future<String> result() {
        return result.future();
      }
      @Override
      public void handle(Throwable cause) {
        result.tryFail(cause);
      }
      @Override
      public WriteStream<Buffer> exceptionHandler(Handler<Throwable> handler) {
        return this;
      }
      @Override
      public Future<Void> write(Buffer data) {
        buffer.appendBuffer(data);
        return Future.succeededFuture();
      }
      @Override
      public Future<Void> end() {
        result.complete(buffer.toString());
        return Future.succeededFuture();
      }
      @Override
      public WriteStream<Buffer> setWriteQueueMaxSize(int maxSize) {
        return this;
      }
      @Override
      public boolean writeQueueFull() {
        return false;
      }
      @Override
      public WriteStream<Buffer> drainHandler(Handler<Void> handler) {
        return this;
      }
    };
    HttpResponse<String> resp = webClient.get(DEFAULT_TEST_URI).as(legacy).send().await();
    assertThat(resp.body()).isEqualTo("Hello World");
  }

  @Test
  public void testCustomDecodeFunctionCanRetainBuffer() {
    byte[] expected = new byte[8192];
    ThreadLocalRandom.current().nextBytes(expected);
    startServer(req -> req.response().end(Buffer.buffer(expected)));
    HttpResponse<Buffer> resp = webClient.get(DEFAULT_TEST_URI).as(BodyCodec.stream(buff -> buff)).send().await();
    assertThat(resp.body().getBytes()).isEqualTo(expected);
  }
}
