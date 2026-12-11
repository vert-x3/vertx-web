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
package io.vertx.ext.web.impl;

import io.vertx.ext.web.MatchingEngine;
import io.vertx.ext.web.Router;
import org.junit.Test;

import java.util.Arrays;
import java.util.Random;
import java.util.regex.Matcher;

import static org.junit.Assert.*;

/**
 * The regex of a param depends on the params declared before it in its segment: check that a route matches the same
 * paths and captures the same values as with the legacy matching.
 */
public class RouteRegexBuilderTest {

  private final Router router = Router.router(null);

  private void assertParams(String route, String path, String... expected) {
    Matcher matcher = PathParamRoutes.pattern(router, route).matcher(path);
    Matcher legacy = PathParamRoutes.legacyPattern(route).matcher(path);
    if (expected == null) {
      assertFalse(route + " matches " + path, matcher.matches());
      assertFalse(legacy.matches());
    } else {
      assertTrue(route + " does not match " + path, matcher.matches());
      assertTrue(legacy.matches());
      String[] actual = new String[expected.length];
      for (int i = 0; i < expected.length; i++) {
        actual[i] = matcher.group(i + 1);
        assertEquals(legacy.group(i + 1), actual[i]);
      }
      assertEquals(route + " with " + path, Arrays.asList(expected), Arrays.asList(actual));
    }
  }

  // A route, a path, then the values of the params: none when the route does not match the path
  private static final String[][] ROUTE_CAPTURES = {
    {"/:a:b", "/ab", "a", "b"},
    {"/:a:b", "/abcdef", "abcde", "f"},
    {"/:a:b", "/a"},
    {"/:a:b:c", "/abcdef", "abcd", "e", "f"},
    {"/:a:b:c", "/ab"},
    {"/test/:a:b:c:d/Z", "/test/abcd/Z", "a", "b", "c", "d"},
    {"/test/:a:b:c:d/Z", "/test/abcdefgh/Z", "abcde", "f", "g", "h"},
    {"/test/:a:b:c:d/Z", "/test/abcdefgh/Z/", "abcde", "f", "g", "h"},
    {"/test/:a:b:c:d/Z", "/test/abc/Z"},
    {"/test/:a:b:c:d/Z", "/test/abcd/Z!"},
    {"/:a:b/:c:d", "/abc/def", "ab", "c", "de", "f"},
    {"/x-:a:b", "/x-abc", "ab", "c"},
    {"/:a:b-x", "/abc-x", "ab", "c"},
    {"/:a:b*", "/abc/def", "ab", "c", "/def"},
    {"/:a:b.:c", "/abc.d", "ab", "c", "d"},
    {"/:a.:b:c", "/a.bcd", "a", "bc", "d"},
    {"/:name.:ext", "/lib.1.2.jar", "lib.1.2", "jar"},
    {"/:name.:ext", "/a.b.", "a", "b."},
    {"/:name.:ext", "/a..", "a", "."},
    {"/:name.:ext", "/a..b", "a.", "b"},
    {"/:a.:b.:c", "/1.2.3.4", "1.2", "3", "4"},
    {"/:y-:m-:d.json", "/2026-12-09.json", "2026", "12", "09"},
    {"/:a.:b*", "/a.a.", "a", "a.", ""}
  };

  @Test
  public void testCaptures() {
    for (String[] row : ROUTE_CAPTURES) {
      assertParams(row[0], row[1], row.length == 2 ? null : Arrays.copyOfRange(row, 2, row.length));
    }
  }

  @Test
  public void testSingleCharSeparator() {
    assertParams("/:name.:ext", "/a.b", "a", "b");
    assertParams("/:name.:ext", "/a.b.c", "a.b", "c");
    assertParams("/:name.:ext", "/a.b.", "a", "b.");
    assertParams("/:name.:ext", "/a..", "a", ".");
    assertParams("/:name.:ext", "/...", ".", ".");
    assertParams("/:name.:ext", "/a.b/", "a", "b");
    assertParams("/:name.:ext", "/a.", (String[]) null);
    assertParams("/:name.:ext", "/.b", (String[]) null);
    assertParams("/:name.:ext", "/a.b/c", (String[]) null);
    assertParams("/:year-:month-:day", "/2026-12-11", "2026", "12", "11");
    assertParams("/:year-:month-:day", "/a-b-c-d-e", "a-b-c", "d", "e");
    assertParams("/:year-:month-:day", "/a-b-c--", "a-b", "c", "-");
    assertParams("/:a.:b-:c", "/1.2-3.4-5", "1.2-3", "4", "5");
    assertParams("/:a.:b-:c", "/1.2-3-", "1", "2", "3-");
    assertParams("/files/:name.:ext/:id", "/files/a.tar.gz/1", "a.tar", "gz", "1");
  }

  @Test
  public void testMultiCharSeparator() {
    assertParams("/:a--:b", "/x--y", "x", "y");
    assertParams("/:a--:b", "/x--y--z", "x--y", "z");
    assertParams("/:a--:b", "/x---", "x", "-");
    assertParams("/:a--:b", "/x----", "x-", "-");
    assertParams("/:a--:b", "/x--y--", "x", "y--");
    assertParams("/:a--:b", "/x--y-", "x", "y-");
    assertParams("/:a--:b", "/-----", "--", "-");
    assertParams("/:a--:b", "/x--", (String[]) null);
    assertParams("/:a.-:b", "/x.-y.-", "x", "y.-");
    assertParams("/:a.-:b", "/x.-y.-.", "x.-y", ".");
    assertParams("/:a-.-:b", "/x-.-.-y", "x-.", "y");
    assertParams("/:a-.-:b-.-:c", "/x-.-.-y-.-z", "x-.", "y", "z");
  }

  @Test
  public void testNoSeparator() {
    assertParams("/:a:b", "/xyz", "xy", "z");
    assertParams("/:a:b:c", "/wxyz", "wx", "y", "z");
    assertParams("/:a:b:c", "/xy", (String[]) null);
    assertParams("/:a:b.:c", "/xy.z", "x", "y", "z");
    assertParams("/:a:b.:c", "/x.y.z", "x.", "y", "z");
  }

  @Test
  public void testAroundParams() {
    assertParams("/img-:id.png", "/img-1.png", "1");
    assertParams("/img-:id.png", "/img-1.png.png", "1.png");
    assertParams("/img-:w.x.:h.png", "/img-1.x.2.x.3.png", "1.x.2", "3");
    assertParams("/:a.:b.", "/x.y..", "x", "y.");
    assertParams("/:a.:b.", "/x.y.z.", "x.y", "z");
    assertParams("/:a.:b/", "/x.y.z/", "x.y", "z");
    assertParams("/:a.:b/", "/x.y.z", (String[]) null);
    assertParams("/:a.:b*", "/x.y.z/t", "x.y", "z", "/t");
    assertParams("/:a.:b/*", "/x.y.z/t", "x.y", "z", "t");
  }

  /**
   * The regex chars of a path are literals. Without the linear matching, only some of them are escaped.
   */
  @Test
  public void testRegexChars() {
    Router notLinear = Router.router(null).pathMatching(MatchingEngine.REGEX_LEGACY);
    for (char c : "\\[]{}?|^*()$+.".toCharArray()) {
      String route = "/" + c + ":a" + c + ":b" + c + c + ":c";
      Matcher matcher = PathParamRoutes.pattern(router, route).matcher("/" + c + "x" + c + "y" + c + "z" + c + c + "t" + c);
      assertTrue(route, matcher.matches());
      assertEquals(route, Arrays.asList("x" + c + "y", "z", "t" + c), Arrays.asList(matcher.group(1), matcher.group(2), matcher.group(3)));
      assertFalse(route, PathParamRoutes.pattern(router, route).matcher("/" + c + "x" + c + "y" + c + "t").matches());
    }
    assertFalse(PathParamRoutes.pattern(router, "/:a[xy]:b").matcher("/1x2").matches());
    assertFalse(PathParamRoutes.pattern(router, "/:a.:b?").matcher("/1.").matches());
    assertFalse(PathParamRoutes.pattern(router, "/x*y/:a.:b").matcher("/xxy/1.2").matches());
    assertTrue(PathParamRoutes.pattern(router, "/:a[:b").matcher("/1[2").matches());
    assertEquals("/(?<p0>[^/]+)[xy](?<p1>[^/]+)/?", PathParamRoutes.pattern(notLinear, "/:a[xy]:b").pattern());
    assertEquals("/(?<p0>[^/]+)\\.(?<p1>[^/]+)?/?", PathParamRoutes.pattern(notLinear, "/:a.:b?").pattern());
    assertEquals("/x*y/(?<p0>[^/]+)\\(\\)\\$\\+(?<rest>.*)", PathParamRoutes.pattern(notLinear, "/x*y/:a()$+*").pattern());
    assertTrue(PathParamRoutes.pattern(notLinear, "/:a[xy]:b").matcher("/1x2").matches());
    assertThrows(java.util.regex.PatternSyntaxException.class, () -> notLinear.route("/:a[:b"));
  }

  @Test
  public void testSupplementaryChars() {
    String c = new String(Character.toChars(0x1F600));
    assertParams("/:a" + c + ":b", "/x" + c + "y" + c + "z", "x" + c + "y", "z");
    assertParams("/:a" + c + ":b", "/x" + c + "y" + c, "x", "y" + c);
    assertParams("/:a" + c + c + ":b", "/x" + c + c + c, "x", c);
  }

  /**
   * A param that is alone in its segment keeps its regex.
   */
  @Test
  public void testOneParamPerSegment() {
    for (String route : new String[] {"/:a", "/x-:a.png", "/static/:a"}) {
      assertEquals(PathParamRoutes.legacyPattern(route).pattern(), PathParamRoutes.pattern(router, route).pattern());
    }
    // a segment followed by another one is matched once
    assertEquals("/(?>(?<p0>[^/]+)(?=/))/(?<p1>[^/]+)/?", PathParamRoutes.pattern(router, "/:a/:b").pattern());
    // only the rest differs
    assertEquals("/(?>(?<p0>[^/]+)(?=/))/(?<rest>(?s:.*))", PathParamRoutes.pattern(router, "/:a/*").pattern());
    assertEquals("/(?<p0>[^/]+)(?<rest>(?s:.*))", PathParamRoutes.pattern(router, "/:a*").pattern());
  }

  /**
   * Without the linear matching, each param matches anything but a slash.
   */
  @Test
  public void testLegacy() {
    Router notLinear = Router.router(null).pathMatching(MatchingEngine.REGEX_LEGACY);
    String[][] routes = {
      {"/:name.:ext", "/(?<p0>[^/]+)\\.(?<p1>[^/]+)/?"},
      {"/:a-:b-:c/", "/(?<p0>[^/]+)-(?<p1>[^/]+)-(?<p2>[^/]+)/"},
      {"/:a:b", "/(?<p0>[^/]+)(?<p1>[^/]+)/?"},
      {"/:a.:b*", "/(?<p0>[^/]+)\\.(?<p1>[^/]+)(?<rest>.*)"}
    };
    for (String[] route : routes) {
      assertEquals(route[1], PathParamRoutes.pattern(notLinear, route[0]).pattern());
      assertNotEquals(route[1], PathParamRoutes.pattern(router, route[0]).pattern());
    }
  }

  /**
   * The rest of a path, captured by a trailing wildcard, can contain a line terminator: U+0085 can be sent in the
   * path of a request. Without the linear matching the route does not match such a path.
   */
  @Test
  public void testRestWithLineTerminator() {
    Router notLinear = Router.router(null).pathMatching(MatchingEngine.REGEX_LEGACY);
    for (String terminator : new String[] {"\u0085", "\n", "\r", "\u2028", "\u2029"}) {
      for (String route : new String[] {"/:a*", "/:a.:b*", "/:a/*"}) {
        String path = "/x.y/z" + terminator + "t";
        java.util.regex.Matcher matcher = PathParamRoutes.pattern(router, route).matcher(path);
        assertTrue(route, matcher.matches());
        assertEquals(route.equals("/:a/*") ? "z" + terminator + "t" : "/z" + terminator + "t", matcher.group("rest"));
        assertFalse(route, PathParamRoutes.pattern(notLinear, route).matcher(path).matches());
      }
    }
    assertEquals("/(?<p0>[^/]+)(?<rest>.*)", PathParamRoutes.pattern(notLinear, "/:a*").pattern());
  }

  /**
   * The setting of the router applies to the routes created after it is set.
   */
  @Test
  public void testLinearSetting() {
    String route = "/:name.:ext";
    String legacy = PathParamRoutes.legacyPattern(route).pattern();
    Router router = Router.router(null);
    io.vertx.ext.web.Route linear = router.route(route);
    router.pathMatching(MatchingEngine.REGEX_LEGACY);
    io.vertx.ext.web.Route notLinear = router.route(route);
    router.pathMatching(MatchingEngine.REGEX_LINEAR);
    assertNotEquals(legacy, ((io.vertx.ext.web.impl.RouteImpl) linear).state().getPattern().pattern());
    assertEquals(legacy, ((io.vertx.ext.web.impl.RouteImpl) notLinear).state().getPattern().pattern());
    assertNotEquals(legacy, PathParamRoutes.pattern(router, route).pattern());
  }

  private static final char[] ALPHABET = {'a', '1', '-', '.'};

  /**
   * Routes with all the paths up to a given length.
   */
  @Test
  public void testAllPaths() {
    String[] routes = {
      "/:a.:b", "/:a-:b", "/:a.:b.:c", "/:a-:b-:c", "/:a.:b-:c", "/:a.:b.:c.:d", "/:a:b", "/:a:b:c", "/:a.:b:c", "/:a:b.:c",
      "/:a--:b", "/:a.-:b", "/:a-.-:b", "/:a--:b--:c", "/:a---:b", "/:a.:b--:c", "/:a-a-:b", "/:a-1:b", "/:a.1.:b",
      "/:a.:b*", "/:a.:b-:c*", "/a:a.:b.a", "/-:a-:b-", "/1:a.:b.1", "/:a--:b--", "/:a.:b.."
    };
    for (String path : routes) {
      assertAllPaths(path, ALPHABET, 8);
    }
  }

  /**
   * The chars a path can declare between two params, among which the regex operators that a route escapes.
   */
  @Test
  public void testSeparatorChars() {
    for (char c : "!\"#%&'()+,-.;<=>@`~$ \u00e9\u20ac".toCharArray()) {
      char[] alphabet = {'a', c, 'b'};
      for (String path : new String[] {"/:a" + c + ":b", "/:a" + c + ":b" + c + ":c", "/:a" + c + c + ":b", "/:a" + c + "b" + c + ":b"}) {
        assertNotEquals(PathParamRoutes.legacyPattern(path).pattern(), PathParamRoutes.pattern(router, path).pattern());
        assertAllPaths(path, alphabet, 8);
      }
    }
  }

  private void assertAllPaths(String path, char[] alphabet, int maxLength) {
    assertAllPaths(PathParamRoutes.of(router, path), alphabet, maxLength);
  }

  private void assertAllPaths(PathParamRoutes route, char[] alphabet, int maxLength) {
    char[] chars = new char[maxLength + 1];
    chars[0] = '/';
    for (int length = 1; length <= maxLength; length++) {
      int[] indexes = new int[length];
      do {
        for (int i = 0; i < length; i++) {
          chars[i + 1] = alphabet[indexes[i]];
        }
        String requestPath = new String(chars, 0, length + 1);
        String difference = route.difference(requestPath);
        if (difference != null) {
          fail(route + " with " + requestPath + ": " + difference);
        }
      } while (next(indexes, alphabet.length));
    }
  }

  private static boolean next(int[] indexes, int radix) {
    for (int i = indexes.length - 1; i >= 0; i--) {
      if (++indexes[i] < radix) {
        return true;
      }
      indexes[i] = 0;
    }
    return false;
  }

  @Test
  public void testRandomPaths() {
    testRandomPaths(473, 1_500_000);
  }

  @Test
  public void testRandomPathsWithRandomSeed() {
    testRandomPaths(new Random().nextLong(), 150_000);
  }

  private void testRandomPaths(long seed, int minCases) {
    Random random = new Random(seed);
    int cases = 0;
    int matches = 0;
    while (cases < minCases) {
      PathParamRoutes route = PathParamRoutes.random(router, random);
      if (route.pattern == null || route.pattern.pattern().equals(route.legacyPattern.pattern())) {
        // no param
        continue;
      }
      for (int i = 0; i < 40; i++) {
        String requestPath = route.randomPath(random);
        String difference = route.difference(requestPath);
        if (difference != null) {
          fail("seed " + seed + ": " + route + " with " + requestPath + ": " + difference);
        }
        cases++;
        if (route.legacyPattern.matcher(requestPath).matches()) {
          matches++;
        }
      }
    }
    // the paths are not all rejected
    assertTrue("seed " + seed + ": " + matches + " matches", matches > cases / 5);
  }
}
