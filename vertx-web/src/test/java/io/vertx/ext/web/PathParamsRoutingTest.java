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
package io.vertx.ext.web;

import io.netty.handler.codec.http.HttpResponseStatus;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.net.NetClient;
import io.vertx.core.net.NetSocket;
import org.junit.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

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
  public void testSingleCharSeparator() throws Exception {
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
  public void testSeveralParams() throws Exception {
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
  public void testWildcard() throws Exception {
    route("/static/:name.:ext/*", "name", "ext", "*");
    testRequest(HttpMethod.GET, "/static/a.b.c/d/e", 200, "a.b|c|d/e");
    testRequest(HttpMethod.GET, "/static/a.b", 404, "Not Found");
  }

  /**
   * The regex chars of a path are literals, unless the linear matching is disabled.
   */
  @Test
  public void testRegexChars() throws Exception {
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
    NetClient netClient = vertx.createNetClient();
    try {
      NetSocket socket = netClient.connect(8080, "localhost").toCompletionStage().toCompletableFuture().get(10, TimeUnit.SECONDS);
      CompletableFuture<String> response = new CompletableFuture<>();
      Buffer received = Buffer.buffer();
      socket.handler(received::appendBuffer);
      socket.closeHandler(v -> response.complete(received.toString()));
      socket.write(Buffer.buffer("GET /files/a/b").appendByte((byte) 0x85).appendString("c HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"));
      String statusLine = response.get(10, TimeUnit.SECONDS).split("\r\n")[0];
      assertEquals(linear ? "HTTP/1.1 200 a|4" : "HTTP/1.1 404 Not Found", statusLine);
    } finally {
      netClient.close();
    }
  }

  @Test
  public void testRoutePath() throws Exception {
    String[][] routes = {
      {"/:a", "/foo"},
      {"/catalogue/:type/:id", "/catalogue/tools/drill123"},
      {"/:name.json", "/foo.json"},
      {"/:a:b:c", "/foo"},
      {"/test/:a:b:c:d/Z", "/test/abcdef/Z"},
      {"/api/:id/*", "/api/123/foo/bar"}
    };
    for (String[] route : routes) {
      router.clear();
      router.route(route[0]).handler(ctx -> ctx.response().end());
      testRequest(HttpMethod.GET, route[1], HttpResponseStatus.OK);
    }
  }

  /**
   * @return a path, or a host, that is expensive to reject when the regex backtracks: it is shorter without the
   *         linear matching to remain affordable
   */
  static String generate(boolean linear, String prefix, String unit, String tail) {
    int length = linear ? 3500 : 100;
    StringBuilder sb = new StringBuilder(prefix);
    while (sb.length() + unit.length() + tail.length() <= length) {
      sb.append(unit);
    }
    return sb.append(tail).toString();
  }

  @Test
  public void testExpensivePathWithNextRoute() throws Exception {
    router.route("/:name.:version.:ext").handler(ctx -> ctx.response().end("first"));
    router.route().handler(ctx -> ctx.response().end("second"));
    testRequest(HttpMethod.GET, generate(matchingEngine() == MatchingEngine.REGEX_LINEAR, "/", ".", "/!"), 200, "OK", "second");
    testRequest(HttpMethod.GET, "/lib.1.jar", 200, "OK", "first");
    testRequest(HttpMethod.GET, generate(true, "/", "a", ".1.jar"), 200, "OK", "first");
  }

  // A route, then what its path is made of: a prefix, what is repeated, a tail
  private static final String[][] EXPENSIVE_ROUTES = {
    // params separated by a literal
    {"/:a.:b", "/", ".", "/!"},
    {"/:name.:ext", "/", ".", "/!"},
    {"/:name.:ext", "/", "a.", "/!"},
    {"/:a-:b", "/", "-", "/!"},
    {"/:a@:b", "/", "@", "/!"},
    {"/:a.:b.:c", "/", ".", "/!"},
    {"/:a-:b-:c", "/", "-", "/!"},
    {"/:a,:b,:c", "/", ",", "/!"},
    {"/:y-:m-:d.json", "/", "-", "x"},
    {"/:y-:m-:d.json", "/", "-", ".jso"},
    {"/:a.:b.:c.:d", "/", ".", "/!"},
    {"/img/:w(x):h", "/img/", "(x)", "/!"},
    // several segments
    {"/:a.:b/:c.:d", "/", ".", "/!"},
    {"/x/:a.:b/y/:c.:d", "/x/", ".", "/y/!"},
    {"/x/:a.:b/y/:c.:d", "/x/a.b/y/", ".", "/!"},
    // trailing wildcard
    {"/:a.:b-:c*", "/", ".", "/!"},
    {"/:a.:b.:c-:d*", "/", ".", "/!"},
    {"/:a.:b.:c.:d~:e*", "/", ".", "/!"}
  };

  @Test
  public void testExpensiveRoutePath() throws Exception {
    for (String[] route : EXPENSIVE_ROUTES) {
      router.clear();
      router.route(route[0]).handler(ctx -> ctx.response().end());
      long now = System.currentTimeMillis();
      testRequest(HttpMethod.GET, generate(matchingEngine() == MatchingEngine.REGEX_LINEAR, route[1], route[2], route[3]), HttpResponseStatus.NOT_FOUND);
      long elapsed = System.currentTimeMillis() - now;
      assertTrue(route[0] + " was " + elapsed + " ms", elapsed < 5000);
    }
  }
}
