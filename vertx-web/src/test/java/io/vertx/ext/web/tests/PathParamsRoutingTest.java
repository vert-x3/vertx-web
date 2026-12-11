/*
 * Copyright 2026 Red Hat, Inc.
 *
 *  All rights reserved. This program and the accompanying materials
 *  are made available under the terms of the Eclipse Public License v1.0
 *  and Apache License v2.0 which accompanies this distribution.
 *
 *  The Eclipse Public License is available at
 *  http://www.eclipse.org/legal/epl-v10.html
 *
 *  The Apache License v2.0 is available at
 *  http://www.opensource.org/licenses/apache2.0.php
 *
 *  You may elect to redistribute this code under either of these licenses.
 */
package io.vertx.ext.web.tests;

import io.vertx.ext.web.MatchingEngine;
import io.vertx.core.http.HttpMethod;
import io.netty.handler.codec.http.HttpResponseStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Routes declaring several params in a path segment: requests are routed the same way with both ways of generating
 * the regex of the params, {@link PathParamsRoutingLegacyTest} runs the tests without the linear matching.
 */
public class PathParamsRoutingTest extends WebTestBase {

  private void route(String path, String... names) {
    router.route(path).handler(ctx -> {
      StringBuilder sb = new StringBuilder();
      for (String name : names) {
        sb.append(sb.length() == 0 ? "" : "|").append(ctx.pathParam(name));
      }
      ctx.response().setStatusMessage(sb.toString()).end();
    });
  }

  @Test
  public void testSingleCharSeparator() {
    route("/files/:name.:ext", "name", "ext");
    testRequest(HttpMethod.GET, "/files/archive.zip", 200, "archive|zip");
    testRequest(HttpMethod.GET, "/files/archive.tar.gz", 200, "archive.tar|gz");
    testRequest(HttpMethod.GET, "/files/archive.tar.", 200, "archive|tar.");
    testRequest(HttpMethod.GET, "/files/archive.zip/", 200, "archive|zip");
    testRequest(HttpMethod.GET, "/files/archive", 404, "Not Found");
    testRequest(HttpMethod.GET, "/files/archive.", 404, "Not Found");
    testRequest(HttpMethod.GET, "/files/.zip", 404, "Not Found");
    testRequest(HttpMethod.GET, "/files/archive.zip/other", 404, "Not Found");
  }

  @Test
  public void testSeveralParams() {
    route("/date/:year-:month-:day", "year", "month", "day");
    route("/range/:from--:to", "from", "to");
    route("/pair/:first:second", "first", "second");
    testRequest(HttpMethod.GET, "/date/2026-12-11", 200, "2026|12|11");
    testRequest(HttpMethod.GET, "/date/a-b-c-d", 200, "a-b|c|d");
    testRequest(HttpMethod.GET, "/date/2026-12", 404, "Not Found");
    testRequest(HttpMethod.GET, "/range/a--b", 200, "a|b");
    testRequest(HttpMethod.GET, "/range/a--b--c", 200, "a--b|c");
    testRequest(HttpMethod.GET, "/range/a---", 200, "a|-");
    testRequest(HttpMethod.GET, "/range/a-b", 404, "Not Found");
    testRequest(HttpMethod.GET, "/pair/abc", 200, "ab|c");
    testRequest(HttpMethod.GET, "/pair/a", 404, "Not Found");
  }

  @Test
  public void testTypedParams() {
    route("/lib/:name-:version::number.:ext", "name", "version", "ext");
    testRequest(HttpMethod.GET, "/lib/vertx-web-5.3.jar", 200, "vertx-web|5.3|jar");
    testRequest(HttpMethod.GET, "/lib/vertx-5.jar", 200, "vertx|5|jar");
    testRequest(HttpMethod.GET, "/lib/vertx-web.jar", 404, "Not Found");
  }

  /**
   * Two numbers that nothing separates are rejected, unless the linear matching is disabled.
   */
  @Test
  public void testAdjacentNumbers() {
    if (matchingEngine() == MatchingEngine.REGEX_LINEAR) {
      org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> router.route("/point/:x::integer:y::integer"));
    } else {
      route("/point/:x::integer:y::integer", "x", "y");
      testRequest(HttpMethod.GET, "/point/12-34", 200, "12|-34");
      testRequest(HttpMethod.GET, "/point/123", 200, "12|3");
      testRequest(HttpMethod.GET, "/point/1", 404, "Not Found");
    }
  }

  @Test
  public void testWildcard() {
    route("/static/:name.:ext/*", "name", "ext", "*");
    testRequest(HttpMethod.GET, "/static/a.b.c/d/e", 200, "a.b|c|d/e");
    testRequest(HttpMethod.GET, "/static/a.b", 404, "Not Found");
  }

  /**
   * The regex chars of a path are literals, unless the linear matching is disabled.
   */
  @Test
  public void testRegexChars() {
    boolean linear = matchingEngine() == MatchingEngine.REGEX_LINEAR;
    route("/a*b/:name.:ext", "name", "ext");
    testRequest(HttpMethod.GET, "/a*b/x.y", linear ? 200 : 404, linear ? "x|y" : "Not Found");
    testRequest(HttpMethod.GET, "/aab/x.y", linear ? 404 : 200, linear ? "Not Found" : "x|y");
  }

  /**
   * The byte 0x85 in the path of a request is the line terminator U+0085.
   */
  @Test
  public void testWildcardWithLineTerminator() throws Exception {
    boolean linear = matchingEngine() == MatchingEngine.REGEX_LINEAR;
    router.route("/files/:name*").handler(ctx -> ctx.response().setStatusMessage(ctx.pathParam("name") + "|" + ctx.pathParam("*").length()).end());
    io.vertx.core.net.NetClient netClient = vertx.createNetClient();
    try {
      io.vertx.core.net.NetSocket socket = netClient.connect(8080, "localhost").await();
      io.vertx.core.Promise<String> response = io.vertx.core.Promise.promise();
      io.vertx.core.buffer.Buffer received = io.vertx.core.buffer.Buffer.buffer();
      socket.handler(received::appendBuffer);
      socket.closeHandler(v -> response.tryComplete(received.toString()));
      socket.write(io.vertx.core.buffer.Buffer.buffer("GET /files/a/b").appendByte((byte) 0x85).appendString("c HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"));
      String statusLine = response.future().await().split("\r\n")[0];
      org.junit.jupiter.api.Assertions.assertEquals(linear ? "HTTP/1.1 200 a|4" : "HTTP/1.1 404 Not Found", statusLine);
    } finally {
      netClient.close().await();
    }
  }

  @ParameterizedTest
  @MethodSource("routes")
  public void testRoutePath(String path, String requestPath) {
    router.route(path).handler(ctx -> ctx.response().end());
    testRequest(HttpMethod.GET, requestPath, HttpResponseStatus.OK);
  }

  static Stream<Arguments> routes() {
    return Stream.of(
      arguments("/:a", "/foo"),
      arguments("/catalogue/:type/:id", "/catalogue/tools/drill123"),
      arguments("/:name.json", "/foo.json"),
      arguments("/:a:b:c", "/foo"),
      arguments("/test/:a:b:c:d/Z", "/test/abcdef/Z"),
      arguments("/:a::integer", "/123"),
      arguments("/:a::uuid-:b", "/123e4567-e89b-12d3-a456-426614174000-foo"),
      arguments("/api/:id/*", "/api/123/foo/bar")
    );
  }

  /**
   * @return a path, or a host, that is expensive to reject when the regex backtracks: it is shorter without the
   *         linear matching to remain affordable
   */
  static String generate(boolean linear, String prefix, String unit, String tail) {
    int length = linear ? 3500 : 100;
    return prefix + unit.repeat((length - prefix.length() - tail.length()) / unit.length()) + tail;
  }

  @Test
  public void testExpensivePathWithNextRoute() {
    router.route("/:name.:version.:ext").handler(ctx -> ctx.response().end("first"));
    router.route().handler(ctx -> ctx.response().end("second"));
    testRequest(HttpMethod.GET, generate(matchingEngine() == MatchingEngine.REGEX_LINEAR, "/", ".", "/!"), 200, "OK", "second");
    testRequest(HttpMethod.GET, "/lib.1.jar", 200, "OK", "first");
    testRequest(HttpMethod.GET, "/" + "a".repeat(2000) + ".1.jar", 200, "OK", "first");
  }

  @ParameterizedTest(name = "{0} with {1}({2})*{3}")
  @MethodSource({
    "untypedParamsSeparatedByLiteral",
    "severalSegments",
    "typedParams",
    "trailingWildcard"
  })
  public void testExpensiveRoutePath(String path, String prefix, String unit, String tail) {
    router.route(path).handler(ctx -> ctx.response().end());
    long now = System.currentTimeMillis();
    testRequest(HttpMethod.GET, generate(matchingEngine() == MatchingEngine.REGEX_LINEAR, prefix, unit, tail), HttpResponseStatus.NOT_FOUND);
    long elapsed = System.currentTimeMillis() - now;
    assertTrue(elapsed < 5000, "Was " + elapsed + " ms");
  }

  static Stream<Arguments> untypedParamsSeparatedByLiteral() {
    return Stream.of(
      arguments("/:a.:b", "/", ".", "/!"),
      arguments("/:name.:ext", "/", ".", "/!"),
      arguments("/:name.:ext", "/", "a.", "/!"),
      arguments("/:a-:b", "/", "-", "/!"),
      arguments("/:a@:b", "/", "@", "/!"),
      arguments("/:a.:b.:c", "/", ".", "/!"),
      arguments("/:a-:b-:c", "/", "-", "/!"),
      arguments("/:a,:b,:c", "/", ",", "/!"),
      arguments("/:y-:m-:d.json", "/", "-", "x"),
      arguments("/:y-:m-:d.json", "/", "-", ".jso"),
      arguments("/:a.:b.:c.:d", "/", ".", "/!"),
      arguments("/img/:w(x):h", "/img/", "(x)", "/!")
    );
  }

  static Stream<Arguments> severalSegments() {
    return Stream.of(
      arguments("/:a.:b/:c.:d", "/", ".", "/!"),
      arguments("/x/:a.:b/y/:c.:d", "/x/", ".", "/y/!"),
      arguments("/x/:a.:b/y/:c.:d", "/x/a.b/y/", ".", "/!")
    );
  }

  static Stream<Arguments> typedParams() {
    return Stream.of(
      arguments("/:a:b::integer", "/", "1", "x")
    );
  }

  static Stream<Arguments> trailingWildcard() {
    return Stream.of(
      arguments("/:a.:b-:c*", "/", ".", "/!"),
      arguments("/:a.:b.:c-:d*", "/", ".", "/!"),
      arguments("/:a.:b.:c.:d~:e*", "/", ".", "/!")
    );
  }
}
