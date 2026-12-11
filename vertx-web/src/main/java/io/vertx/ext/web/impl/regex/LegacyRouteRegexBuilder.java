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
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Builds the regular expressions of a route for {@link io.vertx.ext.web.MatchingEngine#REGEX_LEGACY}, as the versions
 * without matching modes do: each parameter is given the regular expression of
 * its type, whatever is around it, and each wildcard of a virtual host matches anything.
 * <p>
 * Rejecting a path can take a time which is polynomial in its length when a segment declares several parameters, and
 * so can rejecting a host when a virtual host declares several wildcards.
 */
final class LegacyRouteRegexBuilder extends RouteRegexBuilder {

  // intersection of regex chars and https://tools.ietf.org/html/rfc3986#section-3.3
  private static final Pattern OPERATORS = Pattern.compile("([\\(\\)\\$\\+\\.])");

  private static final Map<String, String> TYPE_PATTERNS = Map.of(
    "integer", "-?\\d+",
    "number", "-?\\d+(?:\\.\\d+)?",
    "boolean", "true|false",
    "uuid", "\\p{XDigit}{8}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{4}-\\p{XDigit}{12}");

  @Override
  String quote(String literal) {
    // the other regex chars are interpreted
    return OPERATORS.matcher(literal).replaceAll("\\\\$1");
  }

  @Override
  List<String> paramRegexes(RoutePath.Segment segment) {
    List<String> regexes = new ArrayList<>();
    for (RoutePath.Part part : segment.parts()) {
      if (part instanceof RoutePath.Param) {
        String type = ((RoutePath.Param) part).type();
        regexes.add(type == null ? "[^/]+" : TYPE_PATTERNS.get(type));
      }
    }
    return regexes;
  }

  @Override
  String segmentRegex(RoutePath.Segment segment, String regex, boolean followedBySlash) {
    // a segment is what it declares
    return regex;
  }

  @Override
  String restRegex() {
    return ".*";
  }

  /**
   * @param hostnamePattern a hostname in which {@code *} is a wildcard
   * @return the regex matching the hosts of the requests
   */
  static String virtualHostRegex(String hostnamePattern) {
    return hostnamePattern
      .replaceAll("\\.", "\\\\.")
      .replaceAll("[*]", "(.*?)");
  }
}
