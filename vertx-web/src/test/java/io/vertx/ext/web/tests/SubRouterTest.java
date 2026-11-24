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

import io.netty.handler.codec.http.HttpResponseStatus;
import io.vertx.core.Future;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpMethod;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.client.HttpResponse;
import io.vertx.ext.web.common.template.TemplateEngine;
import io.vertx.ext.web.handler.StaticHandler;
import io.vertx.ext.web.handler.TemplateHandler;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.Consumer;

import static io.netty.handler.codec.http.HttpResponseStatus.INTERNAL_SERVER_ERROR;
import static io.netty.handler.codec.http.HttpResponseStatus.NOT_FOUND;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author <a href="http://tfox.org">Tim Fox</a>
 */
public class SubRouterTest extends WebTestBase {

  @Test
  public void testInvalidMountPoint1() {
    Router subRouter = createRouter();
    assertThrows(IllegalStateException.class, () -> router.route("/subpath").subRouter(subRouter));
  }

  @Test
  public void testInvalidMountPoint2() {
    Router subRouter = createRouter();
    assertThrows(IllegalStateException.class, () -> router.route("/subpath/").subRouter(subRouter));
  }

  @Test
  public void testSimple() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath/*").subRouter(subRouter);

    subRouter.route("/foo").handler(rc -> {
      assertEquals("/subpath/", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo", 200, "/subpath/foo");

    testRequest(HttpMethod.GET, "/subpath/", 404, "Not Found");
    testRequest(HttpMethod.GET, "/subpath/bar", 404, "Not Found");
    testRequest(HttpMethod.GET, "/otherpath", 404, "Not Found");
  }

  @Test
  public void testTrailingSlash() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath/*").subRouter(subRouter);

    subRouter.route("/foo").handler(rc -> {
      assertEquals("/subpath/", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo", 200, "/subpath/foo");

    testRequest(HttpMethod.GET, "/subpath/", 404, "Not Found");
    testRequest(HttpMethod.GET, "/subpath/bar", 404, "Not Found");
    testRequest(HttpMethod.GET, "/otherpath", 404, "Not Found");
  }

  @Test
  public void testMultiple() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });
    subRouter.route("/bar").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });
    subRouter.route("/wibble").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo", 200, "/subpath/foo");
    testRequest(HttpMethod.GET, "/subpath/bar", 200, "/subpath/bar");
    testRequest(HttpMethod.GET, "/subpath/wibble", 200, "/subpath/wibble");

    testRequest(HttpMethod.GET, "/subpath/", 404, "Not Found");
    testRequest(HttpMethod.GET, "/subpath/other", 404, "Not Found");
    testRequest(HttpMethod.GET, "/otherpath", 404, "Not Found");
  }

  @Test
  public void testMultiple2() throws Exception {
    Router subRouter = createRouter();

    router.route("/otherpath1").handler(rc -> rc.response().setStatusMessage(rc.request().path()).end());

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });
    subRouter.route("/bar").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });
    subRouter.route("/wibble").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });

    router.route("/otherpath2").handler(rc -> {
      assertNull(rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo", 200, "/subpath/foo");
    testRequest(HttpMethod.GET, "/subpath/bar", 200, "/subpath/bar");
    testRequest(HttpMethod.GET, "/subpath/wibble", 200, "/subpath/wibble");

    testRequest(HttpMethod.GET, "/otherpath1", 200, "/otherpath1");
    testRequest(HttpMethod.GET, "/otherpath2", 200, "/otherpath2");

    testRequest(HttpMethod.GET, "/subpath/", 404, "Not Found");
    testRequest(HttpMethod.GET, "/otherpath3", 404, "Not Found");
  }

  @Test
  public void testChain() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().setChunked(true);
      rc.response().write("apples");
      rc.next();
    });
    subRouter.route("/foo").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().write("oranges");
      rc.next();
    });
    subRouter.route("/foo").handler(rc -> {
      assertEquals("/subpath", rc.mountPoint());
      rc.response().write("bananas");
      rc.response().end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo", 200, "OK", "applesorangesbananas");

    testRequest(HttpMethod.GET, "/subpath/", 404, "Not Found");
    testRequest(HttpMethod.GET, "/subpath/other", 404, "Not Found");
    testRequest(HttpMethod.GET, "/otherpath", 404, "Not Found");
  }

  @Test
  public void testChain2() throws Exception {
    Router subRouter = createRouter();

    router.route("/foo/*").handler(rc -> {
      rc.response().setChunked(true);
      rc.response().write("red");
      rc.next();
    });

    router.route("/foo*").subRouter(subRouter);

    subRouter.route("/bar").handler(rc -> {
      assertEquals("/foo", rc.mountPoint());
      rc.response().write("apples");
      rc.next();
    });
    subRouter.route("/bar").handler(rc -> {
      assertEquals("/foo", rc.mountPoint());
      rc.response().write("oranges");
      rc.next();
    });
    subRouter.route("/bar").handler(rc -> {
      assertEquals("/foo", rc.mountPoint());
      rc.response().write("bananas");
      rc.next();
    });

    router.route("/foo/*").handler(rc -> {
      assertNull(rc.mountPoint());
      rc.response().write("pie");
      rc.response().end();
    });

    testRequest(HttpMethod.GET, "/foo/bar", 200, "OK", "redapplesorangesbananaspie");

    testRequest(HttpMethod.GET, "/otherpath", 404, "Not Found");
  }

  @Test
  public void testMultipleSubrouters() throws Exception {
    Router subRouter1 = createRouter();
    Router subRouter2 = createRouter();
    Router subRouter3 = createRouter();

    router.route("/foo*").subRouter(subRouter1);
    subRouter1.route("/bar*").subRouter(subRouter2);
    subRouter2.route("/wibble*").subRouter(subRouter3);
    subRouter3.route("/eek").handler(rc -> {
      assertEquals("/foo/bar/wibble", rc.mountPoint());
      rc.response().setStatusMessage(rc.request().path()).end();
    });

    testRequest(HttpMethod.GET, "/foo/bar/wibble/eek", 200, "/foo/bar/wibble/eek");

    testRequest(HttpMethod.GET, "/foo", 404, "Not Found");
    testRequest(HttpMethod.GET, "/foo/bar", 404, "Not Found");
    testRequest(HttpMethod.GET, "/foo/bar/wibble", 404, "Not Found");
  }

  @Test
  public void testEmptySubrouter() throws Exception {
    Router subRouter1 = createRouter();

    router.route("/foo*").subRouter(subRouter1);

    testRequest(HttpMethod.GET, "/foo", 404, "Not Found");
    testRequest(HttpMethod.GET, "/foo/bar", 404, "Not Found");
    testRequest(HttpMethod.GET, "/foo/bar/wibble", 404, "Not Found");
  }

  @Test
  public void testSubroutersState() throws Exception {
    Router subRouter1 = createRouter();
    Router subRouter2 = createRouter();
    Router subRouter3 = createRouter();

    router.route("/foo/*").handler(rc -> {
      rc.put("key0", "blah0");
      rc.next();
    });

    router.route("/foo*").subRouter(subRouter1);
    subRouter1.route("/bar/*").handler(rc -> {
      rc.put("key1", "blah1");
      rc.next();
    });
    subRouter1.route("/bar*").subRouter(subRouter2);
    subRouter2.route("/wibble/*").handler(rc -> {
      rc.put("key2", "blah2");
      rc.next();
    });
    subRouter2.route("/wibble*").subRouter(subRouter3);
    subRouter3.route("/eek").handler(rc -> {
      assertEquals("/foo/bar/wibble", rc.mountPoint());
      rc.put("key3", "blah3");
      rc.next();
    });

    router.route("/foo/*").handler(rc -> {
      assertEquals("blah0", rc.get("key0"));
      assertEquals("blah1", rc.get("key1"));
      assertEquals("blah2", rc.get("key2"));
      assertEquals("blah3", rc.get("key3"));
      rc.response().setStatusMessage(rc.currentRoute().getPath()).end();
    });

    testRequest(HttpMethod.GET, "/foo/bar/wibble/eek", 200, "/foo/");
  }

  @Test
  public void testUnhandledRuntimeException() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo").handler(rc -> {
      throw new RuntimeException("Balderdash!");
    });

    testRequest(HttpMethod.GET, "/subpath/foo", 500, "Internal Server Error");
  }

  @Test
  public void tesHandledRuntimeException1() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo/*").handler(rc -> {
      throw new RuntimeException("Balderdash!");
    });

    router.route("/subpath/*").failureHandler(rc -> {
      assertEquals(500, rc.statusCode());
      assertEquals("Balderdash!", rc.failure().getMessage());
      rc.response().setStatusCode(555).setStatusMessage("Badgers").end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo/bar", 555, "Badgers");
  }

  @Test
  public void tesHandledRuntimeException2() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo/*").handler(rc -> {
      throw new RuntimeException("Balderdash!");
    });

    subRouter.route("/foo/*").failureHandler(rc -> {
      assertEquals(500, rc.statusCode());
      assertEquals("Balderdash!", rc.failure().getMessage());
      rc.response().setStatusCode(555).setStatusMessage("Badgers").end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo/bar", 555, "Badgers");
  }

  @Test
  public void testFailCalled1() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo/*").handler(rc -> rc.fail(557));

    router.route("/subpath/*").failureHandler(rc -> {
      assertEquals(557, rc.statusCode());
      assertNull(rc.failure());
      rc.response().setStatusCode(rc.statusCode()).setStatusMessage("Chipmunks").end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo/bar", 557, "Chipmunks");
  }

  @Test
  public void testFailCalled2() throws Exception {
    Router subRouter = createRouter();

    router.route("/subpath*").subRouter(subRouter);

    subRouter.route("/foo/*").handler(rc -> rc.fail(557));

    router.route("/subpath/*").failureHandler(rc -> {
      assertEquals(557, rc.statusCode());
      assertNull(rc.failure());
      rc.response().setStatusCode(rc.statusCode()).setStatusMessage("Chipmunks").end();
    });

    testRequest(HttpMethod.GET, "/subpath/foo/bar", 557, "Chipmunks");
  }

  @Test
  public void testSubRoutePattern() {
    Router subRouter = createRouter();
    router.route("/foo/:abc/bar*").subRouter(subRouter);
  }

  @Test
  public void testSubRouteRegex() throws Exception {
    Router subRouter = createRouter();
    router.routeWithRegex("/foo/.*").handler(subRouter::handleContext).failureHandler(subRouter::handleFailure);
    subRouter.route("/blah").handler(rc -> rc.response().setStatusMessage("sausages").end());
    testRequest(HttpMethod.GET, "/foo/blah", 500, "Internal Server Error");

  }

  @Test
  public void testRegexInSubRouter() throws Exception {
    Router subRouter = createRouter();
    router.route("/api*").subRouter(subRouter);
    subRouter.routeWithRegex("\\/test").handler(rc -> rc.response().setStatusMessage("sausages").end());
    testRequest(HttpMethod.GET, "/api/test", 200, "sausages");

  }

  @Test
  public void testNormalized1() throws Exception {
    Router subRouter = createRouter();
    router.route("/api*").subRouter(subRouter);
    subRouter.route("/foo").handler(rc -> rc.response().setStatusMessage("sausages").end());
    testRequest(HttpMethod.GET, "/api/foo", 200, "sausages");
    testRequest(HttpMethod.GET, "/api/foo/", 200, "sausages");
    testRequest(HttpMethod.GET, "/api/foo//", 200, "sausages");
    testRequest(HttpMethod.GET, "//api//foo//", 200, "sausages");
    testRequest(HttpMethod.GET, "//api//foo///", 200, "sausages");
  }

  @Test
  public void testNormalized2() throws Exception {
    Router subRouter = createRouter();
    router.route("/api/*").subRouter(subRouter);
    subRouter.route("/foo").handler(rc -> rc.response().setStatusMessage("sausages").end());
    testRequest(HttpMethod.GET, "/api/foo", 200, "sausages");
    testRequest(HttpMethod.GET, "/api/foo/", 200, "sausages");
    testRequest(HttpMethod.GET, "/api/foo//", 200, "sausages");
    testRequest(HttpMethod.GET, "//api//foo//", 200, "sausages");
    testRequest(HttpMethod.GET, "//api//foo///", 200, "sausages");
  }

  @Test
  public void testNormalized3() throws Exception {
    Router subRouter = createRouter();
    router.route("/api*").subRouter(subRouter);
    subRouter.route("/").handler(rc -> rc.response().setStatusMessage("sausages").end());
    testRequest(HttpMethod.GET, "/api/", 200, "sausages");
    testRequest(HttpMethod.GET, "/api", 200, "sausages");
    testRequest(HttpMethod.GET, "/api///", 200, "sausages");
    testRequest(HttpMethod.GET, "//api//", 200, "sausages");
  }

  @Test
  public void testNormalized4() throws Exception {
    Router subRouter = createRouter();
    router.route("/api/*").subRouter(subRouter);
    subRouter.route("/").handler(rc -> rc.response().setStatusMessage("sausages").end());
    testRequest(HttpMethod.GET, "/api/", 200, "sausages");
    testRequest(HttpMethod.GET, "/api", 404, "Not Found");
    testRequest(HttpMethod.GET, "/api///", 200, "sausages");
    testRequest(HttpMethod.GET, "//api//", 200, "sausages");
  }

  @Test
  public void testStackOverflow() throws Exception {

    router.get("/files/:id/info").handler(ctx -> ctx.response().end());

    router.route("/v1*").subRouter(router);

    testRequest(HttpMethod.GET, "/v1/files/some-file-id/info", 200, "OK");
    testRequest(HttpMethod.GET, "/v1/files//info", 404, "Not Found");
  }

  @Test
  public void testSimpleWithParams() throws Exception {
    Router subRouter = createRouter();

    subRouter.get("/files/:id/info").handler(ctx -> {
      // version is extracted from the root router
      assertEquals("1", ctx.pathParam("version"));
      // version is extracted from this router
      assertEquals("2", ctx.pathParam("id"));
      ctx.response().end();
    });

    router.route("/v/:version*").subRouter(subRouter);

    testRequest(HttpMethod.GET, "/v/1/files/2/info", 200, "OK");
  }

  @Test
  public void testSubRouterExclusive() {
    Router subRouter = createRouter();

    subRouter.get("/files/:id/info").handler(ctx -> {
      assertEquals("1", ctx.pathParam("version"));
      assertEquals("2", ctx.pathParam("id"));
      ctx.response().end();
    });

    assertThrows(IllegalStateException.class, () -> {
      router.route("/v/:version/*")
        .subRouter(subRouter)
        .handler(ctx -> {
        });
    });
  }

  @Test
  public void testSubRouterExclusive2() throws Exception {
    Router subRouter = createRouter();

    subRouter.get("/files/:id/info").handler(ctx -> {
      // version is extracted from the root router
      assertEquals("1", ctx.pathParam("version"));
      // version is extracted from this router
      assertEquals("2", ctx.pathParam("id"));
      ctx.response().end();
    });

    router.route("/v/:version/*")
      .handler(ctx -> {
      })
      .subRouter(subRouter);
  }

  @Test
  public void testSubRouterDuplicateVariable() {
    Router subRouter = createRouter();
    subRouter.get("/:id").handler(null);
    assertThrows(IllegalStateException.class, () -> router.route("/v/:id*").subRouter(subRouter));
  }

  @Test
  public void testSubRouterDuplicateVariableLaterStage() {
    Router subRouter = createRouter();
    router.route("/v/:id*").subRouter(subRouter);
    assertThrows(IllegalStateException.class, () -> subRouter.get("/:id").handler(null));
  }

  @Test
  public void testSubRouterWithRegex() {
    Router router = createRouter();
    router.getWithRegex("some-regex").handler(null);
    router.route("/*").subRouter(router);
  }

  @Test
  public void testStrictSlashSubRouter() throws Exception {
    Router subRouter = createRouter();

    subRouter.get("/files/info").handler(ctx -> {
      ctx.response().end();
    });

    router.route("/v/*").subRouter(subRouter);

    testRequest(HttpMethod.GET, "/v/files/info", 200, "OK");
  }

  @Test
  public void testMountOnRoot() throws Exception {
    Router subRouter = createRouter();

    subRouter.get("/primary").handler(ctx -> {
      ctx.response().setStatusMessage("Hi").end();
    });

    router.route("/*").subRouter(subRouter);

    testRequest(HttpMethod.GET, "/primary", 200, "Hi");
    testRequest(HttpMethod.GET, "/primary?query=1", 200, "Hi");
    testRequest(HttpMethod.GET, "/primary/", 200, "Hi");
    testRequest(HttpMethod.GET, "/primary/random", 404, "Not Found");
  }

  @Test
  public void testWrongMethodSubRouter() throws Exception {
    Router subRouter = createRouter();

    subRouter.post("/order/deposit").handler(ctx -> {
      ctx.response().end();
    });

    router.route("/bank*").subRouter(subRouter);

    testRequest(HttpMethod.POST, "/bank/order/deposit", 200, "OK");
    testRequest(HttpMethod.GET, "/bank/order/deposit", 405, "Method Not Allowed");
  }


  @Test
  public void testMountMultiLevel() throws Exception {
    Router routerFirstLevel = createRouter();
    router.route("/primary*").subRouter(routerFirstLevel);

    Router routerSecondLevel = createRouter();
    routerSecondLevel.get("/").handler(ctx -> {
      ctx.response().setStatusMessage("Hi").end();
    });
    routerFirstLevel.route("/*").subRouter(routerSecondLevel);

    // Below two scenarios will fail with 3.8.4 and higher, pass with 3.8.1 and lower.
    testRequest(HttpMethod.GET, "/primary", 200, "Hi");
    testRequest(HttpMethod.GET, "/primary?query=1", 200, "Hi");

    // Below scenarios will pass
    testRequest(HttpMethod.GET, "/primary/", 200, "Hi");
    testRequest(HttpMethod.GET, "/primary/random", 404, "Not Found");
  }

  @Test
  public void testMountMultiLevel2() throws Exception {

    // router
    // * -> routerFirstLevel
    //      /test -> Hi
    //      /secondary -> routerSecondLevel
    //                    /test -> H2

    Router routerFirstLevel = createRouter();
    router.route().subRouter(routerFirstLevel);

    routerFirstLevel.route("/test")
      .handler(ctx -> ctx.response().setStatusMessage("Hi").end());

    Router routerSecondLevel = createRouter();
    routerSecondLevel.route("/test")
      .handler(ctx -> ctx.response().setStatusMessage("H2").end());
    routerFirstLevel.route("/secondary*").subRouter(routerSecondLevel);

    testRequest(HttpMethod.GET, "/test", 200, "Hi");
    testRequest(HttpMethod.GET, "/secondary/test", 200, "H2");
  }

  @Test
  public void testMountMultiLevel3() throws Exception {

    class ApiHandler implements Handler<RoutingContext> {
      final Router router;

      ApiHandler(Vertx vertx, Consumer<Router> routerSetup) {
        router = createRouter();
        routerSetup.accept(router);
      }

      @Override
      public void handle(RoutingContext ctx) {
        router.handleContext(ctx);
      }
    }

    ApiHandler level3 = new ApiHandler(vertx, rtr -> rtr.get("/level3").handler(req -> req.response().setStatusMessage("ok").end()));
    ApiHandler level2 = new ApiHandler(vertx, rtr -> rtr.route("/level2/*").handler(level3));

    router.route("/level1/*").handler(level2);
    testRequest(HttpMethod.GET, "/level1/level2/level3", 200, "ok");
  }

  @Test
  public void testHierarchicalWithParams() throws Exception {

    Router restRouter = createRouter();
    Router subRouter = createRouter();

    subRouter.get("/files").handler(ctx -> {
      // version is extracted from the root router
      assertEquals("1", ctx.pathParam("version"));
      ctx.response().end();
    });

    restRouter.route("/:version*").subRouter(subRouter);

    router.route("/rest*").subRouter(restRouter);

    // router
    // /rest -> restRouter
    //      /:version -> subRouter
    //                    /files -> OK

    testRequest(HttpMethod.GET, "/rest/1/files", 200, "OK");
  }

  @Test
  public void testHierarchicalWithParamsInAllRouters() throws Exception {

    Router restRouter = createRouter();
    Router subRouter = createRouter();

    subRouter.get("/files/:id").handler(ctx -> {
      // version is extracted from the root router
      assertEquals("1", ctx.pathParam("version"));
      // id is extracted from this router
      assertEquals("2", ctx.pathParam("id"));
      ctx.response().end();
    });

    restRouter.route("/:version*").subRouter(subRouter);

    router.route("/rest*").subRouter(restRouter);

    // router
    // /rest -> restRouter
    //      /:version -> subRouter
    //                    /files/:id -> OK

    testRequest(HttpMethod.GET, "/rest/1/files/2", 200, "OK");
  }

  @Test
  public void testHierarchicalWithParamsSimple() throws Exception {

    Router restRouter = createRouter();
    Router productRouter = createRouter();
    Router instanceRouter = createRouter();

    router.route("/rest*").subRouter(restRouter);
    restRouter.route("/product*").subRouter(productRouter);
    productRouter.route("/:id*").subRouter(instanceRouter);
    instanceRouter.get("/").handler(ctx -> {
      // id is extracted from the root router
      assertEquals("123", ctx.pathParam("id"));
      ctx.response().end();
    });

    // router
    // /rest -> restRouter
    //      /product -> productRouter
    //            /:id -> instanceRouter
    //                  / -> OK

    testRequest(HttpMethod.GET, "/rest/product/123", 200, "OK");
  }

  @Test
  public void testHierarchicalWithParamsSimpleWithDummy() throws Exception {

    Router restRouter = createRouter();
    Router productRouter = createRouter();
    Router instanceRouter = createRouter();

    router.route("/rest*").subRouter(restRouter);
    restRouter.route("/product*").subRouter(productRouter);
    productRouter.route("/:id*").subRouter(instanceRouter);
    instanceRouter.get("/:foo").handler(ctx -> {
      // id is extracted from the root router
      assertEquals("123", ctx.pathParam("id"));
      assertEquals("bar", ctx.pathParam("foo"));
      ctx.response().end();
    });

    // router
    // /rest -> restRouter
    //      /product -> productRouter
    //            /:id -> instanceRouter
    //                  /:foo -> OK

    testRequest(HttpMethod.GET, "/rest/product/123/bar", 200, "OK");
  }

  @Test
  public void testSetExceptionHandler() throws Exception {
    Router restRouter = createRouter();
    Router productRouter = createRouter();
    Router instanceRouter = createRouter();

    router.route("/rest*").subRouter(restRouter);
    restRouter.route("/product*").subRouter(productRouter);
    productRouter.route("/:id*").subRouter(instanceRouter);
    instanceRouter.get("/:foo").handler(ctx -> {
      if ("ex".equals(ctx.pathParam("foo"))) {
        throw new RuntimeException("ouch!");
      }
      ctx.response().end();
    });

    testRequest(HttpMethod.GET, "/rest/product/123/ex", 500, "Internal Server Error", "Internal Server Error");

    assertRouterErrorHandlers("root", router, INTERNAL_SERVER_ERROR, "/rest/product/123/ex");
    assertRouterErrorHandlers("root", router, NOT_FOUND, "/rest/product/123/foo/404");

    assertRouterErrorHandlers("rest", restRouter, INTERNAL_SERVER_ERROR, "/rest/product/123/ex");
    assertRouterErrorHandlers("rest", restRouter, NOT_FOUND, "/rest/product/123/foo/404");

    assertRouterErrorHandlers("product", productRouter, INTERNAL_SERVER_ERROR, "/rest/product/123/ex");
    assertRouterErrorHandlers("product", productRouter, NOT_FOUND, "/rest/product/123/foo/404");

    assertRouterErrorHandlers("instance", instanceRouter, INTERNAL_SERVER_ERROR, "/rest/product/123/ex");
    assertRouterErrorHandlers("instance", instanceRouter, NOT_FOUND, "/rest/product/123/foo/404");
  }

  private void assertRouterErrorHandlers(String name, Router router, HttpResponseStatus status, String path) throws Exception {
    String handlerKey = name + "." + status.codeAsText() + ".errorHandler";
    router.errorHandler(status.code(), ctx -> ctx.response().setStatusCode(status.code()).end(handlerKey));
    testRequest(HttpMethod.GET, path, status.code(), status.reasonPhrase(), handlerKey);
  }

  @Test
  public void testSubRouterConsumes() throws Exception {
    Router subRouter = createRouter();

    router.route("/api*").subRouter(subRouter);

    subRouter.route("/resource").consumes("application/json").handler(rc -> rc.response().end("OK"));

    // Test successful content type match
    testRequestWithContentType(HttpMethod.POST, "/api/resource", "application/json", 200, "OK");

    // Test 415 response - Accept header should contain allowed content type from sub-router
    HttpResponse<Buffer> res = testRequestWithContentType(HttpMethod.POST, "/api/resource", "text/xml", 415, "Unsupported Media Type");
    assertEquals("application/json", res.getHeader("Accept"));
  }

  @Test
  public void testSubRouterConsumesMultiple() throws Exception {
    Router subRouter = createRouter();

    router.route("/api*").subRouter(subRouter);

    subRouter.route("/resource")
      .consumes("application/json")
      .consumes("text/html; charset=utf-8")
      .handler(rc -> rc.response().end("OK"));

    // Test successful content type match
    testRequestWithContentType(HttpMethod.POST, "/api/resource", "application/json", 200, "OK");
    testRequestWithContentType(HttpMethod.POST, "/api/resource", "text/html; charset=utf-8", 200, "OK");

    // Test 415 response - Accept header should contain both allowed content types from sub-router
    HttpResponse<Buffer> res = testRequestWithContentType(HttpMethod.POST, "/api/resource", "text/xml", 415, "Unsupported Media Type");
    String acceptHeader = res.getHeader("Accept");
    assertNotNull(acceptHeader);
    assertTrue(acceptHeader.contains("application/json"));
    assertTrue(acceptHeader.contains("text/html; charset=utf-8"));
  }

  @Test
  public void testSubRouterMethodNotAllowed() throws Exception {
    Router subRouter = createRouter();

    router.route("/api*").subRouter(subRouter);

    subRouter.post("/resource").handler(rc -> rc.response().end("OK"));
    subRouter.put("/resource").handler(rc -> rc.response().end("OK"));

    // Test successful method match
    testRequest(HttpMethod.POST, "/api/resource", 200, "OK");
    testRequest(HttpMethod.PUT, "/api/resource", 200, "OK");

    // Test 405 response - Allow header should contain allowed methods from sub-router
    HttpResponse<Buffer> res = testRequest(webClient.get("/api/resource").send(), 405, "Method Not Allowed");
    String allowHeader = res.getHeader("Allow");
    assertNotNull(allowHeader);
    assertTrue(allowHeader.contains("POST"));
    assertTrue(allowHeader.contains("PUT"));
  }

  @Test
  public void testStaticHandlerEncodedPathTraversalWithWildcardRoute() throws Exception {
    Router subRouter = createRouter();
    router.route("/sub/*").subRouter(subRouter);
    subRouter.route("/*").handler(StaticHandler.create());
    testRequest(HttpMethod.GET, "/sub/%2e%2e%2fotherpage.html", 400, "Bad Request");
  }

  @Test
  public void testStaticHandlerEncodedPathTraversalWithRegexRoute() throws Exception {
    Router subRouter = createRouter();
    router.route("/sub/*").subRouter(subRouter);
    subRouter.getWithRegex(".+\\.html").handler(StaticHandler.create());
    testRequest(HttpMethod.GET, "/sub/%2e%2e%2fotherpage.html", 400, "Bad Request");
  }

  @Test
  public void testStaticHandlerEncodedPathTraversalWithPathParamRoute() throws Exception {
    Router subRouter = createRouter();
    router.route("/sub/*").subRouter(subRouter);
    subRouter.get("/:file").handler(StaticHandler.create());
    testRequest(HttpMethod.GET, "/sub/%2e%2e%2fotherpage.html", 400, "Bad Request");
  }

  @Test
  public void testTemplateHandlerEncodedPathTraversalWithWildcardRoute() {
    RecordingTemplateFileNameEngine engine = new RecordingTemplateFileNameEngine();
    Router subRouter = createRouter();
    router.route("/sub/*").subRouter(subRouter);
    subRouter.route("/*").handler(TemplateHandler.create(engine, "templates", "text/html"));
    testRequest(HttpMethod.GET, "/sub/%2e%2e%2foutside.html", 400, "Bad Request");
    assertNull(engine.lastTemplateFileName);
  }

  @Test
  public void testTemplateHandlerEncodedPathTraversalWithRegexRoute() {
    RecordingTemplateFileNameEngine engine = new RecordingTemplateFileNameEngine();
    Router subRouter = createRouter();
    router.route("/sub/*").subRouter(subRouter);
    subRouter.getWithRegex(".+\\.html").handler(TemplateHandler.create(engine, "templates", "text/html"));
    testRequest(HttpMethod.GET, "/sub/%2e%2e%2foutside.html", 400, "Bad Request");
    assertNull(engine.lastTemplateFileName);
  }

  @Test
  public void testTemplateHandlerEncodedPathTraversalWithPathParamRoute() {
    RecordingTemplateFileNameEngine engine = new RecordingTemplateFileNameEngine();
    Router subRouter = createRouter();
    router.route("/sub/*").subRouter(subRouter);
    subRouter.get("/:page").handler(TemplateHandler.create(engine, "templates", "text/html"));
    testRequest(HttpMethod.GET, "/sub/%2e%2e%2foutside.html", 400, "Bad Request");
    assertNull(engine.lastTemplateFileName);
  }

  @Test
  public void testAllowEncodedPathSeparatorsAppliesToSubRouter() throws Exception {
    Router subRouter = Router.router(vertx);
    subRouter.get("/:name").handler(rc -> rc.response().end(rc.pathParam("name")));
    router.route("/sub/*").subRouter(subRouter);
    router.allowEncodedPathSeparators(true);
    testRequest(HttpMethod.GET, "/sub/a%2Fb", 200, "OK", "a/b");
  }

  @Test
  public void testAllowEncodedPathSeparatorsOnSubRouterHasNoEffect() throws Exception {
    Router subRouter = Router.router(vertx);
    subRouter.get("/:name").handler(rc -> rc.response().end(rc.pathParam("name")));
    subRouter.allowEncodedPathSeparators(true);
    router.route("/sub/*").subRouter(subRouter);
    testRequest(HttpMethod.GET, "/sub/a%2Fb", 400, "Bad Request");
  }

  @Test
  public void testDisallowEncodedPathSeparatorsOnSubRouterHasNoEffect() throws Exception {
    Router subRouter = Router.router(vertx);
    subRouter.get("/:name").handler(rc -> rc.response().end(rc.pathParam("name")));
    subRouter.allowEncodedPathSeparators(false);
    router.route("/sub/*").subRouter(subRouter);
    router.allowEncodedPathSeparators(true);
    testRequest(HttpMethod.GET, "/sub/a%2Fb", 200, "OK", "a/b");
  }

  private static class RecordingTemplateFileNameEngine implements TemplateEngine {

    String lastTemplateFileName;

    @Override
    public Future<Buffer> render(Map<String, Object> context, String templateFileName) {
      this.lastTemplateFileName = templateFileName;
      return Future.succeededFuture(Buffer.buffer());
    }

    @Override
    public void clearCache() {
    }
  }
}
