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
import io.vertx.ext.web.impl.RouteImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Check with a {@link BudgetCharSequence} that the regex of a route path, and of a virtual host, reads a number of
 * chars that is proportional to the length of what it matches. With the linear matching disabled, the same regex
 * reads a number of chars that is polynomial.
 */
public class RouteLinearMatchingTest {

  private static final int LENGTH = 1000;

  private static final double MAX_EXPONENT = 1.3;

  // The cost is linear, and what multiplies the length is small: the regex engine reads each char of the input at
  // most this number of times. The worst of 40000 random routes is below 200.
  private static final int MAX_COST_PER_CHAR = 500;

  static class Input {
    final String prefix;
    final String unit;
    final String suffix;

    Input(String prefix, String unit, String suffix) {
      this.prefix = prefix;
      this.unit = unit;
      this.suffix = suffix;
    }

    String generate(int length) {
      int n = Math.max(1, (length - prefix.length() - suffix.length()) / unit.length());
      return prefix + unit.repeat(n) + suffix;
    }

    @Override
    public String toString() {
      return prefix + "(" + unit + ")*" + suffix;
    }
  }

  private static Input path(String unit, String suffix) {
    return new Input("/", unit, suffix);
  }

  private static Input host(String unit, String suffix) {
    return new Input("", unit, suffix);
  }

  private static Pattern pattern(boolean linear, String path) {
    return PathParamRoutes.pattern(Router.router(null).pathMatching(linear ? MatchingEngine.REGEX_LINEAR : MatchingEngine.REGEX_LEGACY), path);
  }

  private static Pattern virtualHostPattern(boolean linear, String virtualHost) {
    return ((RouteImpl) Router.router(null).route().virtualHost(virtualHost, linear)).state().getVirtualHostPattern();
  }

  /**
   * @return the number of chars read to match the input, the budget when it is exceeded
   */
  private static long cost(Pattern pattern, String input, long budget) {
    BudgetCharSequence seq = new BudgetCharSequence(input, budget);
    try {
      pattern.matcher(seq).matches();
    } catch (RuntimeException e) {
      if (e != BudgetCharSequence.BUDGET_EXCEEDED) {
        throw e;
      }
      return budget;
    }
    return seq.count();
  }

  /**
   * @return the exponent {@code k} of the {@code O(n^k)} cost of matching the input
   */
  private static double exponent(Pattern pattern, Input input, int length) {
    long cost1 = cost(pattern, input.generate(length), Long.MAX_VALUE);
    long cost2 = cost(pattern, input.generate(2 * length), Long.MAX_VALUE);
    return Math.log((double) cost2 / cost1) / Math.log(2);
  }

  private static void assertLinear(String what, Pattern pattern, Input input) {
    double exponent = exponent(pattern, input, LENGTH);
    assertTrue(exponent <= MAX_EXPONENT, String.format("%s generates %s which backtracks on %s: O(n^%.1f)",
      what, pattern.pattern(), input, exponent));
    String s = input.generate(2 * LENGTH);
    long cost = cost(pattern, s, Long.MAX_VALUE);
    assertTrue(cost <= MAX_COST_PER_CHAR * s.length(), String.format("%s generates %s which reads %d chars for %s of length %d",
      what, pattern.pattern(), cost, input, s.length()));
  }

  @ParameterizedTest(name = "{0} with {1}")
  @MethodSource({
    "paramsSeparatedBySlash",
    "untypedParamsSeparatedByLiteral",
    "severalSegments",
    "untypedAdjacentParams",
    "untypedAdjacentParamsFollowedByLiteral",
    "typedParams",
    "trailingWildcard"
  })
  public void testRoutePath(String path, Input input) {
    assertLinear("Route " + path, pattern(true, path), input);
    assertBaseline("Route " + path, pattern(true, path), pattern(false, path), input);
  }

  /**
   * The baseline is the regex generated without the linear matching: for the same input, the regex generated with
   * the linear matching gives the same result and reads about as many chars, or less.
   */
  private static void assertBaseline(String what, Pattern pattern, Pattern baseline, Input input) {
    for (int length : new int[] {50, 100, 200}) {
      String s = input.generate(length);
      long budget = 50_000_000;
      long baselineCost = cost(baseline, s, budget);
      long cost = cost(pattern, s, Long.MAX_VALUE);
      assertTrue(cost <= 2 * baselineCost, String.format("%s reads %d chars with %s and %d with %s for %s of length %d",
        what, cost, pattern.pattern(), baselineCost, baseline.pattern(), input, length));
      if (baselineCost < budget) {
        assertEquals(baseline.matcher(s).matches(), pattern.matcher(s).matches(), what + " with " + input);
      }
    }
  }

  static Stream<Arguments> paramsSeparatedBySlash() {
    return Stream.of(
      arguments("/:a", path("x", "/!")),
      arguments("/files/:a", path("x", "/!")),
      arguments("/:a/:b/:c/:d", path("x", "/!")),
      arguments("/:a/:b/:c/:d", path("x/", "/!")),
      arguments("/:a/:b/:c/:d", path("x/", "x/x/x/x/!"))
    );
  }

  static Stream<Arguments> untypedParamsSeparatedByLiteral() {
    return Stream.of(
      arguments("/img/:w(x):h", path("x", "/!")),
      arguments("/:a.:b", path(".", "/!")),
      arguments("/:name.:ext", path(".", "/!")),
      arguments("/:name.:ext", path("a.", "/!")),
      arguments("/:a-:b", path("-", "/!")),
      arguments("/:a@:b", path("@", "/!")),
      arguments("/:a.:b.:c", path(".", "/!")),
      arguments("/:a-:b-:c", path("-", "/!")),
      arguments("/:a,:b,:c", path(",", "/!")),
      arguments("/:y-:m-:d.json", path("-", "x")),
      arguments("/:y-:m-:d.json", path("-", ".jso")),
      arguments("/:a.:b.:c.:d", path(".", "/!")),
      arguments("/img/:w(x):h", new Input("/img/", "(x)", "/!"))
    );
  }

  static Stream<Arguments> severalSegments() {
    return Stream.of(
      arguments("/:a.:b/:c.:d", path(".", "/!")),
      arguments("/x/:a.:b/y/:c.:d", new Input("/x/", ".", "/y/!")),
      arguments("/x/:a.:b/y/:c.:d", new Input("/x/a.b/y/", ".", "/!"))
    );
  }

  static Stream<Arguments> untypedAdjacentParams() {
    return Stream.of(
      arguments("/:a:b", path("x", "/!")),
      arguments("/:a:b:c", path("x", "/!")),
      arguments("/:a:b:c:d", path("x", "/!")),
      arguments("/:a_:b", path("_", "/!"))
    );
  }

  static Stream<Arguments> untypedAdjacentParamsFollowedByLiteral() {
    return Stream.of(
      arguments("/test/:a:b:c:d/Z", new Input("/test/", "a", "/Z!")),
      arguments("/test/:a:b:c:d/Z", new Input("/test/", "a", "/!")),
      arguments("/test/:a:b:c:d/Z", new Input("/test/", "a", "")),
      arguments("/test/:a:b/Z", new Input("/test/", "a", "/Z!")),
      arguments("/test/:a:b:c/Z", new Input("/test/", "a", "/Z!")),
      arguments("/:a:b/:c:d", path("a", "/!")),
      arguments("/:a:b/:c:d", new Input("/ab/", "a", "/!")),
      arguments("/x-:a:b", new Input("/x-", "a", "/!")),
      arguments("/:a:b-x", path("a", "-y")),
      arguments("/:a:b/x/*", path("a", "/!"))
    );
  }

  static Stream<Arguments> typedParams() {
    return Stream.of(
      arguments("/:a::integer", path("1", "x")),
      arguments("/:a::number", path("1", "x")),
      arguments("/:a::number", path("1.", "x")),
      arguments("/:a::integer-:b::integer", path("1", "x")),
      arguments("/:a::integer.:b::integer", path("1", "x")),
      arguments("/:a::integer.:b::integer", path("1.", "x")),
      arguments("/:a::number.:b::number", path("1.", "x")),
      arguments("/:a::number.:b::number.:c::number", path("1.", "x")),
      arguments("/:a::uuid:b::uuid", path("0", "x")),
      arguments("/:a::boolean:b::boolean", path("true", "x")),
      arguments("/:a-:b::integer", path("-1", "x")),
      arguments("/:a:b::integer", path("1", "x"))
    );
  }

  static Stream<Arguments> trailingWildcard() {
    return Stream.of(
      arguments("/:a*", path("x", "/!")),
      arguments("/:a:b*", path("x", "/!")),
      arguments("/:a.:b*", path("x", "/!")),
      arguments("/:a.:b-:c*", path(".", "/!")),
      arguments("/:a.:b.:c-:d*", path(".", "/!")),
      arguments("/:a.:b.:c.:d~:e*", path(".", "/!"))
    );
  }

  /**
   * A line terminator in what a trailing wildcard captures: the route matches, it does not without the linear
   * matching and there is no baseline to compare with.
   */
  static Stream<Arguments> trailingWildcardWithLineTerminator() {
    return Stream.of(
      arguments("/:a*", path("x", "/\u0085")),
      arguments("/:a.:b*", path("x.", "/\u0085")),
      arguments("/files/:a*", new Input("/files/", "x", "/\u0085"))
    );
  }

  @ParameterizedTest(name = "{0} with {1}")
  @MethodSource("trailingWildcardWithLineTerminator")
  public void testTrailingWildcardWithLineTerminator(String path, Input input) {
    Pattern pattern = pattern(true, path);
    assertLinear("Route " + path, pattern, input);
    assertTrue(pattern.matcher(input.generate(LENGTH)).matches());
    Pattern baseline = pattern(false, path);
    assertTrue(!baseline.matcher(input.generate(LENGTH)).matches());
    assertTrue(exponent(baseline, input, 64) > 1.5);
  }

  // What is repeated in a path, and what follows it, to find out the cost of a route
  private static final String[] UNITS = {"x", ".", "-", ",", "@", "~", "_", "1", "1.", "x.", "x-", "(x)", "true", "0"};
  private static final String[] SUFFIXES = {"/!", "x", ""};

  private static List<Input> inputs(String path) {
    // what the path declares before its first param
    String prefix = path.substring(0, path.indexOf(':'));
    List<Input> inputs = new ArrayList<>();
    for (String unit : UNITS) {
      for (String suffix : SUFFIXES) {
        inputs.add(new Input(prefix, unit, suffix));
      }
    }
    return inputs;
  }

  /**
   * Each route is linear, whatever is repeated in the path. Without the linear matching it has the cost its path
   * leads to: this is what the linear matching fixes, and it shows that the inputs of this test find the cost of
   * a route.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("routeExponents")
  public void testRoutePathExponent(String path, int legacyExponent) {
    Pattern pattern = pattern(true, path);
    Pattern legacyPattern = pattern(false, path);
    double exponent = 0;
    for (Input input : inputs(path)) {
      assertLinear("Route " + path, pattern, input);
      exponent = Math.max(exponent, exponent(legacyPattern, input, 64));
    }
    assertLegacyExponent("Route " + path, legacyPattern, legacyExponent, exponent);
  }

  /**
   * @param expected the number of groups of the regex that compete for the same chars: 1 when the regex is linear
   * @param exponent the measured exponent, which also accounts for what is read to try each way to split the chars
   */
  private static void assertLegacyExponent(String what, Pattern pattern, int expected, double exponent) {
    String msg = String.format("%s generates %s which is O(n^%.1f)", what, pattern.pattern(), exponent);
    if (expected == 1) {
      assertTrue(exponent <= MAX_EXPONENT, msg);
    } else {
      assertTrue(exponent > expected - 0.5, msg);
    }
  }

  // A route, and the number of groups of its legacy regex that compete for the same chars
  static Stream<Arguments> routeExponents() {
    return Stream.of(
      arguments("/:a", 1),
      arguments("/files/:a", 1),
      arguments("/:a/:b/:c/:d", 1),
      arguments("/:a.:b", 2),
      arguments("/:name.:ext", 2),
      arguments("/:a-:b", 2),
      arguments("/:a@:b", 2),
      arguments("/:a.:b.:c", 3),
      arguments("/:a-:b-:c", 3),
      arguments("/:a,:b,:c", 3),
      arguments("/:y-:m-:d.json", 3),
      arguments("/:a.:b.:c.:d", 4),
      arguments("/img/:w(x):h", 2),
      arguments("/:a:b", 2),
      arguments("/:a:b:c", 3),
      arguments("/:a:b:c:d", 4),
      arguments("/:a_:b", 2),
      arguments("/test/:a:b:c:d/Z", 4),
      arguments("/:a.:b/:c.:d", 2),
      arguments("/x/:a.:b/y/:c.:d", 2),
      arguments("/:a::integer", 1),
      arguments("/:a::number", 1),
      arguments("/:a::integer-:b::integer", 1),
      arguments("/:a::integer.:b::integer", 1),
      arguments("/:a::number.:b::number", 1),
      arguments("/:a::number.:b::number.:c::number", 1),
      arguments("/:a::uuid:b::uuid", 1),
      arguments("/:a::boolean:b::boolean", 1),
      arguments("/:a:b::integer", 2),
      arguments("/:a-:b::integer", 1),
      arguments("/:a*", 1),
      arguments("/:a:b*", 1),
      arguments("/:a.:b*", 1),
      arguments("/:a.:b-:c*", 2),
      arguments("/:a.:b.:c-:d*", 3),
      arguments("/:a.:b.:c.:d~:e*", 4)
    );
  }

  @ParameterizedTest(name = "{0} with {1}")
  @MethodSource("virtualHosts")
  public void testVirtualHost(String virtualHost, Input input) {
    assertLinear("Virtual host " + virtualHost, virtualHostPattern(true, virtualHost), input);
    assertBaseline("Virtual host " + virtualHost, virtualHostPattern(true, virtualHost), virtualHostPattern(false, virtualHost), input);
  }

  static Stream<Arguments> virtualHosts() {
    return Stream.of(
      arguments("*.example.com", host("a.", "example.org")),
      arguments("*.*.example.com", host("a.", "example.org")),
      arguments("*.*.*.example.com", host("a.", "example.org")),
      arguments("*.*.*.*.example.com", host("a.", "example.org")),
      arguments("*a*a*a.example.com", host("a", ".example.org"))
    );
  }

  private static final Input[] HOSTS = {host("a.", "example.org"), host("a", ".example.org"), host(".", "!"), host("a", ""), host("a.example.com", "!"),
    host("ab", "!"), new Input("api.", "api.", "!")};

  @ParameterizedTest(name = "{0}")
  @MethodSource("virtualHostExponents")
  public void testVirtualHostExponent(String virtualHost, int legacyExponent) {
    Pattern pattern = virtualHostPattern(true, virtualHost);
    Pattern legacyPattern = virtualHostPattern(false, virtualHost);
    double exponent = 0;
    for (Input input : HOSTS) {
      assertLinear("Virtual host " + virtualHost, pattern, input);
      exponent = Math.max(exponent, exponent(legacyPattern, input, 64));
    }
    assertLegacyExponent("Virtual host " + virtualHost, legacyPattern, legacyExponent, exponent);
  }

  static Stream<Arguments> virtualHostExponents() {
    return Stream.of(
      arguments("*.example.com", 1),
      arguments("*.*.example.com", 2),
      arguments("*.*.*.example.com", 3),
      arguments("*.*.*.*.example.com", 4),
      arguments("*a*a*a.example.com", 3),
      arguments("*.*.*.*.*.com", 5),
      arguments("*a*a*a*b", 4),
      arguments("*ab*ab*abc", 3),
      arguments("api.*.*.example.*.com", 2)
    );
  }

  // A route, then the strings to repeat in place of the params of the route
  private static final String[][] ROUTES = {
    // two params in a segment
    {"/:name.:ext", ".", "a.", ".."},
    {"/:a-:b", "-", "a-"},
    {"/:user@:domain", "@", "a@"},
    // three and more
    {"/:year-:month-:day", "-", "a-", "a--"},
    {"/:a.:b.:c", ".", "a.", "a.."},
    {"/:a.:b.:c.:d", ".", "a.", "a..", "a..a."},
    {"/:a.:b-:c", ".", "-", ".-", "a.a-", "-."},
    {"/:a.:b.:c.:d.:e.:f", ".", "a.", "a..a."},
    // no separator
    {"/:a:b", "a"},
    {"/:a:b:c", "a"},
    {"/:a:b.:c", "a", ".", "a."},
    // separators of several chars
    {"/:a--:b", "-", "a-", "a--", "a---"},
    {"/:a--:b--:c", "-", "a-", "a--", "a---"},
    {"/:a--:b--:c--:d", "-", "a--", "a---"},
    {"/:a.-:b-.:c", ".-", "-.", ".", "a.-.", ".-a-."},
    {"/:a-.-:b-.-:c", "-.", "-.-", "a-.-", "-.-."},
    {"/:a-a-:b-a-:c", "-a", "-a-", "a-", "x-a-"},
    // literals around the params
    {"/img-:id.png", ".png", "."},
    {"/img-:w.x.:h.png", ".x", ".x.", ".x.1", ".png"},
    {"/:a.:b.png", ".", ".png", "a.png."},
    {"/files/:name.:ext/:id", ".", "a."},
    // trailing wildcard
    {"/:a.:b-:c*", ".", "a."},
    // typed params
    {"/:a:b::integer", "1", "a1"},
    {"/:a:b::number", "1", "1.", "a1.1"},
    {"/:a-:b::integer", "-", "-1", "1"},
    {"/:a-1:b::integer", "-1", "1", "-11"},
    {"/:a.:b::number", ".", ".1", "1."},
    {"/:name-:version::number.:ext", "-1.", "-1.1.", "a-1.b", "-1.1", "-", "."},
    {"/:a.:n::integer.:b", ".1.", ".1", "a.1.", ".11.a"},
    {"/:a-:n::integer.:b-:m::number.:c", "-1.", "-1.a-1.1.", "-1.1.a"},
    {"/:a:f::boolean:b", "true", "atrue", "falsetrue"},
    {"/:a-:f::boolean-:b", "-true-", "-true-a", "true-"},
    {"/:a.:id::uuid.:b", ".11111111-1111-1111-1111-111111111111.", ".11111111-1111-1111-1111-111111111111.a", "1", "-"},
  };

  /**
   * Routes with what is worth repeating in a path for each of them.
   */
  @Test
  public void testRepeatedInRoutes() {
    for (String[] route : ROUTES) {
      Pattern pattern = pattern(true, route[0]);
      for (int i = 1; i < route.length; i++) {
        // what the route declares before its first param, the repetition, then something that cannot match
        assertLinear("Route " + route[0], pattern, new Input(route[0].substring(0, route[0].indexOf(':')), route[i], "/x/y"));
      }
    }
  }

  /**
   * Random routes, each with random paths repeating something the route declares or accepts.
   */
  @Test
  public void testRandomRoutes() {
    testRandomRoutes(473, 1_500);
  }

  @Test
  public void testRandomRoutesWithRandomSeed() {
    testRandomRoutes(new Random().nextLong(), 300);
  }

  private void testRandomRoutes(long seed, int routes) {
    Random random = new Random(seed);
    for (int i = 0; i < routes; i++) {
      PathParamRoutes route = PathParamRoutes.random(Router.router(null), random);
      if (route.pattern == null) {
        continue;
      }
      List<String> repeatables = route.repeatables();
      for (int j = 0; j < 12; j++) {
        String repeated = repeatables.get(random.nextInt(repeatables.size()));
        if (random.nextInt(3) == 0) {
          repeated += repeatables.get(random.nextInt(repeatables.size()));
        }
        long pathSeed = random.nextLong();
        long previous = 0;
        for (int length = 1_000; length <= 4_000; length *= 2) {
          String path = route.expensivePath(new Random(pathSeed), repeated, length);
          BudgetCharSequence seq = new BudgetCharSequence(path, Long.MAX_VALUE);
          route.pattern.matcher(seq).matches();
          long count = seq.count();
          assertTrue(count <= MAX_COST_PER_CHAR * path.length(), "seed " + seed + ": " + route + " with " + repeated
            + " repeated: " + count + " chars read for " + length + " chars");
          if (previous > 0) {
            assertTrue(count <= Math.pow(2, MAX_EXPONENT) * previous, "seed " + seed + ": " + route + " with " + repeated
              + " repeated: " + previous + " chars read for " + length / 2 + " chars, " + count + " for " + length);
          }
          previous = count;
        }
      }
    }
  }
}
