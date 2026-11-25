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
package io.vertx.ext.web.tests.handler;

import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.healthchecks.HealthChecks;
import io.vertx.ext.healthchecks.Status;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.common.template.TemplateEngine;
import io.vertx.ext.web.handler.StaticHandler;
import io.vertx.ext.web.handler.TemplateHandler;
import io.vertx.ext.web.healthchecks.HealthCheckHandler;
import io.vertx.ext.web.tests.WebTestBase;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A route guards {@code /mnt/somedir/*} in front of a handler mounted on {@code /mnt/*} that maps the request path to
 * a resource. Requests using path separators that route matching does not see must not reach the protected resource.
 */
public class EncodedPathSeparatorBypassTest extends WebTestBase {

  private static final String STATIC_CONTENT = "Blah page";
  private static final String TEMPLATE_CONTENT = "secret template";
  private static final String HEALTH_CHECK_CONTENT = "secret health";

  static String[] payloads() {
    return new String[] {
      // encoded slash
      "/mnt/%2Fsomedir/something.html",
      "/mnt/%2fsomedir/something.html",
      "/mnt/somedir%2Fsomething.html",
      // encoded backslash
      "/mnt/%5Csomedir/something.html",
      "/mnt/%5csomedir/something.html",
      "/mnt/somedir%5Csomething.html",
      // raw backslash
      "/mnt/somedir\\something.html",
      // dot segments only appearing after decoding
      "/mnt/x/..%2Fsomedir/something.html",
      "/mnt/x%2F..%2Fsomedir/something.html",
      "/mnt/x/..%5Csomedir/something.html",
      "/mnt/x/%2E%2E%2Fsomedir/something.html",
      // double encoding, decoded once by the router (* path param) and once by the handler
      "/mnt/%252Fsomedir/something.html",
      "/mnt/somedir%252Fsomething.html",
      "/mnt/somedir%255Csomething.html",
      "/mnt/x/..%252Fsomedir/something.html"
    };
  }

  @ParameterizedTest
  @MethodSource("payloads")
  public void testStaticHandler(String payload) {
    guard(StaticHandler.create("webroot"));
    assertFalse(get(payload).contains(STATIC_CONTENT));
  }

  @ParameterizedTest
  @MethodSource("payloads")
  public void testTemplateHandler(String payload) {
    guard(templateHandler());
    assertFalse(get(payload).contains(TEMPLATE_CONTENT));
  }

  @ParameterizedTest
  @MethodSource("payloads")
  public void testHealthCheckHandler(String payload) {
    guard(healthCheckHandler());
    assertFalse(get(payload).contains(HEALTH_CHECK_CONTENT));
  }

  private void guard(Handler<RoutingContext> handler) {
    router.route("/mnt/somedir/*").handler(ctx -> ctx.fail(403));
    router.route("/mnt/*").handler(handler);
  }

  private Handler<RoutingContext> templateHandler() {
    return TemplateHandler.create(new TemplateEngine() {
      @Override
      public Future<Buffer> render(Map<String, Object> context, String templateFileName) {
        return templateFileName.endsWith("/somedir/something.html")
          ? Future.succeededFuture(Buffer.buffer(TEMPLATE_CONTENT))
          : Future.failedFuture("Not found: " + templateFileName);
      }
      @Override
      public void clearCache() {
      }
    }, "templates", "text/plain");
  }

  private Handler<RoutingContext> healthCheckHandler() {
    HealthChecks hc = HealthChecks.create(vertx);
    hc.register("somedir/something.html", p -> p.complete(Status.OK(new JsonObject().put("data", HEALTH_CHECK_CONTENT))));
    return HealthCheckHandler.createWithHealthChecks(hc);
  }

  private String get(String uri) {
    return client.request(HttpMethod.GET, uri)
      .compose(req -> req.send().compose(HttpClientResponse::body))
      .await()
      .toString();
  }
}
