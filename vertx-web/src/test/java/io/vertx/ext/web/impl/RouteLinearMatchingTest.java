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

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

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
      return prefix + PathParamRoutes.repeat(unit, n * unit.length()) + suffix;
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
    assertTrue(String.format("%s generates %s which backtracks on %s: O(n^%.1f)",
      what, pattern.pattern(), input, exponent), exponent <= MAX_EXPONENT);
    String s = input.generate(2 * LENGTH);
    long cost = cost(pattern, s, Long.MAX_VALUE);
    assertTrue(String.format("%s generates %s which reads %d chars for %s of length %d",
      what, pattern.pattern(), cost, input, s.length()), cost <= MAX_COST_PER_CHAR * s.length());
  }

  @Test
  public void testRoutePath() {
    Object[][][] tables = {PARAMS_SEPARATED_BY_SLASH, UNTYPED_PARAMS_SEPARATED_BY_LITERAL, SEVERAL_SEGMENTS,
      UNTYPED_ADJACENT_PARAMS, UNTYPED_ADJACENT_PARAMS_FOLLOWED_BY_LITERAL, TRAILING_WILDCARD};
    for (Object[][] table : tables) {
      for (Object[] row : table) {
        String path = (String) row[0];
        Input input = (Input) row[1];
        assertLinear("Route " + path, pattern(true, path), input);
        assertBaseline("Route " + path, pattern(true, path), pattern(false, path), input);
      }
    }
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
      assertTrue(String.format("%s reads %d chars with %s and %d with %s for %s of length %d",
        what, cost, pattern.pattern(), baselineCost, baseline.pattern(), input, length), cost <= 2 * baselineCost);
      if (baselineCost < budget) {
        assertEquals(what + " with " + input, baseline.matcher(s).matches(), pattern.matcher(s).matches());
      }
    }
  }

  private static final Object[][] PARAMS_SEPARATED_BY_SLASH = {
    {"/:a", path("x", "/!")},
    {"/files/:a", path("x", "/!")},
    {"/:a/:b/:c/:d", path("x", "/!")},
    {"/:a/:b/:c/:d", path("x/", "/!")},
    {"/:a/:b/:c/:d", path("x/", "x/x/x/x/!")}
  };

  private static final Object[][] UNTYPED_PARAMS_SEPARATED_BY_LITERAL = {
    {"/img/:w(x):h", path("x", "/!")},
    {"/:a.:b", path(".", "/!")},
    {"/:name.:ext", path(".", "/!")},
    {"/:name.:ext", path("a.", "/!")},
    {"/:a-:b", path("-", "/!")},
    {"/:a@:b", path("@", "/!")},
    {"/:a.:b.:c", path(".", "/!")},
    {"/:a-:b-:c", path("-", "/!")},
    {"/:a,:b,:c", path(",", "/!")},
    {"/:y-:m-:d.json", path("-", "x")},
    {"/:y-:m-:d.json", path("-", ".jso")},
    {"/:a.:b.:c.:d", path(".", "/!")},
    {"/img/:w(x):h", new Input("/img/", "(x)", "/!")}
  };

  private static final Object[][] SEVERAL_SEGMENTS = {
    {"/:a.:b/:c.:d", path(".", "/!")},
    {"/x/:a.:b/y/:c.:d", new Input("/x/", ".", "/y/!")},
    {"/x/:a.:b/y/:c.:d", new Input("/x/a.b/y/", ".", "/!")}
  };

  private static final Object[][] UNTYPED_ADJACENT_PARAMS = {
    {"/:a:b", path("x", "/!")},
    {"/:a:b:c", path("x", "/!")},
    {"/:a:b:c:d", path("x", "/!")},
    {"/:a_:b", path("_", "/!")}
  };

  private static final Object[][] UNTYPED_ADJACENT_PARAMS_FOLLOWED_BY_LITERAL = {
    {"/test/:a:b:c:d/Z", new Input("/test/", "a", "/Z!")},
    {"/test/:a:b:c:d/Z", new Input("/test/", "a", "/!")},
    {"/test/:a:b:c:d/Z", new Input("/test/", "a", "")},
    {"/test/:a:b/Z", new Input("/test/", "a", "/Z!")},
    {"/test/:a:b:c/Z", new Input("/test/", "a", "/Z!")},
    {"/:a:b/:c:d", path("a", "/!")},
    {"/:a:b/:c:d", new Input("/ab/", "a", "/!")},
    {"/x-:a:b", new Input("/x-", "a", "/!")},
    {"/:a:b-x", path("a", "-y")},
    {"/:a:b/x/*", path("a", "/!")}
  };

  private static final Object[][] TRAILING_WILDCARD = {
    {"/:a*", path("x", "/!")},
    {"/:a:b*", path("x", "/!")},
    {"/:a.:b*", path("x", "/!")},
    {"/:a.:b-:c*", path(".", "/!")},
    {"/:a.:b.:c-:d*", path(".", "/!")},
    {"/:a.:b.:c.:d~:e*", path(".", "/!")}
  };

  /**
   * A line terminator in what a trailing wildcard captures: the route matches, it does not without the linear
   * matching and there is no baseline to compare with.
   */
  private static final Object[][] TRAILING_WILDCARD_WITH_LINE_TERMINATOR = {
    {"/:a*", path("x", "/\u0085")},
    {"/:a.:b*", path("x.", "/\u0085")},
    {"/files/:a*", new Input("/files/", "x", "/\u0085")}
  };

  @Test
  public void testTrailingWildcardWithLineTerminator() {
    for (Object[] row : TRAILING_WILDCARD_WITH_LINE_TERMINATOR) {
      String path = (String) row[0];
      Input input = (Input) row[1];
      Pattern pattern = pattern(true, path);
      assertLinear("Route " + path, pattern, input);
      assertTrue(pattern.matcher(input.generate(LENGTH)).matches());
      Pattern baseline = pattern(false, path);
      assertFalse(baseline.matcher(input.generate(LENGTH)).matches());
      assertTrue(exponent(baseline, input, 64) > 1.5);
    }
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
  @Test
  public void testRoutePathExponent() {
    for (Object[] row : ROUTE_EXPONENTS) {
      String path = (String) row[0];
      int legacyExponent = (Integer) row[1];
      Pattern pattern = pattern(true, path);
      Pattern legacyPattern = pattern(false, path);
      double exponent = 0;
      for (Input input : inputs(path)) {
        assertLinear("Route " + path, pattern, input);
        exponent = Math.max(exponent, exponent(legacyPattern, input, 64));
      }
      assertLegacyExponent("Route " + path, legacyPattern, legacyExponent, exponent);
    }
  }

  /**
   * @param expected the number of groups of the regex that compete for the same chars: 1 when the regex is linear
   * @param exponent the measured exponent, which also accounts for what is read to try each way to split the chars
   */
  private static void assertLegacyExponent(String what, Pattern pattern, int expected, double exponent) {
    String msg = String.format("%s generates %s which is O(n^%.1f)", what, pattern.pattern(), exponent);
    if (expected == 1) {
      assertTrue(msg, exponent <= MAX_EXPONENT);
    } else {
      assertTrue(msg, exponent > expected - 0.5);
    }
  }

  // A route, and the number of groups of its legacy regex that compete for the same chars
  private static final Object[][] ROUTE_EXPONENTS = {
    {"/:a", 1},
    {"/files/:a", 1},
    {"/:a/:b/:c/:d", 1},
    {"/:a.:b", 2},
    {"/:name.:ext", 2},
    {"/:a-:b", 2},
    {"/:a@:b", 2},
    {"/:a.:b.:c", 3},
    {"/:a-:b-:c", 3},
    {"/:a,:b,:c", 3},
    {"/:y-:m-:d.json", 3},
    {"/:a.:b.:c.:d", 4},
    {"/img/:w(x):h", 2},
    {"/:a:b", 2},
    {"/:a:b:c", 3},
    {"/:a:b:c:d", 4},
    {"/:a_:b", 2},
    {"/test/:a:b:c:d/Z", 4},
    {"/:a.:b/:c.:d", 2},
    {"/x/:a.:b/y/:c.:d", 2},
    {"/:a*", 1},
    {"/:a:b*", 1},
    {"/:a.:b*", 1},
    {"/:a.:b-:c*", 2},
    {"/:a.:b.:c-:d*", 3},
    {"/:a.:b.:c.:d~:e*", 4}
  };

  @Test
  public void testVirtualHost() {
    for (Object[] row : VIRTUAL_HOSTS) {
      String virtualHost = (String) row[0];
      Input input = (Input) row[1];
      assertLinear("Virtual host " + virtualHost, virtualHostPattern(true, virtualHost), input);
      assertBaseline("Virtual host " + virtualHost, virtualHostPattern(true, virtualHost), virtualHostPattern(false, virtualHost), input);
    }
  }

  private static final Object[][] VIRTUAL_HOSTS = {
    {"*.example.com", host("a.", "example.org")},
    {"*.*.example.com", host("a.", "example.org")},
    {"*.*.*.example.com", host("a.", "example.org")},
    {"*.*.*.*.example.com", host("a.", "example.org")},
    {"*a*a*a.example.com", host("a", ".example.org")}
  };

  private static final Input[] HOSTS = {host("a.", "example.org"), host("a", ".example.org"), host(".", "!"), host("a", ""), host("a.example.com", "!"),
    host("ab", "!"), new Input("api.", "api.", "!")};

  @Test
  public void testVirtualHostExponent() {
    for (Object[] row : VIRTUAL_HOST_EXPONENTS) {
      String virtualHost = (String) row[0];
      int legacyExponent = (Integer) row[1];
      Pattern pattern = virtualHostPattern(true, virtualHost);
      Pattern legacyPattern = virtualHostPattern(false, virtualHost);
      double exponent = 0;
      for (Input input : HOSTS) {
        assertLinear("Virtual host " + virtualHost, pattern, input);
        exponent = Math.max(exponent, exponent(legacyPattern, input, 64));
      }
      assertLegacyExponent("Virtual host " + virtualHost, legacyPattern, legacyExponent, exponent);
    }
  }

  private static final Object[][] VIRTUAL_HOST_EXPONENTS = {
    {"*.example.com", 1},
    {"*.*.example.com", 2},
    {"*.*.*.example.com", 3},
    {"*.*.*.*.example.com", 4},
    {"*a*a*a.example.com", 3},
    {"*.*.*.*.*.com", 5},
    {"*a*a*a*b", 4},
    {"*ab*ab*abc", 3},
    {"api.*.*.example.*.com", 2}
  };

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
          assertTrue("seed " + seed + ": " + route + " with " + repeated
            + " repeated: " + count + " chars read for " + length + " chars", count <= MAX_COST_PER_CHAR * path.length());
          if (previous > 0) {
            assertTrue("seed " + seed + ": " + route + " with " + repeated
              + " repeated: " + previous + " chars read for " + length / 2 + " chars, " + count + " for " + length,
              count <= Math.pow(2, MAX_EXPONENT) * previous);
          }
          previous = count;
        }
      }
    }
  }
}
