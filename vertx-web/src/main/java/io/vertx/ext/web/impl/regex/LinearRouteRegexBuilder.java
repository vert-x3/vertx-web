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
package io.vertx.ext.web.impl.regex;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Builds the regular expressions of a route that are matched in a time proportional to the length of what they
 * match, for {@link io.vertx.ext.web.MatchingEngine#REGEX_LINEAR}.
 * <p>
 * <b>Paths.</b> A parameter is a greedy group, so when a path segment declares several parameters the value of a
 * parameter is the longest one that lets the rest of the path match. A parameter declared after another one in the
 * same segment is therefore never given a value the parameter before it could have taken a part of. Such values are
 * removed from the expression of the parameter: the path matches the same way and the parameters capture the same
 * values, but there are no more ways to split a segment between its parameters for the regex engine to try.
 * <p>
 * A parameter does not contain the literal that separates it from the parameter before it when something follows
 * the literal in the value: the parameter before would have captured up to there. E.g. in {@code /:name.:ext} the
 * value of {@code ext} can only contain a dot as its last char.
 * <p>
 * Each segment that declares parameters is an atomic group, and what a trailing {@code *} captures is any char: it
 * always matches.
 * <p>
 * What a path declares around its parameters is a literal: a path is not a regular expression, a route is created
 * with a regex for that.
 * <p>
 * <b>Virtual hosts.</b> The first occurrence of the literal that follows a wildcard ends the wildcard.
 */
final class LinearRouteRegexBuilder extends RouteRegexBuilder {

  // all the regex chars
  private static final Pattern OPERATORS = Pattern.compile("([\\\\\\[\\]{}()*+?.^$|])");

  @Override
  String quote(String literal) {
    return escape(literal);
  }

  /**
   * @return the regex matching a literal: each regex char is escaped, what is not a param is never interpreted
   */
  private static String escape(String literal) {
    return OPERATORS.matcher(literal).replaceAll("\\\\$1");
  }

  /**
   * A segment that declares params and that another segment follows is an atomic group: the params of a segment
   * cannot match a slash, so what follows the segment does not depend on how its params split it, and the regex
   * engine must not try the other ways to split a segment each time something fails after it.
   */
  @Override
  String segmentRegex(RoutePath.Segment segment, String regex, boolean followedBySlash) {
    return segment.hasParams() && followedBySlash ? "(?>" + regex + "(?=/))" : regex;
  }

  @Override
  String restRegex() {
    // Any char, line terminators included: the group always matches, there is nothing to backtrack to when it does not
    return "(?s:.*)";
  }

  /**
   * A hostname pattern is made of literals separated by wildcards: {@code literal(*literal)*}.
   * <p>
   * A host matches when it starts with the first literal, ends with the last one and contains the others in between,
   * in order and without overlap. Looking for the first occurrence of each literal in between is enough: when the
   * host matches with a literal found further, it also matches with the literal found sooner. The regex thus never
   * goes back on the occurrence of a literal, unlike one made of the literals separated by {@code .*}.
   *
   * @param hostnamePattern a hostname in which {@code *} is a wildcard
   * @return the regex matching the hosts of the requests
   */
  static String virtualHostRegex(String hostnamePattern) {
    String[] literals = hostnamePattern.split("[*]+", -1);
    StringBuilder regex = new StringBuilder(escape(literals[0]));
    for (int i = 1; i < literals.length; i++) {
      String literal = escape(literals[i]);
      if (i == literals.length - 1) {
        // the last literal ends the host
        regex.append(".*?").append(literal);
      } else {
        // up to the first occurrence of the literal
        regex.append("(?:(?!").append(literal).append(").)*+").append(literal);
      }
    }
    return regex.toString();
  }

  @Override
  List<String> paramRegexes(RoutePath.Segment segment) {
    List<String> regexes = new ArrayList<>();
    // what the segment declares between the previous param and the next one, null before the first param
    String before = null;
    for (RoutePath.Part part : segment.parts()) {
      if (part instanceof RoutePath.Param) {
        regexes.add(paramRegex(before));
        before = "";
      } else if (before != null) {
        before = ((RoutePath.Literal) part).text();
      }
    }
    return regexes;
  }

  /**
   * The regex of a param, given the literal that separates it from the param before it in the segment.
   * <p>
   * The value cannot contain the literal followed by something else: the param before, which is greedy and matches
   * anything, would have ended at that literal. The value is thus made of
   * <ol>
   *   <li>chars at which the literal does not start</li>
   *   <li>then, optionally, the beginning of the literal that the end of the value interrupts, or the literal that
   *   ends the value</li>
   * </ol>
   *
   * @param literal what the segment declares between the previous param and this one, {@code null} for the first
   *                param of a segment
   * @return the regex the value of the param must match
   */
  private static String paramRegex(String literal) {
    if (literal == null) {
      // The first param of a segment
      return "[^/]+";
    }
    int length = literal.codePointCount(0, literal.length());
    if (length == 0) {
      // No literal: the param before only leaves the last char
      return "[^/]";
    }
    if (length == 1) {
      // The most common case, e.g. /:name.:ext
      return "[^/" + escape(literal) + "]*[^/]";
    }
    // The interrupted literal is at most as long as the literal
    return "(?:(?!" + escape(literal) + ")[^/])*[^/]{1," + length + "}";
  }
}
