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
package io.vertx.ext.web.tests.impl;

import io.vertx.ext.web.MatchingEngine;
import io.vertx.ext.web.Router;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * The regex of a param depends on the params declared before it in its segment: check that a route matches the same
 * paths and captures the same values as when each param has the regex of its type.
 */
public class RouteRegexBuilderTest {

  private final Router router = Router.router(null);

  private void assertParams(String route, String path, String... expected) {
    Matcher matcher = PathParamRoutes.pattern(router, route).matcher(path);
    Matcher legacy = PathParamRoutes.legacyPattern(route).matcher(path);
    if (expected == null) {
      assertFalse(matcher.matches(), route + " matches " + path);
      assertFalse(legacy.matches());
    } else {
      assertTrue(matcher.matches(), route + " does not match " + path);
      assertTrue(legacy.matches());
      String[] actual = new String[expected.length];
      for (int i = 0; i < expected.length; i++) {
        actual[i] = matcher.group(i + 1);
        assertEquals(legacy.group(i + 1), actual[i]);
      }
      assertEquals(Arrays.asList(expected), Arrays.asList(actual), route + " with " + path);
    }
  }

  @ParameterizedTest(name = "{0} with {1}")
  @MethodSource("routeCaptures")
  public void testCaptures(String route, String path, List<String> expected) {
    assertParams(route, path, expected == null ? null : expected.toArray(new String[0]));
  }

  static Stream<Arguments> routeCaptures() {
    return Stream.of(
      arguments("/:a:b", "/ab", List.of("a", "b")),
      arguments("/:a:b", "/abcdef", List.of("abcde", "f")),
      arguments("/:a:b", "/a", null),
      arguments("/:a:b:c", "/abcdef", List.of("abcd", "e", "f")),
      arguments("/:a:b:c", "/ab", null),
      arguments("/test/:a:b:c:d/Z", "/test/abcd/Z", List.of("a", "b", "c", "d")),
      arguments("/test/:a:b:c:d/Z", "/test/abcdefgh/Z", List.of("abcde", "f", "g", "h")),
      arguments("/test/:a:b:c:d/Z", "/test/abcdefgh/Z/", List.of("abcde", "f", "g", "h")),
      arguments("/test/:a:b:c:d/Z", "/test/abc/Z", null),
      arguments("/test/:a:b:c:d/Z", "/test/abcd/Z!", null),
      arguments("/:a:b/:c:d", "/abc/def", List.of("ab", "c", "de", "f")),
      arguments("/x-:a:b", "/x-abc", List.of("ab", "c")),
      arguments("/:a:b-x", "/abc-x", List.of("ab", "c")),
      arguments("/:a:b*", "/abc/def", List.of("ab", "c", "/def")),
      arguments("/:a:b.:c", "/abc.d", List.of("ab", "c", "d")),
      arguments("/:a.:b:c", "/a.bcd", List.of("a", "bc", "d")),
      arguments("/:name.:ext", "/lib.1.2.jar", List.of("lib.1.2", "jar")),
      arguments("/:name.:ext", "/a.b.", List.of("a", "b.")),
      arguments("/:name.:ext", "/a..", List.of("a", ".")),
      arguments("/:name.:ext", "/a..b", List.of("a.", "b")),
      arguments("/:a.:b.:c", "/1.2.3.4", List.of("1.2", "3", "4")),
      arguments("/:y-:m-:d.json", "/2026-12-09.json", List.of("2026", "12", "09")),
      arguments("/:a.:b*", "/a.a.", List.of("a", "a.", "")),
      arguments("/:a:b::integer", "/ab12", List.of("ab1", "2"))
    );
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
  public void testTypedParams() {
    assertParams("/:a:b::integer", "/x-12", "x-1", "2");
    assertParams("/:a:b::number", "/x1.5", "x1.", "5");
    assertParams("/:a-:b::integer", "/x--5", "x-", "5");
    assertParams("/:a-:b::integer", "/x-5-6", "x-5", "6");
    assertParams("/:name-:version::number.:ext", "/lib-1.5.jar", "lib", "1.5", "jar");
    assertParams("/:name-:version::number.:ext", "/lib-1.5", "lib", "1", "5");
    assertParams("/:name-:version::number.:ext", "/a-1.b-2.c", "a-1.b", "2", "c");
    assertParams("/:name-:version::number.:ext", "/a-1.b-2.", "a", "1", "b-2.");
    assertParams("/:name-:version::number.:ext", "/a-1.b-2", "a", "1", "b-2");
    assertParams("/:a.:n::integer.:b", "/x.1.y.2.z", "x.1.y", "2", "z");
    assertParams("/:a.:n::integer.:b", "/x.1.y.2.", "x", "1", "y.2.");
    assertParams("/:a:f::boolean:b", "/xtrueytruez", "xtruey", "true", "z");
    assertParams("/:a:f::boolean:b", "/xtrueyfalse", "x", "true", "yfalse");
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
      assertTrue(matcher.matches(), route);
      assertEquals(Arrays.asList("x" + c + "y", "z", "t" + c), Arrays.asList(matcher.group(1), matcher.group(2), matcher.group(3)), route);
      assertFalse(PathParamRoutes.pattern(router, route).matcher("/" + c + "x" + c + "y" + c + "t").matches(), route);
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
    assertParams("/:a" + c + ":n::integer" + c + ":b", "/x" + c + "1" + c + "y" + c + "2" + c, "x", "1", "y" + c + "2" + c);
    assertParams("/:a" + c + ":n::integer" + c + ":b", "/x" + c + "1" + c + "y" + c + "2" + c + "z", "x" + c + "1" + c + "y", "2", "z");
  }

  /**
   * A param that is alone in its segment keeps the regex of its type.
   */
  @Test
  public void testOneParamPerSegment() {
    for (String route : new String[] {"/:a", "/x-:a.png", "/static/:a::uuid"}) {
      assertEquals(PathParamRoutes.legacyPattern(route).pattern(), PathParamRoutes.pattern(router, route).pattern());
    }
    // a segment followed by another one is matched once
    assertEquals("/(?>(?<p0>[^/]+)(?=/))/(?<p1>[^/]+)/?", PathParamRoutes.pattern(router, "/:a/:b").pattern());
    // only the rest differs
    assertEquals("/(?>(?<p0>[^/]+)(?=/))/(?<rest>(?s:.*))", PathParamRoutes.pattern(router, "/:a/*").pattern());
    assertEquals("/(?<p0>[^/]+)(?<rest>(?s:.*))", PathParamRoutes.pattern(router, "/:a*").pattern());
  }

  /**
   * Without the linear matching, each param has the regex of its type.
   */
  @Test
  public void testLegacy() {
    Router notLinear = Router.router(null).pathMatching(MatchingEngine.REGEX_LEGACY);
    String[][] routes = {
      {"/:name.:ext", "/(?<p0>[^/]+)\\.(?<p1>[^/]+)/?"},
      {"/:a-:b-:c/", "/(?<p0>[^/]+)-(?<p1>[^/]+)-(?<p2>[^/]+)/"},
      {"/:a:b", "/(?<p0>[^/]+)(?<p1>[^/]+)/?"},
      {"/:name-:version::number.:ext", "/(?<p0>[^/]+)-(?<p1>-?\\d+(?:\\.\\d+)?)\\.(?<p2>[^/]+)/?"},
      {"/:a.:b*", "/(?<p0>[^/]+)\\.(?<p1>[^/]+)(?<rest>.*)"}
    };
    for (String[] route : routes) {
      assertEquals(route[1], PathParamRoutes.pattern(notLinear, route[0]).pattern());
      assertNotEquals(route[1], PathParamRoutes.pattern(router, route[0]).pattern());
    }
  }

  /**
   * An integer and a number have at most the digits of a long and no leading zero, unless the linear matching is
   * disabled.
   */
  @Test
  public void testNumbers() {
    Router notLinear = Router.router(null).pathMatching(MatchingEngine.REGEX_LEGACY);
    String max = "9223372036854775807";
    for (String type : new String[] {"integer", "number"}) {
      Pattern pattern = PathParamRoutes.pattern(router, "/:v::" + type);
      Pattern notLinearPattern = PathParamRoutes.pattern(notLinear, "/:v::" + type);
      for (String value : new String[] {"0", "-0", "7", "-7", "10", "100", max, "-" + max}) {
        assertTrue(pattern.matcher("/" + value).matches(), value);
        assertTrue(notLinearPattern.matcher("/" + value).matches(), value);
      }
      for (String value : new String[] {"00", "007", "-01", max + "0"}) {
        assertFalse(pattern.matcher("/" + value).matches(), value);
        assertTrue(notLinearPattern.matcher("/" + value).matches(), value);
      }
    }
    Pattern pattern = PathParamRoutes.pattern(router, "/:v::number");
    for (String value : new String[] {"0.5", "1.05", "-3.14", "10.000", max + ".1234567890123456789"}) {
      assertTrue(pattern.matcher("/" + value).matches(), value);
    }
    for (String value : new String[] {"01.5", "1.", ".5", "1.12345678901234567890"}) {
      assertFalse(pattern.matcher("/" + value).matches(), value);
    }
    assertParams("/:name-:version::integer.:ext", "/lib-007.jar", (String[]) null);
    assertParams("/:name-:version::integer.:ext", "/lib-0.jar", "lib", "0", "jar");
    assertParams("/:name-:version::integer.:ext", "/lib-" + max + "0.jar", (String[]) null);
    assertParams("/:name-:version::number.:ext", "/lib-1." + max + "0.jar", "lib", "1", max + "0.jar");
  }

  /**
   * The paths for which there is no known way to match in linear time are rejected.
   */
  @Test
  public void testAmbiguousPaths() {
    Router notLinear = Router.router(null).pathMatching(MatchingEngine.REGEX_LEGACY);
    for (String route : new String[] {
      // an integer or a number directly followed by a param
      "/:a::integer:b::integer", "/:a::number:b::number", "/:a::integer:b", "/x/:a-:b::number:c::boolean/y",
      "/:a.:x::number:y::uuid:b", "/:a:b::integer:c",
      // between two untyped params: a number followed by a dot and a digit
      "/:a-:v::number.5:b", "/:a-:v::number.1.:b",
      // between two untyped params: a number followed by a dot and a typed param
      "/:a-:v::number.:w::integer-:b", "/:a-:v::number.:w::uuid:b"}) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> router.route(route), route);
      assertTrue(e.getMessage().startsWith("Ambiguous path"), e.getMessage());
      assertNotNull(PathParamRoutes.pattern(notLinear, route), route);
    }
    // Fine without an untyped param after
    for (String route : new String[] {"/:a-:v::number.5", "/:a-:v::number.:w::integer", "/:a:b::integer", "/:a::integer/:b",
      "/:a-:x::integer-:y::boolean/:b", "/:a-:v::number.:f::boolean-:b", "/:a-:v::number.x:b", "/:a-:v::number.:b"}) {
      assertNotNull(PathParamRoutes.pattern(router, route), route);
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
        assertTrue(matcher.matches(), route);
        assertEquals(route.equals("/:a/*") ? "z" + terminator + "t" : "/z" + terminator + "t", matcher.group("rest"));
        assertFalse(PathParamRoutes.pattern(notLinear, route).matcher(path).matches(), route);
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
   * Numbers with all the paths up to a given length, among which those with a leading zero.
   */
  @Test
  public void testAllPathsWithZero() {
    String[] routes = {
      "/:a:b::integer", "/:a:b::number", "/:a-:b::integer", "/:a.:b::number", "/:a::number.:b-:c",
      "/:a-:b::integer-:c", "/:a-:b::number.:c", "/:a.:b::number.:c", "/:a:b::integer.:c", "/:a:b::number-:c",
      "/:a::integer-:b::integer", "/:a::number.:b", "/:a-:b::integer.:c-:d", "/:a-:b::number.:c::boolean-:d"
    };
    for (String path : routes) {
      assertAllPaths(path, new char[] {'0', '1', '-', '.'}, 8);
    }
  }

  /**
   * Routes with all the paths up to a given length.
   */
  @Test
  public void testAllPaths() {
    String[] routes = {
      "/:a.:b", "/:a-:b", "/:a.:b.:c", "/:a-:b-:c", "/:a.:b-:c", "/:a.:b.:c.:d", "/:a:b", "/:a:b:c", "/:a.:b:c", "/:a:b.:c",
      "/:a--:b", "/:a.-:b", "/:a-.-:b", "/:a--:b--:c", "/:a---:b", "/:a.:b--:c", "/:a-a-:b", "/:a-1:b", "/:a.1.:b",
      "/:a.:b*", "/:a.:b-:c*", "/a:a.:b.a", "/-:a-:b-", "/1:a.:b.1", "/:a--:b--", "/:a.:b..",
      "/:a:b::integer", "/:a:b::number", "/:a:b::integer-:c", "/:a:b::number.:c",
      "/:a-:b::integer", "/:a.:b::number", "/:a-:b::integer-:c", "/:a-:b::number.:c", "/:a.:b::number.:c",
      "/:a-1:b::integer", "/:a::integer-:b::integer", "/:a::number.:b",
      "/:a-:b::integer.:c-:d", "/:a.:b::number-:c.:d", "/:a-:b::number.:c::boolean-:d", "/:a-:b::number.x:c",
      "/:a:f::boolean:b::integer", "/:a::integer-:b:c::integer"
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
      for (String path : new String[] {"/:a" + c + ":b", "/:a" + c + ":b" + c + ":c", "/:a" + c + c + ":b", "/:a" + c + "b" + c + ":b", "/:a" + c + ":b::boolean" + c + ":c"}) {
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
        // no param, or params that keep the regex of their type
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
    assertTrue(matches > cases / 5, "seed " + seed + ": " + matches + " matches");
  }
}
