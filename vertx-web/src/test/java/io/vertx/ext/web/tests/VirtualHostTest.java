/*
 * Copyright 2014 Red Hat, Inc.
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
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * @author Paulo Lopes
 */
public class VirtualHostTest extends WebTestBase {

  @Test
  public void testVHost() {
    router.route().virtualHost("*.com", linear()).handler(ctx -> ctx.response().end());

    router.route().handler(ctx -> ctx.fail(500));

    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "www.mysite.com").send(), 200, "OK");
  }

  @Test
  public void testVHostPort() {
    router.route().virtualHost("*.com", linear()).handler(ctx -> ctx.response().end());

    router.route().handler(ctx -> ctx.fail(500));

    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "www.mysite.com:8080").send(), 200, "OK");
  }

  @Test
  public void testVHostIPv6Any() {
    router.route().virtualHost("::", linear()).handler(ctx -> ctx.response().end());

    router.route().handler(ctx -> ctx.fail(500));

    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "[::]").send(), 200, "OK");
  }

  @Test
  public void testVHostIPv6AnyPort() {
    router.route().virtualHost("::", linear()).handler(ctx -> ctx.response().end());

    router.route().handler(ctx -> ctx.fail(500));

    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "[::]:8080").send(), 200, "OK");
  }

  @Test
  public void testVHostIPv6Home() {
    router.route().virtualHost("::1", linear()).handler(ctx -> ctx.response().end());

    router.route().handler(ctx -> ctx.fail(500));

    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "[::1]").send(), 200, "OK");
  }

  @Test
  public void testVHostIPv6HomePort() {
    router.route().virtualHost("::1", linear()).handler(ctx -> ctx.response().end());

    router.route().handler(ctx -> ctx.fail(500));

    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "[::1]:8080").send(), 200, "OK");
  }

  @Test
  public void testVHostShouldFail() {
    router.route().virtualHost("*.com", linear()).handler(ctx -> ctx.response().end());

    router.route().handler(ctx -> ctx.fail(500));

    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "www.mysite.net").send(), 500, "Internal Server Error");
  }

  @Test
  public void testVHostSubRouter() {

    Router a = createRouter();
    a.get("/somepath").handler(RoutingContext::end);

    router.route("/*").virtualHost("*.com", linear()).subRouter(a);
    testRequest(webClient.get(8080, "localhost", "/somepath").putHeader("Host", "www.mysite.com").send(), 200, "OK");

    // Or

    router.route().virtualHost("*.com", linear()).subRouter(a);
    testRequest(webClient.get(8080, "localhost", "/somepath").putHeader("Host", "www.mysite.com").send(), 200, "OK");
  }

  @Test
  public void testSeveralWildcards() {
    router.route().virtualHost("*.*.*.*.example.com", linear()).handler(ctx -> ctx.response().end());
    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "a.b.c.d.example.com").send(), 200, "OK");
    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", "a.b.c.example.com").send(), 404, "Not Found");
  }

  /**
   * A host that is expensive to reject when the regex of the hostname pattern backtracks.
   */
  @ParameterizedTest(name = "{0} with {1}({2})*{3}")
  @MethodSource("expensiveVirtualHosts")
  public void testExpensiveVirtualHost(String virtualHost, String prefix, String unit, String tail) {
    router.route().virtualHost(virtualHost, linear()).handler(ctx -> ctx.response().end());
    String host = PathParamsRoutingTest.generate(matchingEngine() == MatchingEngine.REGEX_LINEAR, prefix, unit, tail);
    long now = System.currentTimeMillis();
    testRequest(webClient.get(8080, "localhost", "/").putHeader("Host", host).send(), 404, "Not Found");
    long elapsed = System.currentTimeMillis() - now;
    assertTrue(elapsed < 5000, "Was " + elapsed + " ms");
  }

  static Stream<Arguments> expensiveVirtualHosts() {
    return Stream.of(
      arguments("*.*.example.com", "", "a.", "example.org"),
      arguments("*.*.*.example.com", "", "a.", "example.org"),
      arguments("*.*.*.*.example.com", "", "a.", "example.org"),
      arguments("*a*a*a.example.com", "", "a", ".example.org")
    );
  }
}
