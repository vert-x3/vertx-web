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

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Random routes declaring path params, and the paths to match them with.
 */
final class PathParamRoutes {

  static final String[] TYPES = {null, null, null, null, null, "integer", "number", "boolean", "uuid"};

  // What separates two params of a segment: it cannot start with a char that a param name accepts
  private static final String[] SEPARATORS = {"", "", ".", ".", "-", "-", "~", "--", "..", ".-", "-.", "-a", "-a-", "-.-", ".a.", "-1", ".5", ".1.", "-t", "-true", "---", ".-."};
  private static final String[] PREFIXES = {"", "", "", "x", "img-", "-", ".", "1", "a.", "true", "--"};
  private static final String[] SUFFIXES = {"", "", "", ".png", "-", ".", "-x", "..", ".5", "--", "-1"};
  private static final String[] UUIDS = {"11111111-1111-1111-1111-111111111111", "a1b2c3d4-0000-ffff-1a1a-123456789abc"};
  private static final char[] ALPHABET = {'a', '1', '-', '.', 't', '5', '~'};

  private static final Router NOT_LINEAR = Router.router(null).pathMatching(MatchingEngine.REGEX_LEGACY);

  /**
   * A segment of a route: a prefix, params separated by literals, a suffix.
   */
  static final class Segment {
    String prefix = "";
    final List<String> types = new ArrayList<>();
    final List<String> separators = new ArrayList<>();
    String suffix = "";
  }

  final String path;
  final List<Segment> segments;
  final Pattern pattern;
  final Pattern legacyPattern;
  final int params;
  final boolean wildcard;

  private PathParamRoutes(Router router, String path, List<Segment> segments) {
    this.path = path;
    this.segments = segments;
    this.pattern = pattern(router, path);
    this.legacyPattern = legacyPattern(path);
    this.wildcard = path.endsWith("*");
    this.params = pattern == null ? 0 : pattern.matcher("").groupCount() - (wildcard ? 1 : 0);
  }

  /**
   * @return the regex of the route
   */
  static Pattern pattern(Router router, String path) {
    return ((RouteImpl) router.route(path)).state().getPattern();
  }

  /**
   * @return the regex of a route in which each param has the regex of its type, whatever is around the param: the
   *         one of a route without the linear matching, with the types of the linear matching
   */
  static Pattern legacyPattern(String path) {
    Pattern pattern = pattern(NOT_LINEAR, path);
    // with the linear matching an integer and a number have at most 19 digits, and no leading zero
    return pattern == null ? null : Pattern.compile(pattern.pattern()
      .replace("-?\\d+(?:\\.\\d+)?", INTEGER + "(?:\\.\\d{1,19})?")
      .replace("-?\\d+", INTEGER));
  }

  private static final String INTEGER = "-?(?:0|[1-9]\\d{0,18})";

  /**
   * Compare the result of matching a path with the regex of the route and with the legacy one.
   *
   * @return a description of the difference, {@code null} when there is none
   */
  String difference(String requestPath) {
    Matcher expected = legacyPattern.matcher(requestPath);
    Matcher actual = pattern.matcher(requestPath);
    boolean matches = expected.matches();
    if (matches != actual.matches()) {
      return "expected matches=" + matches;
    }
    if (matches) {
      for (int i = 0; i < params; i++) {
        int group = i + 1;
        if (!expected.group(group).equals(actual.group(group))) {
          return "expected param " + i + "=" + expected.group(group) + " and not " + actual.group(group);
        }
      }
      if (wildcard && !expected.group("rest").equals(actual.group("rest"))) {
        return "expected rest=" + expected.group("rest") + " and not " + actual.group("rest");
      }
    }
    return null;
  }

  @Override
  public String toString() {
    return path + " (" + pattern.pattern() + " instead of " + legacyPattern.pattern() + ")";
  }

  /**
   * @return a route which is not described by its segments
   */
  static PathParamRoutes of(Router router, String path) {
    return new PathParamRoutes(router, path, List.of());
  }

  /**
   * @return a random route: 1 to 3 segments, each declaring 1 to 4 params
   */
  static PathParamRoutes random(Router router, Random random) {
    while (true) {
      try {
        return random0(router, random);
      } catch (IllegalArgumentException e) {
        // Not a valid route: the params of a segment are ambiguous or, with the extended names, a separator is read
        // as the end of a name or of a type
      }
    }
  }

  private static PathParamRoutes random0(Router router, Random random) {
    StringBuilder path = new StringBuilder();
    List<Segment> segments = new ArrayList<>();
    int count = 1 + random.nextInt(3);
    int name = 0;
    for (int i = 0; i < count; i++) {
      Segment segment = new Segment();
      segments.add(segment);
      path.append('/');
      if (count > 1 && random.nextInt(5) == 0) {
        segment.prefix = "static";
        path.append(segment.prefix);
        continue;
      }
      segment.prefix = PREFIXES[random.nextInt(PREFIXES.length)];
      path.append(segment.prefix);
      int params = 1 + random.nextInt(4);
      for (int j = 0; j < params; j++) {
        String separator = j == 0 ? "" : SEPARATORS[random.nextInt(SEPARATORS.length)];
        String type = TYPES[random.nextInt(TYPES.length)];
        path.append(separator).append(":v").append(name++);
        if (type != null) {
          path.append("::").append(type);
        }
        segment.types.add(type);
        segment.separators.add(separator);
      }
      segment.suffix = SUFFIXES[random.nextInt(SUFFIXES.length)];
      path.append(segment.suffix);
    }
    switch (random.nextInt(8)) {
      case 0:
        path.append("/");
        break;
      case 1:
        path.append("*");
        break;
      case 2:
        path.append("/*");
        break;
    }
    return new PathParamRoutes(router, path.toString(), segments);
  }

  private static String randomString(Random random, int maxLength) {
    int length = 1 + random.nextInt(maxLength);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < length; i++) {
      sb.append(ALPHABET[random.nextInt(ALPHABET.length)]);
    }
    return sb.toString();
  }

  private String randomLiteral(Random random) {
    Segment segment = segments.get(random.nextInt(segments.size()));
    int index = random.nextInt(segment.separators.size() + 2);
    return index == 0 ? segment.prefix : index == 1 ? segment.suffix : segment.separators.get(index - 2);
  }

  /**
   * @return a value for a param, most of the time one the type accepts
   */
  String randomValue(Random random, String type) {
    if (random.nextInt(12) == 0) {
      type = TYPES[random.nextInt(TYPES.length)];
    }
    if (type == null) {
      switch (random.nextInt(6)) {
        case 0:
          return randomValue(random, "integer");
        case 1:
          return randomString(random, 2) + SEPARATORS[random.nextInt(SEPARATORS.length)] + randomString(random, 2);
        case 2:
          return random.nextBoolean() ? "true" : "false";
        case 3:
          // a value that looks like what the route declares around its params
          StringBuilder sb = new StringBuilder();
          int pieces = 1 + random.nextInt(4);
          for (int i = 0; i < pieces; i++) {
            switch (random.nextInt(5)) {
              case 0:
                sb.append(randomString(random, 2));
                break;
              case 1:
              case 2:
                sb.append(randomLiteral(random));
                break;
              case 3:
                sb.append(randomValue(random, TYPES[5 + random.nextInt(3)]));
                break;
              default:
                sb.append(SEPARATORS[random.nextInt(SEPARATORS.length)]);
            }
          }
          return sb.length() == 0 ? "a" : sb.toString();
        default:
          return randomString(random, 5);
      }
    }
    switch (type) {
      case "integer":
        return (random.nextInt(3) == 0 ? "-" : "") + (random.nextInt(4) == 0 ? "1" : String.valueOf(random.nextInt(2000)));
      case "number":
        return (random.nextInt(3) == 0 ? "-" : "") + random.nextInt(200) + (random.nextBoolean() ? "." + random.nextInt(200) : "");
      case "boolean":
        return random.nextBoolean() ? "true" : "false";
      default:
        return UUIDS[random.nextInt(UUIDS.length)];
    }
  }

  /**
   * @return a path: built from the route so that it often matches, sometimes altered, sometimes unrelated
   */
  String randomPath(Random random) {
    int mode = random.nextInt(10);
    if (mode == 0) {
      return "/" + randomString(random, 12).replace('~', '/');
    }
    StringBuilder sb = new StringBuilder();
    for (Segment segment : segments) {
      sb.append('/').append(segment.prefix);
      for (int i = 0; i < segment.types.size(); i++) {
        sb.append(segment.separators.get(i)).append(randomValue(random, segment.types.get(i)));
      }
      sb.append(segment.suffix);
    }
    if (random.nextInt(4) == 0) {
      sb.append('/');
    }
    if (random.nextInt(6) == 0) {
      sb.append('/').append(randomString(random, 4));
    }
    int alterations = mode < 5 ? 0 : 1 + random.nextInt(3);
    for (int i = 0; i < alterations; i++) {
      int pos = 1 + random.nextInt(sb.length());
      char c = random.nextInt(8) == 0 ? '/' : ALPHABET[random.nextInt(ALPHABET.length)];
      switch (random.nextInt(3)) {
        case 0:
          sb.insert(pos, c);
          break;
        case 1:
          if (pos < sb.length()) {
            sb.deleteCharAt(pos);
          }
          break;
        default:
          if (pos < sb.length()) {
            sb.setCharAt(pos, c);
          }
      }
    }
    return sb.toString();
  }

  /**
   * @return a path the route does not match, in which one segment is made of {@code repeated} repeated up to
   *         {@code length} chars
   */
  String expensivePath(Random random, String repeated, int length) {
    int target = random.nextInt(segments.size());
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < segments.size(); i++) {
      Segment segment = segments.get(i);
      sb.append('/').append(segment.prefix);
      if (i == target) {
        if (random.nextInt(3) == 0) {
          sb.append('a');
        }
        sb.append(repeat(repeated, length));
        if (random.nextBoolean()) {
          sb.append(segment.suffix);
        }
      } else {
        for (int j = 0; j < segment.types.size(); j++) {
          sb.append(segment.separators.get(j)).append(randomValue(random, segment.types.get(j)));
        }
        sb.append(segment.suffix);
      }
    }
    switch (random.nextInt(4)) {
      case 0:
        sb.append("/x");
        break;
      case 1:
        sb.append("!");
        break;
      case 2:
        sb.append("/x/y/z");
        break;
    }
    return sb.toString();
  }

  /**
   * @return strings worth repeating in a path to make the route expensive to match
   */
  List<String> repeatables() {
    List<String> list = new ArrayList<>(List.of("a", "1", ".", "-", "1.", ".1", "-1", "a.", "a-", "true", "-1.1", "1.1.", "a1", "~", "--", "-.", "t", "a.1-", ".-", "-a-", ".5", "11-", "a..", "a--", "1-a", "1a", "a1.", "-true", "true.", UUIDS[0], UUIDS[0] + "-", "a" + UUIDS[0]));
    for (Segment segment : segments) {
      for (String separator : segment.separators) {
        if (!separator.isEmpty()) {
          list.addAll(List.of(separator, separator + "a", separator + "1", "a" + separator + "1" + separator, separator + "true", separator + "1.1", separator + UUIDS[0]));
        }
      }
    }
    return list;
  }

  static String repeat(String s, int length) {
    StringBuilder sb = new StringBuilder();
    while (sb.length() < length) {
      sb.append(s);
    }
    return sb.toString();
  }
}
