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
package io.vertx.ext.web.handler;

import io.vertx.core.AsyncResult;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.WebTestBase;
import io.vertx.ext.web.common.template.TemplateEngine;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * A route guards {@code /mnt/somedir/*} in front of a handler mounted on {@code /mnt/*} that maps the request path to
 * a resource. Requests using path separators that route matching does not see must not reach the protected resource.
 */
@RunWith(Parameterized.class)
public class EncodedPathSeparatorBypassTest extends WebTestBase {

  private static final String STATIC_CONTENT = "Blah page";
  private static final String TEMPLATE_CONTENT = "secret template";

  @Parameterized.Parameters(name = "{0}")
  public static Iterable<String> payloads() {
    return Arrays.asList(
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
    );
  }

  private final String payload;

  public EncodedPathSeparatorBypassTest(String payload) {
    this.payload = payload;
  }

  @Test
  public void testStaticHandler() throws Exception {
    guard(StaticHandler.create("webroot"));
    assertFalse(get(payload).contains(STATIC_CONTENT));
  }

  @Test
  public void testTemplateHandler() throws Exception {
    guard(TemplateHandler.create(new TemplateEngine() {
      @Override
      public void render(Map<String, Object> context, String templateFileName, Handler<AsyncResult<Buffer>> handler) {
        if (templateFileName.endsWith("/somedir/something.html")) {
          handler.handle(Future.succeededFuture(Buffer.buffer(TEMPLATE_CONTENT)));
        } else {
          handler.handle(Future.failedFuture("Not found: " + templateFileName));
        }
      }
      @Override
      public void clearCache() {
      }
    }, "templates", "text/plain"));
    assertFalse(get(payload).contains(TEMPLATE_CONTENT));
  }

  private void guard(Handler<RoutingContext> handler) {
    router.route("/mnt/somedir/*").handler(ctx -> ctx.fail(403));
    router.route("/mnt/*").handler(handler);
  }

  private String get(String uri) throws Exception {
    return client.request(HttpMethod.GET, uri)
      .compose(req -> req.send().compose(HttpClientResponse::body))
      .toCompletionStage()
      .toCompletableFuture()
      .get(10, TimeUnit.SECONDS)
      .toString();
  }
}
