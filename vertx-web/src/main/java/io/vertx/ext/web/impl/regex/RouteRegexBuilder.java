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

import io.vertx.ext.web.MatchingEngine;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Builds the regular expressions of a route: the one of a path declaring parameters, e.g. {@code /:name.:ext},
 * and the one of a virtual host declaring wildcards, e.g. {@code *.example.com}.
 * <p>
 * A path is first turned into its structure, a {@link RoutePath}: segments made of literals and of parameters. The
 * regular expression is then built by going through this structure. What the regular expression of each element is
 * made of is left to the subclasses, there is one for each {@link MatchingEngine}:
 * <ul>
 *   <li>{@link LinearRouteRegexBuilder} builds regular expressions that are matched in linear time</li>
 *   <li>{@link LegacyRouteRegexBuilder} builds the regular expressions of the versions without matching modes</li>
 * </ul>
 * A builder is used for a single path. What a route uses is public, the rest is internal to the package.
 */
public abstract class RouteRegexBuilder {

  // The name of a param, and of its type
  public static final String PARAM_NAME = Boolean.getBoolean("io.vertx.web.route.param.extended-pattern") ?
    "[A-Za-z_$][A-Za-z0-9_$-]*" :
    "[A-Za-z0-9_]+";

  // Known path parameter types, e.g.: ":id::integer" only matches integers.
  private static final List<String> TYPES = List.of("integer", "number", "boolean", "uuid");

  /**
   * @param engine the matching engine of the router
   * @return a builder, to use for a single path
   */
  @SuppressWarnings("deprecation")
  public static RouteRegexBuilder create(MatchingEngine engine) {
    switch (engine) {
      case REGEX_LINEAR:
        return new LinearRouteRegexBuilder();
      case REGEX_LEGACY:
        return new LegacyRouteRegexBuilder();
      default:
        throw new IllegalArgumentException("Unknown matching engine: " + engine);
    }
  }

  /**
   * @param linear whether to build the linear regex, or the regex of the previous versions
   * @param hostnamePattern a hostname in which {@code *} is a wildcard
   * @return the regex matching the hosts of the requests
   */
  public static String virtualHostRegex(boolean linear, String hostnamePattern) {
    return linear ? LinearRouteRegexBuilder.virtualHostRegex(hostnamePattern) : LegacyRouteRegexBuilder.virtualHostRegex(hostnamePattern);
  }

  /**
   * @return the names of the params that a path declares, in the order of the path. This does not build a regex,
   *         it is used to check the path of a route against the path it is mounted on.
   */
  public static List<String> paramNames(String path) {
    List<String> names = new ArrayList<>();
    for (RoutePath.Param param : RoutePath.parse(path).params()) {
      names.add(param.name());
    }
    return names;
  }

  private List<String> groups = new ArrayList<>();
  private int colons;

  /**
   * @param path the path of a route, that declares parameters
   * @return the regex matching the paths of the requests
   */
  public final String pathRegex(String path) {
    RoutePath routePath = parse(path);
    return build(routePath);
  }

  /**
   * Create the structure of a path, and check the params it declares.
   */
  private RoutePath parse(String path) {
    RoutePath routePath = RoutePath.parse(path);
    // what a previous path declared, a new list since the previous one was returned
    groups = new ArrayList<>();
    colons = 0;
    for (RoutePath.Param param : routePath.params()) {
      if (param.type() != null && !TYPES.contains(param.type())) {
        throw new IllegalArgumentException("Unknown path parameter type: " + param.type() + ". Known types: " + TYPES);
      }
      if (groups.contains(param.name())) {
        throw new IllegalArgumentException("Cannot use identifier " + param.name() + " more than once in pattern string");
      }
      groups.add(param.name());
      colons += param.type() == null ? 1 : 3; // 1 for :name, 2 for ::type
    }
    return routePath;
  }

  /**
   * Build the regex of a path from its structure.
   */
  private String build(RoutePath routePath) {
    StringBuilder sb = new StringBuilder();
    int group = 0;
    for (int i = 0; i < routePath.segments().size(); i++) {
      RoutePath.Segment segment = routePath.segments().get(i);
      boolean last = i == routePath.segments().size() - 1;
      // each param of the segment is a capture group
      Iterator<String> paramRegexes = paramRegexes(segment).iterator();
      StringBuilder regex = new StringBuilder();
      for (RoutePath.Part part : segment.parts()) {
        if (part instanceof RoutePath.Param) {
          regex.append("(?<p").append(group++).append('>').append(paramRegexes.next()).append(')');
        } else {
          regex.append(quote(((RoutePath.Literal) part).text()));
        }
      }
      sb.append('/').append(segmentRegex(segment, regex.toString(), !last));
    }
    if (routePath.wildcard()) {
      sb.append("(?<rest>").append(restRegex()).append(')');
    } else if (!routePath.endsWithSlash()) {
      sb.append("/?");
    }
    return sb.toString();
  }

  /**
   * @return the names of the params of the path, the param at index {@code i} is captured by the group {@code pi}
   */
  public final List<String> groups() {
    return groups;
  }

  /**
   * @return the number of colons of the path that declare a param or its type
   */
  public final int colons() {
    return colons;
  }

  /**
   * @return the regex matching a literal of a path
   */
  abstract String quote(String literal);

  /**
   * @return the regex the value of each param of a segment must match, in the order of the segment
   */
  abstract List<String> paramRegexes(RoutePath.Segment segment);

  /**
   * @param regex the regex of the literals and of the params of a segment
   * @param followedBySlash whether another segment follows this one
   * @return the regex of a segment
   */
  abstract String segmentRegex(RoutePath.Segment segment, String regex, boolean followedBySlash);

  /**
   * @return the regex of what a trailing {@code *} captures
   */
  abstract String restRegex();

}
