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
 * <ul>
 *   <li>An untyped parameter does not contain what separates it from the closest untyped parameter before it
 *   (a literal, typed parameters) when something follows it in the value: the parameter before would have captured
 *   up to there. E.g. in {@code /:name.:ext} the value of {@code ext} can only contain a dot as its last char.</li>
 *   <li>An integer or a number that directly follows an untyped parameter is a single digit.</li>
 * </ul>
 * An integer and a number have at most 19 digits, and as many after the dot of a number, without a leading zero
 * which is not significant. A path for which the values to remove are not known is rejected.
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

  private static final int UNTYPED = 0, INTEGER = 1, NUMBER = 2, BOOLEAN = 3, UUID = 4;

  private static final String UNTYPED_PATTERN = "[^/]+";

  // An integer, the same with digits that are not given back, and the digits after the dot of a number
  private static final String INTEGER_PATTERN = "-?(?:0|[1-9]\\d{0,18})";
  private static final String INTEGER_POSSESSIVE_PATTERN = "-?(?:0|[1-9]\\d{0,18}+)";
  private static final String FRACTION_PATTERN = "\\.\\d{1,19}";

  private static final String[] TYPE_PATTERNS = {
    UNTYPED_PATTERN,
    INTEGER_PATTERN,
    INTEGER_PATTERN + "(?:" + FRACTION_PATTERN + ")?",
    "true|false",
    "\\p{XDigit}{8}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{12}"
  };

  private final List<Integer> kinds = new ArrayList<>();
  // Whether an integer or a number is a single digit
  private final List<Boolean> singleDigits = new ArrayList<>();
  private final List<String> literals = new ArrayList<>();
  private final List<String> patterns = new ArrayList<>();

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
    // the params of the previous segment: the regex of a param only depends on its segment
    kinds.clear();
    singleDigits.clear();
    literals.clear();
    patterns.clear();
    // what the segment declares between the previous param and the next one, null before the first param
    String before = null;
    for (RoutePath.Part part : segment.parts()) {
      if (part instanceof RoutePath.Param) {
        regexes.add(paramRegex(((RoutePath.Param) part).type(), before));
        before = "";
      } else if (before != null) {
        before = ((RoutePath.Literal) part).text();
      }
    }
    return regexes;
  }

  /**
   * @param type the type of the param, {@code null} when untyped
   * @param literal what the segment declares between the previous param and this one, {@code null} for the first
   *                param of a segment
   * @return the regex the value of the param must match
   */
  private String paramRegex(String type, String literal) {
    int kind = kindOf(type);
    int index = kinds.size();
    kinds.add(kind);
    literals.add(literal);
    singleDigits.add(false);
    String pattern = pattern(index);
    if (pattern == null) {
      pattern = TYPE_PATTERNS[kind];
    }
    patterns.add(pattern);
    return pattern;
  }

  private static int kindOf(String type) {
    if (type == null) {
      return UNTYPED;
    }
    switch (type) {
      case "integer":
        return INTEGER;
      case "number":
        return NUMBER;
      case "boolean":
        return BOOLEAN;
      default:
        return UUID;
    }
  }

  private boolean isNumeric(int index) {
    int kind = kinds.get(index);
    return kind == INTEGER || kind == NUMBER;
  }

  /**
   * @return the pattern of the param, {@code null} to use the pattern of its type
   */
  private String pattern(int index) {
    String literal = literals.get(index);
    if (literal == null) {
      return null;
    }
    int kind = kinds.get(index);
    if (literal.isEmpty() && isNumeric(index - 1)) {
      // Where the number ends would depend on what this param accepts, digit after digit
      throw new IllegalArgumentException("Ambiguous path: an integer or number parameter cannot be directly followed"
        + " by another parameter, see MatchingEngine#REGEX_LINEAR");
    }
    switch (kind) {
      case INTEGER:
      case NUMBER:
        if (literal.isEmpty() && kinds.get(index - 1) == UNTYPED) {
          // The untyped param is greedy, it only leaves the last digit
          singleDigits.set(index, true);
          return "\\d";
        }
        return null;
      case UNTYPED:
        int untyped = index - 1;
        while (untyped >= 0 && kinds.get(untyped) != UNTYPED) {
          untyped = literals.get(untyped) == null ? -1 : untyped - 1;
        }
        return untyped == -1 ? null : afterUntyped(untyped, index);
      default:
        return null;
    }
  }

  /**
   * The pattern of an untyped param, given the closest untyped param before it in the segment.
   * <p>
   * The separator is what the path declares between the two params. The value cannot contain a match of the
   * separator followed by something else: the param before, which is greedy and matches anything, would have ended
   * at that match. The value is thus made of
   * <ol>
   *   <li>chars at which no match of the separator starts</li>
   *   <li>then, optionally, the beginning of a match of the separator that the end of the value interrupts, or that
   *   ends the value</li>
   * </ol>
   *
   * @return the pattern, {@code null} to use the pattern of an untyped param
   * @throws IllegalArgumentException when the separator contains a number whose extent is not known
   */
  private String afterUntyped(int untyped, int index) {
    StringBuilder separator = new StringBuilder();
    // Max length of a match of the separator, -1 when there is none
    int maxLength = 0;
    for (int i = untyped + 1; i <= index; i++) {
      String literal = literals.get(i);
      separator.append(escape(literal));
      if (maxLength != -1) {
        maxLength += literal.codePointCount(0, literal.length());
      }
      if (i < index) {
        separator.append("(?:").append(patterns.get(i)).append(')');
        // a typed param: the beginnings of the separator are described one by one
        maxLength = maxLength == -1 || !singleDigits.get(i) ? -1 : maxLength + 1;
        if (!isSeparatorExtentKnown(i, index)) {
          // Not supported until there is a use case for it
          throw new IllegalArgumentException("Ambiguous path: a number parameter declared between two untyped parameters"
            + " of a path segment cannot be followed by a dot and a digit, or by a dot and a typed parameter, see"
            + " MatchingEngine#REGEX_LINEAR");
        }
      }
    }
    if (maxLength == 0) {
      // No separator: the param before only leaves the last char
      return "[^/]";
    }
    String literal = literals.get(index);
    if (index == untyped + 1 && maxLength == 1) {
      // The most common case, e.g. /:name.:ext
      return "[^/" + escape(literal) + "]*[^/]";
    }
    String notSeparator = "(?:(?!" + separator + ")[^/])";
    if (maxLength != -1) {
      // The interrupted match of the separator is at most as long as the separator
      return notSeparator + "*[^/]{1," + maxLength + "}";
    }
    String prefix = separatorPrefix(untyped + 1, index, 0);
    return notSeparator + "+(?:(?=" + separator + ")" + prefix + ")?|" + prefix;
  }

  /**
   * Whether the chars matched by the number at {@code index}, within a match of the separator ending at the param
   * {@code end}, are known from where the number starts: it must not be possible to match the separator with
   * the number giving back digits to what follows it.
   */
  private boolean isSeparatorExtentKnown(int index, int end) {
    if (!isNumeric(index) || singleDigits.get(index)) {
      return true;
    }
    String next = literals.get(index + 1);
    if (kinds.get(index) == NUMBER && next.charAt(0) == '.') {
      // the dot can be the one of the number
      if (next.length() > 1) {
        return !Character.isDigit(next.charAt(1));
      }
      return index + 1 == end || kinds.get(index + 1) == BOOLEAN;
    }
    return true;
  }

  /**
   * A regex matching the non-empty beginnings of the matches of the separator, the longest first. The separator
   * is made of the literal before each param in {@code [index, end]} and of the params in {@code [index, end)}.
   *
   * @param offset the position in the literal before the param {@code index} to start from
   */
  private String separatorPrefix(int index, int end, int offset) {
    String literal = literals.get(index);
    if (offset < literal.length()) {
      // One char of the literal, then optionally what follows
      int nextOffset = literal.offsetByCodePoints(offset, 1);
      String next = separatorPrefix(index, end, nextOffset);
      return escape(literal.substring(offset, nextOffset)) + optional(next);
    }
    if (index == end) {
      return "";
    }
    String next = optional(separatorPrefix(index + 1, end, 0));
    if (isNumeric(index) && singleDigits.get(index)) {
      return "\\d" + next;
    }
    // The param, matched as far as it can, then what follows it or else a beginning of the param
    switch (kinds.get(index)) {
      case BOOLEAN:
        return "(?:(?:true|false)" + next + "|[a-z]{1,4})";
      case UUID:
        return "(?:" + patterns.get(index) + next + "|[\\p{XDigit}-]{1,35})";
      case INTEGER:
        return "(?:" + INTEGER_POSSESSIVE_PATTERN + next + "|-\\d{0,19}|\\d{1,19})";
      default:
        return "(?:" + INTEGER_POSSESSIVE_PATTERN + "(?:" + FRACTION_PATTERN + "+)?+" + next
          + "|-(?:\\d{1,19}(?:\\.\\d{0,19})?)?|\\d{1,19}(?:\\.\\d{0,19})?)";
    }
  }

  private static String optional(String regex) {
    return regex.isEmpty() ? "" : "(?:" + regex + ")?";
  }
}
