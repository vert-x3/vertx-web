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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The structure of the path of a route, e.g. {@code /files/:name.:ext/*}: the path is made of segments, that slashes
 * separate, and a segment is made of literals and of parameters.
 * <pre>
 * RoutePath (wildcard)
 *   Segment "files"
 *     Literal "files"
 *   Segment ":name.:ext"
 *     Param name
 *     Literal "."
 *     Param ext
 *   Segment
 * </pre>
 * A regex is built from this structure, see {@link RouteRegexBuilder}.
 */
final class RoutePath {

  // A $ is escaped in the regex of a path: it never is a part of the name of a param
  private static final String NAME = RouteRegexBuilder.PARAM_NAME.replace("$", "");

  // :<name> in a path, optionally followed by a ::<type> annotation, e.g.: ":id::integer"
  private static final Pattern PARAM = Pattern.compile(":(" + NAME + ")(?:::(" + NAME + "))?");

  /**
   * What a segment is made of: a {@link Literal} or a {@link Param}.
   */
  abstract static class Part {
  }

  /**
   * Chars of a path that are not a parameter.
   */
  static final class Literal extends Part {

    private final String text;

    Literal(String text) {
      this.text = text;
    }

    String text() {
      return text;
    }
  }

  /**
   * A parameter, e.g. {@code :id} or {@code :id::integer}.
   */
  static final class Param extends Part {

    private final String name;
    private final String type;

    Param(String name, String type) {
      this.name = name;
      this.type = type;
    }

    String name() {
      return name;
    }

    /**
     * @return the type of the param, {@code null} when it is untyped
     */
    String type() {
      return type;
    }
  }

  /**
   * What a path declares between two slashes.
   */
  static final class Segment {

    private final List<Part> parts;

    Segment(List<Part> parts) {
      this.parts = parts;
    }

    /**
     * @return the literals and the params of the segment, in the order of the path
     */
    List<Part> parts() {
      return parts;
    }

    boolean hasParams() {
      for (Part part : parts) {
        if (part instanceof Param) {
          return true;
        }
      }
      return false;
    }
  }

  /**
   * @param path the path of a route, it starts with a slash
   * @return the structure of the path
   */
  static RoutePath parse(String path) {
    // allow usage of * at the end as per documentation
    boolean wildcard = path.endsWith("*");
    if (wildcard) {
      path = path.substring(0, path.length() - 1);
    }
    List<Segment> segments = new ArrayList<>();
    // a path starts with a slash, a segment is what follows a slash
    for (String segment : path.substring(1).split("/", -1)) {
      segments.add(parseSegment(segment));
    }
    return new RoutePath(segments, path.endsWith("/"), wildcard);
  }

  private static Segment parseSegment(String segment) {
    List<Part> parts = new ArrayList<>();
    Matcher m = PARAM.matcher(segment);
    int end = 0;
    while (m.find()) {
      if (m.start() > end) {
        parts.add(new Literal(segment.substring(end, m.start())));
      }
      parts.add(new Param(m.group(1), m.group(2)));
      end = m.end();
    }
    if (end < segment.length()) {
      parts.add(new Literal(segment.substring(end)));
    }
    return new Segment(parts);
  }

  private final List<Segment> segments;
  private final boolean endsWithSlash;
  private final boolean wildcard;

  private RoutePath(List<Segment> segments, boolean endsWithSlash, boolean wildcard) {
    this.segments = segments;
    this.endsWithSlash = endsWithSlash;
    this.wildcard = wildcard;
  }

  /**
   * @return the segments of the path, each one is what follows a slash: the last one is empty when the path ends
   *         with a slash
   */
  List<Segment> segments() {
    return segments;
  }

  /**
   * @return whether the path ends with a slash, before its {@code *} if any
   */
  boolean endsWithSlash() {
    return endsWithSlash;
  }

  /**
   * @return whether the path ends with {@code *}
   */
  boolean wildcard() {
    return wildcard;
  }

  /**
   * @return the params of the path, in the order of the path
   */
  List<Param> params() {
    List<Param> params = new ArrayList<>();
    for (Segment segment : segments) {
      for (Part part : segment.parts) {
        if (part instanceof Param) {
          params.add((Param) part);
        }
      }
    }
    return params;
  }
}
